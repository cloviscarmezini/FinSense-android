package br.com.finsense.android.services

import br.com.finsense.android.designsystem.AppFormatters
import br.com.finsense.android.models.*
import br.com.finsense.android.models.JsonUtils.putIfNotNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.round

enum class DashboardPeriodMode(val rawValue: String, val title: String) {
    MONTHLY("monthly", "Mensal"),
    ANNUAL("annual", "Anual")
}

data class ActiveProjectionSnapshot(
    val shadowedTxIds: Set<UUID> = emptySet(),
    val projectedInstallmentAmounts: Map<UUID, BigDecimal> = emptyMap(),
    val payoffTxIds: Set<UUID> = emptySet(),
    val resultsByContractId: Map<UUID, LoanProjectionResult> = emptyMap()
)

data class InstallmentCorrectionBreakdown(
    val baseRegisteredAmount: Double,
    val projectedCorrectionAmount: Double,
    val confirmedRealCorrectionAmount: Double?,
    val futureMonthStep: Int
)

class FinancialDataStore(
    private val databaseFile: File,
    private val attachmentsDir: File = File(databaseFile.parentFile ?: File("."), "Attachments"),
    val storage: KeyValueStorage = InMemoryKeyValueStorage(),
    val zone: ZoneId = ZoneId.systemDefault()
) {
    private val persistenceExecutor = Executors.newSingleThreadExecutor()

    var cloudSyncService: CloudSyncService? = null
    var simulatedCurrentDateMillis: Long? = null

    val effectiveCurrentDateMillis: Long
        get() = simulatedCurrentDateMillis ?: System.currentTimeMillis()

    private val _accounts = MutableStateFlow<List<BankAccount>>(emptyList())
    val accounts: StateFlow<List<BankAccount>> = _accounts.asStateFlow()

    private val _creditCards = MutableStateFlow<List<CreditCard>>(emptyList())
    val creditCards: StateFlow<List<CreditCard>> = _creditCards.asStateFlow()

    private val _creditCardInvoices = MutableStateFlow<List<CreditCardInvoice>>(emptyList())
    val creditCardInvoices: StateFlow<List<CreditCardInvoice>> = _creditCardInvoices.asStateFlow()

    private val _categories = MutableStateFlow<List<CategoryItem>>(emptyList())
    val categories: StateFlow<List<CategoryItem>> = _categories.asStateFlow()

    private val _transactions = MutableStateFlow<List<FinancialTransaction>>(emptyList())
    val transactions: StateFlow<List<FinancialTransaction>> = _transactions.asStateFlow()

    private val _investments = MutableStateFlow<List<InvestmentItem>>(emptyList())
    val investments: StateFlow<List<InvestmentItem>> = _investments.asStateFlow()

    private val _debts = MutableStateFlow<List<DebtItem>>(emptyList())
    val debts: StateFlow<List<DebtItem>> = _debts.asStateFlow()

    private val _contracts = MutableStateFlow<List<CreditContract>>(emptyList())
    val contracts: StateFlow<List<CreditContract>> = _contracts.asStateFlow()

    private val _amortizationPlans = MutableStateFlow<List<AmortizationPlan>>(emptyList())
    val amortizationPlans: StateFlow<List<AmortizationPlan>> = _amortizationPlans.asStateFlow()

    private val _provisions = MutableStateFlow<List<CategoryProvision>>(emptyList())
    val provisions: StateFlow<List<CategoryProvision>> = _provisions.asStateFlow()

    private val _categoryQuotas = MutableStateFlow<List<CategoryQuotaRule>>(emptyList())
    val categoryQuotas: StateFlow<List<CategoryQuotaRule>> = _categoryQuotas.asStateFlow()

    private val _profiles = MutableStateFlow<List<FinancialProfile>>(emptyList())
    val profiles: StateFlow<List<FinancialProfile>> = _profiles.asStateFlow()

    private val _activeProfileId = MutableStateFlow(UUID.randomUUID())
    val activeProfileId: StateFlow<UUID> = _activeProfileId.asStateFlow()

    private val activeProfileStorageKey = "finsense.android.activeProfileId"

    private val _selectedMonth = MutableStateFlow(System.currentTimeMillis())
    val selectedMonth: StateFlow<Long> = _selectedMonth.asStateFlow()

    private val _dashboardPeriodMode = MutableStateFlow(DashboardPeriodMode.MONTHLY)
    val dashboardPeriodMode: StateFlow<DashboardPeriodMode> = _dashboardPeriodMode.asStateFlow()

    private val _budgetProjectionScenario = MutableStateFlow(BudgetProjectionScenario.WITH_PLANNING)
    val budgetProjectionScenario: StateFlow<BudgetProjectionScenario> = _budgetProjectionScenario.asStateFlow()

    private val _isHideBalancesEnabled = MutableStateFlow(storage.getBoolean("privacy_hide_balances", false))
    val isHideBalancesEnabled: StateFlow<Boolean> = _isHideBalancesEnabled.asStateFlow()

    // Caches
    internal var cachedMonthTransactionsByYM = mutableMapOf<Int, List<FinancialTransaction>>()
    internal var cachedIntraMonthAnalysisByYM = mutableMapOf<Int, IntraMonthCashFlowAnalysis>()
    internal var cachedProjectionSnapshot: ActiveProjectionSnapshot? = null
    internal var cachedProjectionScenario: BudgetProjectionScenario? = null

    init {
        attachmentsDir.mkdirs()
        loadFromDisk()
    }

    internal fun invalidateComputedCaches() {
        cachedMonthTransactionsByYM.clear()
        cachedIntraMonthAnalysisByYM.clear()
        cachedProjectionSnapshot = null
        cachedProjectionScenario = null
    }

    fun setSelectedMonth(millis: Long) {
        _selectedMonth.value = millis
        ensureRecurringTransactionsMaterialized(upToMillis = endOfYear(millis))
    }

    fun changeMonth(delta: Int) {
        val ld = Instant.ofEpochMilli(_selectedMonth.value).atZone(zone).toLocalDate().plusMonths(delta.toLong())
        val next = ld.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        setSelectedMonth(next)
    }

    fun changeYear(delta: Int) {
        val ld = Instant.ofEpochMilli(_selectedMonth.value).atZone(zone).toLocalDate().plusYears(delta.toLong())
        val next = ld.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        setSelectedMonth(next)
    }

    fun setDashboardPeriodMode(mode: DashboardPeriodMode) {
        _dashboardPeriodMode.value = mode
        if (mode == DashboardPeriodMode.ANNUAL) {
            ensureRecurringTransactionsMaterialized(upToMillis = endOfYear(_selectedMonth.value))
        }
    }

    fun setBudgetProjectionScenario(scenario: BudgetProjectionScenario) {
        _budgetProjectionScenario.value = scenario
        invalidateComputedCaches()
        saveToDisk()
    }

    fun setHideBalancesEnabled(enabled: Boolean) {
        _isHideBalancesEnabled.value = enabled
        storage.putBoolean("privacy_hide_balances", enabled)
    }

    // MARK: - Persistence

    fun save() {
        invalidateComputedCaches()
        saveToDisk()
    }

    fun saveToDisk() {
        val snapshotObj = JSONObject().apply {
            put("schemaVersion", 3)
            put("accounts", JSONArray(_accounts.value.map { it.toJson(false) }))
            put("creditCards", JSONArray(_creditCards.value.map { it.toJson(false) }))
            put("creditCardInvoices", JSONArray(_creditCardInvoices.value.map { it.toJson(false) }))
            put("categories", JSONArray(_categories.value.map { it.toJson(false) }))
            put("transactions", JSONArray(_transactions.value.map { it.toJson(false) }))
            put("investments", JSONArray(_investments.value.map { it.toJson(false) }))
            put("debts", JSONArray(_debts.value.map { it.toJson(false) }))
            put("contracts", JSONArray(_contracts.value.map { it.toJson(false) }))
            put("amortizationPlans", JSONArray(_amortizationPlans.value.map { it.toJson(false) }))
            put("budgetProjectionScenario", _budgetProjectionScenario.value.rawValue)
            put("provisions", JSONArray(_provisions.value.map { it.toJson(false) }))
            put("categoryQuotas", JSONArray(_categoryQuotas.value.map { it.toJson(false) }))
            put("profiles", JSONArray(_profiles.value.map { it.toJson(false) }))
        }.toString()

        persistenceExecutor.execute {
            runCatching {
                databaseFile.parentFile?.mkdirs()
                val tmp = File(databaseFile.parentFile, "${databaseFile.name}.tmp")
                tmp.writeText(snapshotObj, Charsets.UTF_8)
                if (!tmp.renameTo(databaseFile)) {
                    databaseFile.writeText(snapshotObj, Charsets.UTF_8)
                    tmp.delete()
                }
            }
        }
    }

    fun flushPersistenceToDisk() {
        val future = persistenceExecutor.submit { }
        runCatching { future.get(10, TimeUnit.SECONDS) }
    }

    private fun loadFromDisk() {
        if (!databaseFile.exists()) {
            _categories.value = DefaultCategoriesCatalog.buildInitialCategories()
            _profiles.value = emptyList()
            migrateLegacyDataToMainProfileIfNeeded()
            saveToDisk()
            return
        }
        try {
            val raw = databaseFile.readText(Charsets.UTF_8)
            val obj = JSONObject(raw)
            _accounts.value = parseArray(obj.optJSONArray("accounts"), BankAccount::fromJson)
            _creditCards.value = parseArray(obj.optJSONArray("creditCards"), CreditCard::fromJson)
            _creditCardInvoices.value = parseArray(obj.optJSONArray("creditCardInvoices"), CreditCardInvoice::fromJson)
            val loadedCats = parseArray(obj.optJSONArray("categories"), CategoryItem::fromJson)
            _categories.value = loadedCats.ifEmpty { DefaultCategoriesCatalog.buildInitialCategories() }
            _transactions.value = parseArray(obj.optJSONArray("transactions"), FinancialTransaction::fromJson)
            _investments.value = parseArray(obj.optJSONArray("investments"), InvestmentItem::fromJson)
            _debts.value = parseArray(obj.optJSONArray("debts"), DebtItem::fromJson)
            _contracts.value = parseArray(obj.optJSONArray("contracts"), CreditContract::fromJson)
            _amortizationPlans.value = parseArray(obj.optJSONArray("amortizationPlans"), AmortizationPlan::fromJson)
            obj.optString("budgetProjectionScenario").takeIf { it.isNotBlank() }?.let {
                _budgetProjectionScenario.value = BudgetProjectionScenario.fromRaw(it)
            }
            _provisions.value = parseArray(obj.optJSONArray("provisions"), CategoryProvision::fromJson)
            _categoryQuotas.value = parseArray(obj.optJSONArray("categoryQuotas"), CategoryQuotaRule::fromJson)
            _profiles.value = parseArray(obj.optJSONArray("profiles"), FinancialProfile::fromJson)

            ensureRecurringTransactionsMaterialized(upToMillis = endOfYear(_selectedMonth.value))
            var migrated = migrateInvestmentCategoriesIfNeeded()
            if (migrateLegacyDataToMainProfileIfNeeded()) {
                migrated = true
            }
            for (plan in _amortizationPlans.value) {
                syncPlannedAmortizationTransactions(plan.contractId, saveAfter = false)
            }
            if (_creditCards.value.isNotEmpty()) {
                syncAllCreditCardInvoices(saveAfter = false)
            }
            if (migrated || _amortizationPlans.value.isNotEmpty()) {
                saveToDisk()
            }
            validateExpiredAmortizationPlans()
        } catch (_: Exception) {
            _categories.value = DefaultCategoriesCatalog.buildInitialCategories()
            _profiles.value = emptyList()
            migrateLegacyDataToMainProfileIfNeeded()
            saveToDisk()
        }
    }

    private inline fun <T> parseArray(arr: JSONArray?, mapper: (JSONObject) -> T): List<T> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { runCatching { add(mapper(it)) } }
            }
        }
    }

    private fun migrateInvestmentCategoriesIfNeeded(): Boolean {
        val depCatId = investmentDepositCategoryId()
        var changed = false
        _transactions.value = _transactions.value.map { tx ->
            if (tx.transactionOrigin == TransactionOrigin.INVESTMENT_DEPOSIT && tx.categoryId != depCatId) {
                changed = true
                tx.copy(categoryId = depCatId)
            } else tx
        }
        _categoryQuotas.value = _categoryQuotas.value.map { q ->
            if (q.quotaType == QuotaType.INVESTMENT && q.categoryId != depCatId) {
                changed = true
                q.copy(categoryId = depCatId)
            } else q
        }
        return changed
    }

    fun applySyncedSnapshot(
        profiles: List<FinancialProfile>? = null,
        accounts: List<BankAccount>,
        creditCards: List<CreditCard>,
        creditCardInvoices: List<CreditCardInvoice>,
        categories: List<CategoryItem>,
        transactions: List<FinancialTransaction>,
        investments: List<InvestmentItem>,
        debts: List<DebtItem>,
        contracts: List<CreditContract>,
        amortizationPlans: List<AmortizationPlan>,
        provisions: List<CategoryProvision>,
        categoryQuotas: List<CategoryQuotaRule>
    ) {
        if (profiles != null) {
            _profiles.value = profiles
        }
        _accounts.value = accounts
        _creditCards.value = creditCards
        _creditCardInvoices.value = creditCardInvoices
        _categories.value = categories.ifEmpty { DefaultCategoriesCatalog.buildInitialCategories() }
        _transactions.value = transactions
        _investments.value = investments
        _debts.value = debts
        _contracts.value = contracts
        _amortizationPlans.value = amortizationPlans
        _provisions.value = provisions
        _categoryQuotas.value = categoryQuotas
        migrateLegacyDataToMainProfileIfNeeded()
        invalidateComputedCaches()
        saveToDisk()
    }

    fun replaceTransactionsFromSync(transactions: List<FinancialTransaction>) {
        _transactions.value = transactions
        invalidateComputedCaches()
        saveToDisk()
    }

    fun resetAllData() {
        _profiles.value = emptyList()
        _accounts.value = emptyList()
        _creditCards.value = emptyList()
        _creditCardInvoices.value = emptyList()
        _categories.value = DefaultCategoriesCatalog.buildInitialCategories()
        _transactions.value = emptyList()
        _investments.value = emptyList()
        _debts.value = emptyList()
        _contracts.value = emptyList()
        _amortizationPlans.value = emptyList()
        _provisions.value = emptyList()
        _categoryQuotas.value = emptyList()
        migrateLegacyDataToMainProfileIfNeeded()
        invalidateComputedCaches()
        saveToDisk()
        cloudSyncService?.resetSyncState()
    }

    // MARK: - Date / Calendar Helpers

    fun localDate(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

    fun yearMonthKey(millis: Long): Int {
        val ld = localDate(millis)
        return ld.year * 100 + ld.monthValue
    }

    fun startOfMonth(millis: Long): Long =
        localDate(millis).withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()

    fun endOfMonth(millis: Long): Long {
        val ld = localDate(millis)
        return ld.withDayOfMonth(ld.lengthOfMonth()).atTime(23, 59, 59, 999_000_000)
            .atZone(zone).toInstant().toEpochMilli()
    }

    fun startOfYear(millis: Long): Long =
        localDate(millis).withDayOfYear(1).atStartOfDay(zone).toInstant().toEpochMilli()

    fun endOfYear(millis: Long): Long {
        val ld = localDate(millis)
        return LocalDate.of(ld.year, 12, 31).atTime(23, 59, 59, 999_000_000)
            .atZone(zone).toInstant().toEpochMilli()
    }

    fun isInMonth(dateMillis: Long, monthReferenceMillis: Long): Boolean =
        yearMonthKey(dateMillis) == yearMonthKey(monthReferenceMillis)

    fun isInYear(dateMillis: Long, yearReferenceMillis: Long): Boolean =
        localDate(dateMillis).year == localDate(yearReferenceMillis).year

    fun isDateInFuture(dateMillis: Long, referenceNowMillis: Long = effectiveCurrentDateMillis): Boolean =
        localDate(dateMillis).isAfter(localDate(referenceNowMillis))

    fun isMonthPriorToCurrent(monthReferenceMillis: Long, referenceNowMillis: Long = effectiveCurrentDateMillis): Boolean =
        yearMonthKey(monthReferenceMillis) < yearMonthKey(referenceNowMillis)

    fun monthDate(year: Int, month: Int, day: Int = 1): Long {
        val safeMonth = month.coerceIn(1, 12)
        val dim = YearMonth.of(year, safeMonth).lengthOfMonth()
        return LocalDate.of(year, safeMonth, day.coerceIn(1, dim))
            .atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    }

    // MARK: - Lookup Helpers

    fun account(id: UUID?): BankAccount? = if (id == null) null else _accounts.value.firstOrNull { it.id == id }
    fun creditCard(id: UUID?): CreditCard? = if (id == null) null else _creditCards.value.firstOrNull { it.id == id }
    fun category(id: UUID?): CategoryItem? = if (id == null) null else _categories.value.firstOrNull { it.id == id }
    fun contract(id: UUID?): CreditContract? = if (id == null) null else _contracts.value.firstOrNull { it.id == id }
    fun amortizationPlan(contractId: UUID): AmortizationPlan? = _amortizationPlans.value.firstOrNull { it.contractId == contractId }

    val hasAnyAmortizationPlan: Boolean
        get() = _amortizationPlans.value.any { plan -> plan.items.any { it.status == PlannedAmortizationStatus.PENDING } }

    fun investmentDepositCategoryId(): UUID {
        _categories.value.firstOrNull {
            it.type == TransactionType.EXPENSE && it.name.equals("Aportes e investimentos", ignoreCase = true)
        }?.let { return it.id }

        _categories.value.firstOrNull {
            it.type == TransactionType.EXPENSE && it.name.contains("investimento", ignoreCase = true)
        }?.let { return it.id }

        val created = CategoryItem(
            id = UUID.fromString("10000000-0000-0000-0000-000000000014"),
            name = "Aportes e investimentos",
            type = TransactionType.EXPENSE,
            iconSymbol = "chart.line.uptrend.xyaxis",
            colorHex = "#6366F1",
            keywords = listOf("APORTE", "INVESTIMENTO", "CDB", "POUPANCA", "COFRINHO"),
            isSystemDefault = true
        )
        _categories.value = _categories.value + created
        cloudSyncService?.recordLocalMutation("categories", created.id, SyncOperation.UPSERT, created.toJson(false))
        return created.id
    }

    fun investmentRedemptionCategoryId(): UUID =
        _categories.value.firstOrNull {
            it.type == TransactionType.INCOME && (it.name.contains("Resgate", ignoreCase = true) || it.name.contains("Invest", ignoreCase = true))
        }?.id ?: _categories.value.firstOrNull { it.type == TransactionType.INCOME }?.id ?: UUID.randomUUID()

    fun creditCardPaymentCategoryId(): UUID =
        _categories.value.firstOrNull {
            it.type == TransactionType.EXPENSE && (it.name.contains("Cartão", ignoreCase = true) || it.name.contains("Fatura", ignoreCase = true))
        }?.id ?: _categories.value.firstOrNull { it.type == TransactionType.EXPENSE }?.id ?: UUID.randomUUID()

    fun financingCategoryId(): UUID =
        _categories.value.firstOrNull {
            it.type == TransactionType.EXPENSE && (it.name.contains("Empréstimos", ignoreCase = true) || it.name.contains("Financiamento", ignoreCase = true))
        }?.id ?: _categories.value.firstOrNull { it.type == TransactionType.EXPENSE }?.id ?: UUID.randomUUID()

    fun debtPaymentCategoryId(): UUID =
        _categories.value.firstOrNull {
            it.type == TransactionType.EXPENSE && (it.name.contains("Dívida", ignoreCase = true) || it.name.contains("Acordo", ignoreCase = true))
        }?.id ?: _categories.value.firstOrNull { it.type == TransactionType.EXPENSE }?.id ?: UUID.randomUUID()

    // MARK: - Accounts & Balances

    fun createAccount(
        name: String,
        bankPresetId: String? = null,
        customImagePath: String? = null,
        iconSymbol: String = "building.columns.fill",
        colorHex: String = "#EC7000",
        initialBalance: Double = 0.0,
        agency: String = "",
        accountNumber: String = "",
        currencyCode: String = "BRL",
        profileId: UUID? = null
    ): BankAccount {
        val acc = BankAccount(
            name = name,
            bankPresetId = bankPresetId,
            customImagePath = customImagePath,
            iconSymbol = iconSymbol,
            colorHex = colorHex,
            initialBalance = initialBalance,
            agency = agency,
            accountNumber = accountNumber,
            currencyCode = currencyCode,
            profileId = profileId ?: _activeProfileId.value
        )
        _accounts.value = _accounts.value + acc
        save()
        cloudSyncService?.recordLocalMutation("bank_accounts", acc.id, SyncOperation.UPSERT, acc.toJson(false))
        return acc
    }

    fun updateAccount(account: BankAccount) {
        val list = _accounts.value.toMutableList()
        val idx = list.indexOfFirst { it.id == account.id }
        if (idx >= 0) {
            list[idx] = account
            _accounts.value = list
            save()
            cloudSyncService?.recordLocalMutation("bank_accounts", account.id, SyncOperation.UPSERT, account.toJson(false))
        }
    }

    fun deleteAccount(id: UUID) {
        _accounts.value = _accounts.value.filterNot { it.id == id }
        save()
        cloudSyncService?.recordLocalMutation("bank_accounts", id, SyncOperation.DELETE)
    }

    fun currentBalance(accountId: UUID, upToMillis: Long? = null): Double {
        val acc = account(accountId) ?: return 0.0
        val limit = upToMillis?.let { endOfMonth(it) }
        val delta = _transactions.value
            .filter { tx ->
                tx.accountId == accountId &&
                    !tx.ignoreInConsolidated &&
                    !tx.isCreditCardExpense &&
                    (if (limit != null) tx.date <= limit else tx.isPaid)
            }
            .sumOf { it.signedAmount }
        return acc.initialBalance + delta
    }

    fun accountBalance(accountId: UUID): Double = currentBalance(accountId, null)

    val totalCurrentBalance: Double
        get() = activeAccounts.sumOf { currentBalance(it.id, null) }

    val totalCheckingBalanceNow: Double get() = totalCurrentBalance

    val totalInvestedAmount: Double
        get() = activeInvestments.sumOf { it.balance }

    val consolidatedInvestmentsBalance: Double
        get() = activeInvestments.filter { it.showInConsolidated }.sumOf { it.balance }

    val totalConsolidatedPatrimonyNow: Double
        get() = totalCheckingBalanceNow + consolidatedInvestmentsBalance

    val totalDebtAmount: Double
        get() = if (isActiveProfileMain) _debts.value.filter { !it.isPaid }.sumOf { it.originalAmount } else 0.0

    val totalContractPayoffBalance: Double
        get() = if (isActiveProfileMain) _contracts.value.filter { !it.isSettled }.sumOf { currentContractPayoffBalance(it) } else 0.0

    val totalContractNominalRemaining: Double
        get() = if (isActiveProfileMain) _contracts.value.filter { !it.isSettled }.sumOf { contractRemainingInstallmentsCount(it).toDouble() * it.installmentAmount } else 0.0

    val totalLiabilitiesBalance: Double
        get() = totalDebtAmount + totalContractPayoffBalance

    // MARK: - Credit Cards & Invoices

    fun addCreditCard(
        name: String,
        totalLimit: Double,
        closingDay: Int,
        bestPurchaseDay: Int,
        dueDay: Int,
        defaultPaymentAccountId: UUID? = null,
        brand: CreditCardBrand = CreditCardBrand.MASTERCARD,
        bankPresetId: String? = null,
        iconSymbol: String = "creditcard.fill",
        colorHex: String = "#820AD1",
        lastFourDigits: String = ""
    ): CreditCard {
        val card = CreditCard(
            name = name,
            totalLimit = totalLimit,
            closingDay = closingDay,
            bestPurchaseDay = bestPurchaseDay,
            dueDay = dueDay,
            defaultPaymentAccountId = defaultPaymentAccountId,
            brand = brand,
            bankPresetId = bankPresetId,
            iconSymbol = iconSymbol,
            colorHex = colorHex,
            lastFourDigits = lastFourDigits
        )
        _creditCards.value = _creditCards.value + card
        save()
        cloudSyncService?.recordLocalMutation("credit_cards", card.id, SyncOperation.UPSERT, card.toJson(false))
        return card
    }

    fun updateCreditCard(card: CreditCard) {
        val list = _creditCards.value.toMutableList()
        val idx = list.indexOfFirst { it.id == card.id }
        if (idx >= 0) {
            list[idx] = card
            _creditCards.value = list
            syncAllCreditCardInvoices(saveAfter = false)
            save()
            cloudSyncService?.recordLocalMutation("credit_cards", card.id, SyncOperation.UPSERT, card.toJson(false))
        }
    }

    fun deleteCreditCard(id: UUID) {
        val invIds = _creditCardInvoices.value.filter { it.creditCardId == id }.map { it.id }
        _creditCardInvoices.value = _creditCardInvoices.value.filterNot { it.creditCardId == id }
        val removedTxs = _transactions.value.filter { it.creditCardId == id }.map { it.id }
        _transactions.value = _transactions.value.filterNot { it.creditCardId == id }
        _creditCards.value = _creditCards.value.filterNot { it.id == id }
        save()
        invIds.forEach { cloudSyncService?.recordLocalMutation("credit_card_invoices", it, SyncOperation.DELETE) }
        removedTxs.forEach { cloudSyncService?.recordLocalMutation("financial_transactions", it, SyncOperation.DELETE) }
        cloudSyncService?.recordLocalMutation("credit_cards", id, SyncOperation.DELETE)
    }

    fun archiveCreditCard(id: UUID) {
        val list = _creditCards.value.toMutableList()
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return
        val updated = list[idx].copy(isArchived = true, archivedAt = effectiveCurrentDateMillis)
        list[idx] = updated
        _creditCards.value = list
        save()
        cloudSyncService?.recordLocalMutation("credit_cards", id, SyncOperation.UPSERT, updated.toJson(false))
    }

    fun unarchiveCreditCard(id: UUID) {
        val list = _creditCards.value.toMutableList()
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return
        val updated = list[idx].copy(isArchived = false, archivedAt = null)
        list[idx] = updated
        _creditCards.value = list
        save()
        cloudSyncService?.recordLocalMutation("credit_cards", id, SyncOperation.UPSERT, updated.toJson(false))
    }

    fun creditCardDeletionImpact(id: UUID): Pair<Int, Double> {
        val txCount = _transactions.value.count { it.creditCardId == id && !it.isCardInvoicePayment }
        return txCount to usedLimit(id)
    }

    fun usedLimit(cardId: UUID): Double {
        val paidKeys = _creditCardInvoices.value
            .filter { it.creditCardId == cardId && it.isPaid }
            .map { it.yearMonthKey }
            .toSet()
        val amounts = _transactions.value
            .filter { tx ->
                tx.creditCardId == cardId &&
                    !tx.isCardInvoicePayment &&
                    !tx.ignoreInConsolidated &&
                    (tx.creditCardInvoiceYearMonthKey == null || tx.creditCardInvoiceYearMonthKey !in paidKeys)
            }
            .map { it.cleanAmount }
        return CreditCardEngine.exactSum(amounts)
    }

    fun availableLimit(cardId: UUID): Double {
        val card = creditCard(cardId) ?: return 0.0
        if (card.isArchived) return 0.0
        return max(0.0, card.cleanTotalLimit - usedLimit(cardId))
    }

    val totalCreditCardsAvailableLimit: Double
        get() = _creditCards.value.filter { !it.isArchived }.sumOf { availableLimit(it.id) }

    fun currentInvoiceCycle(cardId: UUID, referenceMillis: Long = effectiveCurrentDateMillis): AllocatedInvoiceCycle? {
        val card = creditCard(cardId) ?: return null
        return CreditCardEngine.allocateInvoice(referenceMillis, card, zone)
    }

    fun invoiceSummary(cardId: UUID, year: Int, month: Int): CreditCardInvoiceSummary? {
        val card = creditCard(cardId) ?: return null
        val ymKey = year * 100 + month.coerceIn(1, 12)
        val existing = _creditCardInvoices.value.firstOrNull { it.creditCardId == cardId && it.yearMonthKey == ymKey }
        val (closingDate, dueDate) = CreditCardEngine.closingAndDueDates(year, month, card, zone)
        val cycleTxs = _transactions.value
            .filter {
                it.creditCardId == cardId &&
                    !it.isCardInvoicePayment &&
                    !it.ignoreInConsolidated &&
                    it.creditCardInvoiceYearMonthKey == ymKey
            }
            .sortedWith(compareBy<FinancialTransaction> { it.date }.thenBy { it.createdAt })
        val total = CreditCardEngine.exactSum(cycleTxs.map { it.cleanAmount })
        val isPaid = existing?.isPaid ?: false
        val status = CreditCardEngine.invoiceStatus(isPaid, year, month, card, effectiveCurrentDateMillis, zone)
        return CreditCardInvoiceSummary(
            id = existing?.id ?: UUID.nameUUIDFromBytes("${cardId}_$ymKey".toByteArray()),
            creditCardId = cardId,
            year = year,
            month = month,
            yearMonthKey = ymKey,
            closingDate = closingDate,
            dueDate = dueDate,
            totalAmount = total,
            status = status,
            isPaid = isPaid,
            paidAmount = existing?.paidAmount,
            paidDate = existing?.paidDate,
            paidFromAccountId = existing?.paidFromAccountId,
            invoiceRecordId = existing?.id,
            transactions = cycleTxs
        )
    }

    fun relevantInvoiceSummaries(cardId: UUID): List<CreditCardInvoiceSummary> {
        val current = currentInvoiceCycle(cardId)?.yearMonthKey ?: yearMonthKey(effectiveCurrentDateMillis)
        val keys = mutableSetOf(current)
        _creditCardInvoices.value.filter { it.creditCardId == cardId }.forEach { keys.add(it.yearMonthKey) }
        _transactions.value.filter { it.creditCardId == cardId && !it.isCardInvoicePayment }
            .mapNotNull { it.creditCardInvoiceYearMonthKey }
            .forEach { keys.add(it) }
        return keys.sorted().mapNotNull { key ->
            val (y, m) = CreditCardEngine.yearMonthComponents(key)
            invoiceSummary(cardId, y, m)
        }
    }

    fun createCreditCardInstallments(
        name: String,
        details: String = "",
        totalAmount: Double,
        purchaseDateMillis: Long,
        categoryId: UUID,
        cardId: UUID,
        installmentsCount: Int
    ): List<FinancialTransaction> {
        val card = creditCard(cardId) ?: return emptyList()
        val safeCount = max(1, installmentsCount)
        val amounts = CreditCardEngine.splitInstallmentsExactCents(totalAmount, safeCount)
        val baseCycle = CreditCardEngine.allocateInvoice(purchaseDateMillis, card, zone)
        val seriesId = if (safeCount > 1) UUID.randomUUID() else null
        val created = mutableListOf<FinancialTransaction>()
        val touchedKeys = mutableSetOf<Int>()
        val baseLd = localDate(purchaseDateMillis)

        for (idx in 0 until safeCount) {
            val targetYM = CreditCardEngine.addMonths(idx, baseCycle.year, baseCycle.month)
            touchedKeys.add(targetYM.yearMonthKey)
            val txLd = baseLd.plusMonths(idx.toLong())
            val txDate = txLd.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
            val txName = if (safeCount > 1) "$name (${idx + 1}/$safeCount)" else name
            val tx = FinancialTransaction(
                name = txName,
                details = details,
                amount = amounts[idx],
                date = txDate,
                type = TransactionType.EXPENSE,
                isPaid = false,
                categoryId = categoryId,
                accountId = card.id,
                recurrenceMode = if (safeCount > 1) TransactionRecurrenceMode.INSTALLMENT else TransactionRecurrenceMode.SINGLE,
                seriesGroupId = seriesId,
                installmentIndex = if (safeCount > 1) idx + 1 else null,
                installmentTotal = if (safeCount > 1) safeCount else null,
                creditCardId = card.id,
                creditCardInvoiceYearMonthKey = targetYM.yearMonthKey
            )
            created.add(tx)
            cloudSyncService?.recordLocalMutation("financial_transactions", tx.id, SyncOperation.UPSERT, tx.toJson(false))
        }

        _transactions.value = _transactions.value + created
        touchedKeys.forEach { syncCreditCardInvoice(card.id, it, saveAfter = false) }
        save()
        return created
    }

    fun syncAllCreditCardInvoices(saveAfter: Boolean = true) {
        val pairs = mutableSetOf<Pair<UUID, Int>>()
        _creditCardInvoices.value.forEach { pairs.add(it.creditCardId to it.yearMonthKey) }
        _transactions.value.forEach { tx ->
            val cid = tx.creditCardId
            val ym = tx.creditCardInvoiceYearMonthKey
            if (cid != null && ym != null && !tx.isCardInvoicePayment) {
                pairs.add(cid to ym)
            }
        }
        pairs.forEach { (cid, ym) -> syncCreditCardInvoice(cid, ym, saveAfter = false) }
        if (saveAfter) save()
    }

    fun syncCreditCardInvoice(cardId: UUID, yearMonthKey: Int, saveAfter: Boolean = true) {
        val card = creditCard(cardId) ?: return
        val (year, month) = CreditCardEngine.yearMonthComponents(yearMonthKey)
        val (closingDate, dueDate) = CreditCardEngine.closingAndDueDates(year, month, card, zone)

        val cycleTxs = _transactions.value.filter {
            it.creditCardId == cardId &&
                !it.isCardInvoicePayment &&
                !it.ignoreInConsolidated &&
                it.creditCardInvoiceYearMonthKey == yearMonthKey
        }
        val cycleTotal = CreditCardEngine.exactSum(cycleTxs.map { it.cleanAmount })
        val invList = _creditCardInvoices.value.toMutableList()
        val invIdx = invList.indexOfFirst { it.creditCardId == cardId && it.yearMonthKey == yearMonthKey }
        val existingInv = invIdx.takeIf { it >= 0 }?.let { invList[it] }

        if (existingInv != null && existingInv.isPaid) {
            val updated = existingInv.copy(closingDate = closingDate, dueDate = dueDate)
            invList[invIdx] = updated
            _creditCardInvoices.value = invList
            _transactions.value = _transactions.value.map { tx ->
                if (tx.creditCardId == cardId && !tx.isCardInvoicePayment && tx.creditCardInvoiceYearMonthKey == yearMonthKey && tx.creditCardInvoiceId != updated.id) {
                    tx.copy(creditCardInvoiceId = updated.id)
                } else tx
            }
            if (saveAfter) save()
            return
        }

        if (cycleTotal > 0.001) {
            val invoice = (existingInv ?: CreditCardInvoice(
                creditCardId = cardId,
                year = year,
                month = month,
                closingDate = closingDate,
                dueDate = dueDate
            )).copy(closingDate = closingDate, dueDate = dueDate)

            if (invIdx >= 0) invList[invIdx] = invoice else invList.add(invoice)
            _creditCardInvoices.value = invList
            cloudSyncService?.recordLocalMutation("credit_card_invoices", invoice.id, SyncOperation.UPSERT, invoice.toJson(false))

            val payAccountId = invoice.paidFromAccountId ?: card.defaultPaymentAccountId ?: _accounts.value.firstOrNull()?.id ?: card.id
            val existingPayTxIdx = _transactions.value.indexOfFirst {
                it.isCardInvoicePayment && it.creditCardId == cardId && it.creditCardInvoiceYearMonthKey == yearMonthKey
            }
            val invoiceLabel = CreditCardEngine.shortInvoiceLabel(year, month)
            val payTx = if (existingPayTxIdx >= 0) {
                _transactions.value[existingPayTxIdx].copy(
                    name = "Fatura ${card.name} ($invoiceLabel)",
                    amount = cycleTotal,
                    date = dueDate,
                    accountId = payAccountId,
                    creditCardInvoiceId = invoice.id,
                    linkedEntityID = invoice.id
                )
            } else {
                FinancialTransaction(
                    name = "Fatura ${card.name} ($invoiceLabel)",
                    details = "Liquidação da fatura $invoiceLabel",
                    amount = cycleTotal,
                    date = dueDate,
                    type = TransactionType.EXPENSE,
                    isPaid = false,
                    categoryId = creditCardPaymentCategoryId(),
                    accountId = payAccountId,
                    transactionOrigin = TransactionOrigin.CREDIT_CARD_INVOICE_PAYMENT,
                    linkedEntityID = invoice.id,
                    creditCardId = cardId,
                    creditCardInvoiceYearMonthKey = yearMonthKey,
                    creditCardInvoiceId = invoice.id
                )
            }
            val txMut = _transactions.value.map { tx ->
                if (tx.creditCardId == cardId && !tx.isCardInvoicePayment && tx.creditCardInvoiceYearMonthKey == yearMonthKey) {
                    tx.copy(creditCardInvoiceId = invoice.id)
                } else tx
            }.toMutableList()
            if (existingPayTxIdx >= 0) txMut[existingPayTxIdx] = payTx else txMut.add(payTx)
            _transactions.value = txMut
            cloudSyncService?.recordLocalMutation("financial_transactions", payTx.id, SyncOperation.UPSERT, payTx.toJson(false))
        } else {
            val removedPayIds = _transactions.value
                .filter { it.isCardInvoicePayment && !it.isPaid && it.creditCardId == cardId && it.creditCardInvoiceYearMonthKey == yearMonthKey }
                .map { it.id }
            _transactions.value = _transactions.value.filterNot { it.id in removedPayIds }
            removedPayIds.forEach { cloudSyncService?.recordLocalMutation("financial_transactions", it, SyncOperation.DELETE) }
            if (existingInv != null && !existingInv.isPaid) {
                invList.removeAt(invIdx)
                _creditCardInvoices.value = invList
                cloudSyncService?.recordLocalMutation("credit_card_invoices", existingInv.id, SyncOperation.DELETE)
            }
        }
        if (saveAfter) save()
    }

    fun payCreditCardInvoice(
        cardId: UUID,
        year: Int,
        month: Int,
        fromAccountId: UUID,
        amount: Double? = null,
        paymentDateMillis: Long? = null
    ) {
        val card = creditCard(cardId) ?: return
        val ymKey = year * 100 + month.coerceIn(1, 12)
        syncCreditCardInvoice(cardId, ymKey, saveAfter = false)
        val summary = invoiceSummary(cardId, year, month) ?: return
        val resolvedAmount = max(0.01, round(((amount ?: summary.totalAmount) * 100.0)) / 100.0)
        val resolvedDate = paymentDateMillis ?: effectiveCurrentDateMillis
        val (closingDate, dueDate) = CreditCardEngine.closingAndDueDates(year, month, card, zone)

        val invList = _creditCardInvoices.value.toMutableList()
        val invIdx = invList.indexOfFirst { it.creditCardId == cardId && it.yearMonthKey == ymKey }
        val baseInv = if (invIdx >= 0) invList[invIdx] else CreditCardInvoice(
            creditCardId = cardId,
            year = year,
            month = month,
            closingDate = closingDate,
            dueDate = dueDate
        )

        val existingPayIdx = _transactions.value.indexOfFirst {
            it.isCardInvoicePayment && it.creditCardId == cardId && it.creditCardInvoiceYearMonthKey == ymKey
        }
        val invoiceLabel = CreditCardEngine.shortInvoiceLabel(year, month)
        val payTx = if (existingPayIdx >= 0) {
            _transactions.value[existingPayIdx].copy(
                isPaid = true,
                amount = resolvedAmount,
                date = resolvedDate,
                accountId = fromAccountId,
                ignoreInConsolidated = false,
                creditCardInvoiceId = baseInv.id
            )
        } else {
            FinancialTransaction(
                name = "Fatura ${card.name} ($invoiceLabel)",
                details = "Pagamento da fatura $invoiceLabel",
                amount = resolvedAmount,
                date = resolvedDate,
                type = TransactionType.EXPENSE,
                isPaid = true,
                categoryId = creditCardPaymentCategoryId(),
                accountId = fromAccountId,
                transactionOrigin = TransactionOrigin.CREDIT_CARD_INVOICE_PAYMENT,
                linkedEntityID = baseInv.id,
                creditCardId = cardId,
                creditCardInvoiceYearMonthKey = ymKey,
                creditCardInvoiceId = baseInv.id
            )
        }
        val txList = _transactions.value.toMutableList()
        if (existingPayIdx >= 0) txList[existingPayIdx] = payTx else txList.add(payTx)
        _transactions.value = txList

        val paidInvoice = baseInv.copy(
            isPaid = true,
            paidAmount = resolvedAmount,
            paidDate = resolvedDate,
            paidFromAccountId = fromAccountId,
            paymentTransactionId = payTx.id
        )
        if (invIdx >= 0) invList[invIdx] = paidInvoice else invList.add(paidInvoice)
        _creditCardInvoices.value = invList

        save()
        cloudSyncService?.recordLocalMutation("credit_card_invoices", paidInvoice.id, SyncOperation.UPSERT, paidInvoice.toJson(false))
        cloudSyncService?.recordLocalMutation("financial_transactions", payTx.id, SyncOperation.UPSERT, payTx.toJson(false))
    }

    // MARK: - Categories

    fun createCategory(
        name: String,
        type: TransactionType,
        iconSymbol: String = "tag.fill",
        colorHex: String = "#3B82F6",
        keywords: List<String> = emptyList()
    ): CategoryItem {
        val cat = CategoryItem(name = name, type = type, iconSymbol = iconSymbol, colorHex = colorHex, keywords = keywords)
        _categories.value = _categories.value + cat
        save()
        cloudSyncService?.recordLocalMutation("categories", cat.id, SyncOperation.UPSERT, cat.toJson(false))
        return cat
    }

    fun updateCategory(category: CategoryItem) {
        val list = _categories.value.toMutableList()
        val idx = list.indexOfFirst { it.id == category.id }
        if (idx >= 0) {
            list[idx] = category
            _categories.value = list
            save()
            cloudSyncService?.recordLocalMutation("categories", category.id, SyncOperation.UPSERT, category.toJson(false))
        }
    }

    fun deleteCategory(id: UUID) {
        _categories.value = _categories.value.filterNot { it.id == id }
        save()
        cloudSyncService?.recordLocalMutation("categories", id, SyncOperation.DELETE)
    }

    // MARK: - Transactions & Recurrence

    fun transactionsForMonth(dateMillis: Long): List<FinancialTransaction> {
        val ym = yearMonthKey(dateMillis)
        cachedMonthTransactionsByYM[ym]?.let { return it }
        val mainId = mainProfile?.id
        val activeId = _activeProfileId.value
        val filtered = _transactions.value.filter { (it.profileId ?: mainId) == activeId && isInMonth(it.date, dateMillis) }
        cachedMonthTransactionsByYM[ym] = filtered
        return filtered
    }

    fun transactionsForYear(dateMillis: Long): List<FinancialTransaction> {
        val mainId = mainProfile?.id
        val activeId = _activeProfileId.value
        return _transactions.value.filter { (it.profileId ?: mainId) == activeId && isInYear(it.date, dateMillis) }
    }

    fun createTransaction(
        name: String,
        details: String = "",
        amount: Double,
        date: Long,
        type: TransactionType,
        isPaid: Boolean = true,
        categoryId: UUID,
        accountId: UUID,
        recurrenceMode: TransactionRecurrenceMode = TransactionRecurrenceMode.SINGLE,
        recurrenceFrequency: RecurrenceFrequency? = null,
        installmentIndex: Int? = null,
        installmentTotal: Int? = null,
        seriesGroupId: UUID? = null,
        creditCardId: UUID? = null,
        needsReview: Boolean? = null,
        sourceApp: String? = null,
        transactionOrigin: TransactionOrigin? = null,
        linkedContractId: UUID? = null,
        linkedInvestmentId: UUID? = null,
        linkedDebtId: UUID? = null,
        linkedQuotaId: UUID? = null,
        linkedQuotaUnits: Int? = null,
        linkedQuotaYearMonthKey: Int? = null,
        ignoreInConsolidated: Boolean = false,
        profileId: UUID? = null,
        targetProfileId: UUID? = null,
        linkedProfileTransactionId: UUID? = null
    ): FinancialTransaction {
        var resolvedIsPaid = isPaid
        var resolvedAccountId = accountId
        var resolvedCardId = creditCardId
        var resolvedYmKey: Int? = null

        if (resolvedCardId != null && type == TransactionType.EXPENSE && transactionOrigin != TransactionOrigin.CREDIT_CARD_INVOICE_PAYMENT) {
            creditCard(resolvedCardId)?.let { card ->
                resolvedIsPaid = false
                resolvedAccountId = card.id
                resolvedYmKey = CreditCardEngine.allocateInvoice(date, card, zone).yearMonthKey
            }
        } else if (transactionOrigin != TransactionOrigin.CREDIT_CARD_INVOICE_PAYMENT) {
            resolvedCardId = null
        }

        val resolvedFreq = if (recurrenceMode == TransactionRecurrenceMode.RECURRING) recurrenceFrequency ?: RecurrenceFrequency.MONTHLY else recurrenceFrequency
        val resolvedSeries = if (recurrenceMode == TransactionRecurrenceMode.RECURRING) (seriesGroupId ?: UUID.randomUUID()) else seriesGroupId
        val resolvedProfileId = profileId ?: account(resolvedAccountId)?.profileId ?: _activeProfileId.value

        val tx = FinancialTransaction(
            name = name,
            details = details,
            amount = abs(amount),
            date = date,
            type = type,
            isPaid = resolvedIsPaid,
            categoryId = categoryId,
            accountId = resolvedAccountId,
            ignoreInConsolidated = ignoreInConsolidated,
            recurrenceMode = recurrenceMode,
            recurrenceFrequency = resolvedFreq,
            seriesGroupId = resolvedSeries,
            installmentIndex = installmentIndex,
            installmentTotal = installmentTotal,
            linkedContractId = linkedContractId,
            linkedInvestmentId = linkedInvestmentId,
            linkedDebtId = linkedDebtId,
            linkedQuotaId = linkedQuotaId,
            linkedQuotaUnits = linkedQuotaUnits,
            linkedQuotaYearMonthKey = linkedQuotaYearMonthKey,
            transactionOrigin = transactionOrigin,
            creditCardId = resolvedCardId,
            creditCardInvoiceYearMonthKey = resolvedYmKey,
            needsReview = needsReview,
            sourceApp = sourceApp,
            profileId = resolvedProfileId,
            targetProfileId = targetProfileId,
            linkedProfileTransactionId = linkedProfileTransactionId
        )

        _transactions.value = _transactions.value + tx
        if (recurrenceMode == TransactionRecurrenceMode.RECURRING) {
            ensureRecurringTransactionsMaterialized(upToMillis = endOfYear(maxOf(date, _selectedMonth.value)))
        }
        if (resolvedCardId != null && resolvedYmKey != null) {
            syncCreditCardInvoice(resolvedCardId, resolvedYmKey, saveAfter = false)
        }
        save()
        cloudSyncService?.recordLocalMutation("financial_transactions", tx.id, SyncOperation.UPSERT, tx.toJson(false))
        return tx
    }

    fun updateTransaction(
        updated: FinancialTransaction,
        scope: SeriesEditScope = SeriesEditScope.ONLY_THIS,
        referenceNowMillis: Long = effectiveCurrentDateMillis,
        preserveExplicitCreditCardInvoice: Boolean = false
    ) {
        val list = _transactions.value.toMutableList()
        val idx = list.indexOfFirst { it.id == updated.id }
        if (idx < 0) return
        val prev = list[idx]
        val didUserChangeDate = localDate(updated.date) != localDate(prev.date)
        var next = updated.copy(amount = abs(updated.amount))

        val affectedCardInvoices = mutableSetOf<Pair<UUID, Int>>()
        fun markAffectedInvoice(cardId: UUID?, ymKey: Int?) {
            if (cardId != null && ymKey != null) {
                affectedCardInvoices.add(cardId to ymKey)
            }
        }
        if (!prev.isCardInvoicePayment) {
            markAffectedInvoice(prev.creditCardId, prev.creditCardInvoiceYearMonthKey)
        }

        if (next.creditCardId != null && !next.isCardInvoicePayment && next.type == TransactionType.EXPENSE) {
            creditCard(next.creditCardId)?.let { card ->
                val didChangeInvoiceKey = next.creditCardInvoiceYearMonthKey != prev.creditCardInvoiceYearMonthKey
                val shouldReallocate = (!preserveExplicitCreditCardInvoice && (didUserChangeDate || next.creditCardId != prev.creditCardId)) ||
                    next.creditCardInvoiceYearMonthKey == null
                val allocYm = if (shouldReallocate) {
                    CreditCardEngine.allocateInvoice(next.date, card, zone).yearMonthKey
                } else {
                    next.creditCardInvoiceYearMonthKey
                }
                next = next.copy(
                    isPaid = false,
                    accountId = card.id,
                    creditCardInvoiceYearMonthKey = allocYm,
                    creditCardInvoiceId = if (shouldReallocate || didChangeInvoiceKey) null else next.creditCardInvoiceId
                )
            }
        } else {
            if (prev.creditCardId != null && !prev.isCardInvoicePayment) {
                next = next.copy(creditCardInvoiceYearMonthKey = null, creditCardInvoiceId = null)
            }
            if (!prev.isPaid && next.isPaid && next.baseInstallmentRegisteredAmount != null) {
                val diff = round(((next.cleanAmount - next.baseInstallmentRegisteredAmount) * 100.0)) / 100.0
                next = next.copy(confirmedRealInterestCorrectionAmount = max(0.0, diff))
            } else if (!next.isPaid) {
                next = next.copy(confirmedRealInterestCorrectionAmount = null)
            }
            if (didUserChangeDate) {
                if (isDateInFuture(next.date, referenceNowMillis) && prev.isPaid == updated.isPaid) {
                    next = next.copy(isPaid = false)
                }
            } else if (!prev.isPaid && next.isPaid && isDateInFuture(next.date, referenceNowMillis)) {
                next = next.copy(date = referenceNowMillis)
            }
        }

        if (!next.isCardInvoicePayment) {
            markAffectedInvoice(next.creditCardId, next.creditCardInvoiceYearMonthKey)
        }
        if (next.linkedQuotaId != null) {
            next = next.copy(linkedQuotaYearMonthKey = yearMonthKey(next.date))
        }

        val baseCleanName = stripInstallmentSuffix(next.name)
        val didUserChangeAmount = abs(next.cleanAmount - prev.cleanAmount) > 0.005
        list[idx] = next
        val editedIds = mutableSetOf(next.id)

        val groupId = next.seriesGroupId
        if (scope != SeriesEditScope.ONLY_THIS && groupId != null) {
            val referenceDate = localDate(prev.date)
            val referenceInstallmentIdx = prev.installmentIndex
            val newDayOfMonth = localDate(next.date).dayOfMonth
            val didChangeCard = next.creditCardId != prev.creditCardId

            for (sIdx in list.indices) {
                val sibling = list[sIdx]
                if (sibling.id == next.id || sibling.seriesGroupId != groupId) continue

                val shouldApply = when (scope) {
                    SeriesEditScope.ONLY_THIS -> false
                    SeriesEditScope.ALL_IN_SERIES -> true
                    SeriesEditScope.THIS_AND_FUTURE -> {
                        if (referenceInstallmentIdx != null && sibling.installmentIndex != null) {
                            sibling.installmentIndex >= referenceInstallmentIdx
                        } else {
                            !localDate(sibling.date).isBefore(referenceDate)
                        }
                    }
                }
                if (!shouldApply) continue

                if (!sibling.isCardInvoicePayment) {
                    markAffectedInvoice(sibling.creditCardId, sibling.creditCardInvoiceYearMonthKey)
                }

                var nextBaseReg = sibling.baseInstallmentRegisteredAmount
                val resolvedAmount = if (sibling.linkedContractId != null && !didUserChangeAmount) {
                    sibling.amount
                } else if (sibling.projectedInstallmentCorrectionAmount != null &&
                    sibling.projectedInstallmentCorrectionAmount > 0.0 &&
                    next.baseInstallmentRegisteredAmount != null
                ) {
                    nextBaseReg = next.baseInstallmentRegisteredAmount
                    round(((next.baseInstallmentRegisteredAmount + sibling.projectedInstallmentCorrectionAmount) * 100.0)) / 100.0
                } else {
                    next.cleanAmount
                }

                val resolvedDate = if (didUserChangeDate) {
                    val zdt = Instant.ofEpochMilli(sibling.date).atZone(zone)
                    val clampedDay = minOf(newDayOfMonth, zdt.toLocalDate().lengthOfMonth())
                    zdt.withDayOfMonth(clampedDay).toInstant().toEpochMilli()
                } else {
                    sibling.date
                }

                val siblingName = if (sibling.recurrenceMode == TransactionRecurrenceMode.INSTALLMENT &&
                    sibling.installmentIndex != null && sibling.installmentTotal != null
                ) {
                    "$baseCleanName (${sibling.installmentIndex}/${sibling.installmentTotal})"
                } else {
                    baseCleanName
                }

                var updatedSibling = sibling.copy(
                    name = siblingName,
                    amount = resolvedAmount,
                    date = resolvedDate,
                    type = next.type,
                    categoryId = next.categoryId,
                    accountId = next.accountId,
                    creditCardId = next.creditCardId,
                    ignoreInConsolidated = next.ignoreInConsolidated,
                    recurrenceFrequency = if (next.recurrenceMode == TransactionRecurrenceMode.RECURRING && next.recurrenceFrequency != null) next.recurrenceFrequency else sibling.recurrenceFrequency,
                    details = if (sibling.linkedContractId == null) next.details else sibling.details,
                    needsReview = if (next.needsReview == false && sibling.needsReview == true) false else sibling.needsReview,
                    baseInstallmentRegisteredAmount = nextBaseReg
                )

                val siblingCard = if (updatedSibling.creditCardId != null && !updatedSibling.isCardInvoicePayment) {
                    creditCard(updatedSibling.creditCardId)
                } else null

                if (siblingCard != null) {
                    val shouldRealloc = didUserChangeDate || didChangeCard || updatedSibling.creditCardInvoiceYearMonthKey == null
                    val ym = if (shouldRealloc) {
                        CreditCardEngine.allocateInvoice(updatedSibling.date, siblingCard, zone).yearMonthKey
                    } else {
                        updatedSibling.creditCardInvoiceYearMonthKey
                    }
                    updatedSibling = updatedSibling.copy(
                        accountId = siblingCard.id,
                        isPaid = false,
                        creditCardInvoiceYearMonthKey = ym,
                        creditCardInvoiceId = if (shouldRealloc) null else updatedSibling.creditCardInvoiceId
                    )
                    markAffectedInvoice(siblingCard.id, ym)
                } else if (updatedSibling.creditCardId == null) {
                    updatedSibling = updatedSibling.copy(
                        creditCardInvoiceYearMonthKey = null,
                        creditCardInvoiceId = null,
                        isPaid = if (isDateInFuture(updatedSibling.date, referenceNowMillis)) false else updatedSibling.isPaid
                    )
                }

                list[sIdx] = updatedSibling
                editedIds.add(updatedSibling.id)
            }
        }

        _transactions.value = list
        for (editedId in editedIds) {
            val editedTx = _transactions.value.firstOrNull { it.id == editedId }
            if (editedTx?.linkedProfileTransactionId != null) {
                syncMirroredProfileTransaction(editedTx)
            }
        }

        for ((cardId, ymKey) in affectedCardInvoices.sortedBy { "${it.first}|${it.second}" }) {
            syncCreditCardInvoice(cardId, ymKey, saveAfter = false)
        }
        invalidateComputedCaches()
        save()
        for (tx in _transactions.value) {
            if (tx.id in editedIds) {
                cloudSyncService?.recordLocalMutation("financial_transactions", tx.id, SyncOperation.UPSERT, tx.toJson(false))
            }
        }
    }

    private fun stripInstallmentSuffix(title: String): String {
        return title.replace(Regex("""\s*\(\d+/\d+\)\s*$"""), "").trim()
    }

    fun toggleTransactionPaid(transactionId: UUID, referenceNowMillis: Long = effectiveCurrentDateMillis): Boolean {
        val idx = _transactions.value.indexOfFirst { it.id == transactionId }
        if (idx < 0) return false
        val tx = _transactions.value[idx]
        if (tx.isCreditCardExpense) return false

        if (tx.transactionOrigin == TransactionOrigin.PLANNED_AMORTIZATION && !tx.isPaid) {
            return confirmPlannedAmortizationByTransactionId(transactionId, referenceNowMillis)
        }

        val nextPaid = !tx.isPaid
        val nextDate = if (nextPaid && isDateInFuture(tx.date, referenceNowMillis)) referenceNowMillis else tx.date
        val nextConfirmed = if (nextPaid && tx.baseInstallmentRegisteredAmount != null) {
            max(0.0, round(((tx.cleanAmount - tx.baseInstallmentRegisteredAmount) * 100.0)) / 100.0)
        } else if (!nextPaid) null else tx.confirmedRealInterestCorrectionAmount

        val updated = tx.copy(
            isPaid = nextPaid,
            date = nextDate,
            confirmedRealInterestCorrectionAmount = nextConfirmed
        )
        val list = _transactions.value.toMutableList()
        list[idx] = updated
        _transactions.value = list
        if (updated.linkedProfileTransactionId != null) {
            syncMirroredProfileTransaction(updated)
        }

        if (updated.isCardInvoicePayment && updated.creditCardId != null && updated.creditCardInvoiceYearMonthKey != null) {
            val invList = _creditCardInvoices.value.toMutableList()
            val invIdx = invList.indexOfFirst {
                it.creditCardId == updated.creditCardId && it.yearMonthKey == updated.creditCardInvoiceYearMonthKey
            }
            if (invIdx >= 0) {
                invList[invIdx] = invList[invIdx].copy(
                    isPaid = nextPaid,
                    paidDate = if (nextPaid) nextDate else null,
                    paidAmount = if (nextPaid) updated.cleanAmount else null
                )
                _creditCardInvoices.value = invList
                cloudSyncService?.recordLocalMutation("credit_card_invoices", invList[invIdx].id, SyncOperation.UPSERT, invList[invIdx].toJson(false))
            }
        }

        save()
        cloudSyncService?.recordLocalMutation("financial_transactions", updated.id, SyncOperation.UPSERT, updated.toJson(false))
        return true
    }

    fun markTransactionsPaid(ids: List<UUID>, referenceNowMillis: Long = effectiveCurrentDateMillis): Int {
        var count = 0
        for (id in ids) {
            val tx = _transactions.value.firstOrNull { it.id == id } ?: continue
            if (!tx.isPaid && !tx.isCreditCardExpense && transactionProjectionStatus(tx) != ProjectedInstallmentStatus.SHADOWED) {
                if (toggleTransactionPaid(id, referenceNowMillis)) count++
            }
        }
        return count
    }

    fun deleteTransaction(id: UUID, scope: SeriesDeleteScope = SeriesDeleteScope.ONLY_THIS) {
        val allTxs = _transactions.value
        val target = allTxs.firstOrNull { it.id == id } ?: return
        val groupId = target.seriesGroupId

        val txsToDelete: List<FinancialTransaction> = if (scope == SeriesDeleteScope.ONLY_THIS || !target.isPartOfSeries || groupId == null) {
            val mirrorTx = target.linkedProfileTransactionId?.let { mId -> allTxs.firstOrNull { it.id == mId } }
            listOfNotNull(target, mirrorTx)
        } else {
            when (scope) {
                SeriesDeleteScope.ONLY_THIS -> {
                    val mirrorTx = target.linkedProfileTransactionId?.let { mId -> allTxs.firstOrNull { it.id == mId } }
                    listOfNotNull(target, mirrorTx)
                }
                SeriesDeleteScope.ALL_IN_SERIES -> {
                    val primarySeries = allTxs.filter { it.seriesGroupId == groupId }
                    val mirrorIds = primarySeries.mapNotNull { it.linkedProfileTransactionId }.toSet()
                    val mirrorSeries = allTxs.filter { it.id in mirrorIds }
                    (primarySeries + mirrorSeries).distinctBy { it.id }
                }
                SeriesDeleteScope.THIS_AND_PENDING -> {
                    val refDate = localDate(target.date)
                    val refInst = target.installmentIndex
                    val primarySelected = allTxs.filter { tx ->
                        if (tx.seriesGroupId != groupId) return@filter false
                        if (tx.id == target.id) return@filter true
                        if (refInst != null && tx.installmentIndex != null) {
                            tx.installmentIndex >= refInst
                        } else {
                            !localDate(tx.date).isBefore(refDate)
                        }
                    }
                    val mirrorIds = primarySelected.mapNotNull { it.linkedProfileTransactionId }.toSet()
                    val mirrorSelected = allTxs.filter { it.id in mirrorIds }
                    (primarySelected + mirrorSelected).distinctBy { it.id }
                }
            }
        }

        val mirrorGroupIds = txsToDelete
            .mapNotNull { tx -> tx.linkedProfileTransactionId }
            .mapNotNull { mId -> allTxs.firstOrNull { it.id == mId }?.seriesGroupId }
            .toSet()

        val deletedIds = txsToDelete.map { it.id }.toSet()
        val affectedInvoices = txsToDelete
            .filter { !it.isCardInvoicePayment && it.creditCardId != null && it.creditCardInvoiceYearMonthKey != null }
            .map { it.creditCardId!! to it.creditCardInvoiceYearMonthKey!! }
            .toSet()

        txsToDelete.forEach { revertLinkedEntities(it) }
        var remaining = _transactions.value.filterNot { it.id in deletedIds }.toMutableList()

        if (scope == SeriesDeleteScope.THIS_AND_PENDING && target.recurrenceMode == TransactionRecurrenceMode.RECURRING && groupId != null) {
            for (rIdx in remaining.indices) {
                val tx = remaining[rIdx]
                if (tx.seriesGroupId == groupId || (tx.seriesGroupId != null && tx.seriesGroupId in mirrorGroupIds)) {
                    val canceled = tx.copy(isCanceledRecurringSeries = true)
                    remaining[rIdx] = canceled
                    cloudSyncService?.recordLocalMutation("financial_transactions", canceled.id, SyncOperation.UPSERT, canceled.toJson(false))
                }
            }
        }

        _transactions.value = remaining
        for ((cardId, ymKey) in affectedInvoices.sortedBy { "${it.first}|${it.second}" }) {
            syncCreditCardInvoice(cardId, ymKey, saveAfter = false)
        }
        invalidateComputedCaches()
        save()
        deletedIds.forEach { delId ->
            cloudSyncService?.recordLocalMutation("financial_transactions", delId, SyncOperation.DELETE)
        }
    }

    fun resolvedCreditCardInvoiceKey(tx: FinancialTransaction): Int? {
        tx.creditCardInvoiceYearMonthKey?.let { return it }
        val cardId = tx.creditCardId ?: return null
        val card = creditCard(cardId) ?: return null
        return CreditCardEngine.allocateInvoice(tx.date, card, zone).yearMonthKey
    }

    fun futureCreditCardInstallments(
        tx: FinancialTransaction,
        afterInvoiceKey: Int
    ): List<FinancialTransaction> {
        val groupId = tx.seriesGroupId ?: return emptyList()
        val cardId = tx.creditCardId ?: return emptyList()
        return _transactions.value
            .filter { item ->
                item.seriesGroupId == groupId &&
                    item.creditCardId == cardId &&
                    !item.isCardInvoicePayment &&
                    (resolvedCreditCardInvoiceKey(item) ?: 0) > afterInvoiceKey
            }
            .sortedWith(
                compareBy<FinancialTransaction>(
                    { resolvedCreditCardInvoiceKey(it) ?: 0 },
                    { it.installmentIndex ?: 0 },
                    { it.date }
                )
            )
    }

    fun deleteCreditCardInstallmentsFromInvoice(
        tx: FinancialTransaction,
        fromYearMonthKey: Int
    ) {
        val groupId = tx.seriesGroupId
        val cardId = tx.creditCardId
        if (groupId == null || cardId == null) {
            deleteTransaction(tx.id)
            return
        }
        val toDelete = _transactions.value.filter { item ->
            item.seriesGroupId == groupId &&
                item.creditCardId == cardId &&
                !item.isCardInvoicePayment &&
                (resolvedCreditCardInvoiceKey(item) ?: 0) >= fromYearMonthKey
        }
        if (toDelete.isEmpty()) return
        deleteTransactionsBatch(toDelete, cardId)
    }

    fun deleteCreditCardInstallmentSeries(tx: FinancialTransaction) {
        val groupId = tx.seriesGroupId
        val cardId = tx.creditCardId
        if (groupId == null || cardId == null) {
            deleteTransaction(tx.id)
            return
        }
        val toDelete = _transactions.value.filter { item ->
            item.seriesGroupId == groupId &&
                item.creditCardId == cardId &&
                !item.isCardInvoicePayment
        }
        if (toDelete.isEmpty()) return
        deleteTransactionsBatch(toDelete, cardId)
    }

    private fun deleteTransactionsBatch(items: List<FinancialTransaction>, cardId: UUID) {
        val removeIds = items.map { it.id }.toSet()
        val touchedKeys = mutableSetOf<Int>()
        for (item in items) {
            resolvedCreditCardInvoiceKey(item)?.let { touchedKeys.add(it) }
            revertLinkedEntities(item)
        }
        _transactions.value = _transactions.value.filterNot { it.id in removeIds }
        touchedKeys.sorted().forEach { ymKey ->
            syncCreditCardInvoice(cardId, ymKey, saveAfter = false)
        }
        save()
        for (delId in removeIds) {
            cloudSyncService?.recordLocalMutation("financial_transactions", delId, SyncOperation.DELETE)
        }
    }

    fun advanceCreditCardInstallments(
        tx: FinancialTransaction,
        toInvoiceKey: Int,
        count: Int
    ) {
        if (count <= 0) return
        val cardId = tx.creditCardId ?: return
        val future = futureCreditCardInstallments(tx, toInvoiceKey)
        if (future.isEmpty()) return

        val advanceCount = minOf(count, future.size)
        val (targetYear, targetMonth) = CreditCardEngine.yearMonthComponents(toInvoiceKey)
        val touchedKeys = mutableSetOf(toInvoiceKey)
        val updatedById = mutableMapOf<UUID, FinancialTransaction>()

        future.forEachIndexed { idx, item ->
            val newYM = if (idx < advanceCount) {
                YearMonthKey(targetYear, targetMonth, toInvoiceKey)
            } else {
                val offset = (idx - advanceCount) + 1
                CreditCardEngine.addMonths(offset, targetYear, targetMonth)
            }

            val oldKey = resolvedCreditCardInvoiceKey(item) ?: toInvoiceKey
            val (oldYear, oldMonth) = CreditCardEngine.yearMonthComponents(oldKey)
            val deltaMonths = (newYM.year - oldYear) * 12 + (newYM.month - oldMonth)
            val newDate = if (deltaMonths != 0) {
                localDate(item.date).plusMonths(deltaMonths.toLong()).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
            } else {
                item.date
            }

            val updated = item.copy(
                creditCardInvoiceYearMonthKey = newYM.yearMonthKey,
                date = newDate
            )
            updatedById[item.id] = updated
            touchedKeys.add(oldKey)
            touchedKeys.add(newYM.yearMonthKey)
        }

        if (updatedById.isEmpty()) return

        _transactions.value = _transactions.value.map { updatedById[it.id] ?: it }
        touchedKeys.sorted().forEach { ymKey ->
            syncCreditCardInvoice(cardId, ymKey, saveAfter = false)
        }
        save()
        updatedById.values.forEach { updatedTx ->
            cloudSyncService?.recordLocalMutation("financial_transactions", updatedTx.id, SyncOperation.UPSERT, updatedTx.toJson(false))
        }
    }

    private fun deterministicRecurringUUID(seriesGroupId: UUID, occurrenceIndex: Int, suffix: String = "main"): UUID {
        val seed = "finsense-recurring:${seriesGroupId.toString().lowercase()}:$occurrenceIndex:$suffix"
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
        digest[6] = ((digest[6].toInt() and 0x0F) or 0x50).toByte()
        digest[8] = ((digest[8].toInt() and 0x3F) or 0x80).toByte()
        var msb = 0L
        var lsb = 0L
        for (i in 0 until 8) msb = (msb shl 8) or (digest[i].toLong() and 0xff)
        for (i in 8 until 16) lsb = (lsb shl 8) or (digest[i].toLong() and 0xff)
        return UUID(msb, lsb)
    }

    fun ensureRecurringTransactionsMaterialized(upToMillis: Long) {
        val bySeries = _transactions.value
            .filter { it.recurrenceMode == TransactionRecurrenceMode.RECURRING }
            .groupBy { it.seriesGroupId ?: it.id }
        val existingIds = _transactions.value.map { it.id }.toSet()
        val newTxs = mutableListOf<FinancialTransaction>()
        val targetDay = localDate(upToMillis)

        for ((seriesId, group) in bySeries) {
            if (group.any { it.isCanceledRecurringSeries == true }) continue
            val anchor = group.minByOrNull { it.date } ?: continue
            val freq = anchor.recurrenceFrequency ?: RecurrenceFrequency.MONTHLY
            val existingMonthKeys = group.map { yearMonthKey(it.date) }.toSet()
            var idx = 1
            while (idx <= freq.defaultInitialHorizonCount) {
                val occMillis = freq.nextDate(anchor.date, idx, zone)
                val occDay = localDate(occMillis)
                if (occDay.isAfter(targetDay)) break
                val ym = occDay.year * 100 + occDay.monthValue
                val occId = deterministicRecurringUUID(seriesId, idx)
                if (ym !in existingMonthKeys && occId !in existingIds) {
                    val created = anchor.copy(
                        id = occId,
                        date = occMillis,
                        isPaid = false,
                        seriesGroupId = seriesId,
                        installmentIndex = null,
                        installmentTotal = null,
                        profileId = anchor.profileId,
                        targetProfileId = anchor.targetProfileId,
                        createdAt = System.currentTimeMillis()
                    )
                    newTxs.add(created)
                    cloudSyncService?.recordLocalMutation("financial_transactions", created.id, SyncOperation.UPSERT, created.toJson(false))
                }
                idx++
            }
        }
        if (newTxs.isNotEmpty()) {
            _transactions.value = _transactions.value + newTxs
            invalidateComputedCaches()
        }
    }

    // MARK: - Debts

    fun createDebt(
        name: String,
        originalAmount: Double,
        bankPresetId: String? = null,
        colorHex: String = "#EF4444",
        notes: String = ""
    ): DebtItem {
        val debt = DebtItem(
            name = name,
            bankPresetId = bankPresetId,
            colorHex = colorHex,
            originalAmount = abs(originalAmount),
            notes = notes
        )
        _debts.value = _debts.value + debt
        save()
        cloudSyncService?.recordLocalMutation("debt_items", debt.id, SyncOperation.UPSERT, debt.toJson(false))
        return debt
    }

    fun updateDebt(debt: DebtItem) {
        val list = _debts.value.toMutableList()
        val idx = list.indexOfFirst { it.id == debt.id }
        if (idx >= 0) {
            list[idx] = debt
            _debts.value = list
            save()
            cloudSyncService?.recordLocalMutation("debt_items", debt.id, SyncOperation.UPSERT, debt.toJson(false))
        }
    }

    fun deleteDebt(id: UUID) {
        val debt = _debts.value.firstOrNull { it.id == id }
        debt?.paymentTransactionId?.let { txId ->
            _transactions.value = _transactions.value.filterNot { it.id == txId }
            cloudSyncService?.recordLocalMutation("financial_transactions", txId, SyncOperation.DELETE)
        }
        _debts.value = _debts.value.filterNot { it.id == id }
        save()
        cloudSyncService?.recordLocalMutation("debt_items", id, SyncOperation.DELETE)
    }

    fun markDebtPaid(
        debtId: UUID,
        negotiatedAmount: Double,
        paidFromAccountId: UUID,
        paymentDateMillis: Long = effectiveCurrentDateMillis
    ) {
        val idx = _debts.value.indexOfFirst { it.id == debtId }
        if (idx < 0) return
        val debt = _debts.value[idx]
        val payTx = FinancialTransaction(
            name = "Quitação: ${debt.name}",
            details = "Acordo de dívida",
            amount = abs(negotiatedAmount),
            date = paymentDateMillis,
            type = TransactionType.EXPENSE,
            isPaid = true,
            categoryId = debtPaymentCategoryId(),
            accountId = paidFromAccountId,
            linkedDebtId = debt.id,
            transactionOrigin = TransactionOrigin.DEBT_PAYMENT,
            linkedEntityID = debt.id
        )
        _transactions.value = _transactions.value + payTx
        val updatedDebt = debt.copy(
            isPaid = true,
            negotiatedAmount = abs(negotiatedAmount),
            paidDate = paymentDateMillis,
            paidFromAccountId = paidFromAccountId,
            paymentTransactionId = payTx.id
        )
        val list = _debts.value.toMutableList()
        list[idx] = updatedDebt
        _debts.value = list
        save()
        cloudSyncService?.recordLocalMutation("financial_transactions", payTx.id, SyncOperation.UPSERT, payTx.toJson(false))
        cloudSyncService?.recordLocalMutation("debt_items", updatedDebt.id, SyncOperation.UPSERT, updatedDebt.toJson(false))
    }

    // Mutable accessors for extension files
    internal fun setTransactionsInternal(value: List<FinancialTransaction>) { _transactions.value = value }
    internal fun setInvestmentsInternal(value: List<InvestmentItem>) { _investments.value = value }
    internal fun setDebtsInternal(value: List<DebtItem>) { _debts.value = value }
    internal fun setContractsInternal(value: List<CreditContract>) { _contracts.value = value }
    internal fun setAmortizationPlansInternal(value: List<AmortizationPlan>) { _amortizationPlans.value = value }
    internal fun setCreditCardInvoicesInternal(value: List<CreditCardInvoice>) { _creditCardInvoices.value = value }
    internal fun setProvisionsInternal(value: List<CategoryProvision>) { _provisions.value = value }
    internal fun setCategoryQuotasInternal(value: List<CategoryQuotaRule>) { _categoryQuotas.value = value }
    internal fun setProfilesInternal(value: List<FinancialProfile>) { _profiles.value = value }

    // MARK: - Perfis Financeiros Isolados & Repasse Bidirecional

    val mainProfile: FinancialProfile?
        get() = _profiles.value.firstOrNull { it.isMain } ?: _profiles.value.firstOrNull()

    val activeProfile: FinancialProfile?
        get() = _profiles.value.firstOrNull { it.id == _activeProfileId.value } ?: mainProfile

    val isActiveProfileMain: Boolean
        get() = activeProfile?.isMain ?: true

    val selectableProfiles: List<FinancialProfile>
        get() = _profiles.value
            .filter { !it.isArchived }
            .sortedWith(compareByDescending<FinancialProfile> { it.isMain }.thenBy { it.createdAt })

    val secondaryProfiles: List<FinancialProfile>
        get() = selectableProfiles.filter { !it.isMain }

    val activeAccounts: List<BankAccount>
        get() {
            val mainId = mainProfile?.id
            val activeId = _activeProfileId.value
            return _accounts.value.filter { (it.profileId ?: mainId) == activeId }
        }

    val activeTransactions: List<FinancialTransaction>
        get() {
            val mainId = mainProfile?.id
            val activeId = _activeProfileId.value
            return _transactions.value.filter { (it.profileId ?: mainId) == activeId }
        }

    val activeProvisions: List<CategoryProvision>
        get() {
            val mainId = mainProfile?.id
            val activeId = _activeProfileId.value
            return _provisions.value.filter { (it.profileId ?: mainId) == activeId }
        }

    val activeCategoryQuotas: List<CategoryQuotaRule>
        get() {
            val mainId = mainProfile?.id
            val activeId = _activeProfileId.value
            return _categoryQuotas.value.filter { (it.profileId ?: mainId) == activeId }
        }

    val activeInvestments: List<InvestmentItem>
        get() = if (isActiveProfileMain) _investments.value else emptyList()

    val activeCreditCards: List<CreditCard>
        get() = if (isActiveProfileMain) _creditCards.value else emptyList()

    fun internalWalletAccount(profileId: UUID): BankAccount? {
        val prof = _profiles.value.firstOrNull { it.id == profileId }
        val walletId = prof?.internalAccountId
        if (walletId != null) {
            _accounts.value.firstOrNull { it.id == walletId }?.let { return it }
        }
        return _accounts.value.firstOrNull { it.profileId == profileId }
    }

    fun switchActiveProfile(profileId: UUID) {
        val target = _profiles.value.firstOrNull { it.id == profileId && !it.isArchived } ?: return
        _activeProfileId.value = target.id
        storage.putString(activeProfileStorageKey, target.id.toString())
        invalidateComputedCaches()
    }

    fun migrateLegacyDataToMainProfileIfNeeded(): Boolean {
        var mutated = false
        val profList = _profiles.value.toMutableList()
        val main: FinancialProfile = profList.firstOrNull { it.isMain } ?: run {
            val createdMain = FinancialProfile(
                name = "Casa",
                icon = "house.fill",
                accentColorHex = "#3B82F6",
                isMain = true,
                internalAccountId = null
            )
            profList.add(0, createdMain)
            mutated = true
            createdMain
        }

        val duplicateMainIds = profList.filter { it.isMain && it.id != main.id }.map { it.id }.toSet()
        if (duplicateMainIds.isNotEmpty()) {
            profList.removeAll { it.id in duplicateMainIds }
            mutated = true
        }

        val accList = _accounts.value.toMutableList()
        if (duplicateMainIds.isNotEmpty()) {
            for (i in accList.indices) {
                if (accList[i].profileId in duplicateMainIds) accList[i] = accList[i].copy(profileId = main.id)
            }
            _transactions.value = _transactions.value.map { tx ->
                tx.copy(
                    profileId = if (tx.profileId in duplicateMainIds) main.id else tx.profileId,
                    targetProfileId = if (tx.targetProfileId in duplicateMainIds) main.id else tx.targetProfileId
                )
            }
            _provisions.value = _provisions.value.map { p ->
                if (p.profileId in duplicateMainIds) p.copy(profileId = main.id) else p
            }
            _categoryQuotas.value = _categoryQuotas.value.map { q ->
                if (q.profileId in duplicateMainIds) q.copy(profileId = main.id) else q
            }
        }
        for (i in profList.indices) {
            val p = profList[i]
            if (p.isMain) continue
            val hasWallet = p.internalAccountId != null && accList.any { it.id == p.internalAccountId }
            if (!hasWallet) {
                val existing = accList.firstOrNull { it.profileId == p.id }
                if (existing != null) {
                    profList[i] = p.copy(internalAccountId = existing.id)
                    mutated = true
                } else {
                    val wallet = BankAccount(
                        name = "Carteira — ${p.name}",
                        iconSymbol = "wallet.pass.fill",
                        colorHex = p.accentColorHex,
                        initialBalance = 0.0,
                        profileId = p.id
                    )
                    accList.add(wallet)
                    profList[i] = p.copy(internalAccountId = wallet.id)
                    mutated = true
                }
            }
        }

        val migratedAccounts = accList.map {
            if (it.profileId == null) { mutated = true; it.copy(profileId = main.id) } else it
        }
        val migratedTxs = _transactions.value.map {
            if (it.profileId == null) { mutated = true; it.copy(profileId = main.id) } else it
        }
        val migratedProvs = _provisions.value.map {
            if (it.profileId == null) { mutated = true; it.copy(profileId = main.id) } else it
        }
        val migratedQuotas = _categoryQuotas.value.map {
            if (it.profileId == null) { mutated = true; it.copy(profileId = main.id) } else it
        }

        _profiles.value = profList
        _accounts.value = migratedAccounts
        _transactions.value = migratedTxs
        _provisions.value = migratedProvs
        _categoryQuotas.value = migratedQuotas

        val savedId = runCatching { storage.getString(activeProfileStorageKey)?.let(UUID::fromString) }.getOrNull()
        val resolvedActiveId = when {
            savedId != null && profList.any { it.id == savedId && !it.isArchived } -> savedId
            profList.any { it.id == _activeProfileId.value && !it.isArchived } -> _activeProfileId.value
            else -> main.id
        }
        _activeProfileId.value = resolvedActiveId
        return mutated
    }

    fun createSecondaryProfile(
        name: String,
        icon: String = "person.crop.circle.fill",
        accentColorHex: String = "#8B5CF6"
    ): FinancialProfile {
        val clean = name.trim().ifEmpty { "Novo Perfil" }
        val profileId = UUID.randomUUID()
        val wallet = BankAccount(
            name = "Carteira — $clean",
            iconSymbol = "wallet.pass.fill",
            colorHex = accentColorHex,
            initialBalance = 0.0,
            profileId = profileId
        )
        val profile = FinancialProfile(
            id = profileId,
            name = clean,
            icon = icon,
            accentColorHex = accentColorHex,
            isMain = false,
            internalAccountId = wallet.id
        )
        _accounts.value = _accounts.value + wallet
        _profiles.value = _profiles.value + profile
        save()
        cloudSyncService?.recordLocalMutation("financial_profiles", profile.id, SyncOperation.UPSERT, profile.toJson(false))
        cloudSyncService?.recordLocalMutation("bank_accounts", wallet.id, SyncOperation.UPSERT, wallet.toJson(false))
        return profile
    }

    fun updateProfile(profile: FinancialProfile) {
        val list = _profiles.value.toMutableList()
        val idx = list.indexOfFirst { it.id == profile.id }
        if (idx < 0) return
        list[idx] = profile
        _profiles.value = list
        profile.internalAccountId?.let { walletId ->
            val accList = _accounts.value.toMutableList()
            val wIdx = accList.indexOfFirst { it.id == walletId }
            if (wIdx >= 0) {
                val updatedWallet = accList[wIdx].copy(
                    name = "Carteira — ${profile.name}",
                    colorHex = profile.accentColorHex
                )
                accList[wIdx] = updatedWallet
                _accounts.value = accList
                cloudSyncService?.recordLocalMutation("bank_accounts", walletId, SyncOperation.UPSERT, updatedWallet.toJson(false))
            }
        }
        save()
        cloudSyncService?.recordLocalMutation("financial_profiles", profile.id, SyncOperation.UPSERT, profile.toJson(false))
    }

    fun archiveProfile(profileId: UUID) {
        val list = _profiles.value.toMutableList()
        val idx = list.indexOfFirst { it.id == profileId && !it.isMain }
        if (idx < 0) return
        val updated = list[idx].copy(isArchived = true)
        list[idx] = updated
        _profiles.value = list
        if (_activeProfileId.value == profileId) {
            mainProfile?.let { switchActiveProfile(it.id) }
        }
        save()
        cloudSyncService?.recordLocalMutation("financial_profiles", profileId, SyncOperation.UPSERT, updated.toJson(false))
    }

    fun unarchiveProfile(profileId: UUID) {
        val list = _profiles.value.toMutableList()
        val idx = list.indexOfFirst { it.id == profileId }
        if (idx < 0) return
        val updated = list[idx].copy(isArchived = false)
        list[idx] = updated
        _profiles.value = list
        save()
        cloudSyncService?.recordLocalMutation("financial_profiles", profileId, SyncOperation.UPSERT, updated.toJson(false))
    }

    fun createProfileTransfer(
        name: String,
        details: String = "",
        amount: Double,
        date: Long,
        isPaid: Boolean,
        categoryId: UUID,
        sourceAccountId: UUID,
        targetProfileId: UUID,
        recurrenceMode: TransactionRecurrenceMode = TransactionRecurrenceMode.SINGLE
    ): Pair<FinancialTransaction, FinancialTransaction>? {
        val sourceProf = mainProfile ?: return null
        val targetProf = _profiles.value.firstOrNull { it.id == targetProfileId } ?: return null
        val targetWallet = internalWalletAccount(targetProfileId) ?: return null

        val sourceId = UUID.randomUUID()
        val mirrorId = UUID.randomUUID()
        val cleanTitle = name.trim().ifEmpty { "Repasse para ${targetProf.name}" }
        val mirrorTitle = "Repasse — ${sourceProf.name}"

        val sourceTx = FinancialTransaction(
            id = sourceId,
            name = cleanTitle,
            details = details,
            amount = abs(amount),
            date = date,
            type = TransactionType.EXPENSE,
            isPaid = isPaid,
            categoryId = categoryId,
            accountId = sourceAccountId,
            recurrenceMode = recurrenceMode,
            transactionOrigin = TransactionOrigin.PROFILE_TRANSFER,
            linkedEntityID = mirrorId,
            profileId = sourceProf.id,
            targetProfileId = targetProfileId,
            linkedProfileTransactionId = mirrorId
        )

        val mirrorTx = FinancialTransaction(
            id = mirrorId,
            name = mirrorTitle,
            details = cleanTitle,
            amount = abs(amount),
            date = date,
            type = TransactionType.INCOME,
            isPaid = isPaid,
            categoryId = categoryId,
            accountId = targetWallet.id,
            recurrenceMode = recurrenceMode,
            transactionOrigin = TransactionOrigin.PROFILE_TRANSFER,
            linkedEntityID = sourceId,
            profileId = targetProfileId,
            targetProfileId = sourceProf.id,
            linkedProfileTransactionId = sourceId
        )

        _transactions.value = _transactions.value + sourceTx + mirrorTx
        save()
        cloudSyncService?.recordLocalMutation("financial_transactions", sourceTx.id, SyncOperation.UPSERT, sourceTx.toJson(false))
        cloudSyncService?.recordLocalMutation("financial_transactions", mirrorTx.id, SyncOperation.UPSERT, mirrorTx.toJson(false))
        return sourceTx to mirrorTx
    }

    fun createReturnToGlobalTransfer(
        name: String,
        details: String = "",
        amount: Double,
        date: Long,
        isPaid: Boolean,
        categoryId: UUID,
        sourceProfileId: UUID,
        targetGlobalAccountId: UUID,
        recurrenceMode: TransactionRecurrenceMode = TransactionRecurrenceMode.SINGLE
    ): Pair<FinancialTransaction, FinancialTransaction>? {
        val sourceProf = _profiles.value.firstOrNull { it.id == sourceProfileId && !it.isMain } ?: return null
        val sourceWallet = internalWalletAccount(sourceProfileId) ?: return null
        val mainProf = mainProfile ?: return null

        val sourceId = UUID.randomUUID()
        val mirrorId = UUID.randomUUID()
        val cleanTitle = name.trim().ifEmpty { "Devolução para ${mainProf.name}" }
        val mirrorTitle = "Devolução — ${sourceProf.name}"

        val sourceTx = FinancialTransaction(
            id = sourceId,
            name = cleanTitle,
            details = details,
            amount = abs(amount),
            date = date,
            type = TransactionType.EXPENSE,
            isPaid = isPaid,
            categoryId = categoryId,
            accountId = sourceWallet.id,
            recurrenceMode = recurrenceMode,
            transactionOrigin = TransactionOrigin.PROFILE_TRANSFER,
            linkedEntityID = mirrorId,
            profileId = sourceProf.id,
            targetProfileId = mainProf.id,
            linkedProfileTransactionId = mirrorId
        )

        val mirrorTx = FinancialTransaction(
            id = mirrorId,
            name = mirrorTitle,
            details = cleanTitle,
            amount = abs(amount),
            date = date,
            type = TransactionType.INCOME,
            isPaid = isPaid,
            categoryId = categoryId,
            accountId = targetGlobalAccountId,
            recurrenceMode = recurrenceMode,
            transactionOrigin = TransactionOrigin.PROFILE_TRANSFER,
            linkedEntityID = sourceId,
            profileId = mainProf.id,
            targetProfileId = sourceProf.id,
            linkedProfileTransactionId = sourceId
        )

        _transactions.value = _transactions.value + sourceTx + mirrorTx
        save()
        cloudSyncService?.recordLocalMutation("financial_transactions", sourceTx.id, SyncOperation.UPSERT, sourceTx.toJson(false))
        cloudSyncService?.recordLocalMutation("financial_transactions", mirrorTx.id, SyncOperation.UPSERT, mirrorTx.toJson(false))
        return sourceTx to mirrorTx
    }

    fun syncMirroredProfileTransaction(sourceTx: FinancialTransaction) {
        val mirrorId = sourceTx.linkedProfileTransactionId ?: return
        val list = _transactions.value.toMutableList()
        val idx = list.indexOfFirst { it.id == mirrorId }
        if (idx < 0) return
        val updatedMirror = list[idx].copy(
            amount = sourceTx.amount,
            date = sourceTx.date,
            categoryId = sourceTx.categoryId,
            isPaid = sourceTx.isPaid,
            ignoreInConsolidated = sourceTx.ignoreInConsolidated,
            recurrenceMode = sourceTx.recurrenceMode
        )
        list[idx] = updatedMirror
        _transactions.value = list
        cloudSyncService?.recordLocalMutation("financial_transactions", updatedMirror.id, SyncOperation.UPSERT, updatedMirror.toJson(false))
    }
}
