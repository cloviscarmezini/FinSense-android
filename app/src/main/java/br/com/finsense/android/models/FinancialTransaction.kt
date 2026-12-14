package br.com.finsense.android.models

import br.com.finsense.android.designsystem.AppFormatters
import br.com.finsense.android.models.JsonUtils.formatIsoUtc
import br.com.finsense.android.models.JsonUtils.optBoolDual
import br.com.finsense.android.models.JsonUtils.optDateMillisDual
import br.com.finsense.android.models.JsonUtils.optDoubleDual
import br.com.finsense.android.models.JsonUtils.optIntDual
import br.com.finsense.android.models.JsonUtils.optStringDual
import br.com.finsense.android.models.JsonUtils.optUuidDual
import br.com.finsense.android.models.JsonUtils.putIfNotNull
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max

enum class TransactionRecurrenceMode(val rawValue: String, val title: String) {
    SINGLE("single", "Único"),
    INSTALLMENT("installment", "Parcelado"),
    REPEATED("repeated", "Repetido"),
    RECURRING("recurring", "Recorrente");

    companion object {
        fun fromRaw(raw: String?): TransactionRecurrenceMode =
            entries.firstOrNull { it.rawValue == raw } ?: SINGLE

        fun availableModes(type: TransactionType): List<TransactionRecurrenceMode> =
            when (type) {
                TransactionType.EXPENSE -> listOf(SINGLE, INSTALLMENT, REPEATED, RECURRING)
                TransactionType.INCOME -> listOf(SINGLE, REPEATED, RECURRING)
            }
    }
}

enum class RecurrenceFrequency(
    val rawValue: String,
    val title: String,
    val shortTitle: String,
    val defaultInitialHorizonCount: Int
) {
    WEEKLY("weekly", "Semanal", "Semanal", 104),
    BIWEEKLY("biweekly", "Quinzenal", "Quinzenal", 78),
    MONTHLY("monthly", "Mensal (Ex: Assinaturas, Água, Luz)", "Mensal", 60),
    BIMONTHLY("bimonthly", "Bimestral", "Bimestral", 36),
    QUARTERLY("quarterly", "Trimestral", "Trimestral", 28),
    SEMIANNUAL("semiannual", "Semestral", "Semestral", 20),
    ANNUAL("annual", "Anual", "Anual", 15);

    fun nextDate(baseMillis: Long, occurrenceIndex: Int, zone: ZoneId = ZoneId.systemDefault()): Long {
        if (occurrenceIndex <= 0) return baseMillis
        val zdt = Instant.ofEpochMilli(baseMillis).atZone(zone)
        val shifted = when (this) {
            WEEKLY -> zdt.plusDays(7L * occurrenceIndex)
            BIWEEKLY -> zdt.plusDays(14L * occurrenceIndex)
            MONTHLY -> zdt.plusMonths(occurrenceIndex.toLong())
            BIMONTHLY -> zdt.plusMonths(2L * occurrenceIndex)
            QUARTERLY -> zdt.plusMonths(3L * occurrenceIndex)
            SEMIANNUAL -> zdt.plusMonths(6L * occurrenceIndex)
            ANNUAL -> zdt.plusYears(occurrenceIndex.toLong())
        }
        return shifted.toInstant().toEpochMilli()
    }

    companion object {
        fun fromRaw(raw: String?): RecurrenceFrequency? =
            entries.firstOrNull { it.rawValue == raw }
    }
}

enum class TransactionOrigin(val rawValue: String) {
    STANDARD("standard"),
    FINANCING_AMORTIZATION("financingAmortization"),
    LOAN_AMORTIZATION("loanAmortization"),
    LOAN_PAYOFF("loanPayoff"),
    CONTRACT_SETTLEMENT("contractSettlement"),
    PLANNED_AMORTIZATION("plannedAmortization"),
    INVESTMENT_DEPOSIT("investmentDeposit"),
    INVESTMENT_REDEMPTION("investmentRedemption"),
    DEBT_PAYMENT("debtPayment"),
    QUOTA_ALLOCATION("quotaAllocation"),
    INTERNAL_TRANSFER("internalTransfer"),
    CREDIT_CARD_INVOICE_PAYMENT("creditCardInvoicePayment"),
    REIMBURSEMENT_RECEIPT("reimbursementReceipt"),
    PROFILE_TRANSFER("profileTransfer");

    companion object {
        fun fromRaw(raw: String?): TransactionOrigin? =
            entries.firstOrNull { it.rawValue == raw }
    }
}

enum class SeriesEditScope(val title: String) {
    ONLY_THIS("Somente nesta transação"),
    THIS_AND_FUTURE("Da transação atual e todas no futuro"),
    ALL_IN_SERIES("Alterar em todas as parcelas / ocorrências")
}

enum class SeriesDeleteScope(val title: String) {
    ALL_IN_SERIES("Remover todas"),
    ONLY_THIS("Remover somente esta"),
    THIS_AND_PENDING("Remover esta e as pendentes")
}

data class FinancialTransaction(
    val id: UUID = UUID.randomUUID(),
    val name: String,
    val details: String = "",
    val amount: Double,
    val date: Long,
    val type: TransactionType,
    val isPaid: Boolean = true,
    val categoryId: UUID,
    val accountId: UUID,
    val attachmentPath: String? = null,
    val attachmentName: String? = null,
    val ignoreInConsolidated: Boolean = false,
    val recurrenceMode: TransactionRecurrenceMode = TransactionRecurrenceMode.SINGLE,
    val recurrenceFrequency: RecurrenceFrequency? = null,
    val isCanceledRecurringSeries: Boolean? = null,
    val seriesGroupId: UUID? = null,
    val installmentIndex: Int? = null,
    val installmentTotal: Int? = null,
    val rawStatementLine: String? = null,
    val statementOccurrenceIndex: Int = 1,
    val linkedContractId: UUID? = null,
    val linkedInvestmentId: UUID? = null,
    val linkedDebtId: UUID? = null,
    val linkedQuotaId: UUID? = null,
    val linkedQuotaUnits: Int? = null,
    val linkedQuotaYearMonthKey: Int? = null,
    val transactionOrigin: TransactionOrigin? = null,
    val linkedEntityID: UUID? = linkedContractId ?: linkedInvestmentId ?: linkedDebtId ?: linkedQuotaId ?: null,
    val baseInstallmentRegisteredAmount: Double? = null,
    val projectedInstallmentCorrectionAmount: Double? = null,
    val confirmedRealInterestCorrectionAmount: Double? = null,
    val creditCardId: UUID? = null,
    val creditCardInvoiceYearMonthKey: Int? = null,
    val creditCardInvoiceId: UUID? = null,
    val needsReview: Boolean? = null,
    val sourceApp: String? = null,
    val isReimbursable: Boolean? = null,
    val reimbursableDebtor: String? = null,
    val reimbursableAmount: Double? = null,
    val reimbursementExpectedDate: Long? = null,
    val reimbursementReceivedAmount: Double? = null,
    val isReimbursementSettled: Boolean? = null,
    val linkedReimbursementTransactionId: UUID? = null,
    val currencyCode: String? = null,
    val exchangeRateToBRL: Double? = null,
    val profileId: UUID? = null,
    val targetProfileId: UUID? = null,
    val linkedProfileTransactionId: UUID? = null,
    val createdAt: Long = System.currentTimeMillis()
) {
    val cleanAmount: Double get() = abs(amount)

    val isCreditCardInvoicePayment: BoolBoxValue get() = BoolBoxValue(transactionOrigin == TransactionOrigin.CREDIT_CARD_INVOICE_PAYMENT)
    val isCardInvoicePayment: Boolean get() = transactionOrigin == TransactionOrigin.CREDIT_CARD_INVOICE_PAYMENT
    val isCreditCardExpense: Boolean get() = creditCardId != null && !isCardInvoicePayment

    val resolvedLinkedEntityID: UUID?
        get() = linkedEntityID ?: linkedContractId ?: linkedInvestmentId ?: linkedDebtId ?: linkedQuotaId ?: creditCardInvoiceId

    val effectiveOrigin: TransactionOrigin
        get() {
            transactionOrigin?.let { return it }
            if (linkedDebtId != null) return TransactionOrigin.DEBT_PAYMENT
            if (linkedInvestmentId != null) {
                return if (type == TransactionType.INCOME) TransactionOrigin.INVESTMENT_REDEMPTION else TransactionOrigin.INVESTMENT_DEPOSIT
            }
            if (linkedContractId != null && installmentIndex == null) {
                return if (name.contains("quitação", ignoreCase = true) || name.contains("quitacao", ignoreCase = true)) {
                    TransactionOrigin.CONTRACT_SETTLEMENT
                } else {
                    TransactionOrigin.FINANCING_AMORTIZATION
                }
            }
            if (linkedQuotaId != null) return TransactionOrigin.QUOTA_ALLOCATION
            return TransactionOrigin.STANDARD
        }

    val signedAmount: Double get() = if (type == TransactionType.INCOME) cleanAmount else -cleanAmount

    val installmentBadge: String?
        get() {
            if (recurrenceMode == TransactionRecurrenceMode.RECURRING) return null
            val idx = installmentIndex
            val total = installmentTotal
            return if (idx != null && total != null && total > 1) "$idx/$total" else null
        }

    val isPartOfSeries: Boolean
        get() = seriesGroupId != null || recurrenceMode != TransactionRecurrenceMode.SINGLE

    val isExtraordinaryIncome: Boolean
        get() {
            if (type != TransactionType.INCOME) return false
            val text = AppFormatters.foldDiacriticsLower("$name $details ${rawStatementLine ?: ""}")
            val keywords = listOf(
                "13", "decimo terceiro", "bonus", "plr",
                "participacao nos lucros", "restituicao", "rescisao",
                "extraordinari", "heranca", "premio", "premiacao"
            )
            return keywords.any { text.contains(it) }
        }

    val isFixedExpense: Boolean
        get() {
            if (type != TransactionType.EXPENSE) return false
            if (recurrenceMode == TransactionRecurrenceMode.RECURRING) return true
            if (linkedContractId != null) return true
            val text = AppFormatters.foldDiacriticsLower("$name $details")
            val keywords = listOf("fixa", "fixo", "recorrente", "assinatura", "aluguel", "condominio", "plano", "mensalidade", "prestacao", "parcela")
            return keywords.any { text.contains(it) }
        }

    val isVariableExpense: Boolean
        get() = type == TransactionType.EXPENSE && !isFixedExpense

    fun toJson(snakeCase: Boolean = false): JSONObject {
        val obj = JSONObject().apply {
            put("id", id.toString())
            put("name", name)
            put("details", details)
            put("amount", cleanAmount)
            put("date", formatIsoUtc(date))
            put("type", type.rawValue)
            put("isPaid", isPaid)
            put("categoryId", categoryId.toString())
            put("accountId", accountId.toString())
            putIfNotNull("attachmentPath", attachmentPath)
            putIfNotNull("attachmentName", attachmentName)
            put("ignoreInConsolidated", ignoreInConsolidated)
            put("recurrenceMode", recurrenceMode.rawValue)
            putIfNotNull("recurrenceFrequency", recurrenceFrequency?.rawValue)
            putIfNotNull("isCanceledRecurringSeries", isCanceledRecurringSeries)
            putIfNotNull("seriesGroupId", seriesGroupId?.toString())
            putIfNotNull("installmentIndex", installmentIndex)
            putIfNotNull("installmentTotal", installmentTotal)
            putIfNotNull("rawStatementLine", rawStatementLine)
            put("statementOccurrenceIndex", statementOccurrenceIndex)
            putIfNotNull("linkedContractId", linkedContractId?.toString())
            putIfNotNull("linkedInvestmentId", linkedInvestmentId?.toString())
            putIfNotNull("linkedDebtId", linkedDebtId?.toString())
            putIfNotNull("linkedQuotaId", linkedQuotaId?.toString())
            putIfNotNull("linkedQuotaUnits", linkedQuotaUnits)
            putIfNotNull("linkedQuotaYearMonthKey", linkedQuotaYearMonthKey)
            putIfNotNull("transactionOrigin", transactionOrigin?.rawValue)
            putIfNotNull("linkedEntityID", resolvedLinkedEntityID?.toString())
            putIfNotNull("baseInstallmentRegisteredAmount", baseInstallmentRegisteredAmount?.let { abs(it) })
            putIfNotNull("projectedInstallmentCorrectionAmount", projectedInstallmentCorrectionAmount)
            putIfNotNull("confirmedRealInterestCorrectionAmount", confirmedRealInterestCorrectionAmount)
            putIfNotNull("creditCardId", creditCardId?.toString())
            putIfNotNull("creditCardInvoiceYearMonthKey", creditCardInvoiceYearMonthKey)
            putIfNotNull("creditCardInvoiceId", creditCardInvoiceId?.toString())
            putIfNotNull("needsReview", needsReview)
            putIfNotNull("sourceApp", sourceApp)
            putIfNotNull("isReimbursable", isReimbursable)
            putIfNotNull("reimbursableDebtor", reimbursableDebtor)
            putIfNotNull("reimbursableAmount", reimbursableAmount)
            if (reimbursementExpectedDate != null) put("reimbursementExpectedDate", formatIsoUtc(reimbursementExpectedDate))
            putIfNotNull("reimbursementReceivedAmount", reimbursementReceivedAmount)
            putIfNotNull("isReimbursementSettled", isReimbursementSettled)
            putIfNotNull("linkedReimbursementTransactionId", linkedReimbursementTransactionId?.toString())
            putIfNotNull("currencyCode", currencyCode)
            putIfNotNull("exchangeRateToBRL", exchangeRateToBRL)
            putIfNotNull("profileId", profileId?.toString())
            putIfNotNull("targetProfileId", targetProfileId?.toString())
            putIfNotNull("linkedProfileTransactionId", linkedProfileTransactionId?.toString())
            put("createdAt", formatIsoUtc(createdAt))
        }
        return if (snakeCase) JsonUtils.toSnakeCaseJson(obj) as JSONObject else obj
    }

    companion object {
        private fun UUID?.nilOrFalse(fallback: Boolean): Boolean = this != null || fallback

        fun fromJson(obj: JSONObject): FinancialTransaction {
            val lContract = obj.optUuidDual("linkedContractId", "linked_contract_id")
            val lInv = obj.optUuidDual("linkedInvestmentId", "linked_investment_id")
            val lDebt = obj.optUuidDual("linkedDebtId", "linked_debt_id")
            val lQuota = obj.optUuidDual("linkedQuotaId", "linked_quota_id")
            val ccInvId = obj.optUuidDual("creditCardInvoiceId", "credit_card_invoice_id")
            val explicitEntity = obj.optUuidDual("linkedEntityID", "linked_entity_id")
            return FinancialTransaction(
                id = obj.optUuidDual("id", "id") ?: UUID.randomUUID(),
                name = obj.optStringDual("name", "name") ?: "",
                details = obj.optStringDual("details", "details") ?: "",
                amount = abs(obj.optDoubleDual("amount", "amount") ?: 0.0),
                date = obj.optDateMillisDual("date", "date") ?: System.currentTimeMillis(),
                type = TransactionType.fromRaw(obj.optStringDual("type", "type")),
                isPaid = obj.optBoolDual("isPaid", "is_paid") ?: true,
                categoryId = obj.optUuidDual("categoryId", "category_id") ?: UUID.randomUUID(),
                accountId = obj.optUuidDual("accountId", "account_id") ?: UUID.randomUUID(),
                attachmentPath = obj.optStringDual("attachmentPath", "attachment_path"),
                attachmentName = obj.optStringDual("attachmentName", "attachment_name"),
                ignoreInConsolidated = obj.optBoolDual("ignoreInConsolidated", "ignore_in_consolidated") ?: false,
                recurrenceMode = TransactionRecurrenceMode.fromRaw(obj.optStringDual("recurrenceMode", "recurrence_mode")),
                recurrenceFrequency = RecurrenceFrequency.fromRaw(obj.optStringDual("recurrenceFrequency", "recurrence_frequency")),
                isCanceledRecurringSeries = obj.optBoolDual("isCanceledRecurringSeries", "is_canceled_recurring_series"),
                seriesGroupId = obj.optUuidDual("seriesGroupId", "series_group_id"),
                installmentIndex = obj.optIntDual("installmentIndex", "installment_index"),
                installmentTotal = obj.optIntDual("installmentTotal", "installment_total"),
                rawStatementLine = obj.optStringDual("rawStatementLine", "raw_statement_line"),
                statementOccurrenceIndex = obj.optIntDual("statementOccurrenceIndex", "statement_occurrence_index") ?: 1,
                linkedContractId = lContract,
                linkedInvestmentId = lInv,
                linkedDebtId = lDebt,
                linkedQuotaId = lQuota,
                linkedQuotaUnits = obj.optIntDual("linkedQuotaUnits", "linked_quota_units"),
                linkedQuotaYearMonthKey = obj.optIntDual("linkedQuotaYearMonthKey", "linked_quota_year_month_key"),
                transactionOrigin = TransactionOrigin.fromRaw(obj.optStringDual("transactionOrigin", "transaction_origin")),
                linkedEntityID = explicitEntity ?: lContract ?: lInv ?: lDebt ?: lQuota ?: ccInvId,
                baseInstallmentRegisteredAmount = obj.optDoubleDual("baseInstallmentRegisteredAmount", "base_installment_registered_amount")?.let { abs(it) },
                projectedInstallmentCorrectionAmount = obj.optDoubleDual("projectedInstallmentCorrectionAmount", "projected_installment_correction_amount"),
                confirmedRealInterestCorrectionAmount = obj.optDoubleDual("confirmedRealInterestCorrectionAmount", "confirmed_real_interest_correction_amount"),
                creditCardId = obj.optUuidDual("creditCardId", "credit_card_id"),
                creditCardInvoiceYearMonthKey = obj.optIntDual("creditCardInvoiceYearMonthKey", "credit_card_invoice_year_month_key"),
                creditCardInvoiceId = ccInvId,
                needsReview = obj.optBoolDual("needsReview", "needs_review"),
                sourceApp = obj.optStringDual("sourceApp", "source_app"),
                isReimbursable = obj.optBoolDual("isReimbursable", "is_reimbursable"),
                reimbursableDebtor = obj.optStringDual("reimbursableDebtor", "reimbursable_debtor"),
                reimbursableAmount = obj.optDoubleDual("reimbursableAmount", "reimbursable_amount"),
                reimbursementExpectedDate = obj.optDateMillisDual("reimbursementExpectedDate", "reimbursement_expected_date"),
                reimbursementReceivedAmount = obj.optDoubleDual("reimbursementReceivedAmount", "reimbursement_received_amount"),
                isReimbursementSettled = obj.optBoolDual("isReimbursementSettled", "is_reimbursement_settled"),
                linkedReimbursementTransactionId = obj.optUuidDual("linkedReimbursementTransactionId", "linked_reimbursement_transaction_id"),
                currencyCode = obj.optStringDual("currencyCode", "currency_code"),
                exchangeRateToBRL = obj.optDoubleDual("exchangeRateToBRL", "exchange_rate_to_brl"),
                profileId = obj.optUuidDual("profileId", "profile_id"),
                targetProfileId = obj.optUuidDual("targetProfileId", "target_profile_id"),
                linkedProfileTransactionId = obj.optUuidDual("linkedProfileTransactionId", "linked_profile_transaction_id"),
                createdAt = obj.optDateMillisDual("createdAt", "created_at") ?: System.currentTimeMillis()
            )
        }
    }
}

@JvmInline
value class BoolBoxValue(val raw: Boolean)

data class DailyCashFlowPoint(
    val day: Int,
    val date: Long,
    val openingBalance: Double,
    val dayIncome: Double,
    val dayExpense: Double,
    val closingBalance: Double
) {
    val isNegative: Boolean get() = closingBalance < -0.005
}

enum class IntraMonthAlertLevel(val rawValue: String) {
    NONE("none"),
    POSSIBLE_RISK("possibleRisk"),
    CONFIRMED_DEFICIT("confirmedDeficit")
}

data class IntraMonthDeficitOccasion(
    val transactionId: UUID,
    val date: Long,
    val day: Int,
    val month: Int,
    val deficitAmount: Double,
    val resultingBalance: Double,
    val isRecoveredLater: Boolean,
    val recoveredDate: Long?,
    val isResolvedByToday: Boolean
) {
    val dayMonthLabel: String get() = String.format("%02d/%02d", day, month)
}

data class IntraMonthCashFlowAnalysis(
    val monthStart: Long,
    val monthEnd: Long,
    val openingBalance: Double,
    val closingBalance: Double,
    val currentMonthProvisionsTotal: Double = 0.0,
    val closingBalanceWithProvisions: Double = closingBalance - currentMonthProvisionsTotal,
    val minimumBalance: Double,
    val minimumBalanceDate: Long?,
    val minimumBalanceDay: Int?,
    val alertLevel: IntraMonthAlertLevel,
    val hasIntraMonthDeficit: Boolean,
    val isTemporaryTrough: Boolean,
    val riskStartDay: Int?,
    val riskEndDay: Int?,
    val cutoffTransactionId: UUID?,
    val recoveryTransactionId: UUID?,
    val cutoffTransactionIds: Set<UUID> = emptySet(),
    val deepeningDeficitTransactionIds: Set<UUID> = emptySet(),
    val recoveryTransactionIds: Set<UUID> = emptySet(),
    val deficitZoneTransactionIds: Set<UUID> = emptySet(),
    val deficitOccasions: List<IntraMonthDeficitOccasion> = emptyList(),
    val alertableOccasions: List<IntraMonthDeficitOccasion> = emptyList(),
    val runningBalanceByTransactionId: Map<UUID, Double> = emptyMap(),
    val dailyPoints: List<DailyCashFlowPoint> = emptyList()
) {
    val shortfallAmount: Double
        get() = when {
            alertableOccasions.isNotEmpty() -> max(0.0, alertableOccasions.sumOf { it.deficitAmount })
            alertLevel == IntraMonthAlertLevel.POSSIBLE_RISK -> max(0.0, -closingBalanceWithProvisions)
            else -> max(0.0, -minimumBalance)
        }

    val alertSummaryText: String?
        get() = when (alertLevel) {
            IntraMonthAlertLevel.NONE -> null
            IntraMonthAlertLevel.POSSIBLE_RISK -> {
                val missingStr = AppFormatters.currency(max(0.0, -closingBalanceWithProvisions))
                "Possibilidade de caixa negativo (até $missingStr c/ previsões)"
            }
            IntraMonthAlertLevel.CONFIRMED_DEFICIT -> {
                if (alertableOccasions.isEmpty()) {
                    val missingStr = AppFormatters.currency(max(0.0, -minimumBalance))
                    if (riskStartDay != null && riskEndDay != null) {
                        if (riskStartDay == riskEndDay) {
                            "Faltarão $missingStr no dia $riskStartDay"
                        } else {
                            "Faltarão $missingStr entre os dias $riskStartDay e $riskEndDay"
                        }
                    } else {
                        "Faltarão $missingStr durante o mês"
                    }
                } else {
                    val parts = alertableOccasions.map { occ ->
                        "${AppFormatters.currency(occ.deficitAmount)} no dia ${occ.dayMonthLabel}"
                    }
                    when (parts.size) {
                        1 -> "Faltarão ${parts[0]}"
                        2 -> "Faltarão ${parts[0]} e ${parts[1]}"
                        else -> {
                            val head = parts.dropLast(1).joinToString(", ")
                            "Faltarão $head e ${parts.last()}"
                        }
                    }
                }
            }
        }
}
