package br.com.finsense.android.models

import br.com.finsense.android.models.JsonUtils.formatIsoUtc
import br.com.finsense.android.models.JsonUtils.optBigDecimalDual
import br.com.finsense.android.models.JsonUtils.optBoolDual
import br.com.finsense.android.models.JsonUtils.optDateMillisDual
import br.com.finsense.android.models.JsonUtils.optDoubleDual
import br.com.finsense.android.models.JsonUtils.optIntDual
import br.com.finsense.android.models.JsonUtils.optStringDual
import br.com.finsense.android.models.JsonUtils.optUuidDual
import br.com.finsense.android.models.JsonUtils.putIfNotNull
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow

enum class CreditContractKind(val rawValue: String, val title: String) {
    LOAN("loan", "Empréstimo"),
    FINANCING("financing", "Financiamento");

    companion object {
        fun fromRaw(raw: String?): CreditContractKind = entries.firstOrNull { it.rawValue == raw } ?: LOAN
    }
}

enum class LoanSubtype(val rawValue: String) {
    CONSIGNADO("Consignado"),
    PESSOAL("Pessoal"),
    FGTS("Antecipação FGTS"),
    EMPRESARIAL("Empresarial"),
    REFINANCIAMENTO("Refinanciamento"),
    OUTROS("Outros");

    companion object {
        fun fromRaw(raw: String?): LoanSubtype = entries.firstOrNull { it.rawValue == raw } ?: CONSIGNADO
    }
}

enum class FinancingSubtype(val rawValue: String) {
    IMOVEL("Imóvel"),
    CARRO("Carro");

    companion object {
        fun fromRaw(raw: String?): FinancingSubtype = entries.firstOrNull { it.rawValue == raw } ?: IMOVEL
    }
}

enum class AmortizationSystem(val rawValue: String, val shortTitle: String) {
    PRICE("PRICE (Parcelas Fixas)", "PRICE"),
    SAC("SAC (Amortização Constante)", "SAC");

    companion object {
        fun fromRaw(raw: String?): AmortizationSystem = entries.firstOrNull {
            it.rawValue == raw || it.shortTitle.equals(raw, ignoreCase = true)
        } ?: PRICE
    }
}

enum class AmortizationRecalculationMode(val rawValue: String, val shortTitle: String) {
    REDUCE_TERM("Reduzir Prazo (Quantidade de Parcelas)", "Reduzir Prazo"),
    REDUCE_INSTALLMENT("Reduzir Valor da Parcela", "Reduzir Parcela");

    companion object {
        fun fromRaw(raw: String?): AmortizationRecalculationMode = entries.firstOrNull {
            it.rawValue == raw || it.shortTitle == raw
        } ?: REDUCE_TERM
    }
}

enum class AmortizationFundingSource(val rawValue: String) {
    CASH("Recursos Próprios (Dinheiro)"),
    FGTS("FGTS");

    companion object {
        fun fromRaw(raw: String?): AmortizationFundingSource = entries.firstOrNull { it.rawValue == raw } ?: CASH
    }
}

enum class PlannedAmortizationStatus(val rawValue: String) {
    PENDING("Pendente"),
    EXECUTED("Confirmado / Pago"),
    EXPIRED("Expirado"),
    SKIPPED("Descartado");

    companion object {
        fun fromRaw(raw: String?): PlannedAmortizationStatus = entries.firstOrNull { it.rawValue == raw } ?: PENDING
    }
}

enum class AmortizationPlanGenerationMode(val rawValue: String) {
    MANUAL("Manual"),
    AUTOMATIC("Automático (% da Renda)");

    companion object {
        fun fromRaw(raw: String?): AmortizationPlanGenerationMode = entries.firstOrNull { it.rawValue == raw } ?: MANUAL
    }
}

enum class BudgetProjectionScenario(val rawValue: String, val shortTitle: String, val iconSymbol: String) {
    REAL_BASE("Real (Base)", "Real (Base)", "doc.text.fill"),
    WITH_PLANNING("Com Planejamento", "Com Plano", "sparkles");

    companion object {
        fun fromRaw(raw: String?): BudgetProjectionScenario = entries.firstOrNull { it.rawValue == raw } ?: WITH_PLANNING
    }
}

enum class ProjectedInstallmentStatus(val rawValue: String) {
    ACTIVE("Ativa"),
    PENDING_AMORTIZATION("Amortização Planejada"),
    SHADOWED("Suprimida pelo Plano")
}

enum class FinancingIndexation(val rawValue: String) {
    TR("TR (Taxa Referencial)"),
    IPCA("IPCA"),
    FIXED("Prefixado");

    companion object {
        fun fromRaw(raw: String?): FinancingIndexation = entries.firstOrNull { it.rawValue == raw } ?: TR
    }
}

enum class LoanType(val rawValue: String) {
    PERSONAL("Pessoal"),
    PAYROLL_DEDUCTIBLE("Consignado");

    companion object {
        fun fromRaw(raw: String?): LoanType = entries.firstOrNull { it.rawValue == raw } ?: PERSONAL
    }
}

data class FinancingModel(
    val id: UUID = UUID.randomUUID(),
    val balance: Double,
    val annualNominalInterestRate: Double,
    val amortizationSystem: AmortizationSystem = AmortizationSystem.PRICE,
    val indexationRate: FinancingIndexation = FinancingIndexation.TR,
    val adminFee: Double = 25.0,
    val insuranceFee: Double = 86.27,
    val totalInstallments: Int = 360,
    val remainingInstallments: Int = 332,
    val totalInstallmentAmount: Double = 2658.04,
    val lastBillingDate: Long? = null
) {
    val monthlyNominalRate: Double get() = annualNominalInterestRate / 12.0
    val basePriceInstallment: Double get() = max(0.0, totalInstallmentAmount - adminFee - insuranceFee)

    fun toJson(snakeCase: Boolean = false): JSONObject {
        val obj = JSONObject().apply {
            put("id", id.toString())
            put("balance", balance)
            put("annualNominalInterestRate", annualNominalInterestRate)
            put("amortizationSystem", amortizationSystem.rawValue)
            put("indexationRate", indexationRate.rawValue)
            put("adminFee", adminFee)
            put("insuranceFee", insuranceFee)
            put("totalInstallments", totalInstallments)
            put("remainingInstallments", remainingInstallments)
            put("totalInstallmentAmount", totalInstallmentAmount)
            if (lastBillingDate != null) put("lastBillingDate", formatIsoUtc(lastBillingDate))
        }
        return if (snakeCase) JsonUtils.toSnakeCaseJson(obj) as JSONObject else obj
    }

    companion object {
        fun fromJson(obj: JSONObject): FinancingModel = FinancingModel(
            id = obj.optUuidDual("id", "id") ?: UUID.randomUUID(),
            balance = obj.optDoubleDual("balance", "balance") ?: 0.0,
            annualNominalInterestRate = obj.optDoubleDual("annualNominalInterestRate", "annual_nominal_interest_rate") ?: 0.0,
            amortizationSystem = AmortizationSystem.fromRaw(obj.optStringDual("amortizationSystem", "amortization_system")),
            indexationRate = FinancingIndexation.fromRaw(obj.optStringDual("indexationRate", "indexation_rate")),
            adminFee = obj.optDoubleDual("adminFee", "admin_fee") ?: 25.0,
            insuranceFee = obj.optDoubleDual("insuranceFee", "insurance_fee") ?: 86.27,
            totalInstallments = obj.optIntDual("totalInstallments", "total_installments") ?: 360,
            remainingInstallments = obj.optIntDual("remainingInstallments", "remaining_installments") ?: 332,
            totalInstallmentAmount = obj.optDoubleDual("totalInstallmentAmount", "total_installment_amount") ?: 2658.04,
            lastBillingDate = obj.optDateMillisDual("lastBillingDate", "last_billing_date")
        )
    }
}

data class LoanModel(
    val id: UUID = UUID.randomUUID(),
    val balance: Double,
    val monthlyInterestRate: Double,
    val installmentValue: Double,
    val remainingInstallments: Int,
    val totalInstallments: Int = max(remainingInstallments, 1),
    val loanType: LoanType = LoanType.PERSONAL,
    val startDate: Long? = null,
    val lastBillingDate: Long? = null,
    val notes: String = ""
) {
    fun toJson(snakeCase: Boolean = false): JSONObject {
        val obj = JSONObject().apply {
            put("id", id.toString())
            put("balance", balance)
            put("monthlyInterestRate", monthlyInterestRate)
            put("installmentValue", installmentValue)
            put("remainingInstallments", remainingInstallments)
            put("totalInstallments", totalInstallments)
            put("loanType", loanType.rawValue)
            if (startDate != null) put("startDate", formatIsoUtc(startDate))
            if (lastBillingDate != null) put("lastBillingDate", formatIsoUtc(lastBillingDate))
            put("notes", notes)
        }
        return if (snakeCase) JsonUtils.toSnakeCaseJson(obj) as JSONObject else obj
    }

    companion object {
        fun calculatePresentValue(installment: Double, monthlyRate: Double, remaining: Int): Double {
            if (remaining <= 0 || installment <= 0) return 0.0
            val i = max(0.0, monthlyRate) / 100.0
            if (i <= 0.000001) return installment * remaining.toDouble()
            return installment * (1.0 - (1.0 + i).pow(-remaining.toDouble())) / i
        }

        fun fromJson(obj: JSONObject): LoanModel {
            val rem = obj.optIntDual("remainingInstallments", "remaining_installments") ?: 0
            return LoanModel(
                id = obj.optUuidDual("id", "id") ?: UUID.randomUUID(),
                balance = obj.optDoubleDual("balance", "balance") ?: 0.0,
                monthlyInterestRate = obj.optDoubleDual("monthlyInterestRate", "monthly_interest_rate") ?: 0.0,
                installmentValue = obj.optDoubleDual("installmentValue", "installment_value") ?: 0.0,
                remainingInstallments = rem,
                totalInstallments = max(obj.optIntDual("totalInstallments", "total_installments") ?: rem, 1),
                loanType = LoanType.fromRaw(obj.optStringDual("loanType", "loan_type")),
                startDate = obj.optDateMillisDual("startDate", "start_date"),
                lastBillingDate = obj.optDateMillisDual("lastBillingDate", "last_billing_date"),
                notes = obj.optStringDual("notes", "notes") ?: ""
            )
        }
    }
}

data class AmortizationRecord(
    val id: UUID = UUID.randomUUID(),
    val date: Long = System.currentTimeMillis(),
    val amountPaid: Double,
    val mode: AmortizationRecalculationMode,
    val previousInstallmentAmount: Double,
    val newInstallmentAmount: Double,
    val previousRemainingInstallments: Int,
    val newRemainingInstallments: Int,
    val accountId: UUID,
    val transactionId: UUID? = null,
    val notes: String = "",
    val effectiveAmortization: Double? = null,
    val previousBalance: Double? = null
) {
    fun toJson(snakeCase: Boolean = false): JSONObject {
        val obj = JSONObject().apply {
            put("id", id.toString())
            put("date", formatIsoUtc(date))
            put("amountPaid", amountPaid)
            put("mode", mode.rawValue)
            put("previousInstallmentAmount", previousInstallmentAmount)
            put("newInstallmentAmount", newInstallmentAmount)
            put("previousRemainingInstallments", previousRemainingInstallments)
            put("newRemainingInstallments", newRemainingInstallments)
            put("accountId", accountId.toString())
            putIfNotNull("transactionId", transactionId?.toString())
            put("notes", notes)
            putIfNotNull("effectiveAmortization", effectiveAmortization)
            putIfNotNull("previousBalance", previousBalance)
        }
        return if (snakeCase) JsonUtils.toSnakeCaseJson(obj) as JSONObject else obj
    }

    companion object {
        fun fromJson(obj: JSONObject): AmortizationRecord = AmortizationRecord(
            id = obj.optUuidDual("id", "id") ?: UUID.randomUUID(),
            date = obj.optDateMillisDual("date", "date") ?: System.currentTimeMillis(),
            amountPaid = obj.optDoubleDual("amountPaid", "amount_paid") ?: 0.0,
            mode = AmortizationRecalculationMode.fromRaw(obj.optStringDual("mode", "mode")),
            previousInstallmentAmount = obj.optDoubleDual("previousInstallmentAmount", "previous_installment_amount") ?: 0.0,
            newInstallmentAmount = obj.optDoubleDual("newInstallmentAmount", "new_installment_amount") ?: 0.0,
            previousRemainingInstallments = obj.optIntDual("previousRemainingInstallments", "previous_remaining_installments") ?: 0,
            newRemainingInstallments = obj.optIntDual("newRemainingInstallments", "new_remaining_installments") ?: 0,
            accountId = obj.optUuidDual("accountId", "account_id") ?: UUID.randomUUID(),
            transactionId = obj.optUuidDual("transactionId", "transaction_id"),
            notes = obj.optStringDual("notes", "notes") ?: "",
            effectiveAmortization = obj.optDoubleDual("effectiveAmortization", "effective_amortization"),
            previousBalance = obj.optDoubleDual("previousBalance", "previous_balance")
        )
    }
}

data class ContractInstallmentScheduleItem(
    val installmentNumber: Int,
    val bankDueDate: Long,
    val amount: Double,
    val principalAmount: Double? = null,
    val interestAmount: Double? = null
) {
    val id: Int get() = installmentNumber

    fun toJson(snakeCase: Boolean = false): JSONObject {
        val obj = JSONObject().apply {
            put("installmentNumber", installmentNumber)
            put("bankDueDate", formatIsoUtc(bankDueDate))
            put("amount", abs(amount))
            putIfNotNull("principalAmount", principalAmount?.let { abs(it) })
            putIfNotNull("interestAmount", interestAmount?.let { abs(it) })
        }
        return if (snakeCase) JsonUtils.toSnakeCaseJson(obj) as JSONObject else obj
    }

    companion object {
        fun fromJson(obj: JSONObject): ContractInstallmentScheduleItem = ContractInstallmentScheduleItem(
            installmentNumber = obj.optIntDual("installmentNumber", "installment_number") ?: 1,
            bankDueDate = obj.optDateMillisDual("bankDueDate", "bank_due_date") ?: System.currentTimeMillis(),
            amount = abs(obj.optDoubleDual("amount", "amount") ?: 0.0),
            principalAmount = obj.optDoubleDual("principalAmount", "principal_amount")?.let { abs(it) },
            interestAmount = obj.optDoubleDual("interestAmount", "interest_amount")?.let { abs(it) }
        )
    }
}

data class CreditContract(
    val id: UUID = UUID.randomUUID(),
    val kind: CreditContractKind,
    val name: String,
    val contractNumber: String? = null,
    val loanSubtype: LoanSubtype? = if (kind == CreditContractKind.LOAN) LoanSubtype.CONSIGNADO else null,
    val financingSubtype: FinancingSubtype? = if (kind == CreditContractKind.FINANCING) FinancingSubtype.IMOVEL else null,
    val amortizationSystem: AmortizationSystem = AmortizationSystem.PRICE,
    val totalContractedAmount: Double,
    val outstandingBalance: Double? = null,
    val installmentAmount: Double,
    val billingDay: Int = 1,
    val totalInstallments: Int = 1,
    val originalTotalInstallments: Int? = totalInstallments,
    val monthlyInterestRate: Double = 0.0,
    val startDate: Long? = null,
    val accountId: UUID,
    val categoryId: UUID,
    val pastInstallmentsElapsedAtCreation: Int = 0,
    val extraAmortizedTotal: Double = 0.0,
    val amortizationHistory: List<AmortizationRecord> = emptyList(),
    val isSettled: Boolean = false,
    val settledAmount: Double? = null,
    val settledDate: Long? = null,
    val settledAccountId: UUID? = null,
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val annualNominalInterestRate: Double? = null,
    val indexationRate: FinancingIndexation? = null,
    val adminFee: Double? = null,
    val insuranceFee: Double? = null,
    val baseInstallmentAmount: Double? = null,
    val financingDetails: FinancingModel? = null,
    val loanDetails: LoanModel? = null,
    val bankDueDay: Int? = null,
    val referenceDate: Long? = null,
    val maturityDate: Long? = null,
    val estimatedMonthlyTR: Double? = null,
    val lastFGTSUsageDate: Long? = null,
    val scheduledInstallments: List<ContractInstallmentScheduleItem>? = null,
    val averageMonthlyInstallmentGrowth: Double? = null
) {
    val cleanTotalInstallments: Int get() = max(totalInstallments, 1)
    val cleanBillingDay: Int get() = billingDay.coerceIn(1, 31)
    val cleanMonthlyInterestRate: Double get() = max(0.0, monthlyInterestRate)
    val cleanOriginalTotalInstallments: Int get() = originalTotalInstallments ?: cleanTotalInstallments

    val resolvedFinancingDetails: FinancingModel?
        get() = financingDetails ?: if (kind == CreditContractKind.FINANCING) {
            val ins = insuranceFee ?: 0.0
            val adm = adminFee ?: 0.0
            FinancingModel(
                id = id,
                balance = outstandingBalance ?: totalContractedAmount,
                annualNominalInterestRate = annualNominalInterestRate ?: (cleanMonthlyInterestRate * 12.0),
                amortizationSystem = amortizationSystem,
                indexationRate = indexationRate ?: FinancingIndexation.TR,
                adminFee = adm,
                insuranceFee = ins,
                totalInstallments = cleanOriginalTotalInstallments,
                remainingInstallments = max(1, cleanTotalInstallments - pastInstallmentsElapsedAtCreation),
                totalInstallmentAmount = installmentAmount
            )
        } else null

    val resolvedLoanDetails: LoanModel?
        get() = loanDetails ?: if (kind == CreditContractKind.LOAN) {
            LoanModel(
                id = id,
                balance = outstandingBalance ?: totalContractedAmount,
                monthlyInterestRate = cleanMonthlyInterestRate,
                installmentValue = installmentAmount,
                remainingInstallments = max(1, cleanTotalInstallments - pastInstallmentsElapsedAtCreation),
                totalInstallments = cleanOriginalTotalInstallments,
                loanType = if (loanSubtype == LoanSubtype.CONSIGNADO) LoanType.PAYROLL_DEDUCTIBLE else LoanType.PERSONAL,
                startDate = startDate,
                notes = notes
            )
        } else null

    val effectiveAnnualNominalRate: Double
        get() = resolvedFinancingDetails?.annualNominalInterestRate
            ?: annualNominalInterestRate
            ?: (cleanMonthlyInterestRate * 12.0)

    val effectiveAdminFee: Double
        get() = adminFee ?: resolvedFinancingDetails?.adminFee ?: 0.0

    val effectiveInsuranceFee: Double
        get() = insuranceFee ?: resolvedFinancingDetails?.insuranceFee ?: 0.0

    val effectiveBaseInstallmentPrice: Double
        get() = baseInstallmentAmount ?: max(0.0, installmentAmount - effectiveAdminFee - effectiveInsuranceFee)

    val subtypeDisplayName: String
        get() = if (kind == CreditContractKind.LOAN) {
            loanSubtype?.rawValue ?: "Empréstimo"
        } else {
            financingSubtype?.rawValue ?: "Financiamento"
        }

    val iconSymbol: String
        get() = if (kind == CreditContractKind.LOAN) {
            "banknote.fill"
        } else if (financingSubtype == FinancingSubtype.IMOVEL) {
            "house.fill"
        } else {
            "bus.fill"
        }

    fun toJson(snakeCase: Boolean = false): JSONObject {
        val obj = JSONObject().apply {
            put("id", id.toString())
            put("kind", kind.rawValue)
            put("name", name)
            putIfNotNull("contractNumber", contractNumber)
            putIfNotNull("loanSubtype", loanSubtype?.rawValue)
            putIfNotNull("financingSubtype", financingSubtype?.rawValue)
            put("amortizationSystem", amortizationSystem.rawValue)
            put("totalContractedAmount", abs(totalContractedAmount))
            putIfNotNull("outstandingBalance", outstandingBalance?.let { abs(it) })
            put("installmentAmount", abs(installmentAmount))
            put("billingDay", cleanBillingDay)
            put("totalInstallments", cleanTotalInstallments)
            putIfNotNull("originalTotalInstallments", originalTotalInstallments)
            put("monthlyInterestRate", cleanMonthlyInterestRate)
            if (startDate != null) put("startDate", formatIsoUtc(startDate))
            put("accountId", accountId.toString())
            put("categoryId", categoryId.toString())
            put("pastInstallmentsElapsedAtCreation", pastInstallmentsElapsedAtCreation)
            put("extraAmortizedTotal", extraAmortizedTotal)
            put("amortizationHistory", JSONArray(amortizationHistory.map { it.toJson(false) }))
            put("isSettled", isSettled)
            putIfNotNull("settledAmount", settledAmount)
            if (settledDate != null) put("settledDate", formatIsoUtc(settledDate))
            putIfNotNull("settledAccountId", settledAccountId?.toString())
            put("notes", notes)
            put("createdAt", formatIsoUtc(createdAt))
            putIfNotNull("annualNominalInterestRate", annualNominalInterestRate)
            putIfNotNull("indexationRate", indexationRate?.rawValue)
            putIfNotNull("adminFee", adminFee)
            putIfNotNull("insuranceFee", insuranceFee)
            putIfNotNull("baseInstallmentAmount", baseInstallmentAmount)
            if (financingDetails != null) put("financingDetails", financingDetails.toJson(false))
            if (loanDetails != null) put("loanDetails", loanDetails.toJson(false))
            putIfNotNull("bankDueDay", bankDueDay)
            if (referenceDate != null) put("referenceDate", formatIsoUtc(referenceDate))
            if (maturityDate != null) put("maturityDate", formatIsoUtc(maturityDate))
            putIfNotNull("estimatedMonthlyTR", estimatedMonthlyTR)
            if (lastFGTSUsageDate != null) put("lastFGTSUsageDate", formatIsoUtc(lastFGTSUsageDate))
            if (scheduledInstallments != null) {
                put("scheduledInstallments", JSONArray(scheduledInstallments.map { it.toJson(false) }))
            }
            putIfNotNull("averageMonthlyInstallmentGrowth", averageMonthlyInstallmentGrowth)
        }
        return if (snakeCase) JsonUtils.toSnakeCaseJson(obj) as JSONObject else obj
    }

    companion object {
        fun fromJson(obj: JSONObject): CreditContract {
            val histArr = obj.optJSONArray("amortizationHistory") ?: obj.optJSONArray("amortization_history") ?: JSONArray()
            val history = buildList {
                for (i in 0 until histArr.length()) {
                    histArr.optJSONObject(i)?.let { add(AmortizationRecord.fromJson(it)) }
                }
            }
            val schedArr = obj.optJSONArray("scheduledInstallments") ?: obj.optJSONArray("scheduled_installments")
            val schedule = schedArr?.let { arr ->
                buildList {
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { add(ContractInstallmentScheduleItem.fromJson(it)) }
                    }
                }
            }
            val finObj = obj.optJSONObject("financingDetails") ?: obj.optJSONObject("financing_details")
            val loanObj = obj.optJSONObject("loanDetails") ?: obj.optJSONObject("loan_details")
            val totalInst = max(obj.optIntDual("totalInstallments", "total_installments") ?: 1, 1)
            return CreditContract(
                id = obj.optUuidDual("id", "id") ?: UUID.randomUUID(),
                kind = CreditContractKind.fromRaw(obj.optStringDual("kind", "kind")),
                name = obj.optStringDual("name", "name") ?: "",
                contractNumber = obj.optStringDual("contractNumber", "contract_number"),
                loanSubtype = obj.optStringDual("loanSubtype", "loan_subtype")?.let { LoanSubtype.fromRaw(it) },
                financingSubtype = obj.optStringDual("financingSubtype", "financing_subtype")?.let { FinancingSubtype.fromRaw(it) },
                amortizationSystem = AmortizationSystem.fromRaw(obj.optStringDual("amortizationSystem", "amortization_system")),
                totalContractedAmount = abs(obj.optDoubleDual("totalContractedAmount", "total_contracted_amount") ?: 0.0),
                outstandingBalance = obj.optDoubleDual("outstandingBalance", "outstanding_balance")?.let { abs(it) },
                installmentAmount = abs(obj.optDoubleDual("installmentAmount", "installment_amount") ?: 0.0),
                billingDay = (obj.optIntDual("billingDay", "billing_day") ?: 1).coerceIn(1, 31),
                totalInstallments = totalInst,
                originalTotalInstallments = obj.optIntDual("originalTotalInstallments", "original_total_installments") ?: totalInst,
                monthlyInterestRate = max(0.0, obj.optDoubleDual("monthlyInterestRate", "monthly_interest_rate") ?: 0.0),
                startDate = obj.optDateMillisDual("startDate", "start_date"),
                accountId = obj.optUuidDual("accountId", "account_id") ?: UUID.randomUUID(),
                categoryId = obj.optUuidDual("categoryId", "category_id") ?: UUID.randomUUID(),
                pastInstallmentsElapsedAtCreation = obj.optIntDual("pastInstallmentsElapsedAtCreation", "past_installments_elapsed_at_creation") ?: 0,
                extraAmortizedTotal = obj.optDoubleDual("extraAmortizedTotal", "extra_amortized_total") ?: 0.0,
                amortizationHistory = history,
                isSettled = obj.optBoolDual("isSettled", "is_settled") ?: false,
                settledAmount = obj.optDoubleDual("settledAmount", "settled_amount"),
                settledDate = obj.optDateMillisDual("settledDate", "settled_date"),
                settledAccountId = obj.optUuidDual("settledAccountId", "settled_account_id"),
                notes = obj.optStringDual("notes", "notes") ?: "",
                createdAt = obj.optDateMillisDual("createdAt", "created_at") ?: System.currentTimeMillis(),
                annualNominalInterestRate = obj.optDoubleDual("annualNominalInterestRate", "annual_nominal_interest_rate"),
                indexationRate = obj.optStringDual("indexationRate", "indexation_rate")?.let { FinancingIndexation.fromRaw(it) },
                adminFee = obj.optDoubleDual("adminFee", "admin_fee"),
                insuranceFee = obj.optDoubleDual("insuranceFee", "insurance_fee"),
                baseInstallmentAmount = obj.optDoubleDual("baseInstallmentAmount", "base_installment_amount"),
                financingDetails = finObj?.let { FinancingModel.fromJson(it) },
                loanDetails = loanObj?.let { LoanModel.fromJson(it) },
                bankDueDay = obj.optIntDual("bankDueDay", "bank_due_day"),
                referenceDate = obj.optDateMillisDual("referenceDate", "reference_date"),
                maturityDate = obj.optDateMillisDual("maturityDate", "maturity_date"),
                estimatedMonthlyTR = obj.optDoubleDual("estimatedMonthlyTR", "estimated_monthly_tr"),
                lastFGTSUsageDate = obj.optDateMillisDual("lastFGTSUsageDate", "last_fgts_usage_date"),
                scheduledInstallments = schedule,
                averageMonthlyInstallmentGrowth = obj.optDoubleDual("averageMonthlyInstallmentGrowth", "average_monthly_installment_growth")
            )
        }
    }
}

data class PlannedAmortization(
    val id: UUID = UUID.randomUUID(),
    val contractId: UUID,
    val date: Long,
    val amount: BigDecimal,
    val source: AmortizationFundingSource = AmortizationFundingSource.CASH,
    val mode: AmortizationRecalculationMode = AmortizationRecalculationMode.REDUCE_TERM,
    val status: PlannedAmortizationStatus = PlannedAmortizationStatus.PENDING,
    val linkedTransactionId: UUID? = null,
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis()
) {
    val cleanAmount: BigDecimal get() = if (amount < BigDecimal.ZERO) BigDecimal.ZERO else amount
    val amountDouble: Double get() = cleanAmount.toDouble()

    fun toJson(snakeCase: Boolean = false): JSONObject {
        val obj = JSONObject().apply {
            put("id", id.toString())
            put("contractId", contractId.toString())
            put("date", formatIsoUtc(date))
            put("amount", cleanAmount.toDouble())
            put("source", source.rawValue)
            put("mode", mode.rawValue)
            put("status", status.rawValue)
            putIfNotNull("linkedTransactionId", linkedTransactionId?.toString())
            put("notes", notes)
            put("createdAt", formatIsoUtc(createdAt))
        }
        return if (snakeCase) JsonUtils.toSnakeCaseJson(obj) as JSONObject else obj
    }

    companion object {
        fun fromJson(obj: JSONObject): PlannedAmortization = PlannedAmortization(
            id = obj.optUuidDual("id", "id") ?: UUID.randomUUID(),
            contractId = obj.optUuidDual("contractId", "contract_id") ?: UUID.randomUUID(),
            date = obj.optDateMillisDual("date", "date") ?: System.currentTimeMillis(),
            amount = obj.optBigDecimalDual("amount", "amount")?.max(BigDecimal.ZERO) ?: BigDecimal.ZERO,
            source = AmortizationFundingSource.fromRaw(obj.optStringDual("source", "source")),
            mode = AmortizationRecalculationMode.fromRaw(obj.optStringDual("mode", "mode")),
            status = PlannedAmortizationStatus.fromRaw(obj.optStringDual("status", "status")),
            linkedTransactionId = obj.optUuidDual("linkedTransactionId", "linked_transaction_id"),
            notes = obj.optStringDual("notes", "notes") ?: "",
            createdAt = obj.optDateMillisDual("createdAt", "created_at") ?: System.currentTimeMillis()
        )
    }
}

data class AmortizationPlan(
    val id: UUID = UUID.randomUUID(),
    val contractId: UUID,
    val generationMode: AmortizationPlanGenerationMode = AmortizationPlanGenerationMode.MANUAL,
    val billingDay: Int = 26,
    val incomeCommitmentPercentage: BigDecimal = BigDecimal(30),
    val defaultRecalculationMode: AmortizationRecalculationMode = AmortizationRecalculationMode.REDUCE_TERM,
    val estimatedMonthlyTR: BigDecimal = BigDecimal.ZERO,
    val items: List<PlannedAmortization> = emptyList(),
    val updatedAt: Long = System.currentTimeMillis(),
    val createdAt: Long = System.currentTimeMillis()
) {
    val cleanBillingDay: Int get() = billingDay.coerceIn(1, 31)
    val cleanIncomeCommitment: BigDecimal
        get() = incomeCommitmentPercentage.min(BigDecimal(100)).max(BigDecimal.ONE)
    val cleanEstimatedMonthlyTR: BigDecimal
        get() = estimatedMonthlyTR.max(BigDecimal.ZERO)

    fun toJson(snakeCase: Boolean = false): JSONObject {
        val obj = JSONObject().apply {
            put("id", id.toString())
            put("contractId", contractId.toString())
            put("generationMode", generationMode.rawValue)
            put("billingDay", cleanBillingDay)
            put("incomeCommitmentPercentage", cleanIncomeCommitment.toDouble())
            put("defaultRecalculationMode", defaultRecalculationMode.rawValue)
            put("estimatedMonthlyTR", cleanEstimatedMonthlyTR.toDouble())
            put("items", JSONArray(items.map { it.toJson(false) }))
            put("updatedAt", formatIsoUtc(updatedAt))
            put("createdAt", formatIsoUtc(createdAt))
        }
        return if (snakeCase) JsonUtils.toSnakeCaseJson(obj) as JSONObject else obj
    }

    companion object {
        fun fromJson(obj: JSONObject): AmortizationPlan {
            val itemsArr = obj.optJSONArray("items") ?: JSONArray()
            val items = buildList {
                for (i in 0 until itemsArr.length()) {
                    itemsArr.optJSONObject(i)?.let { add(PlannedAmortization.fromJson(it)) }
                }
            }
            return AmortizationPlan(
                id = obj.optUuidDual("id", "id") ?: UUID.randomUUID(),
                contractId = obj.optUuidDual("contractId", "contract_id") ?: UUID.randomUUID(),
                generationMode = AmortizationPlanGenerationMode.fromRaw(obj.optStringDual("generationMode", "generation_mode")),
                billingDay = (obj.optIntDual("billingDay", "billing_day") ?: 26).coerceIn(1, 31),
                incomeCommitmentPercentage = obj.optBigDecimalDual("incomeCommitmentPercentage", "income_commitment_percentage")
                    ?.min(BigDecimal(100))?.max(BigDecimal.ONE) ?: BigDecimal(30),
                defaultRecalculationMode = AmortizationRecalculationMode.fromRaw(obj.optStringDual("defaultRecalculationMode", "default_recalculation_mode")),
                estimatedMonthlyTR = obj.optBigDecimalDual("estimatedMonthlyTR", "estimated_monthly_tr")
                    ?.max(BigDecimal.ZERO) ?: BigDecimal.ZERO,
                items = items,
                updatedAt = obj.optDateMillisDual("updatedAt", "updated_at") ?: System.currentTimeMillis(),
                createdAt = obj.optDateMillisDual("createdAt", "created_at") ?: System.currentTimeMillis()
            )
        }
    }
}
