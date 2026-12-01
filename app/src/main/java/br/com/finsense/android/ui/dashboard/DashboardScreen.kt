package br.com.finsense.android.ui.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.finsense.android.designsystem.*
import br.com.finsense.android.models.*
import br.com.finsense.android.services.*
import br.com.finsense.android.ui.financehub.AccountEditorSheet
import br.com.finsense.android.ui.financehub.CreditCardEditorSheet
import br.com.finsense.android.ui.financehub.ProvisionsSheetDialog
import br.com.finsense.android.ui.navigation.LiquidTopBar
import br.com.finsense.android.ui.navigation.MonthPickerDialog
import br.com.finsense.android.ui.navigation.PeriodNavigatorBar
import br.com.finsense.android.ui.transactions.TransactionDetailSheet
import kotlinx.coroutines.launch
import kotlin.math.max

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    store: FinancialDataStore,
    syncService: CloudSyncService,
    authService: AuthService,
    onNavigateToCreditCards: (java.util.UUID?) -> Unit
) {
    val selectedMonth by store.selectedMonth.collectAsState()
    val periodMode by store.dashboardPeriodMode.collectAsState()
    val profiles by store.profiles.collectAsState()
    val activeProfileId by store.activeProfileId.collectAsState()
    val allAccounts by store.accounts.collectAsState()
    val accounts = remember(allAccounts, profiles, activeProfileId) { store.activeAccounts }
    val cards by store.creditCards.collectAsState()
    val debts by store.debts.collectAsState()
    val contracts by store.contracts.collectAsState()
    val transactions by store.transactions.collectAsState()
    val provisions by store.provisions.collectAsState()
    val quotas by store.categoryQuotas.collectAsState()
    val scenario by store.budgetProjectionScenario.collectAsState()
    val hideBalances by store.isHideBalancesEnabled.collectAsState()
    val isSyncing by syncService.isSyncing.collectAsState()

    val isAnnual = periodMode == DashboardPeriodMode.ANNUAL
    val scope = rememberCoroutineScope()

    var showMonthPicker by remember { mutableStateOf(false) }
    var showAddTxSheet by remember { mutableStateOf(false) }
    var showAddAccountSheet by remember { mutableStateOf(false) }
    var showAddCardSheet by remember { mutableStateOf(false) }
    var showProvisionsSheet by remember { mutableStateOf(false) }

    val summary = remember(selectedMonth, isAnnual, transactions, accounts, cards, provisions, quotas, contracts, scenario, activeProfileId) {
        store.buildUnifiedFinancialKPISummary(selectedMonth, isAnnual)
    }
    val intraAnalysis = remember(selectedMonth, isAnnual, transactions, accounts, provisions, quotas, contracts, scenario, activeProfileId) {
        if (!isAnnual && !summary.isPast) store.buildIntraMonthCashFlowAnalysis(selectedMonth) else null
    }
    val cashFlowPoints = remember(selectedMonth, isAnnual, transactions, provisions, quotas, scenario, activeProfileId) {
        store.calculateCashFlowSeries(selectedMonth, isAnnual)
    }
    val categorySlices = remember(selectedMonth, isAnnual, transactions, scenario, activeProfileId) {
        store.calculateCategoryBreakdown(selectedMonth, isAnnual)
    }
    val healthMetrics = remember(selectedMonth, isAnnual, transactions, contracts, provisions, quotas, scenario, activeProfileId) {
        store.calculateFinancialHealthMetrics(selectedMonth, isAnnual)
    }
    val provisionEnvelopes = remember(selectedMonth, provisions, transactions, activeProfileId) {
        store.provisionEnvelopes(selectedMonth)
    }
    val quotaEnvelopes = remember(selectedMonth, quotas, transactions, activeProfileId) {
        store.calculateQuotaEnvelopes(selectedMonth)
    }

    val totalDebtOpen = remember(debts) { store.totalDebtAmount }
    val loanPayoffTotal = remember(contracts, transactions) {
        contracts.filter { !it.isSettled && it.kind == CreditContractKind.LOAN }.sumOf { store.currentContractPayoffBalance(it) }
    }
    val financingPayoffTotal = remember(contracts, transactions) {
        contracts.filter { !it.isSettled && it.kind == CreditContractKind.FINANCING }.sumOf { store.currentContractPayoffBalance(it) }
    }
    val totalLiabilitiesPV = totalDebtOpen + loanPayoffTotal + financingPayoffTotal
    val nominalFutureContracts = remember(contracts, transactions) { store.totalContractNominalRemaining }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LiquidColors.background(true))
    ) {
        LiquidTopBar(
            title = "FinSense",
            store = store,
            syncService = syncService,
            authService = authService,
            trailingIcon = Icons.Rounded.Add,
            onTrailingClick = { showAddTxSheet = true },
            isAccentTrailing = true
        )

        val selectableProfiles = remember(profiles) { store.selectableProfiles }
        if (selectableProfiles.size > 1) {
            var profileMenuExpanded by remember { mutableStateOf(false) }
            val currentProf = store.activeProfile
            Box(modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
                AssistChip(
                    onClick = { profileMenuExpanded = true },
                    label = {
                        Text(
                            "Workspace: ${currentProf?.name ?: "Casa"}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colorFromHex(currentProf?.accentColorHex ?: "#3B82F6")
                        )
                    },
                    leadingIcon = {
                        Icon(
                            SymbolIconMapper.resolve(currentProf?.icon ?: "house.fill"),
                            contentDescription = null,
                            tint = colorFromHex(currentProf?.accentColorHex ?: "#3B82F6"),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
                DropdownMenu(expanded = profileMenuExpanded, onDismissRequest = { profileMenuExpanded = false }) {
                    selectableProfiles.forEach { prof ->
                        DropdownMenuItem(
                            text = { Text(if (prof.id == activeProfileId) "✓ ${prof.name}" else prof.name) },
                            onClick = {
                                profileMenuExpanded = false
                                store.switchActiveProfile(prof.id)
                            }
                        )
                    }
                }
            }
        }

        PeriodNavigatorBar(
            title = if (isAnnual) "Ano ${AppFormatters.yearString(selectedMonth)}" else AppFormatters.monthYear(selectedMonth),
            onPrevious = { if (isAnnual) store.changeYear(-1) else store.changeMonth(-1) },
            onNext = { if (isAnnual) store.changeYear(1) else store.changeMonth(1) },
            onSelectPeriod = { showMonthPicker = true }
        )

        Spacer(Modifier.height(8.dp))

        PullToRefreshBox(
            isRefreshing = isSyncing,
            onRefresh = { scope.launch { syncService.performManualSync() } },
            modifier = Modifier.fillMaxSize()
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Period Mode Selector (Mensal / Anual)
                item {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        DashboardPeriodMode.entries.forEachIndexed { idx, mode ->
                            SegmentedButton(
                                selected = periodMode == mode,
                                onClick = { store.setDashboardPeriodMode(mode) },
                                shape = SegmentedButtonDefaults.itemShape(index = idx, count = DashboardPeriodMode.entries.size)
                            ) {
                                Text(mode.title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            }
                        }
                    }
                }

                // 6 KPI Cards Grid (3 rows of 2)
                item {
                    val row1LeftTitle = when {
                        isAnnual -> "Receitas do Ano"
                        summary.isPast -> "Receitas Realizadas"
                        else -> "Receitas Previstas"
                    }
                    val row1RightTitle = when {
                        isAnnual -> "Despesas do Ano"
                        summary.isPast -> "Despesas Realizadas"
                        else -> "Despesas Lançadas"
                    }
                    val rowCardHeight = if (intraAnalysis != null) 164.dp else 138.dp

                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            LiquidKPICard(
                                title = row1LeftTitle,
                                value = AppFormatters.currency(summary.projectedIncome),
                                iconSymbol = "arrow.down.left.circle.fill",
                                accentHex = "#10B981",
                                subtitle = "${AppFormatters.currency(summary.receivedIncome)} rec. • ${AppFormatters.currency(summary.pendingIncome)} pend.",
                                footnote = if (summary.extraordinaryIncome > 0) "Hab: ${AppFormatters.compactCurrency(summary.habitualIncome)} • Ext: ${AppFormatters.compactCurrency(summary.extraordinaryIncome)}" else "Receitas habituais da rotina",
                                modifier = Modifier.weight(1f)
                            )
                            LiquidKPICard(
                                title = row1RightTitle,
                                value = AppFormatters.currency(summary.recordedExpense),
                                iconSymbol = "arrow.up.right.circle.fill",
                                accentHex = "#EF4444",
                                subtitle = "${AppFormatters.currency(summary.paidExpense)} pagas • ${AppFormatters.currency(summary.pendingExpense)} pendentes",
                                subtitleColor = if (summary.pendingExpense > 0) LiquidColors.crimson else LiquidColors.textSecondary,
                                footnote = "Fixas: ${AppFormatters.compactCurrency(summary.fixedExpenses)} • Var: ${AppFormatters.compactCurrency(summary.variableExpenses)}",
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            LiquidKPICard(
                                title = "Orçamentos e Cotas",
                                value = AppFormatters.currency(summary.remainingBudgetsAndQuotas),
                                iconSymbol = "archivebox.circle.fill",
                                accentHex = if (summary.hasBudgetOverrun) "#EF4444" else "#8B5CF6",
                                subtitle = "Tetos: ${AppFormatters.compactCurrency(summary.categoryCeilingsRemaining)} • Cotas: ${AppFormatters.compactCurrency(summary.specificQuotasRemaining)}",
                                footnote = if (summary.hasBudgetOverrun) "Alerta de orçamento ultrapassado" else "Reserva planejada restante",
                                modifier = Modifier.weight(1f)
                            )
                            LiquidKPICard(
                                title = "Total Planejado",
                                value = AppFormatters.currency(summary.totalPlannedExpenses),
                                iconSymbol = "doc.text.below.ecg.fill",
                                accentHex = "#3B82F6",
                                subtitle = "${AppFormatters.compactCurrency(summary.recordedExpense)} desp. + ${AppFormatters.compactCurrency(summary.remainingBudgetsAndQuotas)} orç.",
                                footnote = "Teto máximo planejado",
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            val surplusPositive = summary.surplusAfterPlanning >= 0
                            LiquidKPICard(
                                title = "Sobra Planejada",
                                value = AppFormatters.currency(summary.surplusAfterPlanning),
                                iconSymbol = if (surplusPositive) "checkmark.circle.fill" else "exclamationmark.triangle.fill",
                                accentHex = if (surplusPositive) "#10B981" else "#EF4444",
                                subtitle = if (surplusPositive) "Superávit após despesas e tetos" else "Déficit após despesas e tetos",
                                footnote = if (surplusPositive) "Planejamento sustentável" else "Ajuste de gastos recomendado",
                                cardHeight = rowCardHeight,
                                modifier = Modifier.weight(1f)
                            )

                            val balVal = if (summary.isPast) summary.projectedAccountBalance else summary.balanceIfAllBudgetsConsumed
                            val (balIcon, balAccent, balSub, balFoot) = when {
                                intraAnalysis?.alertLevel == IntraMonthAlertLevel.CONFIRMED_DEFICIT -> listOf(
                                    "exclamationmark.triangle.fill",
                                    "#EF4444",
                                    "⚠️ ${intraAnalysis.alertSummaryText ?: "Faltará saldo"}",
                                    if (intraAnalysis.isTemporaryTrough) "Vale intramês detectado" else "Falta de caixa confirmada"
                                )
                                intraAnalysis?.alertLevel == IntraMonthAlertLevel.POSSIBLE_RISK -> listOf(
                                    "exclamationmark.circle.fill",
                                    "#F59E0B",
                                    "⚠️ ${intraAnalysis.alertSummaryText ?: "Risco de caixa negativo"}",
                                    "Possível déficit por previsões"
                                )
                                summary.isPast -> listOf(
                                    "checkmark.seal.fill",
                                    "#10B981",
                                    "Saldo final histórico conciliado",
                                    "Período encerrado"
                                )
                                else -> listOf(
                                    "building.columns.fill",
                                    if (balVal >= 0) "#10B981" else "#EF4444",
                                    "Se não usar o orçamento: ${AppFormatters.currency(summary.projectedAccountBalance)}",
                                    "Fluxo projetado positivo"
                                )
                            }
                            LiquidKPICard(
                                title = summary.projectedAccountBalanceTitle,
                                value = AppFormatters.currency(balVal),
                                iconSymbol = balIcon,
                                accentHex = balAccent,
                                subtitle = balSub,
                                subtitleColor = when (intraAnalysis?.alertLevel) {
                                    IntraMonthAlertLevel.CONFIRMED_DEFICIT -> LiquidColors.crimson
                                    IntraMonthAlertLevel.POSSIBLE_RISK -> LiquidColors.amber
                                    else -> LiquidColors.textSecondary
                                },
                                footnote = balFoot,
                                intraMonthAnalysis = intraAnalysis,
                                cardHeight = rowCardHeight,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // Previsões & Tetos do Mês (Monthly only)
                if (!isAnnual) {
                    item {
                        val totalBudgeted = provisionEnvelopes.sumOf { it.estimatedAmount } + quotaEnvelopes.sumOf { it.totalPlannedAmount }
                        val remainingProv = summary.remainingBudgetsAndQuotas
                        LiquidGlassCard(cornerRadius = 20.dp, padding = 16.dp) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Inbox, contentDescription = null, tint = LiquidColors.indigo, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Previsões & Tetos do Mês", color = LiquidColors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                    TextButton(onClick = { showProvisionsSheet = true }) {
                                        Text(
                                            if (provisionEnvelopes.isEmpty() && quotaEnvelopes.isEmpty()) "Configurar" else "Gerenciar",
                                            color = LiquidColors.indigo,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column {
                                        Text("Total Orçado", color = LiquidColors.textSecondary, fontSize = 11.sp)
                                        Text(AppFormatters.currency(totalBudgeted), color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text("Provisão Restante", color = LiquidColors.textSecondary, fontSize = 11.sp)
                                        Text(AppFormatters.currency(remainingProv), color = LiquidColors.indigo, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                                    }
                                }
                                Text(
                                    "${provisionEnvelopes.size} teto(s) • ${quotaEnvelopes.size} cota(s)",
                                    color = LiquidColors.textSecondary,
                                    fontSize = 11.5.sp
                                )
                            }
                        }
                    }
                }

                // Cash Flow Chart
                item {
                    MonthlyCashFlowChartCard(
                        title = if (isAnnual) "Projeção Anual" else "Fluxo de Caixa Mensal",
                        points = cashFlowPoints
                    )
                }

                // Category Donut
                item {
                    CategoryExpensesDonutCard(slices = categorySlices)
                }

                // Passivos & Compromissos
                if (store.isActiveProfileMain) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Column {
                                Text("Passivos & Compromissos", color = LiquidColors.textPrimary, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
                                Text("Total a Quitar (PV): ${AppFormatters.currency(totalLiabilitiesPV)}", color = LiquidColors.crimson, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Text("Nominal Futuro: ${AppFormatters.compactCurrency(nominalFutureContracts + totalDebtOpen)}", color = LiquidColors.textSecondary, fontSize = 11.sp)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            LiabilityMiniCard("Passivo Total", totalLiabilitiesPV, Icons.Rounded.VerifiedUser, "#EF4444", Modifier.weight(1f))
                            LiabilityMiniCard("Dívidas (Acordos)", totalDebtOpen, Icons.Rounded.Warning, "#DC2626", Modifier.weight(1f))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            LiabilityMiniCard("Empréstimos", loanPayoffTotal, Icons.Rounded.Payments, "#F59E0B", Modifier.weight(1f))
                            LiabilityMiniCard("Financiamentos", financingPayoffTotal, Icons.Rounded.Home, "#8B5CF6", Modifier.weight(1f))
                        }
                    }
                }
                }

                // Income Commitment Donut
                item {
                    IncomeCommitmentDonutCard(metrics = healthMetrics, isAnnual = isAnnual)
                }

                // Minhas Contas Carousel
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text("Minhas Contas", color = LiquidColors.textPrimary, fontSize = 15.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            IconButton(onClick = { store.setHideBalancesEnabled(!hideBalances) }) {
                                Icon(
                                    imageVector = if (hideBalances) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = "Alternar privacidade",
                                    tint = LiquidColors.textSecondary
                                )
                            }
                            IconButton(onClick = { showAddAccountSheet = true }) {
                                Icon(Icons.Rounded.AddCircle, contentDescription = "Nova conta", tint = LiquidColors.primaryBlue)
                            }
                        }
                        if (accounts.isEmpty()) {
                            LiquidGlassCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showAddAccountSheet = true },
                                cornerRadius = 18.dp,
                                padding = 16.dp
                            ) {
                                Column {
                                    Text("Nenhuma conta cadastrada", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold)
                                    Text("Toque para adicionar sua primeira conta", color = LiquidColors.textSecondary, fontSize = 12.sp)
                                }
                            }
                        } else {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(accounts, key = { it.id }) { acc ->
                                    val bal = store.accountBalance(acc.id)
                                    val preset = BrazilianBanksCatalog.preset(acc.bankPresetId)
                                    val accColor = colorFromHex(acc.colorHex)
                                    LiquidGlassCard(
                                        modifier = Modifier.width(156.dp),
                                        cornerRadius = 18.dp,
                                        padding = 12.dp
                                    ) {
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Box(
                                                modifier = Modifier
                                                    .size(32.dp)
                                                    .clip(CircleShape)
                                                    .background(accColor.copy(alpha = 0.2f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = SymbolIconMapper.resolve(acc.iconSymbol),
                                                    contentDescription = null,
                                                    tint = accColor,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                            Text(acc.name, color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(preset?.name ?: "Conta Bancária", color = LiquidColors.textSecondary, fontSize = 10.5.sp, maxLines = 1)
                                            Text("Saldo Disponível", color = LiquidColors.textSecondary, fontSize = 10.sp)
                                            Text(
                                                text = if (hideBalances) "••••••" else AppFormatters.currency(bal),
                                                color = if (bal < 0 && !hideBalances) LiquidColors.crimson else LiquidColors.textPrimary,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 14.sp,
                                                fontFamily = FontFamily.Monospace,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Meus Cartões Carousel
                if (store.isActiveProfileMain) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text("Meus Cartões", color = LiquidColors.textPrimary, fontSize = 15.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            TextButton(onClick = { onNavigateToCreditCards(null) }) {
                                Text("Gerenciar", color = LiquidColors.indigo, fontWeight = FontWeight.Bold)
                            }
                            IconButton(onClick = { showAddCardSheet = true }) {
                                Icon(Icons.Rounded.AddCircle, contentDescription = "Novo cartão", tint = LiquidColors.indigo)
                            }
                        }

                        if (cards.isEmpty()) {
                            LiquidGlassCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showAddCardSheet = true },
                                cornerRadius = 18.dp,
                                padding = 16.dp
                            ) {
                                Text("Adicionar Cartão de Crédito", color = LiquidColors.indigo, fontWeight = FontWeight.Bold)
                            }
                        } else {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(cards, key = { it.id }) { card ->
                                    val cycle = store.currentInvoiceCycle(card.id)
                                    val invSummary = cycle?.let { store.invoiceSummary(card.id, it.year, it.month) }
                                    val used = store.usedLimit(card.id)
                                    val avail = store.availableLimit(card.id)
                                    val ratio = if (card.cleanTotalLimit > 0) (used / card.cleanTotalLimit).toFloat().coerceIn(0f, 1f) else 0f
                                    val cardColor = colorFromHex(card.colorHex)
                                    val barColor = if (ratio > 0.85f) LiquidColors.crimson else cardColor

                                    LiquidGlassCard(
                                        modifier = Modifier
                                            .width(204.dp)
                                            .clickable { onNavigateToCreditCards(card.id) },
                                        cornerRadius = 18.dp,
                                        padding = 12.dp
                                    ) {
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                                Icon(Icons.Rounded.CreditCard, contentDescription = null, tint = cardColor, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text(card.name, color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                                invSummary?.let { inv ->
                                                    val stColor = colorFromHex(inv.status.colorHex)
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(CircleShape)
                                                            .background(stColor.copy(alpha = 0.16f))
                                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                                    ) {
                                                        Text(inv.status.rawValue, color = stColor, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                                                    }
                                                }
                                            }
                                            Text(
                                                "${card.brand.shortBadge} • Fecha ${card.cleanClosingDay} • Vence ${card.cleanDueDay}",
                                                color = LiquidColors.textSecondary,
                                                fontSize = 10.sp
                                            )
                                            val invLabel = cycle?.let { CreditCardEngine.shortInvoiceLabel(it.year, it.month) } ?: ""
                                            Text(
                                                "Fatura $invLabel: ${AppFormatters.currency(invSummary?.totalAmount ?: 0.0)}",
                                                color = LiquidColors.textPrimary,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.5.sp,
                                                fontFamily = FontFamily.Monospace
                                            )
                                            LinearProgressIndicator(
                                                progress = { ratio },
                                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                                                color = barColor,
                                                trackColor = Color.White.copy(alpha = 0.08f)
                                            )
                                            Text(
                                                "Disp. ${AppFormatters.currency(avail)}",
                                                color = if (avail > 0) LiquidColors.greenAvailable else LiquidColors.crimson,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                fontFamily = FontFamily.Monospace
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                }

                // Financial Health Card
                item {
                    FinancialHealthCard(metrics = healthMetrics)
                }
            }
        }
    }

    if (showMonthPicker) {
        MonthPickerDialog(
            selectedMillis = selectedMonth,
            onSelectMonthMillis = { store.setSelectedMonth(it) },
            onDismiss = { showMonthPicker = false }
        )
    }

    if (showAddTxSheet) {
        TransactionDetailSheet(
            store = store,
            onDismiss = { showAddTxSheet = false }
        )
    }

    if (showAddAccountSheet) {
        AccountEditorSheet(
            store = store,
            editingAccount = null,
            onDismiss = { showAddAccountSheet = false }
        )
    }

    if (showAddCardSheet) {
        CreditCardEditorSheet(
            store = store,
            existingCard = null,
            onDismiss = { showAddCardSheet = false }
        )
    }

    if (showProvisionsSheet) {
        ProvisionsSheetDialog(
            store = store,
            onDismiss = { showProvisionsSheet = false }
        )
    }
}

@Composable
private fun LiabilityMiniCard(
    title: String,
    amount: Double,
    icon: ImageVector,
    colorHex: String,
    modifier: Modifier = Modifier
) {
    val accent = colorFromHex(colorHex)
    LiquidGlassCard(modifier = modifier, cornerRadius = 16.dp, padding = 12.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(14.dp))
                Text(title, color = LiquidColors.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                text = AppFormatters.currency(amount),
                color = LiquidColors.textPrimary,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                maxLines = 1
            )
        }
    }
}
