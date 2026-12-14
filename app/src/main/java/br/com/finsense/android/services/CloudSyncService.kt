package br.com.finsense.android.services

import br.com.finsense.android.models.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.Executors

class CloudSyncService(
    private val outboxFile: File,
    private val storage: KeyValueStorage = InMemoryKeyValueStorage(),
    private val apiClient: BackendApiClient = BackendApiClient(storage),
    var store: FinancialDataStore? = null,
    var authService: AuthService? = null
) {
    companion object {
        const val KEY_ENABLED = "cloud_sync_enabled"
        const val KEY_CLIENT_ID = "cloud_sync_client_id"
        const val KEY_LAST_REVISION = "cloud_sync_last_revision"
        const val KEY_LAST_USER_ID = "cloud_sync_last_user_id"
        const val KEY_INITIAL_SEEDED = "cloud_sync_initial_seeded"
    }

    private val syncExecutor = Executors.newSingleThreadExecutor()
    private val scope = CoroutineScope(SupervisorJob() + syncExecutor.asCoroutineDispatcher())
    private val outboxExecutor = Executors.newSingleThreadExecutor()

    private val _syncStatus = MutableStateFlow<SyncStatus>(SyncStatus.Disabled)
    val syncStatus: StateFlow<SyncStatus> = _syncStatus.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _pendingMutationsCount = MutableStateFlow(0)
    val pendingMutationsCount: StateFlow<Int> = _pendingMutationsCount.asStateFlow()

    private val _lastSyncDate = MutableStateFlow<Long?>(null)
    val lastSyncDate: StateFlow<Long?> = _lastSyncDate.asStateFlow()

    private val _hasRemoteUpdates = MutableStateFlow(false)
    val hasRemoteUpdates: StateFlow<Boolean> = _hasRemoteUpdates.asStateFlow()

    private val _remoteLatestRevision = MutableStateFlow(0L)
    val remoteLatestRevision: StateFlow<Long> = _remoteLatestRevision.asStateFlow()

    private val _isEnabledFlow = MutableStateFlow(storage.getBoolean(KEY_ENABLED, false))
    val isEnabledFlow: StateFlow<Boolean> = _isEnabledFlow.asStateFlow()

    var isEnabled: Boolean
        get() = _isEnabledFlow.value
        set(value) {
            storage.putBoolean(KEY_ENABLED, value)
            _isEnabledFlow.value = value
            if (!value) {
                _hasRemoteUpdates.value = false
                lastStatusETag = null
            }
            evaluateInitialStatus()
        }

    var clientId: String
        get() {
            val saved = storage.getString(KEY_CLIENT_ID)
            if (!saved.isNullOrBlank()) return saved
            val id = UUID.randomUUID().toString()
            storage.putString(KEY_CLIENT_ID, id)
            return id
        }
        set(value) {
            storage.putString(KEY_CLIENT_ID, value)
        }

    var lastServerRevision: Int
        get() = storage.getInt(KEY_LAST_REVISION, 0)
        set(value) {
            val old = storage.getInt(KEY_LAST_REVISION, 0)
            storage.putInt(KEY_LAST_REVISION, value)
            if (old != value) lastStatusETag = null
        }

    var lastSyncedUserId: String
        get() = storage.getString(KEY_LAST_USER_ID) ?: ""
        set(value) {
            storage.putString(KEY_LAST_USER_ID, value)
        }

    private var hasSeededInitialData: Boolean
        get() = storage.getBoolean(KEY_INITIAL_SEEDED, false)
        set(value) {
            storage.putBoolean(KEY_INITIAL_SEEDED, value)
        }

    val baseURLString: String get() = AppConfiguration.apiBaseURL

    val canSync: Boolean
        get() = isEnabled && (authService?.isAuthenticated?.value == true)

    private val outboxQueue = mutableListOf<LocalSyncMutation>()
    private val fingerprintsFile = File(outboxFile.parentFile, "sync_fingerprints.json")
    private val lastSyncedFingerprints = mutableMapOf<String, String>()
    private var lastStatusETag: String? = null

    init {
        loadFingerprints()
        loadOutboxQueue()
        evaluateInitialStatus()
    }

    fun evaluateInitialStatus() {
        val isAuth = authService?.isAuthenticated?.value == true
        val next = when {
            !isEnabled || !isAuth -> SyncStatus.Disabled
            outboxQueue.isNotEmpty() -> {
                val reason = if (_hasRemoteUpdates.value) "Alterações locais e na nuvem" else "Alterações pendentes"
                SyncStatus.OutOfSync(outboxQueue.size, reason)
            }
            _hasRemoteUpdates.value -> SyncStatus.RemoteUpdatesAvailable(maxOf(_remoteLatestRevision.value, lastServerRevision.toLong()))
            _lastSyncDate.value != null -> SyncStatus.Synced(_lastSyncDate.value!!)
            else -> SyncStatus.Synced(System.currentTimeMillis())
        }
        _syncStatus.value = next
    }

    fun handleAuthChange(isAuth: Boolean) {
        if (isAuth) {
            val currentUserId = authService?.currentUser?.value?.id?.toString() ?: ""
            if (currentUserId.isNotEmpty() && currentUserId != lastSyncedUserId) {
                lastSyncedUserId = currentUserId
                lastServerRevision = 0
                _hasRemoteUpdates.value = false
                _remoteLatestRevision.value = 0L
                lastStatusETag = null
                outboxQueue.clear()
                saveOutboxQueue()
                _pendingMutationsCount.value = 0
            }
        } else {
            lastSyncedUserId = ""
            _hasRemoteUpdates.value = false
            _remoteLatestRevision.value = 0L
            lastStatusETag = null
        }
        evaluateInitialStatus()
    }

    fun applyRemoteStatusCheckResult(result: CloudSyncStatusResponseDTO) {
        val remoteDetected = result.hasChanges || result.serverReset
        _remoteLatestRevision.value = result.latestRevision
        _hasRemoteUpdates.value = remoteDetected
        if (!_isSyncing.value) {
            evaluateInitialStatus()
        }
    }

    fun resetSyncState() {
        lastServerRevision = 0
        _lastSyncDate.value = null
        _hasRemoteUpdates.value = false
        _remoteLatestRevision.value = 0L
        lastStatusETag = null
        outboxQueue.clear()
        saveOutboxQueue()
        lastSyncedFingerprints.clear()
        saveFingerprints()
        _pendingMutationsCount.value = 0
        evaluateInitialStatus()
    }

    private fun fingerprintKey(entityName: String, entityId: UUID): String =
        "$entityName:${entityId.toString().lowercase()}"

    private fun canonicalPayloadFingerprint(payloadJson: String): String? {
        return runCatching {
            val obj = JSONObject(payloadJson)
            obj.remove("updated_at")
            obj.remove("updatedAt")
            obj.remove("created_at")
            obj.remove("createdAt")
            val keysToRemove = mutableListOf<String>()
            val it = obj.keys()
            while (it.hasNext()) {
                val k = it.next()
                if (obj.isNull(k)) keysToRemove.add(k)
            }
            keysToRemove.forEach { obj.remove(it) }

            val sorted = JSONObject()
            obj.keys().asSequence().sorted().forEach { k ->
                sorted.put(k, obj.get(k))
            }
            val digest = MessageDigest.getInstance("SHA-256").digest(sorted.toString().toByteArray(Charsets.UTF_8))
            digest.joinToString("") { b -> "%02x".format(b) }
        }.getOrNull()
    }

    private fun loadFingerprints() {
        if (!fingerprintsFile.exists()) return
        runCatching {
            val obj = JSONObject(fingerprintsFile.readText(Charsets.UTF_8))
            lastSyncedFingerprints.clear()
            obj.keys().forEach { k ->
                lastSyncedFingerprints[k] = obj.optString(k)
            }
        }
    }

    private fun saveFingerprints() {
        val snapshot = lastSyncedFingerprints.toMap()
        outboxExecutor.execute {
            runCatching {
                fingerprintsFile.parentFile?.mkdirs()
                val obj = JSONObject()
                snapshot.forEach { (k, v) -> obj.put(k, v) }
                fingerprintsFile.writeText(obj.toString(), Charsets.UTF_8)
            }
        }
    }

    private fun entityDependencyPriority(entityName: String, operation: SyncOperation): Int {
        if (operation == SyncOperation.DELETE) {
            return when (entityName) {
                "financial_transactions", "amortization_plans", "reconciliation_rules", "asset_items" -> 1
                "credit_card_invoices", "category_provisions", "category_quota_rules", "sinking_funds" -> 2
                "credit_cards", "credit_contracts", "investment_items", "debt_items" -> 3
                else -> 4
            }
        }
        return when (entityName) {
            "financial_profiles" -> 0
            "bank_accounts", "categories" -> 1
            "credit_cards" -> 2
            "credit_contracts", "investment_items", "debt_items" -> 3
            "credit_card_invoices", "amortization_plans", "category_provisions", "category_quota_rules", "sinking_funds" -> 4
            "financial_transactions" -> 6
            else -> 5
        }
    }

    private fun sortOutboxByDependency() {
        outboxQueue.sortWith(
            compareBy<LocalSyncMutation> { entityDependencyPriority(it.entityName, it.operation) }
                .thenBy { it.updatedAt }
        )
    }

    suspend fun resetCloudData(targets: List<String>? = null) {
        val token = authService?.accessToken ?: apiClient.bearerToken
        apiClient.resetCloudData(baseURLString, targets, token)
        resetSyncState()
    }

    private fun enqueueMutation(mutation: LocalSyncMutation) {
        val idx = outboxQueue.indexOfFirst { it.entityName == mutation.entityName && it.entityId == mutation.entityId }
        if (idx >= 0) {
            outboxQueue[idx] = mutation
        } else {
            outboxQueue.add(mutation)
        }
    }

    fun recordLocalMutation(
        entityName: String,
        entityId: UUID,
        operation: SyncOperation,
        payloadJsonObj: JSONObject? = null
    ) {
        if (!isEnabled) return
        val key = fingerprintKey(entityName, entityId)

        if (operation == SyncOperation.DELETE) {
            val existing = outboxQueue.firstOrNull { it.entityName == entityName && it.entityId == entityId }
            if (existing != null && existing.isLocalOnlyCreation) {
                outboxQueue.removeAll { it.entityName == entityName && it.entityId == entityId }
                saveOutboxQueue()
                _pendingMutationsCount.value = outboxQueue.size
                evaluateInitialStatus()
                return
            }
        }

        val payloadStr = if (operation != SyncOperation.DELETE && payloadJsonObj != null) {
            JsonUtils.toSnakeCaseJson(payloadJsonObj).toString()
        } else null

        if (operation != SyncOperation.DELETE && payloadStr != null) {
            val newFP = canonicalPayloadFingerprint(payloadStr)
            val syncedFP = lastSyncedFingerprints[key]
            if (newFP != null && syncedFP != null && newFP == syncedFP) {
                outboxQueue.removeAll { it.entityName == entityName && it.entityId == entityId }
                saveOutboxQueue()
                _pendingMutationsCount.value = outboxQueue.size
                evaluateInitialStatus()
                return
            }
        }

        val existingLocalOnly = outboxQueue.firstOrNull { it.entityName == entityName && it.entityId == entityId }?.isLocalOnlyCreation == true
        val isLocalOnly = operation != SyncOperation.DELETE && (operation == SyncOperation.INSERT || existingLocalOnly)

        val mutation = LocalSyncMutation(
            id = UUID.randomUUID(),
            entityName = entityName,
            entityId = entityId,
            operation = operation,
            updatedAt = System.currentTimeMillis(),
            payloadJSON = payloadStr,
            isLocalOnlyCreation = isLocalOnly
        )
        enqueueMutation(mutation)
        saveOutboxQueue()
        _pendingMutationsCount.value = outboxQueue.size
        _syncStatus.value = SyncStatus.OutOfSync(outboxQueue.size, "Alterações pendentes")
    }

    /** Sincronização automática desativada: apenas manual pelas Configurações, botão do header ou pull-to-refresh no Dashboard. */
    @Suppress("UNUSED_PARAMETER")
    fun scheduleSync(delaySeconds: Double) {
        // No-op intencional (paridade FinSense-ios)
    }

    fun performSync() {
        scope.launch { performManualSync() }
    }

    suspend fun performManualSync() {
        val isAuth = authService?.isAuthenticated?.value == true
        if (!isEnabled || !isAuth) {
            _syncStatus.value = SyncStatus.Disabled
            return
        }
        if (_isSyncing.value) return
        _isSyncing.value = true
        _syncStatus.value = SyncStatus.Syncing
        try {
            executeSyncPushPull()
        } finally {
            _isSyncing.value = false
        }
    }

    private suspend fun executeSyncPushPull() {
        val targetStore = store ?: return
        var currentBatchSize = 250
        var shrinkRetries = 0
        var remainingBatches = maxOf(120, (outboxQueue.size / 50) + 20)

        while (remainingBatches > 0) {
            remainingBatches -= 1
            val isLocalEmpty = targetStore.accounts.value.isEmpty() &&
                targetStore.transactions.value.isEmpty() &&
                targetStore.contracts.value.isEmpty() &&
                targetStore.investments.value.isEmpty() &&
                targetStore.debts.value.isEmpty()
            val effectiveSince = if (isLocalEmpty) 0L else lastServerRevision.toLong()
            sortOutboxByDependency()
            val batch = outboxQueue.take(currentBatchSize)
            val prevCount = outboxQueue.size

            val request = SyncPushPullRequest(
                clientId = clientId,
                sinceRevision = effectiveSince,
                clientLastSyncRevision = effectiveSince,
                mutations = batch.map { mut ->
                    val payloadObj = mut.payloadJSON?.let { runCatching { JSONObject(it) }.getOrNull() }
                    SyncMutationDTO(
                        mutationId = mut.id,
                        entityName = mut.entityName,
                        entityId = mut.entityId,
                        operation = mut.operation.rawValue,
                        timestamp = JsonUtils.formatIsoUtc(mut.updatedAt),
                        updatedAt = JsonUtils.formatIsoUtc(mut.updatedAt),
                        data = payloadObj,
                        payload = payloadObj
                    )
                }
            )

            val token = authService?.ensureFreshToken(baseURLString) ?: authService?.accessToken
            try {
                val response = apiClient.pushPull(
                    baseURL = baseURLString,
                    requestPayload = request,
                    token = token,
                    tokenRenewer = {
                        authService?.renewTokens(baseURLString)
                        authService?.accessToken
                    }
                )
                val ackSet = response.acknowledgedMutationIds.toSet()
                for (mut in batch) {
                    if (mut.id !in ackSet) continue
                    val key = fingerprintKey(mut.entityName, mut.entityId)
                    if (mut.operation == SyncOperation.DELETE) {
                        lastSyncedFingerprints.remove(key)
                    } else if (mut.payloadJSON != null) {
                        canonicalPayloadFingerprint(mut.payloadJSON)?.let { fp ->
                            lastSyncedFingerprints[key] = fp
                        }
                    }
                }
                saveFingerprints()
                outboxQueue.removeAll { it.id in ackSet }
                saveOutboxQueue()
                _pendingMutationsCount.value = outboxQueue.size

                response.deltas?.let { applyDeltasToStore(it, response.tombstones.orEmpty(), targetStore) }
                response.serverChanges?.takeIf { it.isNotEmpty() }?.let { applyServerChanges(it, targetStore) }
                reconcileCanceledRecurringSeries(targetStore)

                val serverEmpty = response.latestRevision == 0L && response.serverChanges.isNullOrEmpty() && (response.deltas == null || response.deltas.isEmpty)
                val hasLocalData = targetStore.transactions.value.isNotEmpty() || targetStore.accounts.value.isNotEmpty() ||
                    targetStore.contracts.value.isNotEmpty() || targetStore.investments.value.isNotEmpty() ||
                    targetStore.debts.value.isNotEmpty() || targetStore.provisions.value.isNotEmpty() || targetStore.categoryQuotas.value.isNotEmpty()
                if (serverEmpty && hasLocalData && outboxQueue.isEmpty() && lastServerRevision == 0 && !hasSeededInitialData) {
                    hasSeededInitialData = true
                    enqueueAllLocalData(includeCreditCards = true)
                }

                lastServerRevision = response.latestRevision.toInt()
                shrinkRetries = 0
                val now = System.currentTimeMillis()
                _lastSyncDate.value = now
                _hasRemoteUpdates.value = false
                _remoteLatestRevision.value = response.latestRevision
                lastStatusETag = null

                val hasMore = response.hasMore == true
                if (outboxQueue.isEmpty() && !hasMore) {
                    _syncStatus.value = SyncStatus.Synced(now)
                    break
                } else if (outboxQueue.size < prevCount || hasMore) {
                    continue
                } else {
                    break
                }
            } catch (ex: BackendApiException) {
                if (ex.code == 401 || ex.code == 403) {
                    _syncStatus.value = SyncStatus.AuthError("Sessão expirada. Faça login novamente.")
                    break
                }
                if (ex.code in setOf(413, 502, 503, 504) && currentBatchSize > 50 && shrinkRetries < 3) {
                    currentBatchSize = maxOf(50, currentBatchSize / 2)
                    shrinkRetries += 1
                    continue
                }
                _syncStatus.value = SyncStatus.OutOfSync(outboxQueue.size, ex.message)
                break
            } catch (ex: Exception) {
                if (currentBatchSize > 50 && shrinkRetries < 3) {
                    currentBatchSize = maxOf(50, currentBatchSize / 2)
                    shrinkRetries += 1
                    continue
                }
                _syncStatus.value = SyncStatus.OutOfSync(outboxQueue.size, ex.message ?: "Falha de rede")
                break
            }
        }
    }

    fun queueEntireDatabaseForUpload(store: FinancialDataStore) {
        this.store = store
        enqueueAllLocalData(includeCreditCards = true)
        saveOutboxQueue()
        _pendingMutationsCount.value = outboxQueue.size
        evaluateInitialStatus()
    }

    private fun enqueueAllLocalData(includeCreditCards: Boolean) {
        val targetStore = store ?: return
        targetStore.profiles.value.forEach { profile ->
            recordLocalMutation("financial_profiles", profile.id, SyncOperation.UPSERT, profile.toJson(false))
        }
        targetStore.accounts.value.forEach { acc ->
            recordLocalMutation("bank_accounts", acc.id, SyncOperation.UPSERT, acc.toJson(false))
        }
        targetStore.categories.value.forEach { cat ->
            recordLocalMutation("categories", cat.id, SyncOperation.UPSERT, cat.toJson(false))
        }
        if (includeCreditCards) {
            targetStore.creditCards.value.forEach { card ->
                recordLocalMutation("credit_cards", card.id, SyncOperation.UPSERT, card.toJson(false))
            }
            targetStore.creditCardInvoices.value.forEach { inv ->
                recordLocalMutation("credit_card_invoices", inv.id, SyncOperation.UPSERT, inv.toJson(false))
            }
        }
        targetStore.contracts.value.forEach { contract ->
            recordLocalMutation("credit_contracts", contract.id, SyncOperation.UPSERT, contract.toJson(false))
        }
        targetStore.amortizationPlans.value.forEach { plan ->
            recordLocalMutation("amortization_plans", plan.id, SyncOperation.UPSERT, plan.toJson(false))
        }
        targetStore.investments.value.forEach { inv ->
            recordLocalMutation("investment_items", inv.id, SyncOperation.UPSERT, inv.toJson(false))
        }
        targetStore.debts.value.forEach { debt ->
            recordLocalMutation("debt_items", debt.id, SyncOperation.UPSERT, debt.toJson(false))
        }
        targetStore.provisions.value.forEach { prov ->
            recordLocalMutation("category_provisions", prov.id, SyncOperation.UPSERT, prov.toJson(false))
        }
        targetStore.categoryQuotas.value.forEach { quota ->
            recordLocalMutation("category_quota_rules", quota.id, SyncOperation.UPSERT, quota.toJson(false))
        }
        targetStore.transactions.value.forEach { tx ->
            recordLocalMutation("financial_transactions", tx.id, SyncOperation.UPSERT, tx.toJson(false))
        }
    }

    private fun reconcileCanceledRecurringSeries(store: FinancialDataStore) {
        val txs = store.transactions.value
        val canceledByGroup = txs.filter { it.seriesGroupId != null && it.isCanceledRecurringSeries == true }
            .groupBy { it.seriesGroupId!! }
        if (canceledByGroup.isEmpty()) return

        val maxCanceledDateByGroup = canceledByGroup.mapValues { (_, items) -> items.maxOf { it.date } }
        var changed = false
        val filtered = txs.filterNot { tx ->
            val groupId = tx.seriesGroupId ?: return@filterNot false
            val maxDate = maxCanceledDateByGroup[groupId] ?: return@filterNot false
            val remove = !tx.isPaid && tx.isCanceledRecurringSeries != true && tx.date > maxDate
            if (remove) changed = true
            remove
        }.map { tx ->
            val groupId = tx.seriesGroupId
            if (groupId != null && maxCanceledDateByGroup.containsKey(groupId) && tx.isCanceledRecurringSeries != true) {
                changed = true
                tx.copy(isCanceledRecurringSeries = true)
            } else {
                tx
            }
        }
        if (changed) {
            store.replaceTransactionsFromSync(filtered)
        }
    }

    private fun applyDeltasToStore(
        deltas: SyncDeltasContainerDTO,
        tombstones: List<SyncTombstoneDTO>,
        store: FinancialDataStore
    ) {
        val pendingIds = outboxQueue.map { it.entityId }.toSet()
        val profiles = store.profiles.value.toMutableList()
        val accounts = store.accounts.value.toMutableList()
        val cards = store.creditCards.value.toMutableList()
        val invoices = store.creditCardInvoices.value.toMutableList()
        val categories = store.categories.value.toMutableList()
        val contracts = store.contracts.value.toMutableList()
        val plans = store.amortizationPlans.value.toMutableList()
        val investments = store.investments.value.toMutableList()
        val debts = store.debts.value.toMutableList()
        val provisions = store.provisions.value.toMutableList()
        val quotas = store.categoryQuotas.value.toMutableList()
        val txs = store.transactions.value.toMutableList()

        for (tomb in tombstones) {
            val tombMillis = JsonUtils.parseFlexibleDateMillis(tomb.deletedAt) ?: 0L
            val localMut = outboxQueue.firstOrNull { it.entityId == tomb.entityId }
            if (localMut != null && localMut.updatedAt >= tombMillis && localMut.operation != SyncOperation.DELETE) {
                continue
            }
            when (tomb.entityName) {
                "financial_profiles" -> profiles.removeAll { it.id == tomb.entityId }
                "bank_accounts" -> accounts.removeAll { it.id == tomb.entityId }
                "credit_cards" -> cards.removeAll { it.id == tomb.entityId }
                "credit_card_invoices" -> invoices.removeAll { it.id == tomb.entityId }
                "categories" -> categories.removeAll { it.id == tomb.entityId }
                "credit_contracts" -> contracts.removeAll { it.id == tomb.entityId }
                "amortization_plans" -> plans.removeAll { it.id == tomb.entityId }
                "investment_items" -> investments.removeAll { it.id == tomb.entityId }
                "debt_items" -> debts.removeAll { it.id == tomb.entityId }
                "category_provisions" -> provisions.removeAll { it.id == tomb.entityId }
                "category_quota_rules" -> quotas.removeAll { it.id == tomb.entityId }
                "financial_transactions" -> txs.removeAll { it.id == tomb.entityId }
            }
        }

        deltas.financialProfiles?.forEach { item ->
            if (item.id !in pendingIds) upsertSyncedProfile(profiles, item, accounts, txs, provisions, quotas)
        }
        deltas.bankAccounts?.forEach { item ->
            if (item.id !in pendingIds) upsertById(accounts, item) { it.id }
        }
        deltas.categories?.forEach { item ->
            if (item.id !in pendingIds) upsertById(categories, item) { it.id }
        }
        deltas.creditCards?.forEach { item ->
            if (item.id !in pendingIds) upsertById(cards, item) { it.id }
        }
        deltas.creditCardInvoices?.forEach { item ->
            if (item.id !in pendingIds) upsertById(invoices, item) { it.id }
        }
        deltas.creditContracts?.forEach { item ->
            if (item.id !in pendingIds) upsertById(contracts, item) { it.id }
        }
        deltas.amortizationPlans?.forEach { item ->
            if (item.id !in pendingIds) upsertById(plans, item) { it.id }
        }
        deltas.investmentItems?.forEach { item ->
            if (item.id !in pendingIds) upsertById(investments, item) { it.id }
        }
        deltas.debtItems?.forEach { item ->
            if (item.id !in pendingIds) upsertById(debts, item) { it.id }
        }
        deltas.categoryProvisions?.forEach { item ->
            if (item.id !in pendingIds) upsertById(provisions, item) { it.id }
        }
        deltas.categoryQuotaRules?.forEach { item ->
            if (item.id !in pendingIds) upsertById(quotas, item) { it.id }
        }
        deltas.financialTransactions?.forEach { item ->
            if (item.id !in pendingIds) upsertById(txs, item) { it.id }
        }

        store.applySyncedSnapshot(
            profiles = profiles,
            accounts = accounts,
            creditCards = cards,
            creditCardInvoices = invoices,
            categories = categories,
            transactions = txs,
            investments = investments,
            debts = debts,
            contracts = contracts,
            amortizationPlans = plans,
            provisions = provisions,
            categoryQuotas = quotas
        )
    }

    private fun applyServerChanges(changes: List<SyncMutationDTO>, store: FinancialDataStore) {
        val profiles = store.profiles.value.toMutableList()
        val accounts = store.accounts.value.toMutableList()
        val cards = store.creditCards.value.toMutableList()
        val invoices = store.creditCardInvoices.value.toMutableList()
        val categories = store.categories.value.toMutableList()
        val contracts = store.contracts.value.toMutableList()
        val plans = store.amortizationPlans.value.toMutableList()
        val investments = store.investments.value.toMutableList()
        val debts = store.debts.value.toMutableList()
        val provisions = store.provisions.value.toMutableList()
        val quotas = store.categoryQuotas.value.toMutableList()
        val txs = store.transactions.value.toMutableList()

        for (change in changes) {
            val changeMillis = JsonUtils.parseFlexibleDateMillis(change.updatedAt) ?: 0L
            val localPending = outboxQueue.firstOrNull { it.entityId == change.entityId }
            if (localPending != null && localPending.updatedAt >= changeMillis) continue

            val isDelete = change.operation.equals("DELETE", ignoreCase = true)
            val data = change.resolvedData
            when (change.entityName) {
                "financial_profiles" -> if (isDelete) profiles.removeAll { it.id == change.entityId } else data?.let { upsertSyncedProfile(profiles, FinancialProfile.fromJson(it), accounts, txs, provisions, quotas) }
                "bank_accounts" -> if (isDelete) accounts.removeAll { it.id == change.entityId } else data?.let { upsertById(accounts, BankAccount.fromJson(it)) { x -> x.id } }
                "credit_cards" -> if (isDelete) cards.removeAll { it.id == change.entityId } else data?.let { upsertById(cards, CreditCard.fromJson(it)) { x -> x.id } }
                "credit_card_invoices" -> if (isDelete) invoices.removeAll { it.id == change.entityId } else data?.let { upsertById(invoices, CreditCardInvoice.fromJson(it)) { x -> x.id } }
                "categories" -> if (isDelete) categories.removeAll { it.id == change.entityId } else data?.let { upsertById(categories, CategoryItem.fromJson(it)) { x -> x.id } }
                "credit_contracts" -> if (isDelete) contracts.removeAll { it.id == change.entityId } else data?.let { upsertById(contracts, CreditContract.fromJson(it)) { x -> x.id } }
                "amortization_plans" -> if (isDelete) plans.removeAll { it.id == change.entityId } else data?.let { upsertById(plans, AmortizationPlan.fromJson(it)) { x -> x.id } }
                "investment_items" -> if (isDelete) investments.removeAll { it.id == change.entityId } else data?.let { upsertById(investments, InvestmentItem.fromJson(it)) { x -> x.id } }
                "debt_items" -> if (isDelete) debts.removeAll { it.id == change.entityId } else data?.let { upsertById(debts, DebtItem.fromJson(it)) { x -> x.id } }
                "category_provisions" -> if (isDelete) provisions.removeAll { it.id == change.entityId } else data?.let { upsertById(provisions, CategoryProvision.fromJson(it)) { x -> x.id } }
                "category_quota_rules" -> if (isDelete) quotas.removeAll { it.id == change.entityId } else data?.let { upsertById(quotas, CategoryQuotaRule.fromJson(it)) { x -> x.id } }
                "financial_transactions" -> if (isDelete) txs.removeAll { it.id == change.entityId } else data?.let { upsertById(txs, FinancialTransaction.fromJson(it)) { x -> x.id } }
            }
        }

        store.applySyncedSnapshot(
            profiles = profiles,
            accounts = accounts,
            creditCards = cards,
            creditCardInvoices = invoices,
            categories = categories,
            transactions = txs,
            investments = investments,
            debts = debts,
            contracts = contracts,
            amortizationPlans = plans,
            provisions = provisions,
            categoryQuotas = quotas
        )
    }

    private inline fun <T> upsertById(list: MutableList<T>, item: T, idSelector: (T) -> UUID) {
        val targetId = idSelector(item)
        val idx = list.indexOfFirst { idSelector(it) == targetId }
        if (idx >= 0) list[idx] = item else list.add(item)
    }

    private fun upsertSyncedProfile(
        profiles: MutableList<FinancialProfile>,
        item: FinancialProfile,
        accounts: MutableList<BankAccount>,
        txs: MutableList<FinancialTransaction>,
        provisions: MutableList<CategoryProvision>,
        quotas: MutableList<CategoryQuotaRule>
    ) {
        val idx = profiles.indexOfFirst { it.id == item.id }
        if (idx >= 0) {
            profiles[idx] = item
            return
        }
        if (item.isMain) {
            val localMainIdx = profiles.indexOfFirst { it.isMain }
            if (localMainIdx >= 0) {
                val oldMainId = profiles[localMainIdx].id
                profiles[localMainIdx] = item
                for (i in accounts.indices) {
                    if (accounts[i].profileId == oldMainId) accounts[i] = accounts[i].copy(profileId = item.id)
                }
                for (i in txs.indices) {
                    val tx = txs[i]
                    if (tx.profileId == oldMainId || tx.targetProfileId == oldMainId) {
                        txs[i] = tx.copy(
                            profileId = if (tx.profileId == oldMainId) item.id else tx.profileId,
                            targetProfileId = if (tx.targetProfileId == oldMainId) item.id else tx.targetProfileId
                        )
                    }
                }
                for (i in provisions.indices) {
                    if (provisions[i].profileId == oldMainId) provisions[i] = provisions[i].copy(profileId = item.id)
                }
                for (i in quotas.indices) {
                    if (quotas[i].profileId == oldMainId) quotas[i] = quotas[i].copy(profileId = item.id)
                }
                return
            }
        }
        profiles.add(item)
    }

    private fun saveOutboxQueue() {
        val snapshot = outboxQueue.toList()
        val arr = JSONArray(snapshot.map { it.toJson() }).toString()
        outboxExecutor.execute {
            runCatching {
                outboxFile.parentFile?.mkdirs()
                val tmp = File(outboxFile.parentFile, "${outboxFile.name}.tmp")
                tmp.writeText(arr, Charsets.UTF_8)
                if (!tmp.renameTo(outboxFile)) {
                    outboxFile.writeText(arr, Charsets.UTF_8)
                    tmp.delete()
                }
            }
        }
    }

    private fun loadOutboxQueue() {
        if (!outboxFile.exists()) return
        runCatching {
            val raw = outboxFile.readText(Charsets.UTF_8)
            val arr = JSONArray(raw)
            outboxQueue.clear()
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { outboxQueue.add(LocalSyncMutation.fromJson(it)) }
            }
            _pendingMutationsCount.value = outboxQueue.size
        }
    }
}
