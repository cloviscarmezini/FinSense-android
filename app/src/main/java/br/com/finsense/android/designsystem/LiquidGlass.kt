package br.com.finsense.android.designsystem

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.finsense.android.models.IntraMonthAlertLevel
import br.com.finsense.android.models.IntraMonthCashFlowAnalysis
import kotlin.math.max
import kotlin.math.min

@Composable
fun LiquidGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    padding: Dp = 14.dp,
    borderColor: Color? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    val borderBrush = if (borderColor != null) {
        Brush.linearGradient(listOf(borderColor, borderColor))
    } else {
        Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = 0.22f),
                Color.White.copy(alpha = 0.05f),
                Color.White.copy(alpha = 0.14f)
            )
        )
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(LiquidColors.cardFill(true))
            .border(width = 1.dp, brush = borderBrush, shape = shape)
            .padding(padding),
        content = content
    )
}

@Composable
fun LiquidKPICard(
    title: String,
    value: String,
    iconSymbol: String,
    accentHex: String,
    subtitle: String,
    subtitleColor: Color = LiquidColors.textSecondary,
    footnote: String? = null,
    intraMonthAnalysis: IntraMonthCashFlowAnalysis? = null,
    cardHeight: Dp = 138.dp,
    modifier: Modifier = Modifier
) {
    val accent = colorFromHex(accentHex)
    LiquidGlassCard(
        modifier = modifier.heightIn(min = cardHeight),
        cornerRadius = 18.dp,
        padding = 12.dp
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.heightIn(min = 28.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = SymbolIconMapper.resolve(iconSymbol),
                    contentDescription = title,
                    tint = accent,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = title,
                    color = LiquidColors.textSecondary,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 14.sp
                )
            }

            Text(
                text = value,
                color = LiquidColors.textPrimary,
                fontSize = 16.5.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = subtitle,
                color = subtitleColor,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                maxLines = if (intraMonthAnalysis != null) 3 else 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 13.sp
            )

            if (footnote != null) {
                Text(
                    text = footnote,
                    color = LiquidColors.textSecondary.copy(alpha = 0.85f),
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (intraMonthAnalysis != null && intraMonthAnalysis.dailyPoints.isNotEmpty()) {
                IntraMonthSparkline(
                    analysis = intraMonthAnalysis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(20.dp)
                )
            }
        }
    }
}

@Composable
fun IntraMonthSparkline(
    analysis: IntraMonthCashFlowAnalysis,
    modifier: Modifier = Modifier
) {
    val points = analysis.dailyPoints
    if (points.isEmpty()) return

    val lineColor = when (analysis.alertLevel) {
        IntraMonthAlertLevel.CONFIRMED_DEFICIT -> LiquidColors.crimson
        IntraMonthAlertLevel.POSSIBLE_RISK -> LiquidColors.amber
        IntraMonthAlertLevel.NONE -> LiquidColors.emerald
    }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 2f || h <= 2f) return@Canvas

        val values = points.map { it.closingBalance }
        val minVal = min(0.0, values.minOrNull() ?: 0.0)
        val maxVal = max(0.0, values.maxOrNull() ?: 0.0)
        val range = max(1.0, maxVal - minVal)

        fun yFor(v: Double): Float {
            val normalized = ((v - minVal) / range).toFloat().coerceIn(0f, 1f)
            return h - (normalized * (h - 4f)) - 2f
        }

        val zeroY = yFor(0.0)
        drawLine(
            color = LiquidColors.textSecondary.copy(alpha = 0.35f),
            start = Offset(0f, zeroY),
            end = Offset(w, zeroY),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f))
        )

        val stepX = if (points.size > 1) w / (points.size - 1).toFloat() else w
        val linePath = Path()
        val areaPath = Path()
        var inNegativeArea = false

        points.forEachIndexed { idx, pt ->
            val x = idx * stepX
            val y = yFor(pt.closingBalance)
            if (idx == 0) linePath.moveTo(x, y) else linePath.lineTo(x, y)

            if (pt.closingBalance < -0.005) {
                if (!inNegativeArea) {
                    areaPath.moveTo(x, zeroY)
                    areaPath.lineTo(x, y)
                    inNegativeArea = true
                } else {
                    areaPath.lineTo(x, y)
                }
                if (idx == points.lastIndex) {
                    areaPath.lineTo(x, zeroY)
                    areaPath.close()
                }
            } else if (inNegativeArea) {
                areaPath.lineTo(x, zeroY)
                areaPath.close()
                inNegativeArea = false
            }
        }

        drawPath(
            path = areaPath,
            color = LiquidColors.crimson.copy(alpha = 0.35f)
        )
        drawPath(
            path = linePath,
            color = lineColor,
            style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
        )

        points.forEachIndexed { idx, pt ->
            if (pt.closingBalance < -0.005) {
                drawCircle(
                    color = LiquidColors.crimson,
                    radius = 2.5.dp.toPx(),
                    center = Offset(idx * stepX, yFor(pt.closingBalance))
                )
            }
        }
    }
}
