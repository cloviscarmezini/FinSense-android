package br.com.finsense.android.services

import br.com.finsense.android.designsystem.AppFormatters
import br.com.finsense.android.models.CreditCard
import br.com.finsense.android.models.CreditCardInvoiceStatus
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToLong

data class YearMonthKey(val year: Int, val month: Int, val yearMonthKey: Int)

data class AllocatedInvoiceCycle(
    val year: Int,
    val month: Int,
    val yearMonthKey: Int,
    val closingDate: Long,
    val dueDate: Long
)

object CreditCardEngine {

    fun suggestedBestPurchaseDay(closingDay: Int): Int {
        val clamped = closingDay.coerceIn(1, 31)
        return if (clamped >= 31) 1 else clamped + 1
    }

    fun daysInMonth(year: Int, month: Int): Int =
        YearMonth.of(year, month.coerceIn(1, 12)).lengthOfMonth()

    fun clampedDate(year: Int, month: Int, day: Int, zone: ZoneId = ZoneId.systemDefault()): Long {
        val safeMonth = month.coerceIn(1, 12)
        val safeDay = day.coerceIn(1, daysInMonth(year, safeMonth))
        return LocalDate.of(year, safeMonth, safeDay)
            .atTime(12, 0, 0)
            .atZone(zone)
            .toInstant()
            .toEpochMilli()
    }

    fun addMonths(offsetMonths: Int, toYear: Int, month: Int): YearMonthKey {
        val totalMonths = (toYear * 12 + (month - 1)) + offsetMonths
        val resolvedYear = if (totalMonths >= 0) totalMonths / 12 else (totalMonths - 11) / 12
        val resolvedMonth = ((totalMonths % 12) + 12) % 12 + 1
        return YearMonthKey(resolvedYear, resolvedMonth, resolvedYear * 100 + resolvedMonth)
    }

    fun yearMonthComponents(fromKey: Int): Pair<Int, Int> {
        val year = fromKey / 100
        val month = (fromKey % 100).coerceIn(1, 12)
        return year to month
    }

    fun closingAndDueDates(
        invoiceYear: Int,
        month: Int,
        card: CreditCard,
        zone: ZoneId = ZoneId.systemDefault()
    ): Pair<Long, Long> {
        val closingYM = if (card.cleanDueDay > card.cleanClosingDay) {
            YearMonthKey(invoiceYear, month, invoiceYear * 100 + month)
        } else {
            addMonths(-1, invoiceYear, month)
        }
        val closingDate = clampedDate(closingYM.year, closingYM.month, card.cleanClosingDay, zone)
        val dueDate = clampedDate(invoiceYear, month, card.cleanDueDay, zone)
        return closingDate to dueDate
    }

    fun allocateInvoice(
        purchaseDateMillis: Long,
        card: CreditCard,
        zone: ZoneId = ZoneId.systemDefault()
    ): AllocatedInvoiceCycle {
        val ld = Instant.ofEpochMilli(purchaseDateMillis).atZone(zone).toLocalDate()
        val y = ld.year
        val m = ld.monthValue
        val d = ld.dayOfMonth
        val dim = daysInMonth(y, m)
        val effectiveClosingDay = minOf(card.cleanClosingDay, dim)
        val rollsToNextClosingMonth = when {
            card.cleanBestPurchaseDay > card.cleanClosingDay -> d >= card.cleanBestPurchaseDay
            card.cleanBestPurchaseDay == card.cleanClosingDay -> d >= effectiveClosingDay
            else -> d > effectiveClosingDay
        }
        val closingYM = if (rollsToNextClosingMonth) addMonths(1, y, m) else YearMonthKey(y, m, y * 100 + m)
        val dueYM = if (card.cleanDueDay > card.cleanClosingDay) {
            closingYM
        } else {
            addMonths(1, closingYM.year, closingYM.month)
        }
        val (closingDate, dueDate) = closingAndDueDates(dueYM.year, dueYM.month, card, zone)
        return AllocatedInvoiceCycle(
            year = dueYM.year,
            month = dueYM.month,
            yearMonthKey = dueYM.yearMonthKey,
            closingDate = closingDate,
            dueDate = dueDate
        )
    }

    fun invoiceStatus(
        isPaid: Boolean,
        invoiceYear: Int,
        invoiceMonth: Int,
        card: CreditCard,
        referenceNowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault()
    ): CreditCardInvoiceStatus {
        if (isPaid) return CreditCardInvoiceStatus.PAID
        val (closingDate, _) = closingAndDueDates(invoiceYear, invoiceMonth, card, zone)
        val todayStart = Instant.ofEpochMilli(referenceNowMillis).atZone(zone).toLocalDate()
        val closingDay = Instant.ofEpochMilli(closingDate).atZone(zone).toLocalDate()
        return if (!todayStart.isBefore(closingDay)) CreditCardInvoiceStatus.CLOSED else CreditCardInvoiceStatus.OPEN
    }

    fun splitInstallmentsExactCents(totalAmount: Double, count: Int): List<Double> {
        val safeCount = max(1, count)
        val totalCents = (abs(totalAmount) * 100.0).roundToLong()
        val baseCents = totalCents / safeCount.toLong()
        val remainder = (totalCents % safeCount.toLong()).toInt()
        return List(safeCount) { i ->
            val cents = baseCents + if (i < remainder) 1L else 0L
            cents.toDouble() / 100.0
        }
    }

    fun exactSum(values: List<Double>): Double {
        val totalCents = values.sumOf { (it * 100.0).roundToLong() }
        return totalCents.toDouble() / 100.0
    }

    fun shortInvoiceLabel(year: Int, month: Int): String = AppFormatters.shortInvoiceLabel(year, month)

    fun fullInvoiceLabel(year: Int, month: Int): String = AppFormatters.fullInvoiceLabel(year, month)
}
