package br.com.finsense.android.designsystem

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.Normalizer
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

object AppFormatters {
    val ptBR: Locale = Locale.forLanguageTag("pt-BR")

    private val currencySymbols = DecimalFormatSymbols(ptBR).apply {
        currencySymbol = "R$"
        groupingSeparator = '.'
        monetaryDecimalSeparator = ','
        decimalSeparator = ','
    }

    private fun newCurrencyFormat(): DecimalFormat = DecimalFormat("R$ #,##0.00;R$ -#,##0.00", currencySymbols)

    private val shortDateFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy", ptBR)
    private val dayMonthFormatter = DateTimeFormatter.ofPattern("dd/MM", ptBR)
    private val monthYearFormatter = DateTimeFormatter.ofPattern("MMMM 'de' yyyy", ptBR)
    private val shortMonthYearFormatter = DateTimeFormatter.ofPattern("MMM/yy", ptBR)
    private val weekdayFormatter = DateTimeFormatter.ofPattern("EEEE", ptBR)
    private val dateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm", ptBR)

    fun currency(value: Double): String {
        val safe = if (abs(value) < 0.0005) 0.0 else value
        return newCurrencyFormat().format(safe).replace("\u00A0", " ")
    }

    fun compactCurrency(value: Double): String {
        val sign = if (value < 0) "-" else ""
        val absVal = abs(value)
        return when {
            absVal >= 1_000_000.0 -> String.format(ptBR, "%sR$ %.1fM", sign, absVal / 1_000_000.0)
            absVal >= 1_000.0 -> String.format(ptBR, "%sR$ %.1fk", sign, absVal / 1_000.0)
            else -> String.format(ptBR, "%sR$ %.0f", sign, absVal)
        }
    }

    fun shortDate(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().format(shortDateFormatter)

    fun dayMonth(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().format(dayMonthFormatter)

    fun monthYear(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val raw = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().format(monthYearFormatter)
        return raw.split(" ").joinToString(" ") { word ->
            if (word == "de") "de" else word.replaceFirstChar { it.uppercase(ptBR) }
        }
    }

    fun shortMonthYear(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().format(shortMonthYearFormatter)

    fun dateTime(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(millis).atZone(zone).format(dateTimeFormatter)

    fun dayGroupHeader(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val ld = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
        val datePart = ld.format(shortDateFormatter)
        val weekdayPart = ld.format(weekdayFormatter).replaceFirstChar { it.uppercase(ptBR) }
        return "$datePart • $weekdayPart"
    }

    fun yearString(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(millis).atZone(zone).year.toString()

    fun parseAmount(text: String): Double? {
        var cleaned = text.replace("R$", "", ignoreCase = true)
            .replace("\u00A0", " ")
            .trim()
        if (cleaned.isEmpty()) return null
        cleaned = cleaned.replace(" ", "")

        val hasComma = cleaned.contains(",")
        val hasDot = cleaned.contains(".")
        val normalized = when {
            hasComma && hasDot -> cleaned.replace(".", "").replace(",", ".")
            hasComma -> cleaned.replace(",", ".")
            Regex("^-?\\d{1,3}(?:\\.\\d{3})+$").matches(cleaned) -> cleaned.replace(".", "")
            else -> cleaned
        }
        return normalized.toDoubleOrNull()
    }

    fun parseCurrencyInput(text: String): Double = parseAmount(text) ?: 0.0

    fun formatCurrencyMaskedInput(rawInput: String): String {
        val digits = rawInput.filter { it.isDigit() }.dropWhile { it == '0' }
        if (digits.isEmpty()) return ""
        val capped = digits.take(14)
        val cents = capped.toLongOrNull() ?: return ""
        return currency(cents.toDouble() / 100.0)
    }

    fun formatDigitsOnly(rawInput: String, maxDigits: Int = 4): String =
        rawInput.filter { it.isDigit() }.take(maxDigits)

    fun foldDiacriticsLower(input: String): String {
        val nfd = Normalizer.normalize(input, Normalizer.Form.NFD)
        return nfd.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .lowercase(ptBR)
            .trim()
    }

    fun foldDiacriticsUpper(input: String): String {
        val nfd = Normalizer.normalize(input, Normalizer.Form.NFD)
        return nfd.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .uppercase(ptBR)
            .trim()
    }

    fun shortInvoiceLabel(year: Int, month: Int): String {
        val ld = LocalDate.of(year, month.coerceIn(1, 12), 1)
        val raw = ld.format(shortMonthYearFormatter).lowercase(ptBR)
        return raw.replaceFirstChar { it.uppercase(ptBR) }
    }

    private val fullMonthYearFormatter = DateTimeFormatter.ofPattern("MMMM/yyyy", ptBR)

    fun fullInvoiceLabel(year: Int, month: Int): String {
        val ld = LocalDate.of(year, month.coerceIn(1, 12), 1)
        val raw = ld.format(fullMonthYearFormatter).lowercase(ptBR)
        return raw.replaceFirstChar { it.uppercase(ptBR) }
    }
}
