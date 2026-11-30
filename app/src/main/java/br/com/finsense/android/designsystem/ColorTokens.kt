package br.com.finsense.android.designsystem

import androidx.compose.ui.graphics.Color

object LiquidColors {
    fun background(isDark: Boolean = true): Color =
        if (isDark) colorFromHex("#0B0F17") else colorFromHex("#F1F5F9")

    fun surfaceGlass(isDark: Boolean = true): Color =
        if (isDark) colorFromHex("#1E293B").copy(alpha = 0.55f) else Color.White.copy(alpha = 0.65f)

    fun cardFill(isDark: Boolean = true): Color =
        if (isDark) colorFromHex("#161B26").copy(alpha = 0.84f) else Color.White.copy(alpha = 0.82f)

    fun borderSpecular(isDark: Boolean = true): Color =
        if (isDark) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.85f)

    fun income(isDark: Boolean = true): Color =
        if (isDark) colorFromHex("#10B981") else colorFromHex("#059669")

    fun expense(isDark: Boolean = true): Color =
        if (isDark) colorFromHex("#F43F5E") else colorFromHex("#DC2626")

    fun pending(isDark: Boolean = true): Color =
        if (isDark) colorFromHex("#F59E0B") else colorFromHex("#D97706")

    fun investment(isDark: Boolean = true): Color =
        if (isDark) colorFromHex("#818CF8") else colorFromHex("#4F46E5")

    fun ai(isDark: Boolean = true): Color =
        if (isDark) colorFromHex("#38BDF8") else colorFromHex("#0284C7")

    val primaryBlue: Color = colorFromHex("#0284C7")
    val indigo: Color = colorFromHex("#6366F1")
    val purple: Color = colorFromHex("#8B5CF6")
    val emerald: Color = colorFromHex("#10B981")
    val greenAvailable: Color = colorFromHex("#22C55E")
    val crimson: Color = colorFromHex("#EF4444")
    val amber: Color = colorFromHex("#F59E0B")
    val cyan: Color = colorFromHex("#0EA5E9")
    val blue: Color = colorFromHex("#3B82F6")
    val textPrimary: Color = colorFromHex("#F8FAFC")
    val textSecondary: Color = colorFromHex("#94A3B8")
}

fun colorFromHex(hex: String?): Color {
    if (hex.isNullOrBlank()) return Color(0xFF3B82F6)
    val clean = hex.trim().trimStart('#').replace(Regex("[^0-9A-Fa-f]"), "")
    return try {
        when (clean.length) {
            3 -> {
                val r = clean.substring(0, 1).repeat(2).toInt(16)
                val g = clean.substring(1, 2).repeat(2).toInt(16)
                val b = clean.substring(2, 3).repeat(2).toInt(16)
                Color(red = r, green = g, blue = b, alpha = 255)
            }
            6 -> {
                val value = clean.toLong(16)
                Color(
                    red = ((value shr 16) and 0xFF).toInt(),
                    green = ((value shr 8) and 0xFF).toInt(),
                    blue = (value and 0xFF).toInt(),
                    alpha = 255
                )
            }
            8 -> {
                val value = clean.toLong(16)
                Color(
                    alpha = ((value shr 24) and 0xFF).toInt(),
                    red = ((value shr 16) and 0xFF).toInt(),
                    green = ((value shr 8) and 0xFF).toInt(),
                    blue = (value and 0xFF).toInt()
                )
            }
            else -> Color(0xFF3B82F6)
        }
    } catch (_: Exception) {
        Color(0xFF3B82F6)
    }
}
