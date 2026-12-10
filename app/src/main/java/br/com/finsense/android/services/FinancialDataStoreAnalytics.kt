package br.com.finsense.android.services

import br.com.finsense.android.designsystem.AppFormatters
import br.com.finsense.android.models.*
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// MARK: - Provisions & Quotas (with Temporal Scopes)

fun FinancialDataStore.provisionEnvelopes(monthReferenceMillis: Long): List<CategoryProvisionEnvelope> {
    val ld = localDate(monthReferenceMillis)
    val ymKey = ld.year * 100 + ld.monthValue
    val monthTxs = transactionsForMonth(monthReferenceMillis)
    val byCat = activeProvisions.groupBy { it.categoryId }
    val result = mutableListOf<CategoryProvisionEnvelope>()

    for ((catId, rules) in byCat) {
        val cat = category(catId) ?: continue
        if (cat.type != TransactionType.EXPENSE) continue

        val exact = rules.firstOrNull { it.yearMonthKey == ymKey && !(it.excludedYearMonthKeys?.contains(ymKey) ?: false) }
        val inherited = if (exact == null) {
            rules.filter {
                it.yearMonthKey < ymKey &&
                    it.repeatForFutureMonths &&
                    !(it.excludedYearMonthKeys?.contains(ymKey) ?: false)
            }.maxByOrNull { it.yearMonthKey }
        } else null

        val activeRule = exact ?: inherited ?: continue
        val estimated = activeRule.monthlyOverrides?.get(ymKey) ?: activeRule.cleanAmount
        if (estimated <= 0.0) continue

        val realized = monthTxs
            .filter { it.categoryId == catId && it.type == TransactionType.EXPENSE && it.linkedQuotaId == null && !it.isCardInvoicePayment }
            .sumOf { effectiveTransactionAmount(it) }

        val remaining = max(0.0, estimated - realized)
        val exceeded = max(0.0, realized - estimated)
        val ratio = if (estimated > 0.0) realized / estimated else 0.0
        val level = when {
            exceeded > 0.001 -> ProvisionStatusLevel.EXCEEDED
            ratio >= 0.85 -> ProvisionStatusLevel.WARNING
            else -> ProvisionStatusLevel.NORMAL
        }
        result.add(
            CategoryProvisionEnvelope(
                id = UUID.nameUUIDFromBytes("${catId}_$ymKey".toByteArray()),
                provisionId = activeRule.id,
                category = cat,
                year = ld.year,
                month = ld.monthValue,
                estimatedAmount = estimated,
                realizedAmount = realized,
                remainingProvision = remaining,
                exceededAmount = exceeded,
                progressRatio = ratio,
                statusLevel = level,
                isInheritedFromPreviousMonth = BoolBox(inherited != null)
            )
        )
    }
    return result.sortedBy { it.category.name }
}

fun FinancialDataStore.setProvision(
    categoryId: UUID,
    amount: Double,
    year: Int,
    month: Int,
    repeatForFutureMonths: Boolean = true
) {
    val cleanMonth = month.coerceIn(1, 12)
    val ymKey = year * 100 + cleanMonth
    val list = provisions.value.toMutableList()
    val mainId = mainProfile?.id
    val activeId = activeProfileId.value
    val exactIdx = list.indexOfFirst { it.categoryId == categoryId && it.yearMonthKey == ymKey && (it.profileId ?: mainId) == activeId }
    val cleanAmount = max(0.0, amount)

    val saved = if (exactIdx >= 0) {
        val next = list[exactIdx].copy(
            estimatedAmount = cleanAmount,
            repeatForFutureMonths = repeatForFutureMonths,
            excludedYearMonthKeys = list[exactIdx].excludedYearMonthKeys?.minus(ymKey)
        )
        list[exactIdx] = next
        next
    } else {
        val created = CategoryProvision(
            categoryId = categoryId,
            year = year,
            month = cleanMonth,
            estimatedAmount = cleanAmount,
            repeatForFutureMonths = repeatForFutureMonths,
            profileId = activeId
        )
        list.add(created)
        created
    }
    setProvisionsInternal(list)
    save()
    cloudSyncService?.recordLocalMutation("category_provisions", saved.id, SyncOperation.UPSERT, saved.toJson(false))
}

fun FinancialDataStore.deleteCategoryProvision(
    categoryId: UUID,
    monthReferenceMillis: Long,
    scope: ProvisionDeleteScope
) {
    val ld = localDate(monthReferenceMillis)
    val targetKey = ld.year * 100 + ld.monthValue
    val list = provisions.value.toMutableList()

    when (scope) {
        ProvisionDeleteScope.ALL_OCCURRENCES -> {
            val removedIds = list.filter { it.categoryId == categoryId }.map { it.id }
            list.removeAll { it.categoryId == categoryId }
            setProvisionsInternal(list)
            save()
            removedIds.forEach { cloudSyncService?.recordLocalMutation("category_provisions", it, SyncOperation.DELETE) }
        }
        ProvisionDeleteScope.ONLY_THIS_MONTH -> {
            val idx = list.withIndex()
                .filter { it.value.categoryId == categoryId && it.value.yearMonthKey <= targetKey }
                .maxByOrNull { it.value.yearMonthKey }?.index ?: return
            val target = list[idx]
            if (target.repeatForFutureMonths) {
                val updated = target.copy(
                    excludedYearMonthKeys = (target.excludedYearMonthKeys ?: emptySet()) + targetKey,
                    monthlyOverrides = target.monthlyOverrides?.minus(targetKey)
                )
                list[idx] = updated
                setProvisionsInternal(list)
                save()
                cloudSyncService?.recordLocalMutation("category_provisions", updated.id, SyncOperation.UPSERT, updated.toJson(false))
            } else if (target.yearMonthKey == targetKey) {
                list.removeAt(idx)
                setProvisionsInternal(list)
                save()
                cloudSyncService?.recordLocalMutation("category_provisions", target.id, SyncOperation.DELETE)
            }
        }
        ProvisionDeleteScope.FROM_THIS_MONTH_ONWARD -> {
            val deletedFuture = list.filter { it.categoryId == categoryId && it.yearMonthKey > targetKey }.map { it.id }
            list.removeAll { it.categoryId == categoryId && it.yearMonthKey > targetKey }
            for (i in list.indices) {
                if (list[i].categoryId == categoryId) {
                    val cleanedOverrides = list[i].monthlyOverrides?.filterKeys { it < targetKey }
                    val cleanedExcluded = list[i].excludedYearMonthKeys?.filter { it < targetKey }?.toSet()
                    list[i] = list[i].copy(monthlyOverrides = cleanedOverrides, excludedYearMonthKeys = cleanedExcluded)
                }
            }
            val priorRecurringExists = list.any {
                it.categoryId == categoryId && it.yearMonthKey < targetKey && it.repeatForFutureMonths && it.cleanAmount > 0.0
            }
            val exactIdx = list.indexOfFirst { it.categoryId == categoryId && it.yearMonthKey == targetKey }
            if (priorRecurringExists) {
                val stopper = if (exactIdx >= 0) {
                    list[exactIdx].copy(estimatedAmount = 0.0, repeatForFutureMonths = true).also { list[exactIdx] = it }
                } else {
                    CategoryProvision(
                        categoryId = categoryId,
                        year = ld.year,
                        month = ld.monthValue,
                        estimatedAmount = 0.0,
                        repeatForFutureMonths = true
                    ).also { list.add(it) }
                }
                setProvisionsInternal(list)
                save()
                deletedFuture.forEach { cloudSyncService?.recordLocalMutation("category_provisions", it, SyncOperation.DELETE) }
                cloudSyncService?.recordLocalMutation("category_provisions", stopper.id, SyncOperation.UPSERT, stopper.toJson(false))
            } else {
                var removedExactId: UUID? = null
                if (exactIdx >= 0) {
                    removedExactId = list[exactIdx].id
                    list.removeAt(exactIdx)
                }
                setProvisionsInternal(list)
                save()
                deletedFuture.forEach { cloudSyncService?.recordLocalMutation("category_provisions", it, SyncOperation.DELETE) }
                removedExactId?.let { cloudSyncService?.recordLocalMutation("category_provisions", it, SyncOperation.DELETE) }
            }
        }
    }
}

private fun normalizedQuotaText(text: String): String {
    val decomposed = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD)
    return decomposed.replace("\\p{Mn}+".toRegex(), "").lowercase(Locale("pt", "BR")).trim()
}

private val QUOTA_TITLE_UNITS_REGEX = Regex("^(.*?)\\s*\\((\\d+)\\s*(?:un\\.?|x)\\)$")

private fun parseQuotaTitleAndUnits(txName: String): Pair<String, Int?> {
    var normalized = normalizedQuotaText(txName)
    if (normalized.startsWith("aporte:")) {
        normalized = normalized.removePrefix("aporte:").trim()
    }
    val match = QUOTA_TITLE_UNITS_REGEX.matchEntire(normalized) ?: return normalized to null
    val base = match.groupValues[1].trim().ifEmpty { normalized }
    val units = match.groupValues[2].toIntOrNull()
    return base to units
}

private fun isQuotaRedemptionCandidate(tx: FinancialTransaction): Boolean {
    if (tx.linkedQuotaId != null ||
        tx.linkedQuotaUnits != null ||
        tx.linkedQuotaYearMonthKey != null ||
        tx.transactionOrigin == TransactionOrigin.QUOTA_ALLOCATION
    ) {
        return true
    }
    val normalizedDetails = normalizedQuotaText(tx.details)
    return normalizedDetails.startsWith("baixa de cota") ||
        normalizedDetails.startsWith("aporte via planejamento de investimento")
}

private data class ResolvedQuotaDescriptor(
    val seriesId: UUID,
    val active: CategoryQuotaRule,
    val seriesRuleIds: Set<UUID>,
    val name: String,
    val normalizedName: String,
    val plannedQty: Int,
    val unitPrice: Double
)

fun FinancialDataStore.calculateQuotaEnvelopes(monthReferenceMillis: Long): List<CategoryQuotaEnvelope> {
    val ld = localDate(monthReferenceMillis)
    val ymKey = ld.year * 100 + ld.monthValue
    val monthExpenses = transactionsForMonth(monthReferenceMillis).filter {
        it.type == TransactionType.EXPENSE && !it.ignoreInConsolidated && !it.isCardInvoicePayment
    }
    val bySeries = activeCategoryQuotas.groupBy { it.seriesId }

    val descriptors = mutableListOf<ResolvedQuotaDescriptor>()
    for ((seriesId, rules) in bySeries) {
        val exact = rules.firstOrNull { it.yearMonthKey == ymKey && !(it.excludedYearMonthKeys?.contains(ymKey) ?: false) }
        val inherited = if (exact == null) {
            rules.filter {
                it.yearMonthKey < ymKey &&
                    it.repeatForFutureMonths &&
                    !(it.excludedYearMonthKeys?.contains(ymKey) ?: false)
            }.maxByOrNull { it.yearMonthKey }
        } else null

        val active = exact ?: inherited ?: continue
        val ov = active.monthlyOverrides?.get(ymKey)
        val plannedQty = ov?.plannedQuantity ?: active.plannedQuantity
        val unitPrice = ov?.estimatedUnitPrice ?: active.estimatedUnitPrice
        val name = ov?.name ?: active.name
        if (plannedQty <= 0 || unitPrice <= 0.0) continue

        descriptors.add(
            ResolvedQuotaDescriptor(
                seriesId = seriesId,
                active = active,
                seriesRuleIds = rules.map { it.id }.toSet() + seriesId,
                name = name,
                normalizedName = normalizedQuotaText(name),
                plannedQty = plannedQty,
                unitPrice = unitPrice
            )
        )
    }

    val matchedByIdx = Array(descriptors.size) { mutableListOf<FinancialTransaction>() }
    val claimedTxIds = mutableSetOf<UUID>()

    // Pass 1: Match exato por UUID da cota/série ou aporte em investimento
    for (idx in descriptors.indices) {
        val desc = descriptors[idx]
        for (tx in monthExpenses) {
            if (tx.id in claimedTxIds) continue
            val effectiveQuotaId = tx.linkedQuotaId
                ?: if (isQuotaRedemptionCandidate(tx)) tx.linkedEntityID else null
            val matchedById = effectiveQuotaId != null && effectiveQuotaId in desc.seriesRuleIds
            val matchedByInv = desc.active.quotaType == QuotaType.INVESTMENT &&
                desc.active.linkedInvestmentId != null &&
                tx.linkedInvestmentId == desc.active.linkedInvestmentId &&
                tx.transactionOrigin == TransactionOrigin.INVESTMENT_DEPOSIT
            if (matchedById || matchedByInv) {
                matchedByIdx[idx].add(tx)
                claimedTxIds.add(tx.id)
            }
        }
    }

    // Pass 2: Fallback para baixas sincronizadas do Desktop cujo linked_quota_id foi perdido/divergiu no servidor
    for (tx in monthExpenses) {
        if (tx.id in claimedTxIds || !isQuotaRedemptionCandidate(tx)) continue
        val (baseName, _) = parseQuotaTitleAndUnits(tx.name)
        if (baseName.isEmpty()) continue
        val nameMatches = descriptors.indices.filter { descriptors[it].normalizedName == baseName }
        val chosenIdx = when {
            nameMatches.size == 1 -> nameMatches[0]
            nameMatches.size > 1 -> nameMatches.firstOrNull { descriptors[it].active.categoryId == tx.categoryId } ?: nameMatches.first()
            else -> null
        }
        if (chosenIdx != null) {
            matchedByIdx[chosenIdx].add(tx)
            claimedTxIds.add(tx.id)
        }
    }

    val result = mutableListOf<CategoryQuotaEnvelope>()
    for (idx in descriptors.indices) {
        val desc = descriptors[idx]
        val active = desc.active
        val cat = category(active.categoryId)
            ?: CategoryItem(id = active.categoryId, name = "Categoria", type = TransactionType.EXPENSE)

        val linkedTxs = matchedByIdx[idx]
        val consumedUnits = linkedTxs.sumOf { tx ->
            val units = tx.linkedQuotaUnits ?: parseQuotaTitleAndUnits(tx.name).second ?: 1
            max(1, units)
        }
        val realized = linkedTxs.sumOf { it.cleanAmount }
        val totalPlanned = desc.plannedQty.toDouble() * desc.unitPrice
        val remainingUnits = max(0, desc.plannedQty - consumedUnits)
        val remainingProv = if (active.quotaType == QuotaType.INVESTMENT) {
            max(0.0, totalPlanned - realized)
        } else {
            remainingUnits.toDouble() * desc.unitPrice
        }
        val exceeded = max(0.0, realized - totalPlanned)
        val ratio = if (totalPlanned > 0.0) realized / totalPlanned else 0.0
        val linkedInv = active.linkedInvestmentId?.let { lid -> investments.value.firstOrNull { it.id == lid } }

        result.add(
            CategoryQuotaEnvelope(
                id = UUID.nameUUIDFromBytes("${desc.seriesId}_$ymKey".toByteArray()),
                ruleId = active.id,
                seriesId = desc.seriesId,
                name = desc.name,
                iconSymbol = active.iconSymbol,
                category = cat,
                year = ld.year,
                month = ld.monthValue,
                plannedQuantity = desc.plannedQty,
                estimatedUnitPrice = desc.unitPrice,
                totalPlannedAmount = totalPlanned,
                consumedUnits = consumedUnits,
                realizedAmount = realized,
                remainingProvision = remainingProv,
                exceededAmount = exceeded,
                progressRatio = ratio,
                repeatForFutureMonths = active.repeatForFutureMonths,
                quotaType = active.quotaType,
                linkedInvestmentId = active.linkedInvestmentId,
                linkedInvestment = linkedInv
            )
        )
    }
    return result.sortedBy { it.name }
}

fun FinancialDataStore.createQuota(
    name: String,
    categoryId: UUID,
    plannedQuantity: Int,
    estimatedUnitPrice: Double,
    year: Int,
    month: Int,
    repeatForFutureMonths: Boolean = true,
    quotaType: QuotaType = QuotaType.EXPENSE,
    linkedInvestmentId: UUID? = null,
    iconSymbol: String = "shippingbox.fill"
): CategoryQuotaRule {
    val resolvedCatId = if (quotaType == QuotaType.INVESTMENT) investmentDepositCategoryId() else categoryId
    val rule = CategoryQuotaRule(
        categoryId = resolvedCatId,
        name = name,
        iconSymbol = iconSymbol,
        year = year,
        month = month.coerceIn(1, 12),
        plannedQuantity = max(1, plannedQuantity),
        estimatedUnitPrice = max(0.0, estimatedUnitPrice),
        repeatForFutureMonths = repeatForFutureMonths,
        quotaType = quotaType,
        linkedInvestmentId = linkedInvestmentId,
        profileId = activeProfileId.value
    )
    setCategoryQuotasInternal(categoryQuotas.value + rule)
    save()
    cloudSyncService?.recordLocalMutation("category_quota_rules", rule.id, SyncOperation.UPSERT, rule.toJson(false))
    return rule
}

fun FinancialDataStore.saveCategoryQuota(
    seriesId: UUID,
    name: String,
    categoryId: UUID,
    plannedQuantity: Int,
    estimatedUnitPrice: Double,
    year: Int,
    month: Int,
    repeatForFutureMonths: Boolean,
    scope: ProvisionEditScope,
    quotaType: QuotaType = QuotaType.EXPENSE,
    linkedInvestmentId: UUID? = null
) {
    val cleanMonth = month.coerceIn(1, 12)
    val targetKey = year * 100 + cleanMonth
    val list = categoryQuotas.value.toMutableList()
    val resolvedCatId = if (quotaType == QuotaType.INVESTMENT) investmentDepositCategoryId() else categoryId

    when (scope) {
        ProvisionEditScope.ONLY_THIS_MONTH -> {
            val exactIdx = list.indexOfFirst { it.seriesId == seriesId && it.yearMonthKey == targetKey && !it.repeatForFutureMonths }
            if (exactIdx >= 0) {
                val updated = list[exactIdx].copy(
                    name = name,
                    categoryId = resolvedCatId,
                    plannedQuantity = max(1, plannedQuantity),
                    estimatedUnitPrice = max(0.0, estimatedUnitPrice)
                )
                list[exactIdx] = updated
                setCategoryQuotasInternal(list)
                save()
                cloudSyncService?.recordLocalMutation("category_quota_rules", updated.id, SyncOperation.UPSERT, updated.toJson(false))
            } else {
                val idx = list.withIndex()
                    .filter { it.value.seriesId == seriesId && it.value.yearMonthKey <= targetKey }
                    .maxByOrNull { it.value.yearMonthKey }?.index ?: return
                val base = list[idx]
                val nextOverrides = (base.monthlyOverrides ?: emptyMap()) + (
                    targetKey to CategoryQuotaMonthlyOverride(
                        name = name,
                        plannedQuantity = max(1, plannedQuantity),
                        estimatedUnitPrice = max(0.0, estimatedUnitPrice)
                    )
                )
                val nextExcluded = base.excludedYearMonthKeys?.minus(targetKey)
                val updated = base.copy(monthlyOverrides = nextOverrides, excludedYearMonthKeys = nextExcluded)
                list[idx] = updated
                setCategoryQuotasInternal(list)
                save()
                cloudSyncService?.recordLocalMutation("category_quota_rules", updated.id, SyncOperation.UPSERT, updated.toJson(false))
            }
        }
        ProvisionEditScope.THIS_AND_FUTURE_MONTHS -> {
            val deleted = list.filter { it.seriesId == seriesId && it.yearMonthKey > targetKey }.map { it.id }
            list.removeAll { it.seriesId == seriesId && it.yearMonthKey > targetKey }
            for (i in list.indices) {
                if (list[i].seriesId == seriesId) {
                    val ov = list[i].monthlyOverrides?.filterKeys { it < targetKey }
                    val ex = list[i].excludedYearMonthKeys?.filter { it < targetKey }?.toSet()
                    list[i] = list[i].copy(monthlyOverrides = ov, excludedYearMonthKeys = ex)
                }
            }
            val exactIdx = list.indexOfFirst { it.seriesId == seriesId && it.yearMonthKey == targetKey }
            val saved = if (exactIdx >= 0) {
                list[exactIdx].copy(
                    name = name,
                    categoryId = resolvedCatId,
                    plannedQuantity = max(1, plannedQuantity),
                    estimatedUnitPrice = max(0.0, estimatedUnitPrice),
                    repeatForFutureMonths = repeatForFutureMonths,
                    quotaType = quotaType,
                    linkedInvestmentId = linkedInvestmentId
                ).also { list[exactIdx] = it }
            } else {
                CategoryQuotaRule(
                    seriesId = seriesId,
                    categoryId = resolvedCatId,
                    name = name,
                    year = year,
                    month = cleanMonth,
                    plannedQuantity = max(1, plannedQuantity),
                    estimatedUnitPrice = max(0.0, estimatedUnitPrice),
                    repeatForFutureMonths = repeatForFutureMonths,
                    quotaType = quotaType,
                    linkedInvestmentId = linkedInvestmentId
                ).also { list.add(it) }
            }
            setCategoryQuotasInternal(list)
            save()
            deleted.forEach { cloudSyncService?.recordLocalMutation("category_quota_rules", it, SyncOperation.DELETE) }
            cloudSyncService?.recordLocalMutation("category_quota_rules", saved.id, SyncOperation.UPSERT, saved.toJson(false))
        }
    }
}

fun FinancialDataStore.deleteCategoryQuota(
    seriesId: UUID,
    monthReferenceMillis: Long,
    scope: ProvisionDeleteScope
) {
    val ld = localDate(monthReferenceMillis)
    val targetKey = ld.year * 100 + ld.monthValue
    val list = categoryQuotas.value.toMutableList()

    when (scope) {
        ProvisionDeleteScope.ALL_OCCURRENCES -> {
            val removedIds = list.filter { it.seriesId == seriesId }.map { it.id }
            list.removeAll { it.seriesId == seriesId }
            setCategoryQuotasInternal(list)
            save()
            removedIds.forEach { cloudSyncService?.recordLocalMutation("category_quota_rules", it, SyncOperation.DELETE) }
        }
        ProvisionDeleteScope.ONLY_THIS_MONTH -> {
            val idx = list.withIndex()
                .filter { it.value.seriesId == seriesId && it.value.yearMonthKey <= targetKey }
                .maxByOrNull { it.value.yearMonthKey }?.index ?: return
            val target = list[idx]
            if (target.repeatForFutureMonths) {
                val updated = target.copy(
                    excludedYearMonthKeys = (target.excludedYearMonthKeys ?: emptySet()) + targetKey,
                    monthlyOverrides = target.monthlyOverrides?.minus(targetKey)
                )
                list[idx] = updated
                setCategoryQuotasInternal(list)
                save()
                cloudSyncService?.recordLocalMutation("category_quota_rules", updated.id, SyncOperation.UPSERT, updated.toJson(false))
            } else if (target.yearMonthKey == targetKey) {
                list.removeAt(idx)
                setCategoryQuotasInternal(list)
                save()
                cloudSyncService?.recordLocalMutation("category_quota_rules", target.id, SyncOperation.DELETE)
            }
        }
        ProvisionDeleteScope.FROM_THIS_MONTH_ONWARD -> {
            val deletedFuture = list.filter { it.seriesId == seriesId && it.yearMonthKey > targetKey }.map { it.id }
            list.removeAll { it.seriesId == seriesId && it.yearMonthKey > targetKey }
            for (i in list.indices) {
                if (list[i].seriesId == seriesId) {
                    val ov = list[i].monthlyOverrides?.filterKeys { it < targetKey }
                    val ex = list[i].excludedYearMonthKeys?.filter { it < targetKey }?.toSet()
                    list[i] = list[i].copy(monthlyOverrides = ov, excludedYearMonthKeys = ex)
                }
            }
            val priorRecurringExists = list.any {
                it.seriesId == seriesId && it.yearMonthKey < targetKey && it.repeatForFutureMonths && it.plannedQuantity > 0
            }
            val exactIdx = list.indexOfFirst { it.seriesId == seriesId && it.yearMonthKey == targetKey }
            if (priorRecurringExists) {
                val stopper = if (exactIdx >= 0) {
                    list[exactIdx].copy(plannedQuantity = 0, estimatedUnitPrice = 0.0, repeatForFutureMonths = true).also { list[exactIdx] = it }
                } else {
                    val sample = list.first { it.seriesId == seriesId }
                    CategoryQuotaRule(
                        seriesId = seriesId,
                        categoryId = sample.categoryId,
                        name = sample.name,
                        year = ld.year,
                        month = ld.monthValue,
                        plannedQuantity = 0,
                        estimatedUnitPrice = 0.0,
                        repeatForFutureMonths = true,
                        quotaType = sample.quotaType,
                        linkedInvestmentId = sample.linkedInvestmentId
                    ).also { list.add(it) }
                }
                setCategoryQuotasInternal(list)
                save()
                deletedFuture.forEach { cloudSyncService?.recordLocalMutation("category_quota_rules", it, SyncOperation.DELETE) }
                cloudSyncService?.recordLocalMutation("category_quota_rules", stopper.id, SyncOperation.UPSERT, stopper.toJson(false))
            } else {
                var removedExactId: UUID? = null
                if (exactIdx >= 0) {
                    removedExactId = list[exactIdx].id
                    list.removeAt(exactIdx)
                }
                setCategoryQuotasInternal(list)
                save()
                deletedFuture.forEach { cloudSyncService?.recordLocalMutation("category_quota_rules", it, SyncOperation.DELETE) }
                removedExactId?.let { cloudSyncService?.recordLocalMutation("category_quota_rules", it, SyncOperation.DELETE) }
            }
        }
    }
}

fun FinancialDataStore.redeemQuotaUnits(
    quotaId: UUID,
    units: Int,
    accountId: UUID,
    dateMillis: Long = effectiveCurrentDateMillis,
    unitPriceOverride: Double? = null
): FinancialTransaction? {
    val env = calculateQuotaEnvelopes(dateMillis).firstOrNull {
        it.ruleId == quotaId || it.seriesId == quotaId || it.id == quotaId
    } ?: calculateQuotaEnvelopes(selectedMonth.value).firstOrNull {
        it.ruleId == quotaId || it.seriesId == quotaId || it.id == quotaId
    } ?: return null

    val safeUnits = max(1, units)
    val unitPrice = unitPriceOverride ?: env.estimatedUnitPrice
    val totalAmount = max(0.01, unitPrice * safeUnits.toDouble())
    val ymKey = yearMonthKey(dateMillis)

    if (env.quotaType == QuotaType.INVESTMENT && env.linkedInvestmentId != null) {
        contributeToInvestment(
            investmentId = env.linkedInvestmentId,
            amount = totalAmount,
            sourceAccountId = accountId,
            dateMillis = dateMillis,
            notes = "Aporte via cota: ${env.name}"
        )
        return transactions.value.lastOrNull()
    }

    val resolvedProfileId = activeCategoryQuotas.firstOrNull { it.id == env.ruleId || it.seriesId == env.seriesId }?.profileId
        ?: account(accountId)?.profileId
        ?: activeProfileId.value

    val tx = FinancialTransaction(
        name = if (safeUnits == 1) env.name else "${env.name} (${safeUnits}x)",
        details = "Baixa de cota • ${env.category.name}",
        amount = totalAmount,
        date = dateMillis,
        type = TransactionType.EXPENSE,
        isPaid = true,
        categoryId = env.category.id,
        accountId = accountId,
        linkedQuotaId = env.seriesId,
        linkedQuotaUnits = safeUnits,
        linkedQuotaYearMonthKey = ymKey,
        transactionOrigin = TransactionOrigin.QUOTA_ALLOCATION,
        linkedEntityID = env.seriesId,
        profileId = resolvedProfileId
    )
    setTransactionsInternal(transactions.value + tx)
    save()
    cloudSyncService?.recordLocalMutation("financial_transactions", tx.id, SyncOperation.UPSERT, tx.toJson(false))
    return tx
}

fun FinancialDataStore.totalCategoryProvisionsRemaining(monthReferenceMillis: Long, referenceNowMillis: Long = effectiveCurrentDateMillis): Double {
    if (isMonthPriorToCurrent(monthReferenceMillis, referenceNowMillis)) return 0.0
    return provisionEnvelopes(monthReferenceMillis).sumOf { it.remainingProvision }
}

fun FinancialDataStore.totalQuotasRemaining(monthReferenceMillis: Long, referenceNowMillis: Long = effectiveCurrentDateMillis): Double {
    if (isMonthPriorToCurrent(monthReferenceMillis, referenceNowMillis)) return 0.0
    return calculateQuotaEnvelopes(monthReferenceMillis).sumOf { it.remainingProvision }
}

fun FinancialDataStore.totalRemainingProvision(monthReferenceMillis: Long, referenceNowMillis: Long = effectiveCurrentDateMillis): Double {
    if (isMonthPriorToCurrent(monthReferenceMillis, referenceNowMillis)) return 0.0
    return totalCategoryProvisionsRemaining(monthReferenceMillis, referenceNowMillis) +
        totalQuotasRemaining(monthReferenceMillis, referenceNowMillis)
}

fun FinancialDataStore.accumulatedRemainingProvisions(throughMonthMillis: Long, referenceNowMillis: Long = effectiveCurrentDateMillis): Double {
    val currentYM = YearMonth.from(localDate(referenceNowMillis))
    val targetYM = YearMonth.from(localDate(throughMonthMillis))
    if (targetYM.isBefore(currentYM)) return 0.0

    var cursor = currentYM
    var sum = 0.0
    var safety = 0
    while (!cursor.isAfter(targetYM) && safety < 240) {
        val mMillis = monthDate(cursor.year, cursor.monthValue, 15)
        sum += totalRemainingProvision(mMillis, referenceNowMillis)
        cursor = cursor.plusMonths(1)
        safety++
    }
    return sum
}

// MARK: - Consolidated Accumulated Balance

fun FinancialDataStore.accumulatedConsolidatedBalance(
    throughMonthMillis: Long,
    includeProjectedUnpaid: Boolean = true
): Double {
    val cutoff = endOfMonth(throughMonthMillis)
    val initialAccountsSum = activeAccounts.sumOf { it.initialBalance }
    val transactionsDelta = activeTransactions
        .filter { tx ->
            !tx.ignoreInConsolidated &&
                !tx.isCreditCardExpense &&
                tx.date <= cutoff &&
                (if (includeProjectedUnpaid) true else tx.isPaid)
        }
        .sumOf { effectiveSignedTransactionAmount(it) }
    val consolidatedInv = activeInvestments
        .filter { if (includeProjectedUnpaid) it.countsInProjectedCalculations else it.showInConsolidated }
        .sumOf { it.balance }
    val remainingProvs = if (includeProjectedUnpaid) accumulatedRemainingProvisions(throughMonthMillis, effectiveCurrentDateMillis) else 0.0
    return initialAccountsSum + transactionsDelta + consolidatedInv - remainingProvs
}

// MARK: - Unified KPI Summary

fun FinancialDataStore.buildUnifiedFinancialKPISummary(
    referenceDateMillis: Long,
    isAnnual: Boolean,
    referenceNowMillis: Long = effectiveCurrentDateMillis
): UnifiedFinancialKPISummary {
    val nowLd = localDate(referenceNowMillis)
    val refLd = localDate(referenceDateMillis)
    val temporalContext = if (isAnnual) {
        when {
            refLd.year < nowLd.year -> FinancialTemporalContext.PAST_YEAR
            refLd.year == nowLd.year -> FinancialTemporalContext.CURRENT_YEAR
            else -> FinancialTemporalContext.FUTURE_YEAR
        }
    } else {
        val refYm = YearMonth.from(refLd)
        val nowYm = YearMonth.from(nowLd)
        when {
            refYm.isBefore(nowYm) -> FinancialTemporalContext.PAST_MONTH
            refYm == nowYm -> FinancialTemporalContext.CURRENT_MONTH
            else -> FinancialTemporalContext.FUTURE_MONTH
        }
    }
    val isClosed = temporalContext.isClosed

    val rawPeriodTxs = if (isAnnual) transactionsForYear(referenceDateMillis) else transactionsForMonth(referenceDateMillis)
    val periodTxs = rawPeriodTxs.filter {
        !it.ignoreInConsolidated &&
            it.transactionOrigin != TransactionOrigin.INTERNAL_TRANSFER &&
            it.isCanceledRecurringSeries != true &&
            isTransactionVisibleInCurrentScenario(it)
    }

    val incomeTxs = periodTxs.filter { it.type == TransactionType.INCOME }
    val expenseTxs = periodTxs.filter { it.type == TransactionType.EXPENSE && !it.isCardInvoicePayment }

    val receivedIncome = incomeTxs.filter { it.isPaid }.sumOf { effectiveTransactionAmount(it) }
    val pendingIncome = incomeTxs.filter { !it.isPaid }.sumOf { effectiveTransactionAmount(it) }
    val pendingIncomeOverdue = incomeTxs.filter { !it.isPaid && localDate(it.date).isBefore(nowLd) }.sumOf { effectiveTransactionAmount(it) }
    val pendingIncomeOnTime = incomeTxs.filter { !it.isPaid && !localDate(it.date).isBefore(nowLd) }.sumOf { effectiveTransactionAmount(it) }

    val projectedIncome = when {
        isClosed -> receivedIncome
        temporalContext == FinancialTemporalContext.CURRENT_YEAR -> {
            (1..12).sumOf { m ->
                val mMillis = monthDate(refLd.year, m, 15)
                val mTxs = transactionsForMonth(mMillis).filter {
                    !it.ignoreInConsolidated && it.type == TransactionType.INCOME && isTransactionVisibleInCurrentScenario(it)
                }
                if (m < nowLd.monthValue) mTxs.filter { it.isPaid }.sumOf { effectiveTransactionAmount(it) }
                else mTxs.sumOf { effectiveTransactionAmount(it) }
            }
        }
        else -> receivedIncome + pendingIncome
    }

    val effectiveIncomeTxs = if (isClosed) incomeTxs.filter { it.isPaid } else incomeTxs
    val habitualIncome = effectiveIncomeTxs.filter { !it.isExtraordinaryIncome }.sumOf { effectiveTransactionAmount(it) }
    val extraordinaryIncome = effectiveIncomeTxs.filter { it.isExtraordinaryIncome }.sumOf { effectiveTransactionAmount(it) }

    val incomeByCat = effectiveIncomeTxs.groupBy { it.categoryId }.mapValues { (_, list) ->
        list.sumOf { effectiveTransactionAmount(it) }
    }
    val topCatEntry = incomeByCat.maxByOrNull { it.value }
    val topName = topCatEntry?.key?.let { category(it)?.name }
    val topAmt = topCatEntry?.value ?: 0.0
    val denomInc = if (isClosed) receivedIncome else (receivedIncome + pendingIncome)
    val topPct = if (denomInc > 0.0) (topAmt / denomInc) * 100.0 else 0.0

    val paidExpense = expenseTxs.filter { it.isPaid || it.isCreditCardExpense }.sumOf { effectiveTransactionAmount(it) }
    val pendingExpense = expenseTxs.filter { !it.isPaid && !it.isCreditCardExpense }.sumOf { effectiveTransactionAmount(it) }
    val overdueExpenses = expenseTxs.filter { !it.isPaid && !it.isCreditCardExpense && localDate(it.date).isBefore(nowLd) }.sumOf { effectiveTransactionAmount(it) }
    val onTimePendingExpenses = expenseTxs.filter { !it.isPaid && !it.isCreditCardExpense && !localDate(it.date).isBefore(nowLd) }.sumOf { effectiveTransactionAmount(it) }

    val recordedExpense = when {
        isClosed -> paidExpense
        temporalContext == FinancialTemporalContext.CURRENT_YEAR -> {
            (1..12).sumOf { m ->
                val mMillis = monthDate(refLd.year, m, 15)
                val mTxs = transactionsForMonth(mMillis).filter {
                    !it.ignoreInConsolidated && it.type == TransactionType.EXPENSE && !it.isCardInvoicePayment && isTransactionVisibleInCurrentScenario(it)
                }
                if (m < nowLd.monthValue) mTxs.filter { it.isPaid || it.isCreditCardExpense }.sumOf { effectiveTransactionAmount(it) }
                else mTxs.sumOf { effectiveTransactionAmount(it) }
            }
        }
        else -> paidExpense + pendingExpense
    }

    val effectiveExpTxs = if (isClosed) expenseTxs.filter { it.isPaid || it.isCreditCardExpense } else expenseTxs
    val fixedExp = effectiveExpTxs.filter { it.isFixedExpense }.sumOf { effectiveTransactionAmount(it) }
    val variableExp = effectiveExpTxs.filter { it.isVariableExpense }.sumOf { effectiveTransactionAmount(it) }
    val totalFixVar = fixedExp + variableExp
    val fixedPct = if (totalFixVar > 0.0) (fixedExp / totalFixVar) * 100.0 else 0.0
    val varPct = if (totalFixVar > 0.0) (variableExp / totalFixVar) * 100.0 else 0.0

    var ceilingsRemaining = 0.0
    var quotasRemaining = 0.0
    var budgetsOverrun = 0.0
    if (isClosed) {
        if (!isAnnual) {
            budgetsOverrun = provisionEnvelopes(referenceDateMillis).sumOf { it.exceededAmount }
        }
    } else if (isAnnual) {
        val startM = if (temporalContext == FinancialTemporalContext.CURRENT_YEAR) nowLd.monthValue else 1
        for (m in startM..12) {
            val mMillis = monthDate(refLd.year, m, 15)
            ceilingsRemaining += totalCategoryProvisionsRemaining(mMillis, referenceNowMillis)
            quotasRemaining += totalQuotasRemaining(mMillis, referenceNowMillis)
            budgetsOverrun += provisionEnvelopes(mMillis).sumOf { it.exceededAmount }
        }
    } else {
        ceilingsRemaining = totalCategoryProvisionsRemaining(referenceDateMillis, referenceNowMillis)
        quotasRemaining = totalQuotasRemaining(referenceDateMillis, referenceNowMillis)
        budgetsOverrun = provisionEnvelopes(referenceDateMillis).sumOf { it.exceededAmount }
    }

    val remainingBudgets = ceilingsRemaining + quotasRemaining
    val totalPlannedExpenses = recordedExpense + remainingBudgets
    val surplusAfterPlanning = projectedIncome - totalPlannedExpenses
    val operationalNetBalance = projectedIncome - recordedExpense

    val cutoffDate = if (isAnnual) endOfYear(referenceDateMillis) else endOfMonth(referenceDateMillis)
    val initialSum = activeAccounts.sumOf { it.initialBalance }
    val txDelta = activeTransactions
        .filter { tx ->
            !tx.ignoreInConsolidated &&
                !tx.isCreditCardExpense &&
                tx.date <= cutoffDate &&
                (if (isClosed) tx.isPaid else true)
        }
        .sumOf { effectiveSignedTransactionAmount(it) }

    val investmentsForBalance = activeInvestments
        .filter { if (isClosed) it.showInConsolidated else it.countsInProjectedCalculations }
        .sumOf { it.balance }
    val projectedAccountBalance = initialSum + txDelta + investmentsForBalance
    val balanceIfAllBudgetsConsumed = if (isClosed) {
        projectedAccountBalance
    } else {
        val provDed = if (isAnnual) remainingBudgets else accumulatedRemainingProvisions(referenceDateMillis, referenceNowMillis)
        projectedAccountBalance - provDed
    }

    val consolidatedEntries = if (isClosed) receivedIncome else (receivedIncome + pendingIncome)
    val consolidatedExits = if (isClosed) paidExpense else (paidExpense + pendingExpense)
    val transactionsNetBalance = consolidatedEntries - consolidatedExits

    val paidCount = periodTxs.count { it.isPaid }
    val pendingCount = periodTxs.count { !it.isPaid }

    return UnifiedFinancialKPISummary(
        temporalContext = temporalContext,
        isAnnual = isAnnual,
        referenceDate = referenceDateMillis,
        receivedIncome = receivedIncome,
        pendingIncome = pendingIncome,
        pendingIncomeOverdue = pendingIncomeOverdue,
        pendingIncomeOnTime = pendingIncomeOnTime,
        unrecordedExpectedIncome = 0.0,
        projectedIncome = projectedIncome,
        habitualIncome = habitualIncome,
        extraordinaryIncome = extraordinaryIncome,
        topIncomeSourceName = topName,
        topIncomeSourceAmount = topAmt,
        topIncomeSourcePercentage = topPct,
        paidExpense = paidExpense,
        pendingExpense = pendingExpense,
        overdueExpenses = overdueExpenses,
        onTimePendingExpenses = onTimePendingExpenses,
        recordedExpense = recordedExpense,
        fixedExpenses = fixedExp,
        variableExpenses = variableExp,
        fixedExpensesPercentage = fixedPct,
        variableExpensesPercentage = varPct,
        categoryCeilingsRemaining = ceilingsRemaining,
        specificQuotasRemaining = quotasRemaining,
        remainingBudgetsAndQuotas = remainingBudgets,
        totalBudgetsOverrun = budgetsOverrun,
        hasBudgetOverrun = budgetsOverrun > 0.001,
        totalPlannedExpenses = totalPlannedExpenses,
        surplusAfterPlanning = surplusAfterPlanning,
        operationalNetBalance = operationalNetBalance,
        currentAccountBalanceNow = totalCheckingBalanceNow,
        projectedAccountBalance = projectedAccountBalance,
        balanceIfAllBudgetsConsumed = balanceIfAllBudgetsConsumed,
        consolidatedEntries = consolidatedEntries,
        consolidatedExits = consolidatedExits,
        transactionsNetBalance = transactionsNetBalance,
        totalPendingVolume = pendingIncome + pendingExpense,
        paidTransactionsCount = paidCount,
        pendingTransactionsCount = pendingCount,
        validTransactionsCount = periodTxs.size
    )
}

// MARK: - Intra-Month Cash Flow Analysis (Vale Intramês)

fun FinancialDataStore.buildIntraMonthCashFlowAnalysis(
    monthReferenceMillis: Long,
    referenceNowMillis: Long? = null
): IntraMonthCashFlowAnalysis {
    val ymKey = yearMonthKey(monthReferenceMillis)
    if (referenceNowMillis == null) {
        cachedIntraMonthAnalysisByYM[ymKey]?.let { return it }
    }

    val now = referenceNowMillis ?: effectiveCurrentDateMillis
    val isClosed = isMonthPriorToCurrent(monthReferenceMillis, now)
    val monthStart = startOfMonth(monthReferenceMillis)
    val monthEnd = endOfMonth(monthReferenceMillis)
    val prevMonthEnd = monthStart - 1000L
    val openingBalance = accumulatedConsolidatedBalance(prevMonthEnd, includeProjectedUnpaid = !isClosed)
    val currentProvisions = if (isClosed) 0.0 else totalRemainingProvision(monthReferenceMillis, now)

    val refLd = localDate(monthReferenceMillis)
    val dim = refLd.lengthOfMonth()
    val todayStart = localDate(now)

    val eligible = transactionsForMonth(monthReferenceMillis).filter { tx ->
        !tx.ignoreInConsolidated &&
            !tx.isCreditCardExpense &&
            isTransactionVisibleInCurrentScenario(tx) &&
            !(isClosed && !tx.isPaid)
    }.sortedWith(
        compareBy<FinancialTransaction> { localDate(it.date).dayOfMonth }
            .thenBy { if (it.type == TransactionType.INCOME) 0 else 1 }
            .thenBy { it.date }
            .thenBy { it.createdAt }
            .thenBy { it.id.toString() }
    )

    val byDay = eligible.groupBy { localDate(it.date).dayOfMonth.coerceIn(1, dim) }

    var runningBalance = openingBalance
    var minimumBalance = openingBalance
    var minimumBalanceDate: Long? = if (openingBalance < -0.005) monthStart else null
    var minimumBalanceDay: Int? = if (openingBalance < -0.005) 1 else null

    val cutoffIds = mutableSetOf<UUID>()
    val deepeningIds = mutableSetOf<UUID>()
    val recoveryIds = mutableSetOf<UUID>()
    val deficitZoneIds = mutableSetOf<UUID>()
    val runningByTx = mutableMapOf<UUID, Double>()
    val dailyPoints = mutableListOf<DailyCashFlowPoint>()

    data class MutableOccasion(
        val transactionId: UUID,
        val date: Long,
        val day: Int,
        val deficitAmount: Double,
        val resultingBalance: Double,
        var isRecovered: Boolean = false,
        var recoveredDate: Long? = null
    )
    val mutableOccasions = mutableListOf<MutableOccasion>()

    for (day in 1..dim) {
        val dayOpening = runningBalance
        var dayInc = 0.0
        var dayExp = 0.0
        val dayTxs = byDay[day].orEmpty()

        for (tx in dayTxs) {
            val prevBalance = runningBalance
            val signed = effectiveSignedTransactionAmount(tx)
            if (signed >= 0) dayInc += signed else dayExp += abs(signed)
            val wasInDeficit = prevBalance < -0.005
            runningBalance += signed
            runningByTx[tx.id] = runningBalance

            if (runningBalance < minimumBalance) {
                minimumBalance = runningBalance
                minimumBalanceDate = tx.date
                minimumBalanceDay = day
            }
            val isNowInDeficit = runningBalance < -0.005
            if (signed < -0.005 && isNowInDeficit) {
                deficitZoneIds.add(tx.id)
                val delta: Double
                if (!wasInDeficit) {
                    cutoffIds.add(tx.id)
                    delta = abs(runningBalance)
                } else {
                    deepeningIds.add(tx.id)
                    delta = max(0.0, prevBalance - runningBalance)
                }
                if (delta > 0.005) {
                    mutableOccasions.add(
                        MutableOccasion(
                            transactionId = tx.id,
                            date = tx.date,
                            day = day,
                            deficitAmount = delta,
                            resultingBalance = runningBalance
                        )
                    )
                }
            } else if (wasInDeficit && isNowInDeficit) {
                deficitZoneIds.add(tx.id)
            } else if (wasInDeficit && !isNowInDeficit) {
                recoveryIds.add(tx.id)
                mutableOccasions.filter { !it.isRecovered }.forEach { occ ->
                    occ.isRecovered = true
                    occ.recoveredDate = tx.date
                }
            }
        }
        val dayMillis = LocalDate.of(refLd.year, refLd.monthValue, day).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        dailyPoints.add(DailyCashFlowPoint(day, dayMillis, dayOpening, dayInc, dayExp, runningBalance))
    }

    val closingBalance = runningBalance
    val cleanProvisions = if (isClosed) 0.0 else max(0.0, currentProvisions)
    val closingWithProvisions = closingBalance - cleanProvisions

    val finalOccasions = mutableOccasions.map { occ ->
        val occDay = localDate(occ.date)
        val recDay = occ.recoveredDate?.let { localDate(it) }
        val resolvedByToday = occ.isRecovered && !occDay.isAfter(todayStart) && (recDay != null && !recDay.isAfter(todayStart))
        IntraMonthDeficitOccasion(
            transactionId = occ.transactionId,
            date = occ.date,
            day = occ.day,
            month = refLd.monthValue,
            deficitAmount = occ.deficitAmount,
            resultingBalance = occ.resultingBalance,
            isRecoveredLater = occ.isRecovered,
            recoveredDate = occ.recoveredDate,
            isResolvedByToday = resolvedByToday
        )
    }

    val alertable = finalOccasions.filter { !it.isResolvedByToday }
    val unrecoveredOpeningDeficit = openingBalance < -0.005 && closingBalance < -0.005

    val alertLevel = when {
        isClosed -> IntraMonthAlertLevel.NONE
        alertable.isNotEmpty() || unrecoveredOpeningDeficit -> IntraMonthAlertLevel.CONFIRMED_DEFICIT
        closingWithProvisions < -0.005 -> IntraMonthAlertLevel.POSSIBLE_RISK
        else -> IntraMonthAlertLevel.NONE
    }

    val hasDeficit = alertLevel != IntraMonthAlertLevel.NONE
    val isTemporaryTrough = alertLevel == IntraMonthAlertLevel.CONFIRMED_DEFICIT && closingBalance >= -0.005
    val riskStartDay = alertable.firstOrNull()?.day ?: finalOccasions.firstOrNull()?.day
    val riskEndDay = alertable.lastOrNull()?.recoveredDate?.let { localDate(it).dayOfMonth }
        ?: finalOccasions.lastOrNull()?.recoveredDate?.let { localDate(it).dayOfMonth }
        ?: minimumBalanceDay

    val analysis = IntraMonthCashFlowAnalysis(
        monthStart = monthStart,
        monthEnd = monthEnd,
        openingBalance = openingBalance,
        closingBalance = closingBalance,
        currentMonthProvisionsTotal = cleanProvisions,
        closingBalanceWithProvisions = closingWithProvisions,
        minimumBalance = minimumBalance,
        minimumBalanceDate = minimumBalanceDate,
        minimumBalanceDay = minimumBalanceDay,
        alertLevel = alertLevel,
        hasIntraMonthDeficit = hasDeficit,
        isTemporaryTrough = isTemporaryTrough,
        riskStartDay = riskStartDay,
        riskEndDay = riskEndDay,
        cutoffTransactionId = alertable.firstOrNull()?.transactionId ?: finalOccasions.lastOrNull()?.transactionId,
        recoveryTransactionId = recoveryIds.firstOrNull(),
        cutoffTransactionIds = cutoffIds,
        deepeningDeficitTransactionIds = deepeningIds,
        recoveryTransactionIds = recoveryIds,
        deficitZoneTransactionIds = deficitZoneIds,
        deficitOccasions = finalOccasions,
        alertableOccasions = alertable,
        runningBalanceByTransactionId = runningByTx,
        dailyPoints = dailyPoints
    )
    if (referenceNowMillis == null) {
        cachedIntraMonthAnalysisByYM[ymKey] = analysis
    }
    return analysis
}

// MARK: - Investment Timeline, Category Breakdown, Health Score & CashFlow Chart

fun FinancialDataStore.investmentMonthlyTimeline(
    investmentId: UUID,
    year: Int,
    period: InvestmentPeriodFilter
): List<InvestmentMonthlyMovementPoint> {
    val inv = investments.value.firstOrNull { it.id == investmentId } ?: return emptyList()
    val nowLd = localDate(effectiveCurrentDateMillis)
    val currentYM = YearMonth.from(nowLd)
    val createdYM = YearMonth.from(localDate(inv.createdAt))

    val startMonth: Int
    val endMonth: Int
    if (year == nowLd.year && period != InvestmentPeriodFilter.ONE_YEAR) {
        startMonth = nowLd.monthValue
        endMonth = min(12, startMonth + period.months - 1)
    } else {
        startMonth = 1
        endMonth = 12
    }

    val linkedQuotas = categoryQuotas.value.filter { it.quotaType == QuotaType.INVESTMENT && it.linkedInvestmentId == inv.id }
    val points = mutableListOf<InvestmentMonthlyMovementPoint>()

    // Calcular saldo histórico base anterior ao início do intervalo
    val sortedMovements = inv.movements.sortedBy { it.date }
    var runningBalance = inv.balance
    // Recuar a partir do saldo atual até o início do ano se necessário (usando movimentos já efetivados)
    val futureActualAfterStart = sortedMovements.filter {
        val mYm = YearMonth.from(localDate(it.date))
        val isPaid = !isDateInFuture(it.date, effectiveCurrentDateMillis)
        isPaid && !mYm.isBefore(YearMonth.of(year, startMonth))
    }
    for (m in futureActualAfterStart) {
        runningBalance = if (m.type == InvestmentMovementType.DEPOSIT) max(0.0, runningBalance - m.amount) else runningBalance + m.amount
    }

    for (m in startMonth..endMonth) {
        val ym = YearMonth.of(year, m)
        val label = AppFormatters.shortInvoiceLabel(year, m)
        if (ym.isBefore(createdYM)) {
            points.add(InvestmentMonthlyMovementPoint(m, m, year, label, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0))
            continue
        }

        val monthMovs = sortedMovements.filter { YearMonth.from(localDate(it.date)) == ym }
        var actualDep = 0.0
        var actualWith = 0.0
        var projWith = 0.0
        for (mov in monthMovs) {
            val tx = mov.generatedTransactionId?.let { gid -> transactions.value.firstOrNull { it.id == gid } }
            val isRealized = tx?.isPaid ?: !isDateInFuture(mov.date, effectiveCurrentDateMillis)
            if (mov.type == InvestmentMovementType.DEPOSIT) {
                if (isRealized) actualDep += mov.amount
            } else {
                if (isRealized) actualWith += mov.amount else projWith += mov.amount
            }
        }

        var projDep = 0.0
        if (!ym.isBefore(currentYM)) {
            val targetKey = year * 100 + m
            val qGroups = linkedQuotas.groupBy { it.seriesId }
            for ((_, rules) in qGroups) {
                val exact = rules.firstOrNull { it.yearMonthKey == targetKey && !(it.excludedYearMonthKeys?.contains(targetKey) ?: false) }
                val inherited = if (exact == null) {
                    rules.filter { it.yearMonthKey < targetKey && it.repeatForFutureMonths && !(it.excludedYearMonthKeys?.contains(targetKey) ?: false) }
                        .maxByOrNull { it.yearMonthKey }
                } else null
                val rule = exact ?: inherited ?: continue
                val ov = rule.monthlyOverrides?.get(targetKey)
                val amt = (ov?.plannedQuantity ?: rule.plannedQuantity).toDouble() * (ov?.estimatedUnitPrice ?: rule.estimatedUnitPrice)
                val alreadyDep = transactionsForMonth(monthDate(year, m, 15))
                    .filter { it.linkedInvestmentId == inv.id && it.transactionOrigin == TransactionOrigin.INVESTMENT_DEPOSIT }
                    .sumOf { it.cleanAmount }
                projDep += max(0.0, amt - alreadyDep)
            }
        }

        val base = max(0.0, runningBalance)
        val end = max(0.0, base + actualDep + projDep - actualWith - projWith)
        points.add(
            InvestmentMonthlyMovementPoint(
                id = m,
                monthNumber = m,
                year = year,
                monthLabel = label,
                baseAccumulated = base,
                deposits = actualDep,
                projectedDeposits = projDep,
                withdrawals = actualWith,
                projectedWithdrawals = projWith,
                endBalance = end
            )
        )
        runningBalance = end
    }
    return points
}

data class CategoryBreakdownSlice(
    val category: CategoryItem,
    val total: Double,
    val percentage: Double
)

fun FinancialDataStore.calculateCategoryBreakdown(referenceDateMillis: Long, isAnnual: Boolean): List<CategoryBreakdownSlice> {
    val raw = if (isAnnual) transactionsForYear(referenceDateMillis) else transactionsForMonth(referenceDateMillis)
    val txs = raw.filter {
        !it.ignoreInConsolidated &&
            it.type == TransactionType.EXPENSE &&
            !it.isCardInvoicePayment &&
            isTransactionVisibleInCurrentScenario(it)
    }
    val byCat = txs.groupBy { it.categoryId }
        .mapValues { (_, items) -> items.sumOf { effectiveTransactionAmount(it) } }
        .filter { it.value > 0.001 }
    val grandTotal = byCat.values.sum()
    if (grandTotal <= 0.0) return emptyList()
    return byCat.entries.mapNotNull { (catId, sum) ->
        val cat = category(catId) ?: return@mapNotNull null
        CategoryBreakdownSlice(cat, sum, (sum / grandTotal) * 100.0)
    }.sortedByDescending { it.total }
}

data class MonthlyCashFlowChartPoint(
    val monthNumber: Int,
    val label: String,
    val income: Double,
    val expense: Double,
    val remainingProvisions: Double,
    val balance: Double
)

fun FinancialDataStore.calculateCashFlowSeries(referenceDateMillis: Long, isAnnual: Boolean): List<MonthlyCashFlowChartPoint> {
    val refLd = localDate(referenceDateMillis)
    val targetMonths = if (isAnnual) {
        (1..12).map { monthDate(refLd.year, it, 15) }
    } else {
        (-4..1).map { offset ->
            refLd.plusMonths(offset.toLong()).withDayOfMonth(15).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        }
    }
    return targetMonths.map { mMillis ->
        val ld = localDate(mMillis)
        val kpi = buildUnifiedFinancialKPISummary(mMillis, isAnnual = false)
        val remProv = if (kpi.isPast) 0.0 else kpi.remainingBudgetsAndQuotas
        MonthlyCashFlowChartPoint(
            monthNumber = ld.monthValue,
            label = AppFormatters.shortInvoiceLabel(ld.year, ld.monthValue).take(3),
            income = kpi.projectedIncome,
            expense = kpi.recordedExpense,
            remainingProvisions = remProv,
            balance = kpi.projectedAccountBalance
        )
    }
}

data class FinancialHealthMetrics(
    val score: Int,
    val statusLabel: String,
    val colorHex: String,
    val insightText: String,
    val netBalance: Double,
    val dtiPercentage: Double,
    val financingInstallments: Double,
    val loanInstallments: Double,
    val operationalCost: Double,
    val freeMargin: Double,
    val totalIncome: Double
)

fun FinancialDataStore.calculateFinancialHealthMetrics(referenceDateMillis: Long, isAnnual: Boolean): FinancialHealthMetrics {
    val kpi = buildUnifiedFinancialKPISummary(referenceDateMillis, isAnnual)
    val raw = if (isAnnual) transactionsForYear(referenceDateMillis) else transactionsForMonth(referenceDateMillis)
    val visibleExpenses = raw.filter {
        !it.ignoreInConsolidated && it.type == TransactionType.EXPENSE && !it.isCardInvoicePayment && isTransactionVisibleInCurrentScenario(it)
    }

    var finInst = 0.0
    var loanInst = 0.0
    for (tx in visibleExpenses) {
        val cId = tx.linkedContractId ?: continue
        val c = contract(cId) ?: continue
        val amt = effectiveTransactionAmount(tx)
        if (c.kind == CreditContractKind.FINANCING) finInst += amt else loanInst += amt
    }

    val totalOut = kpi.recordedExpense + kpi.remainingBudgetsAndQuotas
    val opCost = max(0.0, totalOut - finInst - loanInst)
    val income = kpi.projectedIncome
    val freeMargin = income - totalOut
    val dti = if (income > 0.01) ((finInst + loanInst) / income) * 100.0 else 0.0

    val rawScore = when {
        income <= 0.01 && totalOut <= 0.01 -> 55
        income <= 0.01 -> 15
        else -> {
            val savingsRatio = (freeMargin / income).coerceIn(-0.5, 0.5)
            val dtiPenalty = (dti / 100.0 * 40.0).coerceIn(0.0, 40.0)
            val overrunPenalty = if (kpi.hasBudgetOverrun) 12.0 else 0.0
            (65.0 + savingsRatio * 70.0 - dtiPenalty - overrunPenalty).toInt().coerceIn(5, 100)
        }
    }

    val (label, hex, insight) = when {
        rawScore >= 70 -> Triple("Excelente", "#10B981", "Superávit saudável com baixa pressão de passivos.")
        rawScore >= 50 -> Triple("Equilibrado", "#10B981", "Fluxo controlado; acompanhe tetos e reservas.")
        rawScore >= 40 -> Triple("Atenção", "#F59E0B", "Margem apertada; revise despesas variáveis e metas.")
        else -> Triple("Crítico", "#F43F5E", "Comprometimento elevado ou déficit projetado no período.")
    }

    return FinancialHealthMetrics(
        score = rawScore,
        statusLabel = label,
        colorHex = hex,
        insightText = insight,
        netBalance = kpi.transactionsNetBalance,
        dtiPercentage = dti,
        financingInstallments = finInst,
        loanInstallments = loanInst,
        operationalCost = opCost,
        freeMargin = freeMargin,
        totalIncome = income
    )
}
