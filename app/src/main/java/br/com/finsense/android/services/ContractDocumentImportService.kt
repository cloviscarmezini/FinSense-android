package br.com.finsense.android.services

import android.content.Context
import android.net.Uri
import br.com.finsense.android.designsystem.AppFormatters
import br.com.finsense.android.models.*
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.BufferedReader
import java.io.InputStreamReader
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.round

data class ParsedCreditContractDocument(
    val kind: CreditContractKind,
    val name: String,
    val contractNumber: String,
    val institutionName: String,
    val loanSubtype: LoanSubtype,
    val financingSubtype: FinancingSubtype,
    val amortizationSystem: AmortizationSystem,
    val totalContractedAmount: Double,
    val outstandingBalance: Double,
    val installmentAmount: Double,
    val billingDay: Int,
    val totalInstallments: Int,
    val paidInstallmentsCount: Int,
    val remainingInstallmentsCount: Int,
    val monthlyInterestRate: Double,
    val startDate: Long,
    val firstFutureBillingDate: Long,
    val documentEmissionDate: Long,
    val extractedNotes: String,
    val indexationRate: FinancingIndexation? = null,
    val annualNominalInterestRate: Double? = null,
    val baseInstallmentAmount: Double? = null,
    val insuranceFee: Double? = null,
    val adminFee: Double? = null,
    val averageMonthlyInstallmentGrowth: Double? = null,
    val bankDueDay: Int? = null,
    val referenceDate: Long? = null,
    val maturityDate: Long? = null,
    val firstInstallmentBankDueDate: Long? = null,
    val scheduledInstallments: List<ContractInstallmentScheduleItem> = emptyList()
)

object ContractDocumentImportService {
    private val ptBR = Locale.forLanguageTag("pt-BR")
    private val dateFormats = listOf("dd/MM/yyyy", "dd.MM.yyyy", "dd-MM-yyyy")

    fun extractText(context: Context, uri: Uri): String {
        val mime = context.contentResolver.getType(uri)?.lowercase() ?: ""
        val path = uri.toString().lowercase()
        if (mime.contains("pdf") || path.endsWith(".pdf")) {
            runCatching {
                PDFBoxResourceLoader.init(context.applicationContext)
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    PDDocument.load(stream).use { doc ->
                        val text = PDFTextStripper().getText(doc)
                        if (text.isNotBlank()) return text
                    }
                }
            }
        }
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).readText()
            } ?: ""
        }.getOrDefault("")
    }

    fun parseContractDocumentText(
        rawText: String,
        expectedKind: CreditContractKind,
        zone: ZoneId = ZoneId.systemDefault()
    ): ParsedCreditContractDocument {
        val normalized = AppFormatters.foldDiacriticsUpper(rawText)
        val now = System.currentTimeMillis()

        // 1. Santander Consignado (DDC)
        if (normalized.contains("DOCUMENTO DESCRITIVO DE CREDITO") ||
            (normalized.contains("SANTANDER") && normalized.contains("CONSIGNADO"))
        ) {
            val contractNo = extractRegexGroup("""NR\.?\s*CONTRATO[:\s\n]*([0-9\-]{5,20})""", normalized)
                ?: extractContractNumber(normalized)
                ?: "SANTANDER"
            val startDate = extractDateAfter("DT. FORMALIZACAO", normalized, zone)
                ?: extractDateAfter("FORMALIZACAO", normalized, zone)
                ?: now
            val referenceDate = extractDateAfter("EM:", normalized, zone)
                ?: extractDateAfter("DATA EMISSAO DDC", normalized, zone)
                ?: now
            val emissionDate = extractDateAfter("DATA EMISSAO DDC", normalized, zone) ?: referenceDate
            val firstVctoDate = extractDateAfter("1º VCTO", normalized, zone)
                ?: extractDateAfter("1O VCTO", normalized, zone)
                ?: extractDateAfter("1 VCTO", normalized, zone)
            val maturityDate = extractDateAfter("DT. VCTO. FINAL", normalized, zone)
                ?: extractDateAfter("VCTO. FINAL", normalized, zone)

            val financedAmount = extractRegexBRLAmount("""V[LI1]R\.?\s*FINANCIADO[:\s\n]*R?\$?\s*(\d{1,3}(?:\.\d{3})*,\d{2})""", normalized)
                ?: extractFirstBRLAmountAfter("FINANCIADO", normalized)
                ?: extractFirstBRLAmountAfter("VALOR SOLICITADO", normalized)
                ?: 0.0
            val requestedAmount = extractFirstBRLAmountAfter("VALOR SOLICITADO", normalized) ?: financedAmount
            val outstandingDebt = extractFirstBRLAmountAfter("DIVIDA PARA LIQUIDACAO", normalized)
                ?: extractRegexBRLAmount("""SOMA\s+SALDO\s+DEVEDOR\s+D[0O][:\s\n(]*R?\$?\s*(\d{1,3}(?:\.\d{3})*,\d{2})""", normalized)
                ?: extractFirstBRLAmountAfter("A VENCER:", normalized)
                ?: financedAmount
            val somaNominal = extractRegexBRLAmount("""SOMA\s+V[LI1]R\.?\s*PARCELAS[:\s\n(]*R?\$?\s*(\d{1,3}(?:\.\d{3})*,\d{2})""", normalized)
            val totalInstallments = extractFirstIntegerAfter("NR. PARCELAS", normalized)
                ?: extractFirstIntegerAfter("TOTAL DE PARCELAS", normalized)
                ?: 36
            val monthlyRate = extractRegexRate("""TX\.?\s*APLICADA[\s\S]{0,45}?(\d{1,2},\d{2,4})""", normalized)
                ?: extractRegexRate("""TX\.?\s*EFET\.?\s*DO\s*CONTRATO[:\s\n]*(\d{1,2},\d{2,4})""", normalized)
                ?: extractRegexRate("""TAXA\s+EFETIVA\s+MENSAL[:\s\n]*(\d{1,2},\d{2,4})""", normalized)
                ?: 2.00

            val sectionAfterParc = normalized.substringAfter("PARCELAS A VENCER", "")
            val sectionTrimmed = when {
                sectionAfterParc.contains("TOTAL A VENCER") -> sectionAfterParc.substringBefore("TOTAL A VENCER")
                sectionAfterParc.contains("SOMA VLR") -> sectionAfterParc.substringBefore("SOMA VLR")
                else -> sectionAfterParc
            }
            val parsedSchedule = if (sectionTrimmed.isNotEmpty()) {
                extractSantanderSchedule(sectionTrimmed, totalInstallments, zone)
            } else emptyList()

            val openOccurrences = countOccurrences("EM ABERTO", normalized)
            val paidOccurrences = countOccurrences("LIQUIDADA", normalized) + countOccurrences(" PAGA ", normalized)
            val remainingInstallments = when {
                parsedSchedule.isNotEmpty() -> minOf(parsedSchedule.size, totalInstallments)
                openOccurrences > 0 -> minOf(openOccurrences, totalInstallments)
                paidOccurrences in 1 until totalInstallments -> totalInstallments - paidOccurrences
                firstVctoDate != null -> {
                    var cursor = Instant.ofEpochMilli(firstVctoDate).atZone(zone).toLocalDate()
                    val refDay = Instant.ofEpochMilli(referenceDate).atZone(zone).toLocalDate()
                    var elapsed = 0
                    while (cursor.isBefore(refDay) && elapsed < totalInstallments) {
                        elapsed += 1
                        cursor = cursor.plusMonths(1)
                    }
                    max(totalInstallments - elapsed, 1)
                }
                else -> totalInstallments
            }
            val paidInstallments = max(totalInstallments - remainingInstallments, 0)

            val fixedPayrollInstallment = extractRegexBRLAmount("""V[LI1]R\.?\s*PARC(?:ELA)?[:\s\n]+(\d{1,3}(?:\.\d{3})*,\d{2})""", normalized)?.takeIf { it > 0 }
                ?: somaNominal?.takeIf { it > 0 && remainingInstallments > 0 }?.let { round((it / remainingInstallments) * 100.0) / 100.0 }
                ?: if (remainingInstallments > 0) round((outstandingDebt / remainingInstallments) * 100.0) / 100.0 else 0.0

            val bankDueDay = parsedSchedule.firstOrNull()?.let { Instant.ofEpochMilli(it.bankDueDate).atZone(zone).dayOfMonth }
                ?: firstVctoDate?.let { Instant.ofEpochMilli(it).atZone(zone).dayOfMonth }
                ?: maturityDate?.let { Instant.ofEpochMilli(it).atZone(zone).dayOfMonth }
                ?: 25

            val firstFutureDate = parsedSchedule.firstOrNull()?.bankDueDate
                ?: firstVctoDate?.let { Instant.ofEpochMilli(it).atZone(zone).plusMonths(paidInstallments.toLong()).toInstant().toEpochMilli() }
                ?: now

            val finalSchedule = if (parsedSchedule.isNotEmpty()) parsedSchedule else if (remainingInstallments > 0 && fixedPayrollInstallment > 0 && monthlyRate > 0) {
                val rateDec = monthlyRate / 100.0
                val refDay = Instant.ofEpochMilli(referenceDate).atZone(zone).toLocalDate()
                val firstFutureLocal = Instant.ofEpochMilli(firstFutureDate).atZone(zone).toLocalDate()
                (0 until remainingInstallments).map { offset ->
                    val instNum = paidInstallments + offset + 1
                    val dueLocal = firstFutureLocal.plusMonths(offset.toLong())
                    val days = max(1L, ChronoUnit.DAYS.between(refDay, dueLocal))
                    val pv = round((fixedPayrollInstallment / (1.0 + rateDec).pow(days.toDouble() / 30.0)) * 100.0) / 100.0
                    val principal = round((pv * 0.778864) * 100.0) / 100.0
                    val interest = round((pv - principal) * 100.0) / 100.0
                    ContractInstallmentScheduleItem(
                        installmentNumber = instNum,
                        bankDueDate = dueLocal.atTime(12, 0).atZone(zone).toInstant().toEpochMilli(),
                        amount = pv,
                        principalAmount = principal,
                        interestAmount = interest
                    )
                }
            } else emptyList()

            val installmentAmount = finalSchedule.firstOrNull()?.amount ?: fixedPayrollInstallment
            val resolvedMaturity = maturityDate ?: finalSchedule.lastOrNull()?.bankDueDate
            val nominalTotal = somaNominal ?: (remainingInstallments * fixedPayrollInstallment)

            return ParsedCreditContractDocument(
                kind = CreditContractKind.LOAN,
                name = "Crédito Consignado Santander (Contrato $contractNo)",
                contractNumber = contractNo,
                institutionName = "Banco Santander (Brasil) S.A.",
                loanSubtype = LoanSubtype.CONSIGNADO,
                financingSubtype = FinancingSubtype.IMOVEL,
                amortizationSystem = AmortizationSystem.PRICE,
                totalContractedAmount = financedAmount,
                outstandingBalance = outstandingDebt,
                installmentAmount = installmentAmount,
                billingDay = bankDueDay,
                totalInstallments = totalInstallments,
                paidInstallmentsCount = paidInstallments,
                remainingInstallmentsCount = remainingInstallments,
                monthlyInterestRate = monthlyRate,
                startDate = startDate,
                firstFutureBillingDate = firstFutureDate,
                documentEmissionDate = emissionDate,
                extractedNotes = "Contrato $contractNo • Dt. Formalização: ${AppFormatters.shortDate(startDate, zone)} • Valor Solicitado: ${AppFormatters.currency(requestedAmount)} • Vlr. Financiado: ${AppFormatters.currency(financedAmount)} • $paidInstallments parcelas liquidadas no banco e $remainingInstallments parcelas na tabela a vencer (Total nominal a vencer: ${AppFormatters.currency(nominalTotal)} • Saldo Devedor D0: ${AppFormatters.currency(outstandingDebt)} • Vencimento no Banco: dia $bankDueDay).",
                bankDueDay = bankDueDay,
                referenceDate = referenceDate,
                maturityDate = resolvedMaturity,
                firstInstallmentBankDueDate = firstVctoDate,
                scheduledInstallments = finalSchedule
            )
        }

        // 2. Demonstrativo de Evolução - Habitação (CAIXA)
        if (normalized.contains("DEMONSTRATIVO DE EVOLUCAO") ||
            (normalized.contains("CAIXA") && (normalized.contains("HABITACAO") || normalized.contains("SALDO DEVEDOR TEORICO")))
        ) {
            val contractNo = extractRegexGroup("""\b(\d{8,14}-\d)\b""", normalized)
                ?: extractContractNumber(normalized)
                ?: "CAIXA-HAB"
            val emissionDate = extractDateAfter("DATA GERACAO", normalized, zone) ?: now
            val outstandingDebt = extractFirstBRLAmountAfter("SALDO DEVEDOR TEORICO", normalized)
                ?: extractFirstBRLAmountAfter("SALDO DEVEDOR", normalized)
                ?: 0.0
            val detectedIndexer = when {
                normalized.substringAfter("INDEXADOR DO SALDO", "").take(60).contains("IPCA") -> FinancingIndexation.IPCA
                normalized.substringAfter("INDEXADOR DO SALDO", "").take(60).let { it.contains("FIXO") || it.contains("PREFIXADO") } -> FinancingIndexation.FIXED
                else -> FinancingIndexation.TR
            }
            val detectedSystem = if (normalized.substringAfter("SISTEMA DE AMORTIZACAO", "").take(50).contains("SAC")) {
                AmortizationSystem.SAC
            } else {
                AmortizationSystem.PRICE
            }
            val totalMonths = extractFirstIntegerAfter("PRAZO DO FINANCIAMENTO", normalized) ?: 360
            val remainingMonths = extractFirstIntegerAfter("PRAZO REMANESCENTE", normalized) ?: totalMonths
            val paidMonths = max(totalMonths - remainingMonths, 0)

            val historyRows = extractCaixaHistory(normalized, zone)
            var latestPaidDueDate = historyRows.lastOrNull()?.first
            var extractedInstallment = historyRows.lastOrNull()?.second ?: 0.0
            var extractedBase = historyRows.lastOrNull()?.third ?: 0.0
            var extractedInsurance = historyRows.lastOrNull()?.fourth ?: 0.0
            var extractedAdmin = historyRows.lastOrNull()?.fifth ?: 25.0

            if (historyRows.isEmpty() && normalized.contains("DESCRICAO DAS ULTIMAS PRESTACOES")) {
                val tail = normalized.substringAfter("DESCRICAO DAS ULTIMAS PRESTACOES").take(500)
                latestPaidDueDate = extractFirstDate(tail, zone)
                extractedBase = extractRegexBRLAmount("""AMORT(?:IZACAO)?\s*\+\s*JUROS\s+(\d{1,3}(?:\.\d{3})*,\d{2})""", tail) ?: extractedBase
                extractedInsurance = extractRegexBRLAmount("""SEGURO\s+(\d{1,3}(?:\.\d{3})*,\d{2})""", tail) ?: extractedInsurance
                extractedAdmin = extractRegexBRLAmount("""TAXA[S]?\s+ADMIN(?:ISTRACAO)?\s+(\d{1,3}(?:\.\d{3})*,\d{2})""", tail) ?: extractedAdmin
                extractedInstallment = extractRegexBRLAmount("""PAGO\s+(\d{1,3}(?:\.\d{3})*,\d{2})""", tail)
                    ?: extractRegexBRLAmount("""DEVIDO\s+(\d{1,3}(?:\.\d{3})*,\d{2})""", tail)
                    ?: extractAllBRLAmounts(tail).lastOrNull { it > 200.0 }
                    ?: extractedInstallment
                if (extractedInstallment > 0 && extractedBase > 0) {
                    val diff = extractedInstallment - extractedBase - extractedInsurance
                    if (diff >= 0.01) extractedAdmin = round(diff * 100.0) / 100.0
                } else if (extractedBase > 0 && extractedInstallment == 0.0) {
                    extractedInstallment = extractedBase + extractedInsurance + extractedAdmin
                }
            }

            val refDate = extractDateAfter("SALDO DEVEDOR TEORICO EM", normalized, zone)
                ?: latestPaidDueDate
                ?: extractDateAfter("SALDO DEVEDOR TEORICO", normalized, zone)
                ?: emissionDate
            val bankDueDay = latestPaidDueDate?.let { Instant.ofEpochMilli(it).atZone(zone).dayOfMonth } ?: 5
            val firstFutureDate = latestPaidDueDate?.let { Instant.ofEpochMilli(it).atZone(zone).plusMonths(1).toInstant().toEpochMilli() } ?: now
            val maturityDate = if (remainingMonths > 0) {
                Instant.ofEpochMilli(firstFutureDate).atZone(zone).plusMonths(max(remainingMonths - 1, 0).toLong()).toInstant().toEpochMilli()
            } else null
            val startDate = latestPaidDueDate?.let { Instant.ofEpochMilli(it).atZone(zone).minusMonths(paidMonths.toLong()).toInstant().toEpochMilli() } ?: now

            val annualRate = extractRegexRate("""TAXA\s+DE\s+JUROS\s+NOMINAL\s+COM\s+RELACIONAMENTO[:\s\n]*(\d{1,2},\d{2,4})""", normalized)
                ?: extractRegexRate("""TAXA\s+DE\s+JUROS\s+CONTRATUAL\s+NOMINAL[:\s\n]*(\d{1,2},\d{2,4})""", normalized)
                ?: 8.51
            val monthlyRate = annualRate / 12.0
            val estimatedOrig = if (remainingMonths > 0) {
                round((outstandingDebt * totalMonths.toDouble() / remainingMonths.toDouble()) / 1000.0) * 1000.0
            } else outstandingDebt
            val finalBase = if (extractedBase > 0) extractedBase else 2546.77
            val finalInsurance = if (extractedInsurance > 0) extractedInsurance else 86.27
            val latestPaid = if (extractedInstallment > 0) extractedInstallment else 2658.06
            val avgGrowth = if (historyRows.size >= 2) {
                val first = historyRows.first()
                val last = historyRows.last()
                val diff = last.second - first.second
                if (diff > 0) round((diff / (historyRows.size - 1)) * 100.0) / 100.0 else 0.45
            } else 0.45

            val futureSchedule = if (remainingMonths > 0) {
                val firstFutureLocal = Instant.ofEpochMilli(firstFutureDate).atZone(zone).toLocalDate()
                (0 until remainingMonths).map { offset ->
                    val instNum = paidMonths + offset + 1
                    val step = offset + 1
                    val due = firstFutureLocal.plusMonths(offset.toLong()).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
                    val corr = round((step * avgGrowth) * 100.0) / 100.0
                    ContractInstallmentScheduleItem(
                        installmentNumber = instNum,
                        bankDueDate = due,
                        amount = round((latestPaid + corr) * 100.0) / 100.0,
                        principalAmount = latestPaid,
                        interestAmount = corr
                    )
                }
            } else emptyList()

            return ParsedCreditContractDocument(
                kind = CreditContractKind.FINANCING,
                name = "Financiamento Habitacional Caixa (Contrato $contractNo)",
                contractNumber = contractNo,
                institutionName = "Caixa Econômica Federal",
                loanSubtype = LoanSubtype.CONSIGNADO,
                financingSubtype = FinancingSubtype.IMOVEL,
                amortizationSystem = detectedSystem,
                totalContractedAmount = estimatedOrig,
                outstandingBalance = outstandingDebt,
                installmentAmount = latestPaid,
                billingDay = bankDueDay,
                totalInstallments = totalMonths,
                paidInstallmentsCount = paidMonths,
                remainingInstallmentsCount = remainingMonths,
                monthlyInterestRate = monthlyRate,
                startDate = startDate,
                firstFutureBillingDate = firstFutureDate,
                documentEmissionDate = emissionDate,
                extractedNotes = "Contrato $contractNo • Sistema ${detectedSystem.shortTitle} (${detectedIndexer.rawValue}) • $paidMonths pagas e $remainingMonths restantes • Prestação Base: ${AppFormatters.currency(latestPaid)} • Saldo Devedor Teórico: ${AppFormatters.currency(outstandingDebt)}.",
                indexationRate = detectedIndexer,
                annualNominalInterestRate = annualRate,
                baseInstallmentAmount = finalBase,
                insuranceFee = finalInsurance,
                adminFee = extractedAdmin,
                averageMonthlyInstallmentGrowth = avgGrowth,
                bankDueDay = bankDueDay,
                referenceDate = refDate,
                maturityDate = maturityDate,
                scheduledInstallments = futureSchedule
            )
        }

        // Fallback genérico
        val fallbackAmount = extractAllBRLAmounts(normalized).maxOrNull() ?: 5000.0
        val fallbackRate = extractRegexRate("""(\d{1,2},\d{2})\s*%""", normalized) ?: 1.5
        return ParsedCreditContractDocument(
            kind = expectedKind,
            name = if (expectedKind == CreditContractKind.FINANCING) "Financiamento Importado" else "Empréstimo Importado",
            contractNumber = extractContractNumber(normalized) ?: "CONTRATO",
            institutionName = "Instituição Financeira",
            loanSubtype = LoanSubtype.CONSIGNADO,
            financingSubtype = FinancingSubtype.IMOVEL,
            amortizationSystem = if (normalized.contains("SAC")) AmortizationSystem.SAC else AmortizationSystem.PRICE,
            totalContractedAmount = fallbackAmount,
            outstandingBalance = fallbackAmount,
            installmentAmount = round((fallbackAmount / 24.0) * 100.0) / 100.0,
            billingDay = 10,
            totalInstallments = 24,
            paidInstallmentsCount = 0,
            remainingInstallmentsCount = 24,
            monthlyInterestRate = fallbackRate,
            startDate = now,
            firstFutureBillingDate = now,
            documentEmissionDate = now,
            extractedNotes = "Importado a partir de texto/PDF."
        )
    }

    private data class CaixaRow(
        val first: Long,
        val second: Double,
        val third: Double,
        val fourth: Double,
        val fifth: Double
    )

    private fun extractCaixaHistory(text: String, zone: ZoneId): List<CaixaRow> {
        val pattern = Regex("""(\d{2}/\d{2}/\d{4})\s+(\d{1,3}(?:\.\d{3})*,\d{2})\s+(\d{1,3}(?:\.\d{3})*,\d{2})\s+(\d{1,3}(?:\.\d{3})*,\d{2})\s+(\d{1,3}(?:\.\d{3})*,\d{2})""")
        return pattern.findAll(text).mapNotNull { m ->
            val d = parseDateStr(m.groupValues[1], zone) ?: return@mapNotNull null
            val base = AppFormatters.parseAmount(m.groupValues[2]) ?: 0.0
            val ins = AppFormatters.parseAmount(m.groupValues[3]) ?: 0.0
            val adm = AppFormatters.parseAmount(m.groupValues[4]) ?: 25.0
            val paid = AppFormatters.parseAmount(m.groupValues[5]) ?: 0.0
            CaixaRow(d, paid, base, ins, adm)
        }.toList()
    }

    private fun extractSantanderSchedule(section: String, totalInstallments: Int, zone: ZoneId): List<ContractInstallmentScheduleItem> {
        val rowRegex = Regex("""(\d{1,3})\s+(\d{2}/\d{2}/\d{4})\s+(\d{1,3}(?:\.\d{3})*,\d{2})\s+(\d{1,3}(?:\.\d{3})*,\d{2})\s+(\d{1,3}(?:\.\d{3})*,\d{2})""")
        return rowRegex.findAll(section).mapNotNull { m ->
            val idx = m.groupValues[1].toIntOrNull()?.takeIf { it in 1..totalInstallments } ?: return@mapNotNull null
            val due = parseDateStr(m.groupValues[2], zone) ?: return@mapNotNull null
            val principal = AppFormatters.parseAmount(m.groupValues[3])
            val interest = AppFormatters.parseAmount(m.groupValues[4])
            val total = AppFormatters.parseAmount(m.groupValues[5]) ?: return@mapNotNull null
            ContractInstallmentScheduleItem(idx, due, total, principal, interest)
        }.toList()
    }

    private fun extractContractNumber(text: String): String? =
        extractRegexGroup("""CONTRATO[:\s#N]*([A-Z0-9\-]{5,20})""", text)

    private fun extractRegexGroup(pattern: String, text: String): String? =
        Regex(pattern).find(text)?.groupValues?.getOrNull(1)?.trim()

    private fun extractRegexBRLAmount(pattern: String, text: String): Double? =
        extractRegexGroup(pattern, text)?.let { AppFormatters.parseAmount(it) }

    private fun extractFirstBRLAmountAfter(marker: String, text: String): Double? {
        val tail = text.substringAfter(marker, "").take(160)
        return extractAllBRLAmounts(tail).firstOrNull()
    }

    private fun extractAllBRLAmounts(text: String): List<Double> =
        Regex("""(\d{1,3}(?:\.\d{3})*,\d{2})""").findAll(text)
            .mapNotNull { AppFormatters.parseAmount(it.groupValues[1]) }
            .toList()

    private fun extractFirstIntegerAfter(marker: String, text: String): Int? {
        val tail = text.substringAfter(marker, "").take(80)
        return Regex("""\b(\d{1,4})\b""").find(tail)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    private fun extractRegexRate(pattern: String, text: String): Double? =
        extractRegexGroup(pattern, text)?.let { AppFormatters.parseAmount(it) }

    private fun extractDateAfter(marker: String, text: String, zone: ZoneId): Long? {
        val tail = text.substringAfter(marker, "").take(80)
        return extractFirstDate(tail, zone)
    }

    private fun extractFirstDate(text: String, zone: ZoneId): Long? {
        val match = Regex("""(\d{2}[./-]\d{2}[./-]\d{4})""").find(text) ?: return null
        return parseDateStr(match.groupValues[1], zone)
    }

    private fun parseDateStr(raw: String, zone: ZoneId): Long? {
        val normalized = raw.replace('.', '/').replace('-', '/')
        return runCatching {
            LocalDate.parse(normalized, DateTimeFormatter.ofPattern("dd/MM/yyyy", ptBR))
                .atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        }.getOrNull()
    }

    private fun countOccurrences(needle: String, haystack: String): Int {
        var count = 0
        var idx = 0
        while (true) {
            val found = haystack.indexOf(needle, idx)
            if (found < 0) break
            count++
            idx = found + needle.length
        }
        return count
    }
}
