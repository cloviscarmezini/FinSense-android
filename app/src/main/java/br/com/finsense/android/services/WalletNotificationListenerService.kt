package br.com.finsense.android.services

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import br.com.finsense.android.designsystem.AppFormatters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class WalletNotificationListenerService : NotificationListenerService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val recentSignatures = ConcurrentHashMap<String, Long>()

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        val pkg = sbn.packageName?.lowercase() ?: return
        if (pkg !in supportedPackages) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val combined = "$title\n$text\n$bigText".trim()
        if (combined.isBlank()) return

        val parsed = parsePurchaseNotification(title = title, body = "$text $bigText", packageName = pkg) ?: return

        val sig = "${pkg}_${parsed.amount}_${parsed.merchant}"
        val now = System.currentTimeMillis()
        val prev = recentSignatures[sig]
        if (prev != null && now - prev < 15_000L) return
        recentSignatures[sig] = now

        serviceScope.launch {
            WalletPayAutomationCoordinator.shared.recordWalletPayTransaction(
                amount = parsed.amount,
                merchant = parsed.merchant,
                cardName = parsed.cardHint,
                date = sbn.postTime.takeIf { it > 0L } ?: now,
                triggerBackgroundSync = true,
                sourceAppTag = if (pkg.contains("wallet")) "google_wallet" else "bank_notification"
            )
        }
    }

    data class ParsedNotificationPurchase(
        val amount: Double,
        val merchant: String,
        val cardHint: String?
    )

    companion object {
        val supportedPackages = setOf(
            "com.google.android.apps.walletnfcrel",
            "com.nu.production",
            "com.itau",
            "com.santander.app",
            "com.bradesco",
            "br.com.intermedium",
            "com.c6bank.app",
            "com.mercadopago.wallet",
            "com.picpay",
            "br.com.bb.android",
            "br.com.gabba.Caixa"
        )

        private val brlAmountRegex = Regex("""R\$\s*(\d{1,3}(?:\.\d{3})*,\d{2}|\d+,\d{2})""")
        private val last4Regex = Regex("""(?:final|cart[aã]o|[*•]{2,4})\s*(\d{4})\b""", RegexOption.IGNORE_CASE)
        private val merchantAfterKeyword = Regex("""(?:em|no|para)\s+([A-Z0-9À-Ú][A-Z0-9À-Úa-zà-ú0-9\s.*\-/&]{2,40})""", RegexOption.IGNORE_CASE)

        fun parsePurchaseNotification(title: String, body: String, packageName: String): ParsedNotificationPurchase? {
            val full = "$title $body"
            val lower = AppFormatters.foldDiacriticsLower(full)
            val isPaymentNotice = lower.contains("compra") ||
                lower.contains("pagou") ||
                lower.contains("pagamento") ||
                lower.contains("aprovada") ||
                lower.contains("debito") ||
                lower.contains("credito") ||
                lower.contains("wallet")
            if (!isPaymentNotice) return null

            val amountMatch = brlAmountRegex.find(full) ?: return null
            val amount = AppFormatters.parseAmount(amountMatch.groupValues[1]) ?: return null
            if (amount <= 0.0) return null

            val digits = last4Regex.find(full)?.groupValues?.getOrNull(1)
            val bankHint = when {
                packageName.contains("nu") -> "Nubank"
                packageName.contains("itau") -> "Itaú"
                packageName.contains("santander") -> "Santander"
                packageName.contains("bradesco") -> "Bradesco"
                packageName.contains("inter") -> "Inter"
                packageName.contains("c6") -> "C6 Bank"
                packageName.contains("mercadopago") -> "Mercado Pago"
                else -> null
            }
            val cardHint = listOfNotNull(bankHint, digits).joinToString(" ").ifBlank { null }

            val merchant = merchantAfterKeyword.find(body)?.groupValues?.getOrNull(1)?.trim()
                ?.takeIf { !it.startsWith("R$", ignoreCase = true) }
                ?: title.trim().ifBlank { "Compra Google Wallet" }

            return ParsedNotificationPurchase(
                amount = amount,
                merchant = merchant,
                cardHint = cardHint
            )
        }
    }
}
