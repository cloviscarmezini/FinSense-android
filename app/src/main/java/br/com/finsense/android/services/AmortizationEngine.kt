package br.com.finsense.android.services

import br.com.finsense.android.models.*
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

data class MonthlyEvolutionResult(
    val installmentNumber: Int,
    val previousBalance: Double,
    val trCorrection: Double,
    val updatedBalance: Double,
    val interestAmount: Double,
    val amortizationAmount: Double,
    val newBalance: Double,
    val updatedInsuranceFee: Double,
    val adminFee: Double,
    val totalDue: Double
)

data class ExtraAmortizationResult(
    val grossPayment: Double,
    val proRataInterest: Double,
    val effectiveAmortization: Double,
    val previousBalance: Double,
    val newBalance: Double,
    val previousRemainingInstallments: Int,
    val newRemainingInstallments: Int,
    val eliminatedInstallmentsCount: Int,
    val previousTotalInstallment: Double,
    val newTotalInstallment: Double,
    val estimatedTotalInterestSaved: Double,
    val mode: AmortizationRecalculationMode
)

data class LoanAmortizationResult(
    val grossPayment: Double,
    val proRataInterest: Double,
    val effectiveAmortization: Double,
    val previousBalance: Double,
    val newBalance: Double,
    val previousRemainingInstallments: Int,
    val newRemainingInstallments: Int,
    val eliminatedInstallmentsCount: Int,
    val previousInstallmentAmount: Double,
    val newInstallmentAmount: Double,
    val estimatedTotalInterestSaved: Double,
    val mode: AmortizationRecalculationMode
)

data class AmortizationRecalculationOutput(
    val newBalance: Double,
    val newRemainingInstallments: Int,
    val newBaseInstallment: Double,
    val newTotalInstallment: Double
)

object AmortizationEngine {
    fun calculateNextInstallment(
        currentBalance: Double,
        annualNominalRate: Double,
        basePriceInstallment: Double,
        monthlyTR: Double = 0.0,
        trIsPercentageRate: Boolean = false,
        adminFee: Double = 25.0,
        insuranceFee: Double = 86.27,
        installmentIndex: Int = 1
    ): MonthlyEvolutionResult {
        val cleanBalance = max(0.0, currentBalance)
        val cleanBasePrice = max(0.0, basePriceInstallment)
        val cleanAdmin = max(0.0, adminFee)
        val cleanInsurance = max(0.0, insuranceFee)

        val trMonetary = if (trIsPercentageRate) {
            val rate = if (monthlyTR > 1.0) monthlyTR / 100.0 else monthlyTR
            cleanBalance * rate
        } else {
            monthlyTR
        }
        val updatedBalance = max(0.0, cleanBalance + trMonetary)
        val monthlyRateDecimal = (annualNominalRate / 12.0) / 100.0
        val interest = updatedBalance * monthlyRateDecimal
        val amortization = max(0.0, cleanBasePrice - interest)
        val newBalance = max(0.0, updatedBalance - amortization)
        val updatedInsurance = if (cleanBalance > 0.01 && cleanInsurance > 0.0) {
            cleanInsurance * min(1.0, max(0.0, newBalance / cleanBalance))
        } else {
            cleanInsurance
        }
        val totalDue = cleanBasePrice + updatedInsurance + cleanAdmin
        return MonthlyEvolutionResult(
            installmentNumber = installmentIndex,
            previousBalance = cleanBalance,
            trCorrection = trMonetary,
            updatedBalance = updatedBalance,
            interestAmount = interest,
            amortizationAmount = amortization,
            newBalance = newBalance,
            updatedInsuranceFee = updatedInsurance,
            adminFee = cleanAdmin,
            totalDue = totalDue
        )
    }

    fun simulateExtraAmortization(
        currentBalance: Double,
        annualNominalRate: Double,
        basePriceInstallment: Double,
        totalInstallmentAmount: Double,
        adminFee: Double,
        insuranceFee: Double,
        currentRemainingInstallments: Int,
        extraPayment: Double,
        proRataInterest: Double = 0.0,
        mode: AmortizationRecalculationMode = AmortizationRecalculationMode.REDUCE_TERM
    ): ExtraAmortizationResult {
        val grossPayment = max(0.0, extraPayment)
        val cleanProRata = max(0.0, min(proRataInterest, grossPayment))
        val effectiveAmortization = max(0.0, grossPayment - cleanProRata)
        val cleanBalance = max(0.0, currentBalance)
        val newBalance = max(0.0, cleanBalance - effectiveAmortization)
        val i = (annualNominalRate / 12.0) / 100.0

        if (newBalance <= 0.01 || effectiveAmortization >= cleanBalance) {
            val totalSaved = max(0.0, currentRemainingInstallments.toDouble() * totalInstallmentAmount - grossPayment)
            return ExtraAmortizationResult(
                grossPayment = grossPayment,
                proRataInterest = cleanProRata,
                effectiveAmortization = min(effectiveAmortization, cleanBalance),
                previousBalance = cleanBalance,
                newBalance = 0.0,
                previousRemainingInstallments = currentRemainingInstallments,
                newRemainingInstallments = 0,
                eliminatedInstallmentsCount = currentRemainingInstallments,
                previousTotalInstallment = totalInstallmentAmount,
                newTotalInstallment = 0.0,
                estimatedTotalInterestSaved = totalSaved,
                mode = mode
            )
        }

        val newRemaining: Int
        val newInstallment: Double
        when (mode) {
            AmortizationRecalculationMode.REDUCE_TERM -> {
                newRemaining = if (i > 0.000001 && basePriceInstallment > newBalance * i) {
                    val ratio = 1.0 - (newBalance * i) / basePriceInstallment
                    val calcN = -ln(max(ratio, 0.000001)) / ln(1.0 + i)
                    max(1, min(ceil(calcN - 1e-9).toInt(), currentRemainingInstallments))
                } else {
                    max(1, ceil((newBalance / max(basePriceInstallment, 1.0)) - 1e-9).toInt())
                }
                newInstallment = totalInstallmentAmount
            }
            AmortizationRecalculationMode.REDUCE_INSTALLMENT -> {
                val rem = max(currentRemainingInstallments, 1)
                val newBase = if (i > 0.000001) {
                    (newBalance * i) / (1.0 - (1.0 + i).pow(-rem.toDouble()))
                } else {
                    newBalance / rem.toDouble()
                }
                val newInsurance = if (cleanBalance > 0.01) insuranceFee * (newBalance / cleanBalance) else insuranceFee
                newInstallment = newBase + newInsurance + adminFee
                newRemaining = rem
            }
        }
        val eliminated = max(0, currentRemainingInstallments - newRemaining)
        val oldNominal = currentRemainingInstallments.toDouble() * totalInstallmentAmount
        val newNominal = newRemaining.toDouble() * newInstallment
        val saved = max(0.0, oldNominal - (newNominal + effectiveAmortization))
        return ExtraAmortizationResult(
            grossPayment = grossPayment,
            proRataInterest = cleanProRata,
            effectiveAmortization = effectiveAmortization,
            previousBalance = cleanBalance,
            newBalance = newBalance,
            previousRemainingInstallments = currentRemainingInstallments,
            newRemainingInstallments = newRemaining,
            eliminatedInstallmentsCount = eliminated,
            previousTotalInstallment = totalInstallmentAmount,
            newTotalInstallment = newInstallment,
            estimatedTotalInterestSaved = saved,
            mode = mode
        )
    }

    fun recalculate(
        newBalance: Double,
        annualNominalRate: Double,
        basePriceInstallment: Double,
        adminFee: Double,
        insuranceFee: Double,
        currentRemainingInstallments: Int,
        system: AmortizationSystem,
        mode: AmortizationRecalculationMode
    ): AmortizationRecalculationOutput {
        val cleanBalance = max(0.0, newBalance)
        if (cleanBalance <= 0.01) {
            return AmortizationRecalculationOutput(0.0, 0, 0.0, 0.0)
        }
        val i = (annualNominalRate / 12.0) / 100.0
        return when (mode) {
            AmortizationRecalculationMode.REDUCE_TERM -> {
                val newRem = if (system == AmortizationSystem.PRICE) {
                    if (i > 0.000001 && basePriceInstallment > cleanBalance * i) {
                        val ratio = 1.0 - (cleanBalance * i) / basePriceInstallment
                        val calcN = -ln(max(ratio, 0.000001)) / ln(1.0 + i)
                        max(1, ceil(calcN - 1e-9).toInt())
                    } else {
                        max(1, ceil((cleanBalance / max(basePriceInstallment, 1.0)) - 1e-9).toInt())
                    }
                } else {
                    val monthlyAmort = max(basePriceInstallment - (cleanBalance * i), 1.0)
                    max(1, ceil(cleanBalance / monthlyAmort).toInt())
                }
                AmortizationRecalculationOutput(
                    newBalance = cleanBalance,
                    newRemainingInstallments = newRem,
                    newBaseInstallment = basePriceInstallment,
                    newTotalInstallment = basePriceInstallment + insuranceFee + adminFee
                )
            }
            AmortizationRecalculationMode.REDUCE_INSTALLMENT -> {
                val rem = max(currentRemainingInstallments, 1)
                val newBase = if (system == AmortizationSystem.PRICE) {
                    if (i > 0.000001) {
                        (cleanBalance * i) / (1.0 - (1.0 + i).pow(-rem.toDouble()))
                    } else {
                        cleanBalance / rem.toDouble()
                    }
                } else {
                    val amort = cleanBalance / rem.toDouble()
                    val interest = cleanBalance * i
                    amort + interest
                }
                AmortizationRecalculationOutput(
                    newBalance = cleanBalance,
                    newRemainingInstallments = rem,
                    newBaseInstallment = newBase,
                    newTotalInstallment = newBase + insuranceFee + adminFee
                )
            }
        }
    }
}

object LoanAmortizationEngine {
    fun simulateExtraAmortization(
        currentBalance: Double,
        monthlyInterestRate: Double,
        installmentValue: Double,
        currentRemainingInstallments: Int,
        extraPayment: Double,
        proRataInterest: Double = 0.0,
        mode: AmortizationRecalculationMode = AmortizationRecalculationMode.REDUCE_TERM
    ): LoanAmortizationResult {
        val grossPayment = max(0.0, extraPayment)
        val cleanProRata = max(0.0, min(proRataInterest, grossPayment))
        val effectiveAmortization = max(0.0, grossPayment - cleanProRata)
        val cleanBalance = max(0.0, currentBalance)
        val newBalance = max(0.0, cleanBalance - effectiveAmortization)
        val i = max(0.0, monthlyInterestRate) / 100.0

        if (newBalance <= 0.01 || effectiveAmortization >= cleanBalance) {
            val totalSaved = max(0.0, currentRemainingInstallments.toDouble() * installmentValue - grossPayment)
            return LoanAmortizationResult(
                grossPayment = grossPayment,
                proRataInterest = cleanProRata,
                effectiveAmortization = min(effectiveAmortization, cleanBalance),
                previousBalance = cleanBalance,
                newBalance = 0.0,
                previousRemainingInstallments = currentRemainingInstallments,
                newRemainingInstallments = 0,
                eliminatedInstallmentsCount = currentRemainingInstallments,
                previousInstallmentAmount = installmentValue,
                newInstallmentAmount = 0.0,
                estimatedTotalInterestSaved = totalSaved,
                mode = mode
            )
        }

        val newRemaining: Int
        val newInstallment: Double
        when (mode) {
            AmortizationRecalculationMode.REDUCE_TERM -> {
                newRemaining = if (i > 0.000001 && installmentValue > newBalance * i) {
                    val ratio = 1.0 - (newBalance * i) / installmentValue
                    val calcN = -ln(max(ratio, 0.000001)) / ln(1.0 + i)
                    max(1, min(ceil(calcN - 1e-9).toInt(), currentRemainingInstallments))
                } else {
                    max(1, ceil((newBalance / max(installmentValue, 1.0)) - 1e-9).toInt())
                }
                newInstallment = installmentValue
            }
            AmortizationRecalculationMode.REDUCE_INSTALLMENT -> {
                val rem = max(currentRemainingInstallments, 1)
                newInstallment = if (i > 0.000001) {
                    (newBalance * i) / (1.0 - (1.0 + i).pow(-rem.toDouble()))
                } else {
                    newBalance / rem.toDouble()
                }
                newRemaining = rem
            }
        }
        val eliminated = max(0, currentRemainingInstallments - newRemaining)
        val interestSaved = max(0.0, (currentRemainingInstallments.toDouble() * installmentValue) - (newRemaining.toDouble() * newInstallment + effectiveAmortization))
        return LoanAmortizationResult(
            grossPayment = grossPayment,
            proRataInterest = cleanProRata,
            effectiveAmortization = effectiveAmortization,
            previousBalance = cleanBalance,
            newBalance = newBalance,
            previousRemainingInstallments = currentRemainingInstallments,
            newRemainingInstallments = newRemaining,
            eliminatedInstallmentsCount = eliminated,
            previousInstallmentAmount = installmentValue,
            newInstallmentAmount = newInstallment,
            estimatedTotalInterestSaved = interestSaved,
            mode = mode
        )
    }

    fun calculatePayoffAmount(
        currentBalance: Double,
        monthlyInterestRate: Double,
        installmentValue: Double,
        remainingInstallments: Int
    ): Double = if (currentBalance > 0.01) {
        currentBalance
    } else {
        LoanModel.calculatePresentValue(installmentValue, monthlyInterestRate, remainingInstallments)
    }

    fun recalculate(
        newBalance: Double,
        monthlyInterestRate: Double,
        installmentValue: Double,
        currentRemainingInstallments: Int,
        mode: AmortizationRecalculationMode
    ): Pair<Int, Double> {
        val cleanBalance = max(0.0, newBalance)
        if (cleanBalance <= 0.01) return 0 to 0.0
        val i = max(0.0, monthlyInterestRate) / 100.0
        return when (mode) {
            AmortizationRecalculationMode.REDUCE_TERM -> {
                val rem = if (i > 0.000001 && installmentValue > cleanBalance * i) {
                    val ratio = 1.0 - (cleanBalance * i) / installmentValue
                    val calcN = -ln(max(ratio, 0.000001)) / ln(1.0 + i)
                    max(1, ceil(calcN - 1e-9).toInt())
                } else {
                    max(1, ceil((cleanBalance / max(installmentValue, 1.0)) - 1e-9).toInt())
                }
                rem to installmentValue
            }
            AmortizationRecalculationMode.REDUCE_INSTALLMENT -> {
                val rem = max(currentRemainingInstallments, 1)
                val pmt = if (i > 0.000001) (cleanBalance * i) / (1.0 - (1.0 + i).pow(-rem.toDouble())) else cleanBalance / rem.toDouble()
                rem to pmt
            }
        }
    }
}

enum class LoanTimelineEventKind {
    REGULAR_INSTALLMENT,
    PLANNED_AMORTIZATION
}

data class LoanProjectionTimelineRow(
    val id: String,
    val date: Long,
    val kind: LoanTimelineEventKind,
    val installmentIndex: Int?,
    val plannedItemId: UUID?,
    val source: AmortizationFundingSource?,
    val initialBalance: BigDecimal,
    val trCorrection: BigDecimal,
    val proRataInterest: BigDecimal,
    val regularInterest: BigDecimal,
    val amortizationAmount: BigDecimal,
    val insuranceAndAdminFees: BigDecimal,
    val totalBudgetOutflow: BigDecimal,
    val finalBalance: BigDecimal,
    val remainingTermMonthsAfter: Int,
    val status: ProjectedInstallmentStatus,
    val fgtsValidationWarning: String? = null,
    val isFGTSFullPayoffExempt: Boolean = false
)

data class PlannedItemProjectionOutcome(
    val id: UUID,
    val date: Long,
    val requestedAmount: BigDecimal,
    val proRataInterest: BigDecimal = BigDecimal.ZERO,
    val effectiveAmortization: BigDecimal,
    val changeLeftover: BigDecimal = BigDecimal.ZERO,
    val balanceBefore: BigDecimal,
    val remainingBalanceAfter: BigDecimal,
    val remainingTermMonthsAfter: Int,
    val newProjectedInstallment: BigDecimal,
    val isFullPayoffStep: BoolFlag,
    val fgtsValidationWarning: String? = null,
    val isFGTSFullPayoffExempt: Boolean = false
)

@JvmInline
value class BoolFlag(val value: Boolean)

data class LoanProjectionResult(
    val contractId: UUID,
    val currentRealBalance: BigDecimal,
    val projectedFinalBalanceAfterPlan: BigDecimal,
    val timeline: List<LoanProjectionTimelineRow>,
    val baselineTimeline: List<LoanProjectionTimelineRow>,
    val plannedItemOutcomes: Map<UUID, PlannedItemProjectionOutcome>,
    val originalMaturityDate: Long,
    val projectedMaturityDate: Long,
    val originalRemainingMonths: Int,
    val projectedActiveMonths: Int,
    val monthsSaved: Int,
    val originalTotalInterest: BigDecimal,
    val projectedTotalInterest: BigDecimal,
    val totalInterestSaved: BigDecimal,
    val totalExtraAmortized: BigDecimal,
    val totalChangeLeftover: BigDecimal,
    val doesPlanAchieveFullPayoff: Boolean,
    val shadowedInstallmentTransactionIds: Set<UUID>,
    val activeInstallmentProjectedAmounts: Map<UUID, BigDecimal>,
    val fgtsWarnings: List<String>,
    val payrollOperationalTip: String?
)

object LoanProjectionEngine {
    private val PAYOFF_EPSILON = BigDecimal("0.01")

    fun toDecimal(value: Double): BigDecimal {
        val rounded = kotlin.math.round(value * 10000.0) / 10000.0
        return BigDecimal.valueOf(rounded).setScale(4, RoundingMode.HALF_UP)
    }

    fun toDouble(value: BigDecimal): Double = value.toDouble()

    fun roundCurrency(value: BigDecimal): BigDecimal =
        value.setScale(2, RoundingMode.HALF_UP)

    fun calculatePriceBaseInstallment(
        balance: BigDecimal,
        monthlyRateDecimal: BigDecimal,
        remainingMonths: Int
    ): BigDecimal {
        if (balance <= BigDecimal.ZERO || remainingMonths <= 0) return BigDecimal.ZERO
        if (monthlyRateDecimal <= BigDecimal("0.0000001")) {
            return roundCurrency(balance.divide(BigDecimal(remainingMonths), 6, RoundingMode.HALF_UP))
        }
        val iDouble = toDouble(monthlyRateDecimal)
        val denomDouble = 1.0 - (1.0 + iDouble).pow(-remainingMonths.toDouble())
        if (denomDouble <= 0.0000001) {
            return roundCurrency(balance.divide(BigDecimal(remainingMonths), 6, RoundingMode.HALF_UP))
        }
        val denomDec = BigDecimal.valueOf(denomDouble)
        return roundCurrency((balance.multiply(monthlyRateDecimal)).divide(denomDec, 6, RoundingMode.HALF_UP))
    }

    fun calculatePriceRemainingMonths(
        balance: BigDecimal,
        monthlyRateDecimal: BigDecimal,
        baseInstallment: BigDecimal,
        fallbackMaxMonths: Int
    ): Int {
        if (balance <= PAYOFF_EPSILON || baseInstallment <= BigDecimal.ZERO) return 0
        if (monthlyRateDecimal <= BigDecimal("0.0000001")) {
            val ratio = toDouble(balance.divide(baseInstallment, 6, RoundingMode.HALF_UP))
            return max(1, ceil(ratio - 1e-9).toInt())
        }
        val pv = toDouble(balance)
        val i = toDouble(monthlyRateDecimal)
        val pmt = toDouble(baseInstallment)
        if (pmt <= pv * i) return max(1, fallbackMaxMonths)
        val ratio = 1.0 - (pv * i) / pmt
        val calcN = -ln(max(ratio, 0.000001)) / ln(1.0 + i)
        return max(1, min(ceil(calcN - 1e-9).toInt(), max(fallbackMaxMonths, 1)))
    }

    fun simulate(
        contract: CreditContract,
        unpaidInstallmentTransactions: List<FinancialTransaction>,
        currentRealBalanceDouble: Double,
        plan: AmortizationPlan?,
        zone: ZoneId = ZoneId.systemDefault()
    ): LoanProjectionResult {
        val initialBalance = roundCurrency(maxOf(BigDecimal.ZERO, toDecimal(currentRealBalanceDouble)))
        val sortedTxs = unpaidInstallmentTransactions
            .filter { it.installmentIndex != null && !it.isPaid }
            .sortedWith(compareBy<FinancialTransaction> { it.date }.thenBy { it.installmentIndex ?: 0 })

        val pendingItems = (plan?.items ?: emptyList())
            .filter { it.status == PlannedAmortizationStatus.PENDING && it.cleanAmount > BigDecimal.ZERO }
            .sortedWith(compareBy<PlannedAmortization> { it.date }.thenBy { it.createdAt })

        val isLoan = contract.kind == CreditContractKind.LOAN
        val monthlyRate = if (isLoan) {
            toDecimal(contract.cleanMonthlyInterestRate).divide(BigDecimal(100), 8, RoundingMode.HALF_UP)
        } else {
            toDecimal(contract.effectiveAnnualNominalRate).divide(BigDecimal(1200), 8, RoundingMode.HALF_UP)
        }
        val rawTR = plan?.cleanEstimatedMonthlyTR ?: contract.estimatedMonthlyTR?.let { toDecimal(it) } ?: BigDecimal.ZERO
        val monthlyTR = if (isLoan || (contract.indexationRate ?: FinancingIndexation.TR) != FinancingIndexation.TR) {
            BigDecimal.ZERO
        } else if (rawTR >= BigDecimal("0.01")) {
            rawTR.divide(BigDecimal(100), 8, RoundingMode.HALF_UP)
        } else {
            rawTR
        }

        val initialBase = if (isLoan) toDecimal(contract.installmentAmount) else toDecimal(contract.effectiveBaseInstallmentPrice)
        val initialInsurance = if (isLoan) BigDecimal.ZERO else toDecimal(contract.effectiveInsuranceFee)
        val fixedAdmin = if (isLoan) BigDecimal.ZERO else toDecimal(contract.effectiveAdminFee)
        val remMonths = max(sortedTxs.size, max(1, contract.cleanTotalInstallments - contract.pastInstallmentsElapsedAtCreation))

        val baseline = runEventSimulation(
            contract = contract,
            sortedTxs = sortedTxs,
            plannedItems = emptyList(),
            initialBalance = initialBalance,
            monthlyRate = monthlyRate,
            monthlyTR = monthlyTR,
            initialBaseInstallment = initialBase,
            initialInsuranceFee = initialInsurance,
            fixedAdminFee = fixedAdmin,
            initialRemainingMonths = remMonths,
            zone = zone
        )
        val projected = runEventSimulation(
            contract = contract,
            sortedTxs = sortedTxs,
            plannedItems = pendingItems,
            initialBalance = initialBalance,
            monthlyRate = monthlyRate,
            monthlyTR = monthlyTR,
            initialBaseInstallment = initialBase,
            initialInsuranceFee = initialInsurance,
            fixedAdminFee = fixedAdmin,
            initialRemainingMonths = remMonths,
            zone = zone
        )

        val fallbackDate = sortedTxs.lastOrNull()?.date ?: contract.createdAt
        val origMaturity = baseline.payoffDate ?: fallbackDate
        val projMaturity = projected.payoffDate ?: fallbackDate
        val origMonths = baseline.activeInstallmentsCount
        val projMonths = projected.activeInstallmentsCount
        val monthsSaved = max(0, origMonths - projMonths)
        val origInterest = baseline.totalInterest
        val projInterest = projected.totalInterest
        val interestSaved = maxOf(BigDecimal.ZERO, origInterest - projInterest)

        val payrollTip = if (contract.kind == CreditContractKind.LOAN && contract.loanSubtype == LoanSubtype.CONSIGNADO) {
            "Empréstimo consignado em folha: o sistema reduz sempre o prazo mantendo a parcela descontada até a quitação."
        } else null

        return LoanProjectionResult(
            contractId = contract.id,
            currentRealBalance = initialBalance,
            projectedFinalBalanceAfterPlan = projected.finalBalance,
            timeline = projected.rows,
            baselineTimeline = baseline.rows,
            plannedItemOutcomes = projected.outcomes,
            originalMaturityDate = origMaturity,
            projectedMaturityDate = projMaturity,
            originalRemainingMonths = origMonths,
            projectedActiveMonths = projMonths,
            monthsSaved = monthsSaved,
            originalTotalInterest = origInterest,
            projectedTotalInterest = projInterest,
            totalInterestSaved = interestSaved,
            totalExtraAmortized = projected.totalExtraAmortized,
            totalChangeLeftover = projected.totalChangeLeftover,
            doesPlanAchieveFullPayoff = projected.finalBalance <= PAYOFF_EPSILON,
            shadowedInstallmentTransactionIds = projected.shadowedTxIds,
            activeInstallmentProjectedAmounts = projected.activeTxAmounts,
            fgtsWarnings = projected.fgtsWarnings,
            payrollOperationalTip = payrollTip
        )
    }

    private sealed class SimEvent(val date: Long, val priority: Int) {
        class RegularInstallment(val tx: FinancialTransaction) : SimEvent(tx.date, 0)
        class PlannedAmort(val item: PlannedAmortization) : SimEvent(item.date, 1)
    }

    private data class SimRunOutput(
        val rows: List<LoanProjectionTimelineRow>,
        val outcomes: Map<UUID, PlannedItemProjectionOutcome>,
        val shadowedTxIds: Set<UUID>,
        val activeTxAmounts: Map<UUID, BigDecimal>,
        val totalInterest: BigDecimal,
        val totalExtraAmortized: BigDecimal,
        val totalChangeLeftover: BigDecimal,
        val activeInstallmentsCount: Int,
        val finalBalance: BigDecimal,
        val payoffDate: Long?,
        val fgtsWarnings: List<String>
    )

    private fun startOfDay(millis: Long, zone: ZoneId): LocalDate =
        Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

    private fun runEventSimulation(
        contract: CreditContract,
        sortedTxs: List<FinancialTransaction>,
        plannedItems: List<PlannedAmortization>,
        initialBalance: BigDecimal,
        monthlyRate: BigDecimal,
        monthlyTR: BigDecimal,
        initialBaseInstallment: BigDecimal,
        initialInsuranceFee: BigDecimal,
        fixedAdminFee: BigDecimal,
        initialRemainingMonths: Int,
        zone: ZoneId
    ): SimRunOutput {
        val events = mutableListOf<SimEvent>().apply {
            sortedTxs.forEach { add(SimEvent.RegularInstallment(it)) }
            plannedItems.forEach { add(SimEvent.PlannedAmort(it)) }
            sortWith(compareBy<SimEvent> { startOfDay(it.date, zone) }.thenBy { it.priority }.thenBy { it.date })
        }

        val isLoan = contract.kind == CreditContractKind.LOAN
        var runningBalance = initialBalance
        var currentBase = initialBaseInstallment
        var currentInsurance = initialInsuranceFee
        val fixedAdmin = fixedAdminFee
        var remMonths = max(initialRemainingMonths, 1)
        var reductionScale = BigDecimal.ONE
        var currentSACQuota = roundCurrency(initialBalance.divide(BigDecimal(remMonths), 6, RoundingMode.HALF_UP))
        var lastFGTSDate = contract.lastFGTSUsageDate

        val rows = mutableListOf<LoanProjectionTimelineRow>()
        val outcomes = mutableMapOf<UUID, PlannedItemProjectionOutcome>()
        val shadowedIds = mutableSetOf<UUID>()
        val activeTxAmounts = mutableMapOf<UUID, BigDecimal>()
        var totalInterest = BigDecimal.ZERO
        var totalExtra = BigDecimal.ZERO
        var totalChange = BigDecimal.ZERO
        var activeCount = 0
        var payoffDate: Long? = null
        val fgtsWarnings = mutableListOf<String>()

        for (ev in events) {
            when (ev) {
                is SimEvent.RegularInstallment -> {
                    val tx = ev.tx
                    if (runningBalance <= PAYOFF_EPSILON) {
                        shadowedIds.add(tx.id)
                        rows.add(
                            LoanProjectionTimelineRow(
                                id = "tx_${tx.id}",
                                date = tx.date,
                                kind = LoanTimelineEventKind.REGULAR_INSTALLMENT,
                                installmentIndex = tx.installmentIndex,
                                plannedItemId = null,
                                source = null,
                                initialBalance = BigDecimal.ZERO,
                                trCorrection = BigDecimal.ZERO,
                                proRataInterest = BigDecimal.ZERO,
                                regularInterest = BigDecimal.ZERO,
                                amortizationAmount = BigDecimal.ZERO,
                                insuranceAndAdminFees = BigDecimal.ZERO,
                                totalBudgetOutflow = BigDecimal.ZERO,
                                finalBalance = BigDecimal.ZERO,
                                remainingTermMonthsAfter = 0,
                                status = ProjectedInstallmentStatus.SHADOWED
                            )
                        )
                        continue
                    }

                    val balanceBefore = runningBalance
                    var trCorrection = BigDecimal.ZERO
                    var correctedBalance = balanceBefore
                    if (!isLoan && monthlyTR > BigDecimal.ZERO) {
                        trCorrection = roundCurrency(balanceBefore.multiply(monthlyTR))
                        correctedBalance = balanceBefore.add(trCorrection)
                        if (contract.amortizationSystem == AmortizationSystem.PRICE) {
                            currentBase = roundCurrency(currentBase.multiply(BigDecimal.ONE.add(monthlyTR)))
                        } else {
                            currentSACQuota = roundCurrency(correctedBalance.divide(BigDecimal(max(remMonths, 1)), 6, RoundingMode.HALF_UP))
                        }
                    }

                    val schedItem = contract.scheduledInstallments?.firstOrNull {
                        tx.installmentIndex != null && it.installmentNumber == tx.installmentIndex
                    }

                    var regularInterest: BigDecimal
                    var effectiveNormalAmort: BigDecimal
                    var newBalance: BigDecimal
                    var totalOutflow: BigDecimal

                    val hasCaixaTP = !isLoan &&
                        contract.amortizationSystem == AmortizationSystem.PRICE &&
                        ((contract.averageMonthlyInstallmentGrowth ?: 0.0) > 0.0 ||
                            !contract.scheduledInstallments.isNullOrEmpty() ||
                            tx.projectedInstallmentCorrectionAmount != null)

                    if (isLoan && !contract.scheduledInstallments.isNullOrEmpty()) {
                        val txDec = toDecimal(tx.cleanAmount)
                        val effectiveD0 = minOf(correctedBalance, txDec)
                        val rawInterest = schedItem?.interestAmount?.let { toDecimal(it) }
                            ?: roundCurrency(txDec.multiply(BigDecimal("0.221136")))
                        val ratio = if (txDec > BigDecimal.ZERO) effectiveD0.divide(txDec, 6, RoundingMode.HALF_UP) else BigDecimal.ONE
                        regularInterest = roundCurrency(rawInterest.multiply(ratio))
                        effectiveNormalAmort = maxOf(BigDecimal.ZERO, roundCurrency(effectiveD0.subtract(regularInterest)))
                        newBalance = maxOf(BigDecimal.ZERO, roundCurrency(correctedBalance.subtract(effectiveD0)))
                        totalOutflow = effectiveD0
                    } else if (hasCaixaTP) {
                        regularInterest = roundCurrency(correctedBalance.multiply(monthlyRate))
                        val rawNormalAmort = maxOf(BigDecimal.ZERO, currentBase.subtract(regularInterest))
                        val stepIndex = max(1, (tx.installmentIndex ?: (contract.pastInstallmentsElapsedAtCreation + activeCount + 1)) - contract.pastInstallmentsElapsedAtCreation)
                        val explicitProj = tx.projectedInstallmentCorrectionAmount
                        val avgGrowth = contract.averageMonthlyInstallmentGrowth
                        val speculativeIncrease: BigDecimal = when {
                            explicitProj != null && explicitProj > 0 ->
                                roundCurrency(toDecimal(explicitProj).multiply(reductionScale))
                            avgGrowth != null && avgGrowth > 0 ->
                                roundCurrency(BigDecimal(stepIndex).multiply(toDecimal(avgGrowth)).multiply(reductionScale))
                            schedItem?.interestAmount != null && schedItem.interestAmount > 0 ->
                                roundCurrency(toDecimal(schedItem.interestAmount).multiply(reductionScale))
                            else -> {
                                val baseReg = tx.baseInstallmentRegisteredAmount ?: contract.installmentAmount
                                maxOf(BigDecimal.ZERO, roundCurrency((toDecimal(tx.cleanAmount).subtract(toDecimal(baseReg))).multiply(reductionScale)))
                            }
                        }
                        val baseRegDec = roundCurrency(toDecimal(tx.baseInstallmentRegisteredAmount ?: contract.installmentAmount).multiply(reductionScale))
                        if (rawNormalAmort >= correctedBalance) {
                            effectiveNormalAmort = correctedBalance
                            val effectiveBase = effectiveNormalAmort.add(regularInterest)
                            newBalance = BigDecimal.ZERO
                            totalOutflow = roundCurrency(effectiveBase.add(currentInsurance).add(fixedAdmin).add(speculativeIncrease))
                        } else {
                            effectiveNormalAmort = rawNormalAmort
                            newBalance = maxOf(BigDecimal.ZERO, roundCurrency(correctedBalance.subtract(effectiveNormalAmort)))
                            totalOutflow = roundCurrency(baseRegDec.add(speculativeIncrease))
                        }
                    } else {
                        regularInterest = roundCurrency(correctedBalance.multiply(monthlyRate))
                        val rawBase: BigDecimal
                        val rawNormalAmort: BigDecimal
                        if (!isLoan && contract.amortizationSystem == AmortizationSystem.SAC) {
                            val sacAmort = if (remMonths > 0) roundCurrency(correctedBalance.divide(BigDecimal(remMonths), 6, RoundingMode.HALF_UP)) else correctedBalance
                            rawNormalAmort = maxOf(currentSACQuota, sacAmort)
                            rawBase = rawNormalAmort.add(regularInterest)
                        } else {
                            rawBase = currentBase
                            rawNormalAmort = maxOf(BigDecimal.ZERO, rawBase.subtract(regularInterest))
                        }
                        val effectiveBase: BigDecimal
                        if (rawNormalAmort >= correctedBalance) {
                            effectiveNormalAmort = correctedBalance
                            effectiveBase = effectiveNormalAmort.add(regularInterest)
                            newBalance = BigDecimal.ZERO
                        } else {
                            effectiveNormalAmort = rawNormalAmort
                            effectiveBase = rawBase
                            newBalance = maxOf(BigDecimal.ZERO, roundCurrency(correctedBalance.subtract(effectiveNormalAmort)))
                        }
                        totalOutflow = roundCurrency(effectiveBase.add(currentInsurance).add(fixedAdmin))
                    }

                    if (!isLoan && contract.scheduledInstallments.isNullOrEmpty() && initialBalance > PAYOFF_EPSILON && initialInsuranceFee > BigDecimal.ZERO) {
                        val insRatio = toDouble(newBalance).div(toDouble(initialBalance)).coerceIn(0.0, 1.0)
                        currentInsurance = roundCurrency(initialInsuranceFee.multiply(BigDecimal.valueOf(insRatio)))
                    }

                    runningBalance = newBalance
                    remMonths = if (newBalance <= PAYOFF_EPSILON) 0 else max(0, remMonths - 1)
                    totalInterest = totalInterest.add(regularInterest)
                    activeCount += 1
                    activeTxAmounts[tx.id] = totalOutflow
                    if (newBalance <= PAYOFF_EPSILON && payoffDate == null) {
                        payoffDate = tx.date
                    }

                    rows.add(
                        LoanProjectionTimelineRow(
                            id = "tx_${tx.id}",
                            date = tx.date,
                            kind = LoanTimelineEventKind.REGULAR_INSTALLMENT,
                            installmentIndex = tx.installmentIndex,
                            plannedItemId = null,
                            source = null,
                            initialBalance = balanceBefore,
                            trCorrection = trCorrection,
                            proRataInterest = BigDecimal.ZERO,
                            regularInterest = regularInterest,
                            amortizationAmount = effectiveNormalAmort,
                            insuranceAndAdminFees = currentInsurance.add(fixedAdmin),
                            totalBudgetOutflow = totalOutflow,
                            finalBalance = newBalance,
                            remainingTermMonthsAfter = remMonths,
                            status = ProjectedInstallmentStatus.ACTIVE
                        )
                    )
                }

                is SimEvent.PlannedAmort -> {
                    val item = ev.item
                    val balanceBefore = runningBalance
                    val requested = roundCurrency(item.cleanAmount)
                    if (balanceBefore <= PAYOFF_EPSILON) {
                        outcomes[item.id] = PlannedItemProjectionOutcome(
                            id = item.id,
                            date = item.date,
                            requestedAmount = requested,
                            effectiveAmortization = BigDecimal.ZERO,
                            changeLeftover = requested,
                            balanceBefore = BigDecimal.ZERO,
                            remainingBalanceAfter = BigDecimal.ZERO,
                            remainingTermMonthsAfter = 0,
                            newProjectedInstallment = BigDecimal.ZERO,
                            isFullPayoffStep = BoolFlag(false)
                        )
                        totalChange = totalChange.add(requested)
                        continue
                    }

                    var fgtsWarning: String? = null
                    var fgtsExempt = false
                    if (item.source == AmortizationFundingSource.FGTS) {
                        if (requested >= balanceBefore) {
                            fgtsExempt = true
                        } else if (lastFGTSDate != null) {
                            val monthsDiff = ChronoUnit.MONTHS.between(
                                startOfDay(lastFGTSDate, zone).withDayOfMonth(1),
                                startOfDay(item.date, zone).withDayOfMonth(1)
                            )
                            if (monthsDiff < 24) {
                                fgtsWarning = "Interstício mínimo de 24 meses desde o último uso do FGTS (exceto quitação total)."
                                fgtsWarnings.add(fgtsWarning)
                            }
                        }
                        lastFGTSDate = item.date
                    }

                    val effectiveAmort: BigDecimal
                    val changeLeftover: BigDecimal
                    val newBalance: BigDecimal
                    val isFullPayoff: Boolean
                    if (requested >= balanceBefore) {
                        effectiveAmort = balanceBefore
                        changeLeftover = roundCurrency(requested.subtract(balanceBefore))
                        newBalance = BigDecimal.ZERO
                        isFullPayoff = true
                    } else {
                        effectiveAmort = requested
                        changeLeftover = BigDecimal.ZERO
                        newBalance = maxOf(BigDecimal.ZERO, roundCurrency(balanceBefore.subtract(effectiveAmort)))
                        isFullPayoff = newBalance <= PAYOFF_EPSILON
                    }

                    val effectiveMode = if (isLoan) AmortizationRecalculationMode.REDUCE_TERM else item.mode
                    if (isFullPayoff) {
                        remMonths = 0
                        currentBase = BigDecimal.ZERO
                        currentInsurance = BigDecimal.ZERO
                        if (payoffDate == null) payoffDate = item.date
                    } else {
                        when (effectiveMode) {
                            AmortizationRecalculationMode.REDUCE_TERM -> {
                                if (!isLoan && contract.amortizationSystem == AmortizationSystem.SAC) {
                                    val quota = maxOf(currentSACQuota, BigDecimal.ONE)
                                    val n = ceil(toDouble(newBalance) / toDouble(quota) - 1e-9).toInt()
                                    remMonths = max(1, n)
                                } else {
                                    remMonths = calculatePriceRemainingMonths(newBalance, monthlyRate, currentBase, remMonths)
                                }
                            }
                            AmortizationRecalculationMode.REDUCE_INSTALLMENT -> {
                                val prevBase = currentBase
                                val rem = max(remMonths, 1)
                                if (!isLoan && contract.amortizationSystem == AmortizationSystem.SAC) {
                                    currentSACQuota = roundCurrency(newBalance.divide(BigDecimal(rem), 6, RoundingMode.HALF_UP))
                                    val interest = roundCurrency(newBalance.multiply(monthlyRate))
                                    currentBase = currentSACQuota.add(interest)
                                } else {
                                    currentBase = calculatePriceBaseInstallment(newBalance, monthlyRate, rem)
                                }
                                if (prevBase > BigDecimal.ZERO) {
                                    reductionScale = reductionScale.multiply(currentBase.divide(prevBase, 6, RoundingMode.HALF_UP))
                                }
                            }
                        }
                        if (!isLoan && initialBalance > PAYOFF_EPSILON && initialInsuranceFee > BigDecimal.ZERO) {
                            val insRatio = toDouble(newBalance).div(toDouble(initialBalance)).coerceIn(0.0, 1.0)
                            currentInsurance = roundCurrency(initialInsuranceFee.multiply(BigDecimal.valueOf(insRatio)))
                        }
                    }

                    runningBalance = newBalance
                    totalExtra = totalExtra.add(effectiveAmort)
                    totalChange = totalChange.add(changeLeftover)

                    val projectedInstTotal = if (isFullPayoff) BigDecimal.ZERO else roundCurrency(currentBase.add(currentInsurance).add(fixedAdmin))
                    outcomes[item.id] = PlannedItemProjectionOutcome(
                        id = item.id,
                        date = item.date,
                        requestedAmount = requested,
                        effectiveAmortization = effectiveAmort,
                        changeLeftover = changeLeftover,
                        balanceBefore = balanceBefore,
                        remainingBalanceAfter = newBalance,
                        remainingTermMonthsAfter = remMonths,
                        newProjectedInstallment = projectedInstTotal,
                        isFullPayoffStep = BoolFlag(isFullPayoff),
                        fgtsValidationWarning = fgtsWarning,
                        isFGTSFullPayoffExempt = fgtsExempt
                    )
                    rows.add(
                        LoanProjectionTimelineRow(
                            id = "plan_${item.id}",
                            date = item.date,
                            kind = LoanTimelineEventKind.PLANNED_AMORTIZATION,
                            installmentIndex = null,
                            plannedItemId = item.id,
                            source = item.source,
                            initialBalance = balanceBefore,
                            trCorrection = BigDecimal.ZERO,
                            proRataInterest = BigDecimal.ZERO,
                            regularInterest = BigDecimal.ZERO,
                            amortizationAmount = effectiveAmort,
                            insuranceAndAdminFees = BigDecimal.ZERO,
                            totalBudgetOutflow = effectiveAmort,
                            finalBalance = newBalance,
                            remainingTermMonthsAfter = remMonths,
                            status = ProjectedInstallmentStatus.PENDING_AMORTIZATION,
                            fgtsValidationWarning = fgtsWarning,
                            isFGTSFullPayoffExempt = fgtsExempt
                        )
                    )
                }
            }
        }

        return SimRunOutput(
            rows = rows,
            outcomes = outcomes,
            shadowedTxIds = shadowedIds,
            activeTxAmounts = activeTxAmounts,
            totalInterest = totalInterest,
            totalExtraAmortized = totalExtra,
            totalChangeLeftover = totalChange,
            activeInstallmentsCount = activeCount,
            finalBalance = runningBalance,
            payoffDate = payoffDate,
            fgtsWarnings = fgtsWarnings
        )
    }

    fun maxAvailableLoanBalanceToAmortize(
        contract: CreditContract,
        unpaidInstallmentTransactions: List<FinancialTransaction>,
        currentRealBalanceDouble: Double,
        existingPlan: AmortizationPlan?,
        forDate: Long,
        zone: ZoneId = ZoneId.systemDefault()
    ): BigDecimal {
        val baseSim = simulate(contract, unpaidInstallmentTransactions, currentRealBalanceDouble, existingPlan, zone)
        val targetDay = startOfDay(forDate, zone)
        var bal = baseSim.currentRealBalance
        for (row in baseSim.timeline) {
            if (!startOfDay(row.date, zone).isAfter(targetDay)) {
                bal = row.finalBalance
            } else {
                break
            }
        }
        return maxOf(BigDecimal.ZERO, bal)
    }

    fun generateAutomaticPlanItems(
        contract: CreditContract,
        unpaidInstallmentTransactions: List<FinancialTransaction>,
        currentRealBalanceDouble: Double,
        billingDay: Int,
        incomeCommitmentPercentage: BigDecimal,
        mode: AmortizationRecalculationMode,
        estimatedMonthlyTR: BigDecimal,
        monthlySurplusProvider: (Long) -> BigDecimal,
        zone: ZoneId = ZoneId.systemDefault()
    ): List<PlannedAmortization> {
        val cleanDay = billingDay.coerceIn(1, 28)
        val pct = incomeCommitmentPercentage.min(BigDecimal(100)).max(BigDecimal.ONE)
        val items = mutableListOf<PlannedAmortization>()
        val startLocal = LocalDate.now(zone)
        val effectiveMode = if (contract.kind == CreditContractKind.LOAN) AmortizationRecalculationMode.REDUCE_TERM else mode

        for (mOffset in 0..120) {
            val monthDate = startLocal.plusMonths(mOffset.toLong())
            val dim = monthDate.lengthOfMonth()
            val candidateLocal = monthDate.withDayOfMonth(min(cleanDay, dim))
            if (mOffset == 0 && candidateLocal.isBefore(startLocal)) continue
            val candidateMillis = candidateLocal.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

            val currentPlan = AmortizationPlan(
                contractId = contract.id,
                generationMode = AmortizationPlanGenerationMode.AUTOMATIC,
                billingDay = billingDay,
                incomeCommitmentPercentage = pct,
                defaultRecalculationMode = effectiveMode,
                estimatedMonthlyTR = estimatedMonthlyTR,
                items = items.toList()
            )
            val sim = simulate(contract, unpaidInstallmentTransactions, currentRealBalanceDouble, currentPlan, zone)
            if (sim.doesPlanAchieveFullPayoff) break

            val remainingAtDate = maxAvailableLoanBalanceToAmortize(
                contract, unpaidInstallmentTransactions, currentRealBalanceDouble, currentPlan, candidateMillis, zone
            )
            if (remainingAtDate <= PAYOFF_EPSILON) break

            val surplus = monthlySurplusProvider(candidateMillis)
            val budget = roundCurrency(surplus.multiply(pct).divide(BigDecimal(100), 6, RoundingMode.HALF_UP))
            if (budget < BigDecimal("10.00")) continue

            val contribution = minOf(budget, remainingAtDate)
            items.add(
                PlannedAmortization(
                    contractId = contract.id,
                    date = candidateMillis,
                    amount = contribution,
                    source = AmortizationFundingSource.CASH,
                    mode = effectiveMode,
                    notes = "Aporte Automático (${pct.toInt()}% da sobra)"
                )
            )
            if (contribution >= remainingAtDate) break
        }
        return items
    }
}

object PlanExpirationValidator {
    fun validateAndExpireOverdueItems(
        plan: AmortizationPlan,
        referenceNowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault()
    ): Pair<AmortizationPlan, List<PlannedAmortization>> {
        val today = Instant.ofEpochMilli(referenceNowMillis).atZone(zone).toLocalDate()
        val expiredNow = mutableListOf<PlannedAmortization>()
        val updatedItems = plan.items.map { item ->
            val itemDay = Instant.ofEpochMilli(item.date).atZone(zone).toLocalDate()
            if (item.status == PlannedAmortizationStatus.PENDING && itemDay.isBefore(today)) {
                val exp = item.copy(status = PlannedAmortizationStatus.EXPIRED)
                expiredNow.add(exp)
                exp
            } else {
                item
            }
        }
        return plan.copy(items = updatedItems) to expiredNow
    }
}
