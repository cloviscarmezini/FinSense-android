package br.com.finsense.android.services

import br.com.finsense.android.designsystem.AppFormatters
import br.com.finsense.android.models.*
import java.math.BigDecimal
import java.time.Instant
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

// MARK: - Investments CRUD & Movements

fun FinancialDataStore.createInvestment(
    name: String,
    groupName: String = "",
    investmentAccountId: UUID,
    balance: Double = 0.0,
    colorHex: String = "#10B981",
    notes: String = "",
    showInConsolidated: Boolean = true,
    includeInCalculations: Boolean = true
): InvestmentItem {
    val resolvedInclude = if (showInConsolidated) true else includeInCalculations
    val inv = InvestmentItem(
        name = name,
        groupName = groupName,
        investmentAccountId = investmentAccountId,
        balance = max(0.0, balance),
        showInConsolidated = showInConsolidated,
        includeInCalculations = resolvedInclude,
        colorHex = colorHex,
        notes = notes
    )
    setInvestmentsInternal(investments.value + inv)
    save()
    cloudSyncService?.recordLocalMutation("investment_items", inv.id, SyncOperation.UPSERT, inv.toJson(false))
    return inv
}

fun FinancialDataStore.updateInvestment(investment: InvestmentItem) {
    val list = investments.value.toMutableList()
    val idx = list.indexOfFirst { it.id == investment.id }
    if (idx >= 0) {
        list[idx] = investment
        setInvestmentsInternal(list)
        save()
        cloudSyncService?.recordLocalMutation("investment_items", investment.id, SyncOperation.UPSERT, investment.toJson(false))
    }
}

fun FinancialDataStore.deleteInvestment(id: UUID) {
    val linkedTxIds = transactions.value.filter { it.linkedInvestmentId == id }.map { it.id }
    setTransactionsInternal(transactions.value.filterNot { it.linkedInvestmentId == id })
    setInvestmentsInternal(investments.value.filterNot { it.id == id })
    save()
    linkedTxIds.forEach { cloudSyncService?.recordLocalMutation("financial_transactions", it, SyncOperation.DELETE) }
    cloudSyncService?.recordLocalMutation("investment_items", id, SyncOperation.DELETE)
}

fun FinancialDataStore.toggleInvestmentConsolidated(investmentId: UUID) {
    val list = investments.value.toMutableList()
    val idx = list.indexOfFirst { it.id == investmentId }
    if (idx < 0) return
    val nextConsolidated = !list[idx].showInConsolidated
    val updated = list[idx].copy(
        showInConsolidated = nextConsolidated,
        includeInCalculations = if (nextConsolidated) true else list[idx].includeInCalculations
    )
    list[idx] = updated
    setInvestmentsInternal(list)
    syncFutureInvestmentRedemptionsVisibility(updated)
    save()
    cloudSyncService?.recordLocalMutation("investment_items", updated.id, SyncOperation.UPSERT, updated.toJson(false))
}

fun FinancialDataStore.toggleInvestmentIncludedInCalculations(investmentId: UUID) {
    val list = investments.value.toMutableList()
    val idx = list.indexOfFirst { it.id == investmentId }
    if (idx < 0) return
    val nextInclude = !list[idx].includeInCalculations
    val updated = list[idx].copy(
        includeInCalculations = nextInclude,
        showInConsolidated = if (!nextInclude) false else list[idx].showInConsolidated
    )
    list[idx] = updated
    setInvestmentsInternal(list)
    syncFutureInvestmentRedemptionsVisibility(updated)
    save()
    cloudSyncService?.recordLocalMutation("investment_items", updated.id, SyncOperation.UPSERT, updated.toJson(false))
}

private fun FinancialDataStore.syncFutureInvestmentRedemptionsVisibility(investment: InvestmentItem) {
    val countsInCalculations = investment.countsInProjectedCalculations
    val updatedTxs = transactions.value.map { tx ->
        if (tx.linkedInvestmentId == investment.id &&
            tx.transactionOrigin == TransactionOrigin.INVESTMENT_REDEMPTION &&
            !tx.isPaid
        ) {
            val next = tx.copy(ignoreInConsolidated = countsInCalculations)
            cloudSyncService?.recordLocalMutation("financial_transactions", next.id, SyncOperation.UPSERT, next.toJson(false))
            next
        } else tx
    }
    setTransactionsInternal(updatedTxs)
}

fun FinancialDataStore.recordInvestmentMovement(
    investmentId: UUID,
    type: InvestmentMovementType,
    amount: Double,
    sourceAccountId: UUID,
    dateMillis: Long = effectiveCurrentDateMillis,
    notes: String = ""
) {
    val list = investments.value.toMutableList()
    val idx = list.indexOfFirst { it.id == investmentId }
    if (idx < 0) return
    val inv = list[idx]
    val cleanAmount = abs(amount)
    val isFuture = isDateInFuture(dateMillis, effectiveCurrentDateMillis)

    val catId = if (type == InvestmentMovementType.DEPOSIT) investmentDepositCategoryId() else investmentRedemptionCategoryId()
    val txType = if (type == InvestmentMovementType.DEPOSIT) TransactionType.EXPENSE else TransactionType.INCOME
    val txOrigin = if (type == InvestmentMovementType.DEPOSIT) TransactionOrigin.INVESTMENT_DEPOSIT else TransactionOrigin.INVESTMENT_REDEMPTION
    val ignoreInConsol = if (type == InvestmentMovementType.WITHDRAWAL && isFuture) inv.countsInProjectedCalculations else false

    val tx = FinancialTransaction(
        name = "${type.title}: ${inv.name}",
        details = notes.ifBlank { "${type.title} em investimento" },
        amount = cleanAmount,
        date = dateMillis,
        type = txType,
        isPaid = !isFuture,
        categoryId = catId,
        accountId = sourceAccountId,
        ignoreInConsolidated = ignoreInConsol,
        linkedInvestmentId = inv.id,
        transactionOrigin = txOrigin,
        linkedEntityID = inv.id,
        profileId = account(sourceAccountId)?.profileId ?: activeProfileId.value
    )
    setTransactionsInternal(transactions.value + tx)

    val movement = InvestmentMovement(
        type = type,
        amount = cleanAmount,
        date = dateMillis,
        sourceAccountId = sourceAccountId,
        investmentAccountId = inv.investmentAccountId,
        notes = notes,
        generatedTransactionId = tx.id
    )
    val nextBalance = if (isFuture) inv.balance else {
        if (type == InvestmentMovementType.DEPOSIT) inv.balance + cleanAmount else max(0.0, inv.balance - cleanAmount)
    }
    val updatedInv = inv.copy(balance = nextBalance, movements = inv.movements + movement)
    list[idx] = updatedInv
    setInvestmentsInternal(list)

    save()
    cloudSyncService?.recordLocalMutation("financial_transactions", tx.id, SyncOperation.UPSERT, tx.toJson(false))
    cloudSyncService?.recordLocalMutation("investment_items", updatedInv.id, SyncOperation.UPSERT, updatedInv.toJson(false))
}

fun FinancialDataStore.contributeToInvestment(
    investmentId: UUID,
    amount: Double,
    sourceAccountId: UUID,
    dateMillis: Long = effectiveCurrentDateMillis,
    notes: String = ""
) = recordInvestmentMovement(investmentId, InvestmentMovementType.DEPOSIT, amount, sourceAccountId, dateMillis, notes)

fun FinancialDataStore.deleteInvestmentMovement(investmentId: UUID, movementId: UUID) {
    val list = investments.value.toMutableList()
    val idx = list.indexOfFirst { it.id == investmentId }
    if (idx < 0) return
    val inv = list[idx]
    val mov = inv.movements.firstOrNull { it.id == movementId } ?: return
    val linkedTx = mov.generatedTransactionId?.let { gid -> transactions.value.firstOrNull { it.id == gid } }
    val wasEffective = linkedTx?.isPaid ?: !isDateInFuture(mov.date, effectiveCurrentDateMillis)

    val nextBalance = if (wasEffective) {
        if (mov.type == InvestmentMovementType.DEPOSIT) max(0.0, inv.balance - mov.amount) else inv.balance + mov.amount
    } else inv.balance

    val updatedInv = inv.copy(balance = nextBalance, movements = inv.movements.filterNot { it.id == movementId })
    list[idx] = updatedInv
    setInvestmentsInternal(list)

    if (linkedTx != null) {
        setTransactionsInternal(transactions.value.filterNot { it.id == linkedTx.id })
        cloudSyncService?.recordLocalMutation("financial_transactions", linkedTx.id, SyncOperation.DELETE)
    }
    save()
    cloudSyncService?.recordLocalMutation("investment_items", updatedInv.id, SyncOperation.UPSERT, updatedInv.toJson(false))
}

// MARK: - Credit Contracts, Projections & Amortization

fun FinancialDataStore.currentContractPayoffBalance(contract: CreditContract): Double {
    if (contract.isSettled) return 0.0
    val explicit = contract.outstandingBalance
    if (explicit != null && explicit > 0.01) return explicit
    val rem = contractRemainingInstallmentsCount(contract)
    return if (contract.kind == CreditContractKind.LOAN) {
        LoanAmortizationEngine.calculatePayoffAmount(
            currentBalance = contract.totalContractedAmount,
            monthlyInterestRate = contract.cleanMonthlyInterestRate,
            installmentValue = contract.installmentAmount,
            remainingInstallments = rem
        )
    } else {
        contract.totalContractedAmount
    }
}

fun FinancialDataStore.contractRemainingInstallmentsCount(contract: CreditContract): Int {
    if (contract.isSettled) return 0
    val unpaidLinked = transactions.value.count {
        it.linkedContractId == contract.id && it.installmentIndex != null && !it.isPaid
    }
    if (unpaidLinked > 0) return unpaidLinked
    return max(0, contract.cleanTotalInstallments - contract.pastInstallmentsElapsedAtCreation)
}

fun FinancialDataStore.contractPaidNaturalInstallmentsCount(contract: CreditContract): Int {
    val paidLinked = transactions.value.count {
        it.linkedContractId == contract.id && it.installmentIndex != null && it.isPaid
    }
    return contract.pastInstallmentsElapsedAtCreation + paidLinked
}

fun FinancialDataStore.createCreditContract(
    kind: CreditContractKind,
    name: String,
    contractNumber: String? = null,
    loanSubtype: LoanSubtype? = LoanSubtype.CONSIGNADO,
    financingSubtype: FinancingSubtype? = FinancingSubtype.IMOVEL,
    amortizationSystem: AmortizationSystem = AmortizationSystem.PRICE,
    totalContractedAmount: Double,
    outstandingBalance: Double? = null,
    installmentAmount: Double,
    billingDay: Int,
    totalInstallments: Int,
    monthlyInterestRate: Double,
    accountId: UUID,
    categoryId: UUID? = null,
    pastInstallmentsElapsedAtCreation: Int = 0,
    firstFutureBillingDateMillis: Long? = null,
    annualNominalInterestRate: Double? = null,
    indexationRate: FinancingIndexation? = null,
    adminFee: Double? = null,
    insuranceFee: Double? = null,
    baseInstallmentAmount: Double? = null,
    bankDueDay: Int? = null,
    referenceDateMillis: Long? = null,
    maturityDateMillis: Long? = null,
    estimatedMonthlyTR: Double? = null,
    scheduledInstallments: List<ContractInstallmentScheduleItem>? = null,
    averageMonthlyInstallmentGrowth: Double? = null,
    notes: String = ""
): CreditContract {
    val resolvedCatId = categoryId ?: financingCategoryId()
    val safeTotal = max(totalInstallments, 1)
    val remCount = max(1, safeTotal - pastInstallmentsElapsedAtCreation)

    var avgGrowth = averageMonthlyInstallmentGrowth
    if (kind == CreditContractKind.FINANCING && amortizationSystem == AmortizationSystem.PRICE && avgGrowth == null && !scheduledInstallments.isNullOrEmpty() && scheduledInstallments.size >= 2) {
        val diff = scheduledInstallments.last().amount - scheduledInstallments.first().amount
        avgGrowth = max(0.0, diff / (scheduledInstallments.size - 1).toDouble())
    }

    val contract = CreditContract(
        kind = kind,
        name = name,
        contractNumber = contractNumber,
        loanSubtype = if (kind == CreditContractKind.LOAN) loanSubtype else null,
        financingSubtype = if (kind == CreditContractKind.FINANCING) financingSubtype else null,
        amortizationSystem = amortizationSystem,
        totalContractedAmount = abs(totalContractedAmount),
        outstandingBalance = outstandingBalance?.let { abs(it) } ?: abs(totalContractedAmount),
        installmentAmount = abs(installmentAmount),
        billingDay = billingDay.coerceIn(1, 31),
        totalInstallments = safeTotal,
        originalTotalInstallments = safeTotal,
        monthlyInterestRate = max(0.0, monthlyInterestRate),
        accountId = accountId,
        categoryId = resolvedCatId,
        pastInstallmentsElapsedAtCreation = pastInstallmentsElapsedAtCreation,
        notes = notes,
        annualNominalInterestRate = annualNominalInterestRate,
        indexationRate = indexationRate,
        adminFee = adminFee,
        insuranceFee = insuranceFee,
        baseInstallmentAmount = baseInstallmentAmount,
        bankDueDay = bankDueDay,
        referenceDate = referenceDateMillis,
        maturityDate = maturityDateMillis,
        estimatedMonthlyTR = estimatedMonthlyTR,
        scheduledInstallments = scheduledInstallments,
        averageMonthlyInstallmentGrowth = avgGrowth
    )

    setContractsInternal(contracts.value + contract)

    // Gera parcelas futuras a partir da data de referência (sem poluir passado)
    val anchorDate = firstFutureBillingDateMillis ?: run {
        val today = localDate(effectiveCurrentDateMillis)
        val dim = today.lengthOfMonth()
        val candidate = today.withDayOfMonth(min(contract.cleanBillingDay, dim))
        val firstLd = if (candidate.isBefore(today)) candidate.plusMonths(1) else candidate
        firstLd.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
    }
    val anchorLocal = localDate(anchorDate)
    val seriesId = UUID.randomUUID()
    val createdTxs = mutableListOf<FinancialTransaction>()
    val growthDec = avgGrowth?.let { LoanProjectionEngine.toDecimal(it) } ?: BigDecimal.ZERO

    for (offset in 0 until remCount) {
        val instNum = pastInstallmentsElapsedAtCreation + offset + 1
        val sched = scheduledInstallments?.getOrNull(offset)
        val txDate = if (sched != null && contract.kind == CreditContractKind.LOAN) {
            // Para consignado em folha usa billingDay do salário no mesmo mês do vencimento bancário
            val bankLd = localDate(sched.bankDueDate)
            val dim = bankLd.lengthOfMonth()
            bankLd.withDayOfMonth(min(contract.cleanBillingDay, dim)).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        } else {
            val ld = anchorLocal.plusMonths(offset.toLong())
            val dim = ld.lengthOfMonth()
            ld.withDayOfMonth(min(contract.cleanBillingDay, dim)).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        }
        val step = offset + 1
        val baseAmt = contract.installmentAmount
        val projCorr = if (growthDec > BigDecimal.ZERO) {
            LoanProjectionEngine.roundCurrency(BigDecimal(step).multiply(growthDec)).toDouble()
        } else null
        val finalAmt = when {
            sched != null -> sched.amount
            projCorr != null -> round((baseAmt + projCorr) * 100.0) / 100.0
            else -> baseAmt
        }
        val tx = FinancialTransaction(
            name = "${contract.name} ($instNum/$safeTotal)",
            details = "Parcela $instNum/$safeTotal • ${contract.subtypeDisplayName}",
            amount = finalAmt,
            date = txDate,
            type = TransactionType.EXPENSE,
            isPaid = false,
            categoryId = resolvedCatId,
            accountId = accountId,
            recurrenceMode = TransactionRecurrenceMode.INSTALLMENT,
            seriesGroupId = seriesId,
            installmentIndex = instNum,
            installmentTotal = safeTotal,
            linkedContractId = contract.id,
            linkedEntityID = contract.id,
            baseInstallmentRegisteredAmount = if (projCorr != null) baseAmt else null,
            projectedInstallmentCorrectionAmount = projCorr
        )
        createdTxs.add(tx)
        cloudSyncService?.recordLocalMutation("financial_transactions", tx.id, SyncOperation.UPSERT, tx.toJson(false))
    }

    setTransactionsInternal(transactions.value + createdTxs)
    save()
    cloudSyncService?.recordLocalMutation("credit_contracts", contract.id, SyncOperation.UPSERT, contract.toJson(false))
    return contract
}

fun FinancialDataStore.createContract(
    kind: CreditContractKind,
    name: String,
    amortizationSystem: AmortizationSystem,
    totalContractedAmount: Double,
    installmentAmount: Double,
    billingDay: Int,
    totalInstallments: Int,
    monthlyInterestRate: Double,
    accountId: UUID
): CreditContract = createCreditContract(
    kind = kind,
    name = name,
    loanSubtype = if (kind == CreditContractKind.LOAN) LoanSubtype.CONSIGNADO else null,
    financingSubtype = if (kind == CreditContractKind.FINANCING) FinancingSubtype.IMOVEL else null,
    amortizationSystem = amortizationSystem,
    totalContractedAmount = totalContractedAmount,
    outstandingBalance = totalContractedAmount,
    installmentAmount = installmentAmount,
    billingDay = billingDay,
    totalInstallments = totalInstallments,
    monthlyInterestRate = monthlyInterestRate,
    accountId = accountId
)

fun FinancialDataStore.deleteContract(contractId: UUID) {
    val txIds = transactions.value.filter { it.linkedContractId == contractId }.map { it.id }
    val planIds = amortizationPlans.value.filter { it.contractId == contractId }.map { it.id }
    setTransactionsInternal(transactions.value.filterNot { it.linkedContractId == contractId })
    setAmortizationPlansInternal(amortizationPlans.value.filterNot { it.contractId == contractId })
    setContractsInternal(contracts.value.filterNot { it.id == contractId })
    save()
    txIds.forEach { cloudSyncService?.recordLocalMutation("financial_transactions", it, SyncOperation.DELETE) }
    planIds.forEach { cloudSyncService?.recordLocalMutation("amortization_plans", it, SyncOperation.DELETE) }
    cloudSyncService?.recordLocalMutation("credit_contracts", contractId, SyncOperation.DELETE)
}

fun FinancialDataStore.recordAmortization(
    contractId: UUID,
    amountPaid: Double,
    mode: AmortizationRecalculationMode,
    accountId: UUID,
    dateMillis: Long = effectiveCurrentDateMillis,
    proRataInterest: Double = 0.0,
    notes: String = ""
): AmortizationRecord? {
    val list = contracts.value.toMutableList()
    val idx = list.indexOfFirst { it.id == contractId }
    if (idx < 0) return null
    val contract = list[idx]
    val prevBalance = currentContractPayoffBalance(contract)
    val prevRemaining = contractRemainingInstallmentsCount(contract)
    val prevInstallment = contract.installmentAmount
    val effectiveMode = if (contract.kind == CreditContractKind.LOAN) AmortizationRecalculationMode.REDUCE_TERM else mode

    val newBalance: Double
    val newRemaining: Int
    val newInstallment: Double
    val effectiveAmort: Double

    if (contract.kind == CreditContractKind.FINANCING) {
        val sim = AmortizationEngine.simulateExtraAmortization(
            currentBalance = prevBalance,
            annualNominalRate = contract.effectiveAnnualNominalRate,
            basePriceInstallment = contract.effectiveBaseInstallmentPrice,
            totalInstallmentAmount = prevInstallment,
            adminFee = contract.effectiveAdminFee,
            insuranceFee = contract.effectiveInsuranceFee,
            currentRemainingInstallments = prevRemaining,
            extraPayment = amountPaid,
            proRataInterest = proRataInterest,
            mode = effectiveMode
        )
        newBalance = sim.newBalance
        newRemaining = sim.newRemainingInstallments
        newInstallment = sim.newTotalInstallment
        effectiveAmort = sim.effectiveAmortization
    } else {
        val sim = LoanAmortizationEngine.simulateExtraAmortization(
            currentBalance = prevBalance,
            monthlyInterestRate = contract.cleanMonthlyInterestRate,
            installmentValue = prevInstallment,
            currentRemainingInstallments = prevRemaining,
            extraPayment = amountPaid,
            proRataInterest = proRataInterest,
            mode = effectiveMode
        )
        newBalance = sim.newBalance
        newRemaining = sim.newRemainingInstallments
        newInstallment = sim.newInstallmentAmount
        effectiveAmort = sim.effectiveAmortization
    }

    val isFullPayoff = newBalance <= 0.01 || newRemaining == 0
    val origin = if (isFullPayoff) TransactionOrigin.LOAN_PAYOFF else if (contract.kind == CreditContractKind.FINANCING) TransactionOrigin.FINANCING_AMORTIZATION else TransactionOrigin.LOAN_AMORTIZATION

    val amortTx = FinancialTransaction(
        name = if (isFullPayoff) "Quitação: ${contract.name}" else "Amortização Extra: ${contract.name}",
        details = notes.ifBlank { effectiveMode.shortTitle },
        amount = abs(amountPaid),
        date = dateMillis,
        type = TransactionType.EXPENSE,
        isPaid = true,
        categoryId = contract.categoryId,
        accountId = accountId,
        linkedContractId = contract.id,
        transactionOrigin = origin,
        linkedEntityID = contract.id
    )

    val record = AmortizationRecord(
        date = dateMillis,
        amountPaid = abs(amountPaid),
        mode = effectiveMode,
        previousInstallmentAmount = prevInstallment,
        newInstallmentAmount = newInstallment,
        previousRemainingInstallments = prevRemaining,
        newRemainingInstallments = newRemaining,
        accountId = accountId,
        transactionId = amortTx.id,
        notes = notes,
        effectiveAmortization = effectiveAmort,
        previousBalance = prevBalance
    )

    // Atualiza parcelas futuras abertas (reduzindo prazo ou parcela)
    val unpaidContractTxs = transactions.value
        .filter { it.linkedContractId == contractId && it.installmentIndex != null && !it.isPaid }
        .sortedWith(compareBy<FinancialTransaction> { it.date }.thenBy { it.installmentIndex ?: 0 })
    val keepIds = unpaidContractTxs.take(newRemaining).map { it.id }.toSet()
    val deletedIds = unpaidContractTxs.drop(newRemaining).map { it.id }

    val updatedTxs = transactions.value.filterNot { it.id in deletedIds }.map { tx ->
        if (tx.id in keepIds && effectiveMode == AmortizationRecalculationMode.REDUCE_INSTALLMENT && !isFullPayoff) {
            val next = tx.copy(amount = newInstallment)
            cloudSyncService?.recordLocalMutation("financial_transactions", next.id, SyncOperation.UPSERT, next.toJson(false))
            next
        } else tx
    } + amortTx

    val updatedContract = contract.copy(
        outstandingBalance = newBalance,
        installmentAmount = if (isFullPayoff) contract.installmentAmount else newInstallment,
        totalInstallments = contractPaidNaturalInstallmentsCount(contract) + newRemaining,
        extraAmortizedTotal = contract.extraAmortizedTotal + effectiveAmort,
        amortizationHistory = contract.amortizationHistory + record,
        isSettled = isFullPayoff,
        settledAmount = if (isFullPayoff) abs(amountPaid) else contract.settledAmount,
        settledDate = if (isFullPayoff) dateMillis else contract.settledDate,
        settledAccountId = if (isFullPayoff) accountId else contract.settledAccountId
    )
    list[idx] = updatedContract
    setContractsInternal(list)
    setTransactionsInternal(updatedTxs)
    save()

    deletedIds.forEach { cloudSyncService?.recordLocalMutation("financial_transactions", it, SyncOperation.DELETE) }
    cloudSyncService?.recordLocalMutation("financial_transactions", amortTx.id, SyncOperation.UPSERT, amortTx.toJson(false))
    cloudSyncService?.recordLocalMutation("credit_contracts", updatedContract.id, SyncOperation.UPSERT, updatedContract.toJson(false))
    return record
}

fun FinancialDataStore.amortizeContract(
    contractId: UUID,
    amountPaid: Double,
    mode: AmortizationRecalculationMode,
    accountId: UUID,
    dateMillis: Long = effectiveCurrentDateMillis
) = recordAmortization(contractId, amountPaid, mode, accountId, dateMillis)

fun FinancialDataStore.settleContract(
    contractId: UUID,
    finalPayoffAmount: Double,
    accountId: UUID,
    dateMillis: Long = effectiveCurrentDateMillis
) {
    val list = contracts.value.toMutableList()
    val idx = list.indexOfFirst { it.id == contractId }
    if (idx < 0) return
    val contract = list[idx]

    val settleTx = FinancialTransaction(
        name = "Quitação Total: ${contract.name}",
        details = "Liquidação antecipada do contrato",
        amount = abs(finalPayoffAmount),
        date = dateMillis,
        type = TransactionType.EXPENSE,
        isPaid = true,
        categoryId = contract.categoryId,
        accountId = accountId,
        linkedContractId = contract.id,
        transactionOrigin = TransactionOrigin.CONTRACT_SETTLEMENT,
        linkedEntityID = contract.id
    )
    val removedFutureIds = transactions.value
        .filter { it.linkedContractId == contractId && !it.isPaid }
        .map { it.id }

    setTransactionsInternal(transactions.value.filterNot { it.id in removedFutureIds } + settleTx)
    val updated = contract.copy(
        outstandingBalance = 0.0,
        isSettled = true,
        settledAmount = abs(finalPayoffAmount),
        settledDate = dateMillis,
        settledAccountId = accountId
    )
    list[idx] = updated
    setContractsInternal(list)
    save()

    removedFutureIds.forEach { cloudSyncService?.recordLocalMutation("financial_transactions", it, SyncOperation.DELETE) }
    cloudSyncService?.recordLocalMutation("financial_transactions", settleTx.id, SyncOperation.UPSERT, settleTx.toJson(false))
    cloudSyncService?.recordLocalMutation("credit_contracts", updated.id, SyncOperation.UPSERT, updated.toJson(false))
}

// MARK: - Projection Scenarios & Amortization Plans

fun FinancialDataStore.projectionForContract(contractId: UUID, planOverride: AmortizationPlan? = null): LoanProjectionResult? {
    val c = contract(contractId) ?: return null
    val unpaid = transactions.value.filter { it.linkedContractId == contractId && it.installmentIndex != null && !it.isPaid }
    val plan = planOverride ?: amortizationPlan(contractId)
    return LoanProjectionEngine.simulate(
        contract = c,
        unpaidInstallmentTransactions = unpaid,
        currentRealBalanceDouble = currentContractPayoffBalance(c),
        plan = plan,
        zone = zone
    )
}

fun FinancialDataStore.activeProjectionSnapshot(): ActiveProjectionSnapshot {
    val currentScenario = budgetProjectionScenario.value
    if (currentScenario == BudgetProjectionScenario.REAL_BASE) return ActiveProjectionSnapshot()
    cachedProjectionSnapshot?.let { if (cachedProjectionScenario == currentScenario) return it }

    val shadowed = mutableSetOf<UUID>()
    val projected = mutableMapOf<UUID, BigDecimal>()
    val payoffIds = mutableSetOf<UUID>()
    val results = mutableMapOf<UUID, LoanProjectionResult>()

    for (plan in amortizationPlans.value) {
        val c = contract(plan.contractId) ?: continue
        if (c.isSettled) continue
        val pendingItems = plan.items.filter { it.status == PlannedAmortizationStatus.PENDING }
        if (pendingItems.isEmpty()) continue
        val res = projectionForContract(c.id, plan) ?: continue
        results[c.id] = res
        shadowed.addAll(res.shadowedInstallmentTransactionIds)
        projected.putAll(res.activeInstallmentProjectedAmounts)
        pendingItems.forEach { item ->
            val outcome = res.plannedItemOutcomes[item.id]
            if (outcome != null && (outcome.isFullPayoffStep.value || outcome.remainingBalanceAfter <= BigDecimal("0.01"))) {
                item.linkedTransactionId?.let { payoffIds.add(it) }
            }
        }
        res.timeline.filter { it.kind == LoanTimelineEventKind.REGULAR_INSTALLMENT && it.finalBalance <= BigDecimal("0.01") }
            .forEach { row ->
                runCatching { UUID.fromString(row.id.removePrefix("tx_")) }.getOrNull()?.let { payoffIds.add(it) }
            }
    }

    val snap = ActiveProjectionSnapshot(shadowed, projected, payoffIds, results)
    cachedProjectionSnapshot = snap
    cachedProjectionScenario = currentScenario
    return snap
}

fun FinancialDataStore.isTransactionVisibleInCurrentScenario(tx: FinancialTransaction): Boolean {
    if (tx.transactionOrigin == TransactionOrigin.PLANNED_AMORTIZATION) {
        if (budgetProjectionScenario.value != BudgetProjectionScenario.WITH_PLANNING) return false
        val cId = tx.linkedContractId ?: return false
        val plan = amortizationPlan(cId) ?: return false
        val item = plan.items.firstOrNull { it.linkedTransactionId == tx.id } ?: return false
        return item.status == PlannedAmortizationStatus.PENDING
    }
    return true
}

fun FinancialDataStore.effectiveTransactionAmount(tx: FinancialTransaction): Double {
    if (tx.transactionOrigin == TransactionOrigin.PLANNED_AMORTIZATION) {
        if (budgetProjectionScenario.value != BudgetProjectionScenario.WITH_PLANNING) return 0.0
        val cId = tx.linkedContractId ?: return 0.0
        val plan = amortizationPlan(cId) ?: return 0.0
        val item = plan.items.firstOrNull { it.linkedTransactionId == tx.id } ?: return 0.0
        if (item.status != PlannedAmortizationStatus.PENDING) return 0.0
        val outcome = activeProjectionSnapshot().resultsByContractId[cId]?.plannedItemOutcomes?.get(item.id)
        return outcome?.effectiveAmortization?.toDouble() ?: item.amountDouble
    }
    if (budgetProjectionScenario.value == BudgetProjectionScenario.WITH_PLANNING &&
        tx.linkedContractId != null && tx.installmentIndex != null && !tx.isPaid
    ) {
        val snap = activeProjectionSnapshot()
        if (tx.id in snap.shadowedTxIds) return 0.0
        snap.projectedInstallmentAmounts[tx.id]?.let { return it.toDouble() }
    }
    return tx.cleanAmount
}

fun FinancialDataStore.effectiveSignedTransactionAmount(tx: FinancialTransaction): Double {
    val amt = effectiveTransactionAmount(tx)
    return if (tx.type == TransactionType.INCOME) amt else -amt
}

fun FinancialDataStore.transactionProjectionStatus(tx: FinancialTransaction): ProjectedInstallmentStatus {
    if (tx.transactionOrigin == TransactionOrigin.PLANNED_AMORTIZATION) return ProjectedInstallmentStatus.PENDING_AMORTIZATION
    if (budgetProjectionScenario.value == BudgetProjectionScenario.WITH_PLANNING &&
        tx.linkedContractId != null && tx.installmentIndex != null && !tx.isPaid &&
        tx.id in activeProjectionSnapshot().shadowedTxIds
    ) {
        return ProjectedInstallmentStatus.SHADOWED
    }
    return ProjectedInstallmentStatus.ACTIVE
}

fun FinancialDataStore.isPlannedAmortizationFullPayoff(tx: FinancialTransaction): Boolean =
    budgetProjectionScenario.value == BudgetProjectionScenario.WITH_PLANNING && tx.id in activeProjectionSnapshot().payoffTxIds

fun FinancialDataStore.installmentCorrectionBreakdown(tx: FinancialTransaction): InstallmentCorrectionBreakdown? {
    val base = tx.baseInstallmentRegisteredAmount ?: return null
    val proj = tx.projectedInstallmentCorrectionAmount ?: max(0.0, tx.cleanAmount - base)
    val c = contract(tx.linkedContractId)
    val step = max(1, (tx.installmentIndex ?: 1) - (c?.pastInstallmentsElapsedAtCreation ?: 0))
    return InstallmentCorrectionBreakdown(
        baseRegisteredAmount = base,
        projectedCorrectionAmount = proj,
        confirmedRealCorrectionAmount = tx.confirmedRealInterestCorrectionAmount,
        futureMonthStep = step
    )
}

fun FinancialDataStore.confirmContractInstallmentPayment(
    transactionId: UUID,
    realPaidAmount: Double,
    paymentDateMillis: Long = effectiveCurrentDateMillis
) {
    val list = transactions.value.toMutableList()
    val idx = list.indexOfFirst { it.id == transactionId }
    if (idx < 0) return
    val tx = list[idx]
    val base = tx.baseInstallmentRegisteredAmount ?: tx.cleanAmount
    val realClean = max(0.01, round(abs(realPaidAmount) * 100.0) / 100.0)
    val corr = max(0.0, round((realClean - base) * 100.0) / 100.0)
    val updated = tx.copy(
        amount = realClean,
        isPaid = true,
        date = if (isDateInFuture(tx.date, paymentDateMillis)) paymentDateMillis else tx.date,
        confirmedRealInterestCorrectionAmount = corr
    )
    list[idx] = updated
    setTransactionsInternal(list)
    save()
    cloudSyncService?.recordLocalMutation("financial_transactions", updated.id, SyncOperation.UPSERT, updated.toJson(false))
}

fun FinancialDataStore.saveAmortizationPlan(plan: AmortizationPlan) {
    val list = amortizationPlans.value.toMutableList()
    val idx = list.indexOfFirst { it.contractId == plan.contractId }
    val updated = plan.copy(updatedAt = effectiveCurrentDateMillis)
    if (idx >= 0) list[idx] = updated else list.add(updated)
    setAmortizationPlansInternal(list)
    syncPlannedAmortizationTransactions(updated.contractId, saveAfter = false)
    save()
    cloudSyncService?.recordLocalMutation("amortization_plans", updated.id, SyncOperation.UPSERT, updated.toJson(false))
}

fun FinancialDataStore.deleteAmortizationPlan(contractId: UUID) {
    val plan = amortizationPlan(contractId) ?: return
    val linkedIds = transactions.value
        .filter { it.linkedContractId == contractId && it.transactionOrigin == TransactionOrigin.PLANNED_AMORTIZATION && !it.isPaid }
        .map { it.id }
    setTransactionsInternal(transactions.value.filterNot { it.id in linkedIds })
    setAmortizationPlansInternal(amortizationPlans.value.filterNot { it.contractId == contractId })
    save()
    linkedIds.forEach { cloudSyncService?.recordLocalMutation("financial_transactions", it, SyncOperation.DELETE) }
    cloudSyncService?.recordLocalMutation("amortization_plans", plan.id, SyncOperation.DELETE)
}

fun FinancialDataStore.generateAutomaticAmortizationPlan(
    contractId: UUID,
    billingDay: Int,
    incomeCommitmentPercentage: BigDecimal,
    mode: AmortizationRecalculationMode,
    estimatedMonthlyTR: BigDecimal
): AmortizationPlan? {
    val c = contract(contractId) ?: return null
    val unpaid = transactions.value.filter { it.linkedContractId == contractId && it.installmentIndex != null && !it.isPaid }
    val items = LoanProjectionEngine.generateAutomaticPlanItems(
        contract = c,
        unpaidInstallmentTransactions = unpaid,
        currentRealBalanceDouble = currentContractPayoffBalance(c),
        billingDay = billingDay,
        incomeCommitmentPercentage = incomeCommitmentPercentage,
        mode = mode,
        estimatedMonthlyTR = estimatedMonthlyTR,
        monthlySurplusProvider = { monthMillis ->
            val kpi = buildUnifiedFinancialKPISummary(monthMillis, isAnnual = false)
            BigDecimal.valueOf(max(0.0, kpi.surplusAfterPlanning))
        },
        zone = zone
    )
    return AmortizationPlan(
        id = amortizationPlan(contractId)?.id ?: UUID.randomUUID(),
        contractId = contractId,
        generationMode = AmortizationPlanGenerationMode.AUTOMATIC,
        billingDay = billingDay,
        incomeCommitmentPercentage = incomeCommitmentPercentage,
        defaultRecalculationMode = mode,
        estimatedMonthlyTR = estimatedMonthlyTR,
        items = items
    )
}

fun FinancialDataStore.syncPlannedAmortizationTransactions(contractId: UUID, saveAfter: Boolean = true) {
    val c = contract(contractId) ?: return
    val planIndex = amortizationPlans.value.indexOfFirst { it.contractId == contractId }
    if (planIndex < 0) return
    val plan = amortizationPlans.value[planIndex]
    val txList = transactions.value.toMutableList()
    val validPendingLinkIds = mutableSetOf<UUID>()

    val updatedItems = plan.items.map { item ->
        if (item.status == PlannedAmortizationStatus.PENDING) {
            val existingIdx = item.linkedTransactionId?.let { lid -> txList.indexOfFirst { it.id == lid } } ?: -1
            val tx = if (existingIdx >= 0) {
                txList[existingIdx].copy(
                    name = "Aporte Planejado: ${c.name}",
                    details = item.notes.ifBlank { "${item.source.rawValue} • ${item.mode.shortTitle}" },
                    amount = item.amountDouble,
                    date = item.date,
                    accountId = c.accountId,
                    categoryId = c.categoryId,
                    isPaid = false
                )
            } else {
                FinancialTransaction(
                    name = "Aporte Planejado: ${c.name}",
                    details = item.notes.ifBlank { "${item.source.rawValue} • ${item.mode.shortTitle}" },
                    amount = item.amountDouble,
                    date = item.date,
                    type = TransactionType.EXPENSE,
                    isPaid = false,
                    categoryId = c.categoryId,
                    accountId = c.accountId,
                    linkedContractId = c.id,
                    transactionOrigin = TransactionOrigin.PLANNED_AMORTIZATION,
                    linkedEntityID = item.id
                )
            }
            if (existingIdx >= 0) txList[existingIdx] = tx else txList.add(tx)
            validPendingLinkIds.add(tx.id)
            cloudSyncService?.recordLocalMutation("financial_transactions", tx.id, SyncOperation.UPSERT, tx.toJson(false))
            item.copy(linkedTransactionId = tx.id)
        } else item
    }

    // Remove órfãs não pagas de planejamento desse contrato
    val orphanIds = txList.filter {
        it.linkedContractId == contractId &&
            it.transactionOrigin == TransactionOrigin.PLANNED_AMORTIZATION &&
            !it.isPaid &&
            it.id !in validPendingLinkIds
    }.map { it.id }
    txList.removeAll { it.id in orphanIds }
    orphanIds.forEach { cloudSyncService?.recordLocalMutation("financial_transactions", it, SyncOperation.DELETE) }

    val plansMut = amortizationPlans.value.toMutableList()
    plansMut[planIndex] = plan.copy(items = updatedItems)
    setAmortizationPlansInternal(plansMut)
    setTransactionsInternal(txList)
    if (saveAfter) save()
}

fun FinancialDataStore.validateExpiredAmortizationPlans(referenceNowMillis: Long = effectiveCurrentDateMillis) {
    var changed = false
    val updatedPlans = amortizationPlans.value.map { plan ->
        val (validated, expiredNow) = PlanExpirationValidator.validateAndExpireOverdueItems(plan, referenceNowMillis, zone)
        if (expiredNow.isNotEmpty()) {
            changed = true
            val expiredLinkIds = expiredNow.mapNotNull { it.linkedTransactionId }.toSet()
            if (expiredLinkIds.isNotEmpty()) {
                setTransactionsInternal(transactions.value.filterNot { it.id in expiredLinkIds })
                expiredLinkIds.forEach { cloudSyncService?.recordLocalMutation("financial_transactions", it, SyncOperation.DELETE) }
            }
            cloudSyncService?.recordLocalMutation("amortization_plans", validated.id, SyncOperation.UPSERT, validated.toJson(false))
        }
        validated
    }
    if (changed) {
        setAmortizationPlansInternal(updatedPlans)
        save()
    }
}

fun FinancialDataStore.confirmPlannedAmortizationByTransactionId(txId: UUID, paymentDateMillis: Long = effectiveCurrentDateMillis): Boolean {
    for (plan in amortizationPlans.value) {
        val item = plan.items.firstOrNull { it.linkedTransactionId == txId } ?: continue
        return confirmPlannedAmortizationPayment(plan.contractId, item.id, paymentDateMillis)
    }
    return false
}

fun FinancialDataStore.confirmPlannedAmortizationPayment(
    contractId: UUID,
    itemId: UUID,
    paymentDateMillis: Long = effectiveCurrentDateMillis
): Boolean {
    val planIdx = amortizationPlans.value.indexOfFirst { it.contractId == contractId }
    if (planIdx < 0) return false
    val plan = amortizationPlans.value[planIdx]
    val item = plan.items.firstOrNull { it.id == itemId } ?: return false
    val contract = contract(contractId) ?: return false

    item.linkedTransactionId?.let { lid ->
        setTransactionsInternal(transactions.value.filterNot { it.id == lid })
        cloudSyncService?.recordLocalMutation("financial_transactions", lid, SyncOperation.DELETE)
    }

    val rec = recordAmortization(
        contractId = contractId,
        amountPaid = item.amountDouble,
        mode = item.mode,
        accountId = contract.accountId,
        dateMillis = paymentDateMillis,
        notes = "Efetivação de aporte planejado (${item.source.rawValue})"
    )
    if (rec != null) {
        val plansMut = amortizationPlans.value.toMutableList()
        val nextItems = plan.items.map {
            if (it.id == itemId) it.copy(status = PlannedAmortizationStatus.EXECUTED, linkedTransactionId = rec.transactionId) else it
        }
        plansMut[planIdx] = plan.copy(items = nextItems, updatedAt = effectiveCurrentDateMillis)
        setAmortizationPlansInternal(plansMut)
        save()
        cloudSyncService?.recordLocalMutation("amortization_plans", plansMut[planIdx].id, SyncOperation.UPSERT, plansMut[planIdx].toJson(false))
        return true
    }
    return false
}

fun FinancialDataStore.rescheduleExpiredAmortization(contractId: UUID, itemId: UUID, newDateMillis: Long) {
    val idx = amortizationPlans.value.indexOfFirst { it.contractId == contractId }
    if (idx < 0) return
    val plan = amortizationPlans.value[idx]
    val updated = plan.copy(
        items = plan.items.map {
            if (it.id == itemId) it.copy(date = newDateMillis, status = PlannedAmortizationStatus.PENDING) else it
        },
        updatedAt = effectiveCurrentDateMillis
    )
    saveAmortizationPlan(updated)
}

fun FinancialDataStore.skipExpiredAmortization(contractId: UUID, itemId: UUID) {
    val idx = amortizationPlans.value.indexOfFirst { it.contractId == contractId }
    if (idx < 0) return
    val plan = amortizationPlans.value[idx]
    val updated = plan.copy(
        items = plan.items.map {
            if (it.id == itemId) it.copy(status = PlannedAmortizationStatus.SKIPPED) else it
        },
        updatedAt = effectiveCurrentDateMillis
    )
    saveAmortizationPlan(updated)
}

// MARK: - Relational Rollback on Transaction Deletion

fun FinancialDataStore.revertLinkedEntities(tx: FinancialTransaction) {
    // 1. Investimentos
    tx.linkedInvestmentId?.let { invId ->
        val invList = investments.value.toMutableList()
        val idx = invList.indexOfFirst { it.id == invId }
        if (idx >= 0) {
            val inv = invList[idx]
            val matchingMov = inv.movements.firstOrNull { it.generatedTransactionId == tx.id }
            val nextBalance = if (tx.isPaid) {
                if (tx.type == TransactionType.EXPENSE) max(0.0, inv.balance - tx.cleanAmount) else inv.balance + tx.cleanAmount
            } else inv.balance
            val updatedInv = inv.copy(
                balance = nextBalance,
                movements = if (matchingMov != null) inv.movements.filterNot { it.id == matchingMov.id } else inv.movements
            )
            invList[idx] = updatedInv
            setInvestmentsInternal(invList)
            cloudSyncService?.recordLocalMutation("investment_items", updatedInv.id, SyncOperation.UPSERT, updatedInv.toJson(false))
        }
    }

    // 2. Dívidas
    tx.linkedDebtId?.let { debtId ->
        val dList = debts.value.toMutableList()
        val idx = dList.indexOfFirst { it.id == debtId }
        if (idx >= 0) {
            val updated = dList[idx].copy(isPaid = false, negotiatedAmount = null, paidDate = null, paidFromAccountId = null, paymentTransactionId = null)
            dList[idx] = updated
            setDebtsInternal(dList)
            cloudSyncService?.recordLocalMutation("debt_items", updated.id, SyncOperation.UPSERT, updated.toJson(false))
        }
    }

    // 3. Fatura de Cartão (liquidação)
    if (tx.isCardInvoicePayment && tx.creditCardId != null && tx.creditCardInvoiceYearMonthKey != null) {
        val invList = creditCardInvoices.value.toMutableList()
        val idx = invList.indexOfFirst { it.creditCardId == tx.creditCardId && it.yearMonthKey == tx.creditCardInvoiceYearMonthKey }
        if (idx >= 0) {
            val updated = invList[idx].copy(isPaid = false, paidAmount = null, paidDate = null, paidFromAccountId = null, paymentTransactionId = null)
            invList[idx] = updated
            setCreditCardInvoicesInternal(invList)
            cloudSyncService?.recordLocalMutation("credit_card_invoices", updated.id, SyncOperation.UPSERT, updated.toJson(false))
        }
    }

    // 4. Contratos (amortização / quitação)
    tx.linkedContractId?.let { cId ->
        val cList = contracts.value.toMutableList()
        val idx = cList.indexOfFirst { it.id == cId }
        if (idx >= 0) {
            val c = cList[idx]
            val rec = c.amortizationHistory.firstOrNull { it.transactionId == tx.id }
            if (rec != null) {
                val restoredBalance = rec.previousBalance ?: (currentContractPayoffBalance(c) + (rec.effectiveAmortization ?: rec.amountPaid))
                val updated = c.copy(
                    outstandingBalance = restoredBalance,
                    installmentAmount = rec.previousInstallmentAmount,
                    totalInstallments = contractPaidNaturalInstallmentsCount(c) + rec.previousRemainingInstallments,
                    extraAmortizedTotal = max(0.0, c.extraAmortizedTotal - (rec.effectiveAmortization ?: rec.amountPaid)),
                    amortizationHistory = c.amortizationHistory.filterNot { it.id == rec.id },
                    isSettled = false,
                    settledAmount = null,
                    settledDate = null,
                    settledAccountId = null
                )
                cList[idx] = updated
                setContractsInternal(cList)
                cloudSyncService?.recordLocalMutation("credit_contracts", updated.id, SyncOperation.UPSERT, updated.toJson(false))
            } else if (tx.transactionOrigin == TransactionOrigin.CONTRACT_SETTLEMENT) {
                val updated = c.copy(
                    outstandingBalance = c.totalContractedAmount,
                    isSettled = false,
                    settledAmount = null,
                    settledDate = null,
                    settledAccountId = null
                )
                cList[idx] = updated
                setContractsInternal(cList)
                cloudSyncService?.recordLocalMutation("credit_contracts", updated.id, SyncOperation.UPSERT, updated.toJson(false))
            }
        }
    }
    if (tx.effectiveOrigin == TransactionOrigin.PROFILE_TRANSFER) {
        tx.linkedProfileTransactionId?.let { mirrorId ->
            setTransactionsInternal(transactions.value.filterNot { it.id == mirrorId })
            cloudSyncService?.recordLocalMutation("financial_transactions", mirrorId, SyncOperation.DELETE)
        }
    }
}
