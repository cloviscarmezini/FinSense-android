package br.com.finsense.android.ui.dashboard

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.finsense.android.designsystem.*
import br.com.finsense.android.services.CategoryBreakdownSlice
import br.com.finsense.android.services.FinancialHealthMetrics
import br.com.finsense.android.services.MonthlyCashFlowChartPoint
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

@Composable
fun MonthlyCashFlowChartCard(
    title: String,
    points: List<MonthlyCashFlowChartPoint>,
    modifier: Modifier = Modifier
) {
    LiquidGlassCard(modifier = modifier.fillMaxWidth(), cornerRadius = 20.dp, padding = 16.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    color = LiquidColors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    LegendDot("Rec", LiquidColors.emerald)
                    LegendDot("Desp", LiquidColors.crimson)
                    LegendDot("Saldo", LiquidColors.blue)
                }
            }

            if (points.isEmpty() || points.all { it.income == 0.0 && it.expense == 0.0 && it.balance == 0.0 }) {
                Text(
                    text = "Sem dados de movimentação para o período.",
                    color = LiquidColors.textSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(vertical = 24.dp)
                )
            } else {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                ) {
                    val w = size.width
                    val h = size.height
                    val bottomPad = 18f
                    val chartH = h - bottomPad - 8f
                    val allVals = points.flatMap { listOf(it.income, it.expense + it.remainingProvisions, it.balance, 0.0) }
                    val maxVal = max(100.0, allVals.maxOrNull() ?: 100.0)
                    val minVal = min(0.0, allVals.minOrNull() ?: 0.0)
                    val range = max(1.0, maxVal - minVal)

                    fun yFor(v: Double): Float {
                        val norm = ((v - minVal) / range).toFloat().coerceIn(0f, 1f)
                        return 8f + chartH * (1f - norm)
                    }

                    val zeroY = yFor(0.0)
                    drawLine(
                        color = Color.White.copy(alpha = 0.14f),
                        start = Offset(0f, zeroY),
                        end = Offset(w, zeroY),
                        strokeWidth = 1.dp.toPx()
                    )

                    val groupW = w / points.size.toFloat()
                    val barW = min(14.dp.toPx(), groupW * 0.28f)
                    val linePath = Path()

                    points.forEachIndexed { i, pt ->
                        val cx = (i + 0.5f) * groupW
                        val incTop = yFor(pt.income)
                        drawRoundRect(
                            color = LiquidColors.emerald,
                            topLeft = Offset(cx - barW - 2f, incTop),
                            size = Size(barW, max(2f, zeroY - incTop)),
                            cornerRadius = CornerRadius(4f, 4f)
                        )

                        val expTop = yFor(pt.expense)
                        drawRoundRect(
                            color = LiquidColors.crimson,
                            topLeft = Offset(cx + 2f, expTop),
                            size = Size(barW, max(2f, zeroY - expTop)),
                            cornerRadius = CornerRadius(4f, 4f)
                        )

                        if (pt.remainingProvisions > 0.01) {
                            val provTop = yFor(pt.expense + pt.remainingProvisions)
                            drawRoundRect(
                                color = LiquidColors.crimson.copy(alpha = 0.42f),
                                topLeft = Offset(cx + 2f, provTop),
                                size = Size(barW, max(2f, expTop - provTop)),
                                cornerRadius = CornerRadius(4f, 4f)
                            )
                        }

                        val balY = yFor(pt.balance)
                        if (i == 0) linePath.moveTo(cx, balY) else linePath.lineTo(cx, balY)
                    }

                    drawPath(
                        path = linePath,
                        color = LiquidColors.blue,
                        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
                    )

                    points.forEachIndexed { i, pt ->
                        val cx = (i + 0.5f) * groupW
                        drawCircle(
                            color = LiquidColors.blue,
                            radius = 3.5.dp.toPx(),
                            center = Offset(cx, yFor(pt.balance))
                        )
                    }
                }

                Row(modifier = Modifier.fillMaxWidth()) {
                    points.forEach { pt ->
                        Text(
                            text = pt.label,
                            color = LiquidColors.textSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f),
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(color))
        Text(text = label, color = LiquidColors.textSecondary, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun CategoryExpensesDonutCard(
    slices: List<CategoryBreakdownSlice>,
    modifier: Modifier = Modifier
) {
    LiquidGlassCard(modifier = modifier.fillMaxWidth(), cornerRadius = 20.dp, padding = 16.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = "Despesas por Categoria",
                color = LiquidColors.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )

            if (slices.isEmpty()) {
                Text(
                    text = "Nenhuma despesa registrada no período.",
                    color = LiquidColors.textSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
                val top6 = slices.take(6)
                val othersTotal = slices.drop(6).sumOf { it.total }
                val othersCount = max(0, slices.size - 6)
                val totalAll = slices.sumOf { it.total }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(175.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.size(164.dp)) {
                        var startAngle = -90f
                        val strokeW = 28.dp.toPx()
                        top6.forEach { slice ->
                            val sweep = ((slice.total / totalAll) * 360.0).toFloat()
                            drawArc(
                                color = colorFromHex(slice.category.colorHex),
                                startAngle = startAngle,
                                sweepAngle = max(2f, sweep - 2f),
                                useCenter = false,
                                style = Stroke(width = strokeW, cap = StrokeCap.Butt)
                            )
                            startAngle += sweep
                        }
                        if (othersTotal > 0.0) {
                            val sweep = ((othersTotal / totalAll) * 360.0).toFloat()
                            drawArc(
                                color = LiquidColors.textSecondary.copy(alpha = 0.5f),
                                startAngle = startAngle,
                                sweepAngle = max(2f, sweep - 2f),
                                useCenter = false,
                                style = Stroke(width = strokeW)
                            )
                        }
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Total", color = LiquidColors.textSecondary, fontSize = 10.5.sp)
                        Text(
                            text = AppFormatters.compactCurrency(totalAll),
                            color = LiquidColors.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    top6.forEach { slice ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(colorFromHex(slice.category.colorHex))
                            )
                            Icon(
                                imageVector = SymbolIconMapper.resolve(slice.category.iconSymbol),
                                contentDescription = null,
                                tint = colorFromHex(slice.category.colorHex),
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = slice.category.name,
                                color = LiquidColors.textPrimary,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = String.format("%.1f%%", slice.percentage),
                                color = LiquidColors.textSecondary,
                                fontSize = 11.5.sp,
                                fontFamily = FontFamily.Monospace
                            )
                            Text(
                                text = AppFormatters.currency(slice.total),
                                color = LiquidColors.textPrimary,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                    if (othersCount > 0) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Outras categorias ($othersCount)",
                                color = LiquidColors.textSecondary,
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = AppFormatters.currency(othersTotal),
                                color = LiquidColors.textSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun IncomeCommitmentDonutCard(
    metrics: FinancialHealthMetrics,
    isAnnual: Boolean,
    modifier: Modifier = Modifier
) {
    val dtiColor = when {
        metrics.dtiPercentage >= 50.0 -> LiquidColors.crimson
        metrics.dtiPercentage >= 35.0 -> LiquidColors.amber
        else -> LiquidColors.emerald
    }

    LiquidGlassCard(modifier = modifier.fillMaxWidth(), cornerRadius = 20.dp, padding = 16.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Distribuição de Compromissos",
                    color = LiquidColors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(dtiColor.copy(alpha = 0.16f))
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = String.format("DTI %.1f%%", metrics.dtiPercentage),
                        color = dtiColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            val segments = listOf(
                Triple("Parcelas Financiamentos", metrics.financingInstallments, LiquidColors.purple),
                Triple("Parcelas Empréstimos", metrics.loanInstallments, LiquidColors.amber),
                Triple("Custo de Vida Operacional", metrics.operationalCost, LiquidColors.primaryBlue),
                if (metrics.freeMargin >= 0) Triple("Margem Livre / Poupança", metrics.freeMargin, LiquidColors.emerald)
                else Triple("Estouro / Déficit Operacional", abs(metrics.freeMargin), LiquidColors.crimson)
            ).filter { it.second > 0.01 }
            val segTotal = max(1.0, segments.sumOf { it.second })

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.size(196.dp)) {
                    var start = -90f
                    val strokeW = 24.dp.toPx()
                    if (segments.isEmpty()) {
                        drawCircle(color = Color.White.copy(alpha = 0.08f), style = Stroke(strokeW))
                    } else {
                        segments.forEach { (_, value, color) ->
                            val sweep = ((value / segTotal) * 360.0).toFloat()
                            drawArc(
                                color = color,
                                startAngle = start,
                                sweepAngle = max(2f, sweep - 2.5f),
                                useCenter = false,
                                style = Stroke(width = strokeW)
                            )
                            start += sweep
                        }
                    }
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = when {
                            metrics.freeMargin < 0 -> "Déficit Operacional"
                            isAnnual -> "Margem Livre Anual"
                            else -> "Margem Livre Mensal"
                        },
                        color = LiquidColors.textSecondary,
                        fontSize = 10.5.sp
                    )
                    Text(
                        text = AppFormatters.compactCurrency(abs(metrics.freeMargin)),
                        color = if (metrics.freeMargin >= 0) LiquidColors.emerald else LiquidColors.crimson,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                    val pct = if (metrics.totalIncome > 0.01) abs(metrics.freeMargin) / metrics.totalIncome * 100.0 else 0.0
                    Text(
                        text = if (metrics.freeMargin >= 0) String.format("%.1f%% receita livre", pct) else String.format("%.1f%% acima da receita", pct),
                        color = LiquidColors.textSecondary,
                        fontSize = 10.sp
                    )
                }
            }

            val base = max(1.0, metrics.totalIncome)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CommitmentBarRow("Parcelas Financiamentos", metrics.financingInstallments, base, LiquidColors.purple, Icons.Rounded.Home)
                CommitmentBarRow("Parcelas Empréstimos", metrics.loanInstallments, base, LiquidColors.amber, Icons.Rounded.Payments)
                CommitmentBarRow("Custo de Vida Operacional", metrics.operationalCost, base, LiquidColors.primaryBlue, Icons.Rounded.ShoppingCart)
                if (metrics.freeMargin >= 0) {
                    CommitmentBarRow("Margem Livre / Poupança", metrics.freeMargin, base, LiquidColors.emerald, Icons.Rounded.VerifiedUser)
                } else {
                    CommitmentBarRow("Estouro / Déficit Operacional", abs(metrics.freeMargin), base, LiquidColors.crimson, Icons.Rounded.Warning)
                }
            }
        }
    }
}

@Composable
private fun CommitmentBarRow(
    title: String,
    amount: Double,
    totalBase: Double,
    color: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector
) {
    val ratio = (amount / totalBase).toFloat().coerceIn(0f, 1f)
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(13.dp))
            Text(title, color = LiquidColors.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(AppFormatters.currency(amount), color = LiquidColors.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
        }
        LinearProgressIndicator(
            progress = { ratio },
            modifier = Modifier
                .fillMaxWidth()
                .height(4.5.dp)
                .clip(CircleShape),
            color = color,
            trackColor = Color.White.copy(alpha = 0.08f)
        )
    }
}

@Composable
fun FinancialHealthCard(
    metrics: FinancialHealthMetrics,
    modifier: Modifier = Modifier
) {
    val accent = colorFromHex(metrics.colorHex)
    LiquidGlassCard(modifier = modifier.fillMaxWidth(), cornerRadius = 20.dp, padding = 16.dp) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(modifier = Modifier.size(82.dp), contentAlignment = Alignment.Center) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val stroke = 8.dp.toPx()
                    drawCircle(color = Color.White.copy(alpha = 0.10f), style = Stroke(stroke))
                    drawArc(
                        brush = Brush.linearGradient(listOf(accent, accent.copy(alpha = 0.7f))),
                        startAngle = -90f,
                        sweepAngle = (metrics.score / 100f) * 360f,
                        useCenter = false,
                        style = Stroke(width = stroke, cap = StrokeCap.Round)
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "${metrics.score}",
                        color = LiquidColors.textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                    Text("pts", color = LiquidColors.textSecondary, fontSize = 9.5.sp)
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Saúde Financeira",
                        color = LiquidColors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.16f))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = metrics.statusLabel,
                            color = accent,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Text(
                    text = metrics.insightText,
                    color = LiquidColors.textSecondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(
                        imageVector = if (metrics.netBalance >= 0) Icons.Rounded.NorthEast else Icons.Rounded.SouthEast,
                        contentDescription = null,
                        tint = if (metrics.netBalance >= 0) LiquidColors.emerald else LiquidColors.crimson,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Balanço líquido: ${AppFormatters.currency(metrics.netBalance)}",
                        color = if (metrics.netBalance >= 0) LiquidColors.emerald else LiquidColors.crimson,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
    }
}
