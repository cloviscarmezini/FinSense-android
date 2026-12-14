package br.com.finsense.android.models

import br.com.finsense.android.models.JsonUtils.formatIsoUtc
import br.com.finsense.android.models.JsonUtils.optDateMillisDual
import br.com.finsense.android.models.JsonUtils.optStringDual
import br.com.finsense.android.models.JsonUtils.optUuidDual
import br.com.finsense.android.models.JsonUtils.putIfNotNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

sealed class SyncStatus {
    data object Disabled : SyncStatus()
    data class Synced(val lastSync: Long) : SyncStatus()
    data object Syncing : SyncStatus()
    data class RemoteUpdatesAvailable(val latestRevision: Long) : SyncStatus()
    data class OutOfSync(val pendingCount: Int, val reason: String) : SyncStatus()
    data class AuthError(val message: String) : SyncStatus()

    val iconSymbol: String
        get() = when (this) {
            is Disabled -> "icloud.slash.fill"
            is Synced -> "checkmark.icloud.fill"
            is Syncing -> "arrow.triangle.2.circlepath.icloud.fill"
            is RemoteUpdatesAvailable -> "icloud.and.arrow.down.fill"
            is OutOfSync -> "exclamationmark.icloud.fill"
            is AuthError -> "xmark.icloud.fill"
        }
}

data class CloudSyncStatusResponseDTO(
    val latestRevision: Long,
    val hasChanges: Boolean,
    val serverReset: Boolean = false
) {
    companion object {
        fun fromJson(obj: JSONObject): CloudSyncStatusResponseDTO = CloudSyncStatusResponseDTO(
            latestRevision = obj.optLong("latest_revision", obj.optLong("latestRevision", 0L)),
            hasChanges = obj.optBoolean("has_changes", obj.optBoolean("hasChanges", false)),
            serverReset = obj.optBoolean("server_reset", obj.optBoolean("serverReset", false))
        )
    }
}

data class CloudSyncStatusCheckResult(
    val status: CloudSyncStatusResponseDTO?,
    val etag: String?,
    val notModified: Boolean
)

enum class SyncOperation(val rawValue: String) {
    INSERT("INSERT"),
    UPDATE("UPDATE"),
    UPSERT("UPSERT"),
    DELETE("DELETE");

    companion object {
        fun fromRaw(raw: String?): SyncOperation = entries.firstOrNull {
            it.rawValue.equals(raw, ignoreCase = true)
        } ?: UPSERT
    }
}

data class LocalSyncMutation(
    val id: UUID = UUID.randomUUID(),
    val entityName: String,
    val entityId: UUID,
    val operation: SyncOperation,
    val updatedAt: Long = System.currentTimeMillis(),
    val payloadJSON: String? = null,
    val isLocalOnlyCreation: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id.toString())
        put("entityName", entityName)
        put("entityId", entityId.toString())
        put("operation", operation.rawValue)
        put("updatedAt", formatIsoUtc(updatedAt))
        putIfNotNull("payloadJSON", payloadJSON)
        if (isLocalOnlyCreation) put("isLocalOnlyCreation", true)
    }

    companion object {
        fun fromJson(obj: JSONObject): LocalSyncMutation = LocalSyncMutation(
            id = obj.optUuidDual("id", "id") ?: UUID.randomUUID(),
            entityName = obj.optStringDual("entityName", "entity_name") ?: "",
            entityId = obj.optUuidDual("entityId", "entity_id") ?: UUID.randomUUID(),
            operation = SyncOperation.fromRaw(obj.optStringDual("operation", "operation")),
            updatedAt = obj.optDateMillisDual("updatedAt", "updated_at") ?: System.currentTimeMillis(),
            payloadJSON = obj.optStringDual("payloadJSON", "payload_json"),
            isLocalOnlyCreation = obj.optBoolean("isLocalOnlyCreation", false)
        )
    }
}

data class SyncMutationDTO(
    val mutationId: UUID,
    val entityName: String,
    val entityId: UUID,
    val operation: String,
    val timestamp: String = formatIsoUtc(System.currentTimeMillis()),
    val updatedAt: String = timestamp,
    val data: JSONObject? = null,
    val payload: JSONObject? = null
) {
    val resolvedData: JSONObject? get() = payload ?: data

    fun toJson(): JSONObject = JSONObject().apply {
        put("mutation_id", mutationId.toString())
        put("entity_name", entityName)
        put("entity_id", entityId.toString())
        put("operation", operation)
        put("timestamp", timestamp)
        put("updated_at", updatedAt)
        val body = payload ?: data
        if (body != null) {
            put("data", body)
            put("payload", body)
        }
    }

    companion object {
        private fun optJsonObjectFlexible(obj: JSONObject, key: String): JSONObject? {
            obj.optJSONObject(key)?.let { return it }
            val raw = obj.opt(key) as? String ?: return null
            val trimmed = raw.trim()
            if (!trimmed.startsWith("{")) return null
            return runCatching { JSONObject(trimmed) }.getOrNull()
        }

        fun fromJson(obj: JSONObject): SyncMutationDTO {
            val ts = obj.optStringDual("timestamp", "timestamp")
                ?: obj.optStringDual("updatedAt", "updated_at")
                ?: formatIsoUtc(System.currentTimeMillis())
            val upd = obj.optStringDual("updatedAt", "updated_at") ?: ts
            val rawData = optJsonObjectFlexible(obj, "data")
            val rawPayload = optJsonObjectFlexible(obj, "payload")
            return SyncMutationDTO(
                mutationId = obj.optUuidDual("mutationId", "mutation_id") ?: UUID.randomUUID(),
                entityName = obj.optStringDual("entityName", "entity_name") ?: "",
                entityId = obj.optUuidDual("entityId", "entity_id") ?: UUID.randomUUID(),
                operation = obj.optStringDual("operation", "operation") ?: "UPSERT",
                timestamp = ts,
                updatedAt = upd,
                data = rawData ?: rawPayload,
                payload = rawPayload ?: rawData
            )
        }
    }
}

data class SyncPushPullRequest(
    val clientId: String,
    val sinceRevision: Long,
    val clientLastSyncRevision: Long = sinceRevision,
    val mutations: List<SyncMutationDTO>
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("client_id", clientId)
        put("since_revision", sinceRevision)
        put("client_last_sync_revision", clientLastSyncRevision)
        put("mutations", JSONArray(mutations.map { it.toJson() }))
    }

    companion object {
        fun fromJson(obj: JSONObject): SyncPushPullRequest {
            val arr = obj.optJSONArray("mutations") ?: JSONArray()
            val muts = buildList {
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { add(SyncMutationDTO.fromJson(it)) }
                }
            }
            val since = if (obj.has("since_revision")) obj.optLong("since_revision", 0L)
            else obj.optLong("client_last_sync_revision", 0L)
            val last = if (obj.has("client_last_sync_revision")) obj.optLong("client_last_sync_revision", since)
            else since
            return SyncPushPullRequest(
                clientId = obj.optStringDual("clientId", "client_id") ?: "",
                sinceRevision = since,
                clientLastSyncRevision = last,
                mutations = muts
            )
        }
    }
}

data class SyncTombstoneDTO(
    val entityName: String,
    val entityId: UUID,
    val deletedAt: String
) {
    companion object {
        fun fromJson(obj: JSONObject): SyncTombstoneDTO = SyncTombstoneDTO(
            entityName = obj.optStringDual("entityName", "entity_name") ?: "",
            entityId = obj.optUuidDual("entityId", "entity_id") ?: UUID.randomUUID(),
            deletedAt = obj.optStringDual("deletedAt", "deleted_at") ?: ""
        )
    }
}

data class SyncDeltasContainerDTO(
    val financialProfiles: List<FinancialProfile>? = null,
    val bankAccounts: List<BankAccount>? = null,
    val creditCards: List<CreditCard>? = null,
    val creditCardInvoices: List<CreditCardInvoice>? = null,
    val categories: List<CategoryItem>? = null,
    val financialTransactions: List<FinancialTransaction>? = null,
    val investmentItems: List<InvestmentItem>? = null,
    val debtItems: List<DebtItem>? = null,
    val creditContracts: List<CreditContract>? = null,
    val amortizationPlans: List<AmortizationPlan>? = null,
    val categoryProvisions: List<CategoryProvision>? = null,
    val categoryQuotaRules: List<CategoryQuotaRule>? = null
) {
    val isEmpty: Boolean
        get() = (financialProfiles.isNullOrEmpty()) &&
            (bankAccounts.isNullOrEmpty()) &&
            (creditCards.isNullOrEmpty()) &&
            (creditCardInvoices.isNullOrEmpty()) &&
            (categories.isNullOrEmpty()) &&
            (financialTransactions.isNullOrEmpty()) &&
            (investmentItems.isNullOrEmpty()) &&
            (debtItems.isNullOrEmpty()) &&
            (creditContracts.isNullOrEmpty()) &&
            (amortizationPlans.isNullOrEmpty()) &&
            (categoryProvisions.isNullOrEmpty()) &&
            (categoryQuotaRules.isNullOrEmpty())

    companion object {
        private inline fun <T> parseList(obj: JSONObject, key: String, mapper: (JSONObject) -> T): List<T>? {
            val arr = obj.optJSONArray(key) ?: return null
            return buildList {
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { runCatching { add(mapper(it)) } }
                }
            }
        }

        fun fromJson(obj: JSONObject): SyncDeltasContainerDTO = SyncDeltasContainerDTO(
            financialProfiles = parseList(obj, "financial_profiles", FinancialProfile::fromJson),
            bankAccounts = parseList(obj, "bank_accounts", BankAccount::fromJson),
            creditCards = parseList(obj, "credit_cards", CreditCard::fromJson),
            creditCardInvoices = parseList(obj, "credit_card_invoices", CreditCardInvoice::fromJson),
            categories = parseList(obj, "categories", CategoryItem::fromJson),
            financialTransactions = parseList(obj, "financial_transactions", FinancialTransaction::fromJson),
            investmentItems = parseList(obj, "investment_items", InvestmentItem::fromJson),
            debtItems = parseList(obj, "debt_items", DebtItem::fromJson),
            creditContracts = parseList(obj, "credit_contracts", CreditContract::fromJson),
            amortizationPlans = parseList(obj, "amortization_plans", AmortizationPlan::fromJson),
            categoryProvisions = parseList(obj, "category_provisions", CategoryProvision::fromJson),
            categoryQuotaRules = parseList(obj, "category_quota_rules", CategoryQuotaRule::fromJson)
        )
    }
}

data class SyncPushPullResponse(
    val latestRevision: Long,
    val hasMore: Boolean? = null,
    val appliedMutationIds: List<UUID> = emptyList(),
    val serverChanges: List<SyncMutationDTO>? = null,
    val deltas: SyncDeltasContainerDTO? = null,
    val tombstones: List<SyncTombstoneDTO>? = null
) {
    val acknowledgedMutationIds: List<UUID> get() = appliedMutationIds

    companion object {
        fun fromJson(obj: JSONObject): SyncPushPullResponse {
            val rev = when {
                obj.has("latest_revision") -> obj.optLong("latest_revision", 0L)
                obj.has("server_current_revision") -> obj.optLong("server_current_revision", 0L)
                else -> 0L
            }
            val ackArr = obj.optJSONArray("applied_mutation_ids") ?: obj.optJSONArray("acknowledged_mutation_ids")
            val ackIds = buildList {
                if (ackArr != null) {
                    for (i in 0 until ackArr.length()) {
                        runCatching { UUID.fromString(ackArr.optString(i)) }.getOrNull()?.let { add(it) }
                    }
                }
            }
            val scArr = obj.optJSONArray("server_changes")
            val serverChanges = scArr?.let { arr ->
                buildList {
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { add(SyncMutationDTO.fromJson(it)) }
                    }
                }
            }
            val tombArr = obj.optJSONArray("tombstones")
            val tombstones = tombArr?.let { arr ->
                buildList {
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { add(SyncTombstoneDTO.fromJson(it)) }
                    }
                }
            }
            val deltasObj = obj.optJSONObject("deltas")?.let { SyncDeltasContainerDTO.fromJson(it) }
            val hasMore = if (obj.has("has_more")) obj.optBoolean("has_more", false) else null
            return SyncPushPullResponse(
                latestRevision = rev,
                hasMore = hasMore,
                appliedMutationIds = ackIds,
                serverChanges = serverChanges,
                deltas = deltasObj,
                tombstones = tombstones
            )
        }
    }
}
