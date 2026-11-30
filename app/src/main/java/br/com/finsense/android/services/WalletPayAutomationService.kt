package br.com.finsense.android.services

import br.com.finsense.android.designsystem.AppFormatters
import br.com.finsense.android.models.FinancialTransaction
import br.com.finsense.android.models.JsonUtils.optBoolDual
import br.com.finsense.android.models.JsonUtils.optStringDual
import br.com.finsense.android.models.JsonUtils.optUuidDual
import br.com.finsense.android.models.JsonUtils.putIfNotNull
import br.com.finsense.android.models.TransactionType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.abs

data class WalletCardAlias(
    val id: UUID = UUID.randomUUID(),
    val walletCardName: String,
    val targetCreditCardId: UUID? = null,
    val targetAccountId: UUID? = null
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id.toString())
        put("walletCardName", walletCardName)
        putIfNotNull("targetCreditCardId", targetCreditCardId?.toString())
        putIfNotNull("targetAccountId", targetAccountId?.toString())
    }

    companion object {
        fun fromJson(obj: JSONObject): WalletCardAlias = WalletCardAlias(
            id = obj.optUuidDual("id", "id") ?: UUID.randomUUID(),
            walletCardName = obj.optStringDual("walletCardName", "wallet_card_name") ?: "",
            targetCreditCardId = obj.optUuidDual("targetCreditCardId", "target_credit_card_id"),
            targetAccountId = obj.optUuidDual("targetAccountId", "target_account_id")
        )
    }
}

data class WalletPayConfiguration(
    val defaultCreditCardId: UUID? = null,
    val defaultAccountId: UUID? = null,
    val preferCreditCardFallback: Boolean = true,
    val defaultCategoryId: UUID? = null,
    val aliases: List<WalletCardAlias> = emptyList()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        putIfNotNull("defaultCreditCardId", defaultCreditCardId?.toString())
        putIfNotNull("defaultAccountId", defaultAccountId?.toString())
        put("preferCreditCardFallback", preferCreditCardFallback)
        putIfNotNull("defaultCategoryId", defaultCategoryId?.toString())
        put("aliases", JSONArray(aliases.map { it.toJson() }))
    }

    companion object {
        fun fromJson(obj: JSONObject): WalletPayConfiguration {
            val arr = obj.optJSONArray("aliases") ?: JSONArray()
            val aliases = buildList {
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { add(WalletCardAlias.fromJson(it)) }
                }
            }
            return WalletPayConfiguration(
                defaultCreditCardId = obj.optUuidDual("defaultCreditCardId", "default_credit_card_id"),
                defaultAccountId = obj.optUuidDual("defaultAccountId", "default_account_id"),
                preferCreditCardFallback = obj.optBoolDual("preferCreditCardFallback", "prefer_credit_card_fallback") ?: true,
                defaultCategoryId = obj.optUuidDual("defaultCategoryId", "default_category_id"),
                aliases = aliases
            )
        }
    }
}

data class WalletPayResolvedTarget(
    val accountId: UUID,
    val creditCardId: UUID?,
    val matchedDisplayName: String,
    val usedFallback: Boolean
)

class WalletPayAutomationCoordinator(
    private val storage: KeyValueStorage = InMemoryKeyValueStorage()
) {
    companion object {
        private const val CONFIG_KEY = "finsense_wallet_pay_configuration_v1"
        val shared = WalletPayAutomationCoordinator()

        fun normalize(text: String): String = AppFormatters.foldDiacriticsLower(text)
    }

    private val _configuration = MutableStateFlow(loadConfig())
    val configuration: StateFlow<WalletPayConfiguration> = _configuration.asStateFlow()

    var activeStore: FinancialDataStore? = null
    var activeSyncService: CloudSyncService? = null

    fun configure(store: FinancialDataStore, syncService: CloudSyncService) {
        this.activeStore = store
        this.activeSyncService = syncService
    }

    private fun loadConfig(): WalletPayConfiguration {
        val raw = storage.getString(CONFIG_KEY) ?: return WalletPayConfiguration()
        return runCatching { WalletPayConfiguration.fromJson(JSONObject(raw)) }.getOrDefault(WalletPayConfiguration())
    }

    fun updateConfiguration(transform: (WalletPayConfiguration) -> WalletPayConfiguration) {
        val next = transform(_configuration.value)
        _configuration.value = next
        storage.putString(CONFIG_KEY, next.toJson().toString())
    }

    fun addOrUpdateAlias(
        walletCardName: String,
        targetCreditCardId: UUID?,
        targetAccountId: UUID?
    ) {
        val trimmed = walletCardName.trim()
        if (trimmed.isEmpty()) return
        val norm = normalize(trimmed)
        updateConfiguration { cfg ->
            val list = cfg.aliases.toMutableList()
            val idx = list.indexOfFirst { normalize(it.walletCardName) == norm }
            val updated = WalletCardAlias(
                id = if (idx >= 0) list[idx].id else UUID.randomUUID(),
                walletCardName = trimmed,
                targetCreditCardId = targetCreditCardId,
                targetAccountId = targetAccountId
            )
            if (idx >= 0) list[idx] = updated else list.add(updated)
            cfg.copy(aliases = list)
        }
    }

    fun removeAlias(id: UUID) {
        updateConfiguration { cfg -> cfg.copy(aliases = cfg.aliases.filterNot { it.id == id }) }
    }

    fun resolveTarget(cardName: String?, store: FinancialDataStore): WalletPayResolvedTarget {
        val normInput = normalize(cardName ?: "")
        val cfg = _configuration.value
        val cards = store.creditCards.value
        val accounts = store.accounts.value

        if (normInput.isNotEmpty()) {
            // 1. Alias configurado pelo usuário
            val alias = cfg.aliases.firstOrNull {
                val n = normalize(it.walletCardName)
                n.isNotEmpty() && (n == normInput || normInput.contains(n) || n.contains(normInput))
            }
            if (alias != null) {
                alias.targetCreditCardId?.let { cid ->
                    cards.firstOrNull { it.id == cid }?.let { card ->
                        return WalletPayResolvedTarget(card.id, card.id, card.name, usedFallback = false)
                    }
                }
                alias.targetAccountId?.let { aid ->
                    accounts.firstOrNull { it.id == aid }?.let { acc ->
                        return WalletPayResolvedTarget(acc.id, null, acc.name, usedFallback = false)
                    }
                }
            }

            // 2. Match inteligente com cartões cadastrados (nome, últimos 4 dígitos ou bandeira)
            cards.firstOrNull { card ->
                val normName = normalize(card.name)
                val normBrand = normalize(card.brand.rawValue)
                val digits = card.lastFourDigits.trim()
                (normName.isNotEmpty() && (normInput == normName || normInput.contains(normName) || normName.contains(normInput))) ||
                    (digits.isNotEmpty() && normInput.contains(digits)) ||
                    (normBrand.isNotEmpty() && normInput.contains(normBrand))
            }?.let { card ->
                return WalletPayResolvedTarget(card.id, card.id, card.name, usedFallback = false)
            }

            // 3. Match inteligente com contas bancárias
            accounts.firstOrNull { acc ->
                val normAcc = normalize(acc.name)
                normAcc.isNotEmpty() && (normInput == normAcc || normInput.contains(normAcc) || normAcc.contains(normInput))
            }?.let { acc ->
                return WalletPayResolvedTarget(acc.id, null, acc.name, usedFallback = false)
            }
        }

        // 4. Fallback configurável
        if (cfg.preferCreditCardFallback && cfg.defaultCreditCardId != null) {
            cards.firstOrNull { it.id == cfg.defaultCreditCardId }?.let { card ->
                return WalletPayResolvedTarget(card.id, card.id, card.name, usedFallback = true)
            }
        }
        if (cfg.defaultAccountId != null) {
            accounts.firstOrNull { it.id == cfg.defaultAccountId }?.let { acc ->
                return WalletPayResolvedTarget(acc.id, null, acc.name, usedFallback = true)
            }
        }
        if (cfg.preferCreditCardFallback) {
            cards.firstOrNull()?.let { card ->
                return WalletPayResolvedTarget(card.id, card.id, card.name, usedFallback = true)
            }
        }
        accounts.firstOrNull()?.let { acc ->
            return WalletPayResolvedTarget(acc.id, null, acc.name, usedFallback = true)
        }
        return WalletPayResolvedTarget(UUID.randomUUID(), null, "Conta Padrão", usedFallback = true)
    }

    private fun resolveCategoryId(merchant: String, store: FinancialDataStore): UUID {
        val cfg = _configuration.value
        val cats = store.categories.value
        if (cfg.defaultCategoryId != null && cats.any { it.id == cfg.defaultCategoryId && it.type == TransactionType.EXPENSE }) {
            return cfg.defaultCategoryId
        }
        val normMerchant = normalize(merchant)
        cats.firstOrNull { cat ->
            cat.type == TransactionType.EXPENSE && cat.keywords.any { kw ->
                val nkw = normalize(kw)
                nkw.isNotEmpty() && normMerchant.contains(nkw)
            }
        }?.let { return it.id }

        return cats.firstOrNull { it.type == TransactionType.EXPENSE }?.id
            ?: cats.firstOrNull()?.id
            ?: UUID.randomUUID()
    }

    suspend fun recordWalletPayTransaction(
        amount: Double,
        merchant: String,
        cardName: String?,
        date: Long = System.currentTimeMillis(),
        triggerBackgroundSync: Boolean = true,
        sourceAppTag: String = "google_wallet"
    ): FinancialTransaction? {
        val sanitized = abs(amount)
        if (sanitized <= 0.0) return null
        val targetStore = activeStore ?: return null
        val targetSync = activeSyncService

        val target = resolveTarget(cardName, targetStore)
        val catId = resolveCategoryId(merchant, targetStore)
        val cleanMerchant = merchant.trim().ifEmpty { "Compra Google Wallet" }
        val walletNote = cardName?.trim()?.takeIf { it.isNotEmpty() }
        val details = walletNote?.let { "Google Wallet • Cartão: $it" } ?: "Registrado automaticamente via Google Wallet"

        val tx = targetStore.createTransaction(
            name = cleanMerchant,
            details = details,
            amount = sanitized,
            date = date,
            type = TransactionType.EXPENSE,
            isPaid = target.creditCardId == null,
            categoryId = catId,
            accountId = target.accountId,
            creditCardId = target.creditCardId,
            needsReview = true,
            sourceApp = sourceAppTag
        )
        targetStore.flushPersistenceToDisk()

        if (triggerBackgroundSync && targetSync != null && targetSync.canSync) {
            targetSync.performManualSync()
        }
        return tx
    }
}
