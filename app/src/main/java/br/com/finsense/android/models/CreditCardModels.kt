package br.com.finsense.android.models

import br.com.finsense.android.models.JsonUtils.formatIsoUtc
import br.com.finsense.android.models.JsonUtils.optBoolDual
import br.com.finsense.android.models.JsonUtils.optDateMillisDual
import br.com.finsense.android.models.JsonUtils.optDoubleDual
import br.com.finsense.android.models.JsonUtils.optIntDual
import br.com.finsense.android.models.JsonUtils.optStringDual
import br.com.finsense.android.models.JsonUtils.optUuidDual
import br.com.finsense.android.models.JsonUtils.putIfNotNull
import org.json.JSONObject
import java.util.UUID
import kotlin.math.max

enum class CreditCardBrand(val rawValue: String, val shortBadge: String) {
    MASTERCARD("Mastercard", "Master"),
    VISA("Visa", "Visa"),
    ELO("Elo", "Elo"),
    AMEX("American Express", "Amex"),
    HIPERCARD("Hipercard", "Hiper"),
    OTHER("Outra", "Cartão");

    companion object {
        fun fromRaw(raw: String?): CreditCardBrand = entries.firstOrNull {
            it.rawValue.equals(raw, ignoreCase = true)
        } ?: MASTERCARD
    }
}

data class CreditCard(
    val id: UUID = UUID.randomUUID(),
    val name: String,
    val totalLimit: Double,
    val closingDay: Int = 25,
    val bestPurchaseDay: Int = if (closingDay.coerceIn(1, 31) >= 31) 1 else closingDay.coerceIn(1, 31) + 1,
    val dueDay: Int = 5,
    val defaultPaymentAccountId: UUID? = null,
    val brand: CreditCardBrand = CreditCardBrand.MASTERCARD,
    val bankPresetId: String? = null,
    val customImagePath: String? = null,
    val iconSymbol: String = "creditcard.fill",
    val colorHex: String = "#820AD1",
    val lastFourDigits: String = "",
    val isArchived: Boolean = false,
    val archivedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis()
) {
    val cleanTotalLimit: Double get() = max(0.0, totalLimit)
    val cleanClosingDay: Int get() = closingDay.coerceIn(1, 31)
    val cleanBestPurchaseDay: Int get() = bestPurchaseDay.coerceIn(1, 31)
    val cleanDueDay: Int get() = dueDay.coerceIn(1, 31)

    fun toJson(snakeCase: Boolean = false): JSONObject {
        val obj = JSONObject().apply {
            put("id", id.toString())
            put("name", name)
            put("totalLimit", cleanTotalLimit)
            put("closingDay", cleanClosingDay)
            put("bestPurchaseDay", cleanBestPurchaseDay)
            put("dueDay", cleanDueDay)
            putIfNotNull("defaultPaymentAccountId", defaultPaymentAccountId?.toString())
            put("brand", brand.rawValue)
            putIfNotNull("bankPresetId", bankPresetId)
            putIfNotNull("customImagePath", customImagePath)
            put("iconSymbol", iconSymbol)
            put("colorHex", colorHex)
            put("lastFourDigits", lastFourDigits)
            put("isArchived", isArchived)
            archivedAt?.let { put("archivedAt", formatIsoUtc(it)) }
            put("createdAt", formatIsoUtc(createdAt))
        }
        return if (snakeCase) JsonUtils.toSnakeCaseJson(obj) as JSONObject else obj
    }

    companion object {
        fun fromJson(obj: JSONObject): CreditCard {
            val closing = (obj.optIntDual("closingDay", "closing_day") ?: 25).coerceIn(1, 31)
            val suggestedBest = if (closing >= 31) 1 else closing + 1
            return CreditCard(
                id = obj.optUuidDual("id", "id") ?: UUID.randomUUID(),
                name = obj.optStringDual("name", "name") ?: "",
                totalLimit = max(0.0, obj.optDoubleDual("totalLimit", "total_limit") ?: 0.0),
                closingDay = closing,
                bestPurchaseDay = (obj.optIntDual("bestPurchaseDay", "best_purchase_day") ?: suggestedBest).coerceIn(1, 31),
                dueDay = (obj.optIntDual("dueDay", "due_day") ?: 5).coerceIn(1, 31),
                defaultPaymentAccountId = obj.optUuidDual("defaultPaymentAccountId", "default_payment_account_id"),
                brand = CreditCardBrand.fromRaw(obj.optStringDual("brand", "brand")),
                bankPresetId = obj.optStringDual("bankPresetId", "bank_preset_id"),
                customImagePath = obj.optStringDual("customImagePath", "custom_image_path"),
                iconSymbol = obj.optStringDual("iconSymbol", "icon_symbol") ?: "creditcard.fill",
                colorHex = obj.optStringDual("colorHex", "color_hex") ?: "#820AD1",
                lastFourDigits = obj.optStringDual("lastFourDigits", "last_four_digits") ?: "",
                isArchived = obj.optBooleanDual("isArchived", "is_archived") ?: false,
                archivedAt = obj.optDateMillisDual("archivedAt", "archived_at"),
                createdAt = obj.optDateMillisDual("createdAt", "created_at") ?: System.currentTimeMillis()
            )
        }
    }
}

enum class CreditCardInvoiceStatus(val rawValue: String, val colorHex: String) {
    OPEN("Aberta", "#0284C7"),
    CLOSED("Fechada", "#F59E0B"),
    PAID("Paga", "#10B981");

    companion object {
        fun fromRaw(raw: String?): CreditCardInvoiceStatus = entries.firstOrNull { it.rawValue == raw } ?: OPEN
    }
}

data class CreditCardInvoice(
    val id: UUID = UUID.randomUUID(),
    val creditCardId: UUID,
    val year: Int,
    val month: Int,
    val closingDate: Long,
    val dueDate: Long,
    val isPaid: Boolean = false,
    val paidAmount: Double? = null,
    val paidDate: Long? = null,
    val paidFromAccountId: UUID? = null,
    val paymentTransactionId: UUID? = null,
    val createdAt: Long = System.currentTimeMillis()
) {
    val cleanMonth: Int get() = month.coerceIn(1, 12)
    val yearMonthKey: Int get() = year * 100 + cleanMonth

    fun toJson(snakeCase: Boolean = false): JSONObject {
        val obj = JSONObject().apply {
            put("id", id.toString())
            put("creditCardId", creditCardId.toString())
            put("year", year)
            put("month", cleanMonth)
            put("closingDate", formatIsoUtc(closingDate))
            put("dueDate", formatIsoUtc(dueDate))
            put("isPaid", isPaid)
            putIfNotNull("paidAmount", paidAmount)
            if (paidDate != null) put("paidDate", formatIsoUtc(paidDate))
            putIfNotNull("paidFromAccountId", paidFromAccountId?.toString())
            putIfNotNull("paymentTransactionId", paymentTransactionId?.toString())
            put("createdAt", formatIsoUtc(createdAt))
        }
        return if (snakeCase) JsonUtils.toSnakeCaseJson(obj) as JSONObject else obj
    }

    companion object {
        fun fromJson(obj: JSONObject): CreditCardInvoice = CreditCardInvoice(
            id = obj.optUuidDual("id", "id") ?: UUID.randomUUID(),
            creditCardId = obj.optUuidDual("creditCardId", "credit_card_id") ?: UUID.randomUUID(),
            year = obj.optIntDual("year", "year") ?: 2026,
            month = (obj.optIntDual("month", "month") ?: 1).coerceIn(1, 12),
            closingDate = obj.optDateMillisDual("closingDate", "closing_date") ?: System.currentTimeMillis(),
            dueDate = obj.optDateMillisDual("dueDate", "due_date") ?: System.currentTimeMillis(),
            isPaid = obj.optBoolDual("isPaid", "is_paid") ?: false,
            paidAmount = obj.optDoubleDual("paidAmount", "paid_amount"),
            paidDate = obj.optDateMillisDual("paidDate", "paid_date"),
            paidFromAccountId = obj.optUuidDual("paidFromAccountId", "paid_from_account_id"),
            paymentTransactionId = obj.optUuidDual("paymentTransactionId", "payment_transaction_id"),
            createdAt = obj.optDateMillisDual("createdAt", "created_at") ?: System.currentTimeMillis()
        )
    }
}

data class CreditCardInvoiceSummary(
    val id: UUID,
    val creditCardId: UUID,
    val year: Int,
    val month: Int,
    val yearMonthKey: Int,
    val closingDate: Long,
    val dueDate: Long,
    val totalAmount: Double,
    val status: CreditCardInvoiceStatus,
    val isPaid: Boolean,
    val paidAmount: Double?,
    val paidDate: Long?,
    val paidFromAccountId: UUID?,
    val invoiceRecordId: UUID?,
    val transactions: List<FinancialTransaction>
)
