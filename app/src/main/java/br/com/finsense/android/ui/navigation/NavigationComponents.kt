package br.com.finsense.android.ui.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.finsense.android.R
import br.com.finsense.android.designsystem.LiquidColors
import br.com.finsense.android.models.BudgetProjectionScenario
import br.com.finsense.android.models.SyncStatus
import br.com.finsense.android.services.AuthService
import br.com.finsense.android.services.CloudSyncService
import br.com.finsense.android.services.FinancialDataStore
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class AppTab(val title: String, val icon: ImageVector) {
    DASHBOARD("Início", Icons.Rounded.PieChart),
    TRANSACTIONS("Extrato", Icons.Rounded.ReceiptLong),
    FINANCE_HUB("Finanças", Icons.Rounded.AccountBalance),
    SETTINGS("Ajustes", Icons.Rounded.Settings)
}

@Composable
fun SplashOverlayScreen(onFinished: () -> Unit) {
    var showLogo by remember { mutableStateOf(false) }
    var showText by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        showLogo = true
        delay(200)
        showText = true
        delay(1000)
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(LiquidColors.background(true)),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(280.dp)
                .blur(45.dp)
                .background(
                    Brush.radialGradient(
                        listOf(
                            LiquidColors.primaryBlue.copy(alpha = 0.38f),
                            LiquidColors.purple.copy(alpha = 0.22f),
                            Color.Transparent
                        )
                    )
                )
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AnimatedVisibility(
                visible = showLogo,
                enter = fadeIn(tween(550)) + scaleIn(initialScale = 0.85f, animationSpec = tween(550))
            ) {
                Image(
                    painter = painterResource(id = R.drawable.app_logo),
                    contentDescription = "FinSense Logo",
                    modifier = Modifier
                        .size(120.dp)
                        .clip(RoundedCornerShape(28.dp))
                )
            }

            AnimatedVisibility(visible = showText, enter = fadeIn(tween(450))) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "FinSense",
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = "INTELIGÊNCIA & CONTROLE FINANCEIRO",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = LiquidColors.textSecondary,
                        letterSpacing = 1.2.sp
                    )
                }
            }
        }

        Text(
            text = "Versão 1.0",
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            color = LiquidColors.textSecondary.copy(alpha = 0.6f),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 36.dp)
        )
    }
}

@Composable
fun LiquidTopBar(
    title: String,
    subtitle: String? = null,
    store: FinancialDataStore,
    syncService: CloudSyncService,
    authService: AuthService,
    trailingIcon: ImageVector? = null,
    onTrailingClick: (() -> Unit)? = null,
    isAccentTrailing: Boolean = false
) {
    val contracts by store.contracts.collectAsState()
    val plans by store.amortizationPlans.collectAsState()
    val hasPlans = remember(contracts, plans) { store.hasAnyAmortizationPlan }
    val scenario by store.budgetProjectionScenario.collectAsState()
    val isAuth by authService.isAuthenticated.collectAsState()
    val syncStatus by syncService.syncStatus.collectAsState()
    val isSyncing by syncService.isSyncing.collectAsState()
    val hasRemoteUpdates by syncService.hasRemoteUpdates.collectAsState()
    val pendingCount by syncService.pendingMutationsCount.collectAsState()
    var scenarioMenuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = LiquidColors.textPrimary,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = LiquidColors.textSecondary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (hasPlans) {
            Box {
                val isPlan = scenario == BudgetProjectionScenario.WITH_PLANNING
                val pillColor = if (isPlan) LiquidColors.purple else LiquidColors.textSecondary
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (isPlan) LiquidColors.purple.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.06f))
                        .border(0.8.dp, pillColor.copy(alpha = 0.35f), CircleShape)
                        .clickable { scenarioMenuExpanded = true }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = if (isPlan) Icons.Rounded.AutoAwesome else Icons.Rounded.Description,
                        contentDescription = null,
                        tint = pillColor,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = scenario.shortTitle,
                        color = pillColor,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = null,
                        tint = pillColor,
                        modifier = Modifier.size(13.dp)
                    )
                }
                DropdownMenu(
                    expanded = scenarioMenuExpanded,
                    onDismissRequest = { scenarioMenuExpanded = false }
                ) {
                    BudgetProjectionScenario.entries.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option.rawValue) },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (option == BudgetProjectionScenario.WITH_PLANNING) Icons.Rounded.AutoAwesome else Icons.Rounded.Description,
                                    contentDescription = null
                                )
                            },
                            trailingIcon = {
                                if (scenario == option) Icon(Icons.Rounded.Check, contentDescription = null)
                            },
                            onClick = {
                                store.setBudgetProjectionScenario(option)
                                scenarioMenuExpanded = false
                            }
                        )
                    }
                }
            }
        }

        if (isAuth) {
            val statusColor = when (syncStatus) {
                is SyncStatus.Synced -> LiquidColors.emerald
                is SyncStatus.Syncing -> LiquidColors.primaryBlue
                is SyncStatus.RemoteUpdatesAvailable -> LiquidColors.cyan
                is SyncStatus.OutOfSync -> LiquidColors.amber
                is SyncStatus.AuthError -> LiquidColors.crimson
                is SyncStatus.Disabled -> LiquidColors.textSecondary
            }
            val statusIcon = when (syncStatus) {
                is SyncStatus.Synced -> Icons.Rounded.CloudDone
                is SyncStatus.Syncing -> Icons.Rounded.CloudSync
                is SyncStatus.RemoteUpdatesAvailable -> Icons.Rounded.CloudDownload
                is SyncStatus.OutOfSync -> Icons.Rounded.CloudQueue
                is SyncStatus.AuthError -> Icons.Rounded.CloudOff
                is SyncStatus.Disabled -> Icons.Rounded.CloudOff
            }
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(LiquidColors.cardFill(true))
                    .border(0.8.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                    .clickable { syncService.performSync() }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (isSyncing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = LiquidColors.primaryBlue
                    )
                } else {
                    Box {
                        Icon(
                            imageVector = statusIcon,
                            contentDescription = "Sincronização",
                            tint = statusColor,
                            modifier = Modifier.size(16.dp)
                        )
                        if (hasRemoteUpdates) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(LiquidColors.amber)
                            )
                        }
                    }
                }
                if (pendingCount > 0) {
                    Text(
                        text = "$pendingCount",
                        color = LiquidColors.textPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        if (trailingIcon != null && onTrailingClick != null) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(if (isAccentTrailing) LiquidColors.primaryBlue else LiquidColors.cardFill(true))
                    .border(
                        0.8.dp,
                        if (isAccentTrailing) Color.Transparent else Color.White.copy(alpha = 0.25f),
                        CircleShape
                    )
                    .clickable(onClick = onTrailingClick),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = trailingIcon,
                    contentDescription = "Ação",
                    tint = if (isAccentTrailing) Color.White else LiquidColors.primaryBlue,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

/** Barra de navegação de período sem botão "Hoje" ao lado do seletor de mês. */
@Composable
fun PeriodNavigatorBar(
    title: String,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSelectPeriod: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.08f))
                .clickable(onClick = onPrevious),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.ChevronLeft,
                contentDescription = "Período anterior",
                tint = LiquidColors.textPrimary,
                modifier = Modifier.size(20.dp)
            )
        }

        Row(
            modifier = Modifier
                .weight(1f)
                .height(38.dp)
                .clip(CircleShape)
                .background(LiquidColors.primaryBlue.copy(alpha = 0.14f))
                .border(0.9.dp, LiquidColors.primaryBlue.copy(alpha = 0.28f), CircleShape)
                .clickable(onClick = onSelectPeriod)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.CalendarMonth,
                contentDescription = null,
                tint = LiquidColors.primaryBlue,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = title,
                color = LiquidColors.primaryBlue,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                tint = LiquidColors.primaryBlue,
                modifier = Modifier.size(15.dp)
            )
        }

        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.08f))
                .clickable(onClick = onNext),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = "Próximo período",
                tint = LiquidColors.textPrimary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
fun MonthPickerDialog(
    selectedMillis: Long,
    onSelectMonthMillis: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val zone = ZoneId.systemDefault()
    val initialLd = remember(selectedMillis) { Instant.ofEpochMilli(selectedMillis).atZone(zone).toLocalDate() }
    var pickingYear by remember { mutableIntStateOf(initialLd.year) }
    val monthNames = listOf("Jan", "Fev", "Mar", "Abr", "Mai", "Jun", "Jul", "Ago", "Set", "Out", "Nov", "Dez")

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF161B26),
        titleContentColor = LiquidColors.textPrimary,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = { pickingYear -= 1 }) {
                    Icon(Icons.Rounded.ChevronLeft, contentDescription = "Ano anterior", tint = LiquidColors.textPrimary)
                }
                Text("Selecionar Mês • $pickingYear", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                IconButton(onClick = { pickingYear += 1 }) {
                    Icon(Icons.Rounded.ChevronRight, contentDescription = "Próximo ano", tint = LiquidColors.textPrimary)
                }
            }
        },
        text = {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.heightIn(max = 260.dp)
            ) {
                itemsIndexed(monthNames) { idx, label ->
                    val monthNum = idx + 1
                    val isSelected = pickingYear == initialLd.year && monthNum == initialLd.monthValue
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (isSelected) LiquidColors.primaryBlue else Color.White.copy(alpha = 0.08f)
                            )
                            .clickable {
                                val next = LocalDate.of(pickingYear, monthNum, 15)
                                    .atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
                                onSelectMonthMillis(next)
                                onDismiss()
                            }
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            color = if (isSelected) Color.White else LiquidColors.textPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.5.sp
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Fechar", color = LiquidColors.primaryBlue)
            }
        }
    )
}
