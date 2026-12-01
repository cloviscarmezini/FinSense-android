package br.com.finsense.android.ui.financehub

import androidx.compose.foundation.Canvas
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
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.finsense.android.designsystem.*
import br.com.finsense.android.models.*
import br.com.finsense.android.services.*
import br.com.finsense.android.ui.transactions.SimpleDropdownSelector
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

@Composable
fun InvestmentsManagerScreen(
    store: FinancialDataStore,
    onBack: () -> Unit
) {
    val investments by store.investments.collectAsState()
    var showAddSheet by remember { mutableStateOf(false) }
    var movingInvestment by remember { mutableStateOf<InvestmentItem?>(null) }
    var detailInvestmentId by remember { mutableStateOf<UUID?>(null) }

    if (detailInvestmentId != null) {
        InvestmentDetailScreen(
            store = store,
            investmentId = detailInvestmentId!!,
            onBack = { detailInvestmentId = null }
        )
        return
    }

    val totalInvested = remember(investments) { store.totalInvestedAmount }

    Column(modifier = Modifier.fillMaxSize().background(LiquidColors.background(true))) {
        HubSubTopBar(
            title = "Investimentos",
            onBack = onBack,
            trailingIcon = Icons.Rounded.Add,
            onTrailingClick = { showAddSheet = true }
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                LiquidGlassCard(cornerRadius = 18.dp, padding = 16.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Total em Investimentos", color = LiquidColors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(AppFormatters.currency(totalInvested), color = LiquidColors.emerald, fontSize = 22.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                    }
                }
            }

            if (investments.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.TrendingUp, contentDescription = null, tint = LiquidColors.emerald.copy(alpha = 0.5f), modifier = Modifier.size(44.dp))
                        Text("Nenhum investimento cadastrado", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold)
                        Text("Toque em '+' para cadastrar CDB, Tesouro, Ações ou Cofrinhos.", color = LiquidColors.textSecondary, fontSize = 12.5.sp)
                    }
                }
            } else {
                items(investments, key = { it.id }) { inv ->
                    val invColor = colorFromHex(inv.colorHex)
                    LiquidGlassCard(
                        cornerRadius = 18.dp,
                        padding = 14.dp,
                        modifier = Modifier.fillMaxWidth().clickable { detailInvestmentId = inv.id }
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Box(
                                    modifier = Modifier.size(38.dp).clip(CircleShape).background(invColor.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.TrendingUp, contentDescription = null, tint = invColor, modifier = Modifier.size(18.dp))
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(inv.name, color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(inv.groupName.ifBlank { "Carteira" }, color = LiquidColors.textSecondary, fontSize = 11.5.sp)
                                        if (inv.showInConsolidated) {
                                            Box(Modifier.clip(CircleShape).background(LiquidColors.emerald.copy(alpha = 0.16f)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                                                Text("Consolidado", color = LiquidColors.emerald, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                                            }
                                        } else if (inv.countsInProjectedCalculations) {
                                            Box(Modifier.clip(CircleShape).background(LiquidColors.primaryBlue.copy(alpha = 0.16f)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                                                Text("Nos cálculos", color = LiquidColors.primaryBlue, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                                Text(AppFormatters.currency(inv.balance), color = LiquidColors.emerald, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, fontSize = 15.sp)
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = { detailInvestmentId = inv.id }) { Text("Ver Detalhes", color = LiquidColors.primaryBlue, fontSize = 12.sp) }
                                Button(
                                    onClick = { movingInvestment = inv },
                                    colors = ButtonDefaults.buttonColors(containerColor = LiquidColors.emerald),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) { Text("Aportar / Resgatar", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                                IconButton(onClick = { store.deleteInvestment(inv.id) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Excluir", tint = LiquidColors.crimson, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddSheet) {
        InvestmentEditorSheet(store = store, onDismiss = { showAddSheet = false })
    }
    movingInvestment?.let { inv ->
        InvestmentMovementSheet(store = store, investment = inv, onDismiss = { movingInvestment = null })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InvestmentEditorSheet(store: FinancialDataStore, onDismiss: () -> Unit) {
    val accounts by store.accounts.collectAsState()
    var name by remember { mutableStateOf("") }
    var groupName by remember { mutableStateOf("Renda Fixa") }
    var balanceText by remember { mutableStateOf("") }
    var accountId by remember { mutableStateOf(accounts.firstOrNull()?.id) }
    var showInConsolidated by remember { mutableStateOf(true) }
    var includeInCalculations by remember { mutableStateOf(true) }

    val parsedBalance = AppFormatters.parseCurrencyInput(balanceText)
    val canSave = name.trim().isNotEmpty() && accountId != null

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xFF161B26)) {
        Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss) { Text("Cancelar") }
                Text("Novo Investimento", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold)
                TextButton(
                    enabled = canSave,
                    onClick = {
                        accountId?.let { accId ->
                            store.createInvestment(
                                name = name.trim(),
                                groupName = groupName.trim(),
                                investmentAccountId = accId,
                                balance = parsedBalance,
                                showInConsolidated = showInConsolidated,
                                includeInCalculations = includeInCalculations
                            )
                        }
                        onDismiss()
                    }
                ) { Text("Salvar", color = LiquidColors.emerald, fontWeight = FontWeight.Bold) }
            }
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Nome (ex: CDB 110% CDI, Tesouro Selic)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = LiquidColors.textPrimary, unfocusedTextColor = LiquidColors.textPrimary)
            )
            OutlinedTextField(
                value = groupName,
                onValueChange = { groupName = it },
                label = { Text("Grupo (ex: Renda Fixa, Ações, Cofrinho)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = LiquidColors.textPrimary, unfocusedTextColor = LiquidColors.textPrimary)
            )
            BrlCurrencyTextField(valueText = balanceText, onValueChange = { balanceText = it }, label = "Saldo Atual", modifier = Modifier.fillMaxWidth())
            SimpleDropdownSelector(
                label = "Conta de Custódia",
                selectedLabel = accounts.firstOrNull { it.id == accountId }?.name ?: "Selecione",
                options = accounts.map { it.id to it.name },
                onSelect = { accountId = it }
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Exibir no consolidado", color = LiquidColors.textPrimary, fontSize = 13.5.sp)
                Switch(
                    checked = showInConsolidated,
                    onCheckedChange = { checked ->
                        showInConsolidated = checked
                        if (checked) includeInCalculations = true
                    }
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Contabilizar nos cálculos", color = LiquidColors.textPrimary, fontSize = 13.5.sp)
                Switch(
                    checked = includeInCalculations,
                    onCheckedChange = { checked ->
                        includeInCalculations = checked
                        if (!checked) showInConsolidated = false
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InvestmentMovementSheet(
    store: FinancialDataStore,
    investment: InvestmentItem,
    initialType: InvestmentMovementType = InvestmentMovementType.DEPOSIT,
    onDismiss: () -> Unit
) {
    val accounts by store.accounts.collectAsState()
    var movType by remember { mutableStateOf(initialType) }
    var amountText by remember { mutableStateOf("") }
    var dateMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    var accountId by remember { mutableStateOf(accounts.firstOrNull()?.id ?: investment.investmentAccountId) }
    var notes by remember { mutableStateOf("") }
    var showDatePicker by remember { mutableStateOf(false) }

    val parsedAmount = AppFormatters.parseAmount(amountText) ?: 0.0

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xFF161B26)) {
        Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss) { Text("Cancelar") }
                Text("${movType.title}: ${investment.name}", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                TextButton(
                    enabled = parsedAmount > 0,
                    onClick = {
                        store.recordInvestmentMovement(investment.id, movType, parsedAmount, accountId, dateMillis, notes.trim())
                        onDismiss()
                    }
                ) { Text("Confirmar", color = LiquidColors.emerald, fontWeight = FontWeight.Bold) }
            }

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(selected = movType == InvestmentMovementType.DEPOSIT, onClick = { movType = InvestmentMovementType.DEPOSIT }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("Aporte") }
                SegmentedButton(selected = movType == InvestmentMovementType.WITHDRAWAL, onClick = { movType = InvestmentMovementType.WITHDRAWAL }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("Resgate") }
            }

            BrlCurrencyTextField(valueText = amountText, onValueChange = { amountText = it }, label = "Valor", modifier = Modifier.fillMaxWidth())

            OutlinedButton(onClick = { showDatePicker = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Data: ${AppFormatters.shortDate(dateMillis, store.zone)}", color = LiquidColors.textPrimary)
            }

            SimpleDropdownSelector(
                label = if (movType == InvestmentMovementType.DEPOSIT) "Debitar da Conta" else "Creditar na Conta",
                selectedLabel = accounts.firstOrNull { it.id == accountId }?.name ?: "Conta",
                options = accounts.map { it.id to it.name },
                onSelect = { accountId = it }
            )

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("Observações (opcional)") },
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = LiquidColors.textPrimary, unfocusedTextColor = LiquidColors.textPrimary)
            )
        }
    }

    if (showDatePicker) {
        val state = rememberDatePickerState(initialSelectedDateMillis = dateMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { utc ->
                        val ld = Instant.ofEpochMilli(utc).atZone(java.time.ZoneOffset.UTC).toLocalDate()
                        dateMillis = ld.atTime(12, 0).atZone(store.zone).toInstant().toEpochMilli()
                    }
                    showDatePicker = false
                }) { Text("Confirmar") }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("Cancelar") } }
        ) { DatePicker(state = state) }
    }
}

@Composable
private fun InvestmentDetailScreen(
    store: FinancialDataStore,
    investmentId: UUID,
    onBack: () -> Unit
) {
    val investments by store.investments.collectAsState()
    val quotas by store.categoryQuotas.collectAsState()
    val transactions by store.transactions.collectAsState()

    val inv = investments.firstOrNull { it.id == investmentId }
    val nowYear = store.localDate(store.effectiveCurrentDateMillis).year
    var selectedYear by remember { mutableIntStateOf(nowYear) }
    var period by remember { mutableStateOf(InvestmentPeriodFilter.ONE_YEAR) }
    var movementTypeSheet by remember { mutableStateOf<InvestmentMovementType?>(null) }

    val availableYears = ((nowYear - 2)..(nowYear + 2)).toList()
    val timeline = remember(inv, selectedYear, period, quotas, transactions) {
        if (inv != null) store.investmentMonthlyTimeline(inv.id, selectedYear, period) else emptyList()
    }
    val linkedQuotas = quotas.filter { it.quotaType == QuotaType.INVESTMENT && it.linkedInvestmentId == investmentId }
    val isPastYear = selectedYear < nowYear

    Column(modifier = Modifier.fillMaxSize().background(LiquidColors.background(true))) {
        HubSubTopBar(title = inv?.name ?: "Detalhes", onBack = onBack)

        if (inv == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Investimento não encontrado", color = LiquidColors.textSecondary) }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Year Selector
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(availableYears) { yr ->
                            val isSel = yr == selectedYear
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (isSel) LiquidColors.emerald else LiquidColors.cardFill(true))
                                    .clickable { selectedYear = yr }
                                    .padding(horizontal = 14.dp, vertical = 6.dp)
                            ) { Text("$yr", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.5.sp) }
                        }
                    }
                }

                // Asset Info Card
                item {
                    LiquidGlassCard(cornerRadius = 18.dp, padding = 14.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(inv.name, color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                Text("${inv.groupName} • Conta: ${store.account(inv.investmentAccountId)?.name ?: "Padrão"}", color = LiquidColors.textSecondary, fontSize = 12.sp)
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("Exibir no consolidado", color = LiquidColors.textSecondary, fontSize = 12.sp)
                                Switch(checked = inv.showInConsolidated, onCheckedChange = { store.toggleInvestmentConsolidated(inv.id) })
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("Contabilizar nos cálculos", color = LiquidColors.textSecondary, fontSize = 12.sp)
                                Switch(checked = inv.countsInProjectedCalculations, onCheckedChange = { store.toggleInvestmentIncludedInCalculations(inv.id) })
                            }
                            Text(AppFormatters.currency(inv.balance), color = LiquidColors.emerald, fontSize = 20.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = { movementTypeSheet = InvestmentMovementType.DEPOSIT },
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(containerColor = LiquidColors.emerald)
                                ) { Text("Novo Aporte", fontWeight = FontWeight.Bold) }
                                OutlinedButton(
                                    onClick = { movementTypeSheet = InvestmentMovementType.WITHDRAWAL },
                                    modifier = Modifier.weight(1f)
                                ) { Text("Resgatar", color = LiquidColors.amber, fontWeight = FontWeight.Bold) }
                            }
                        }
                    }
                }

                // Period Picker & Chart
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Período do Planejamento", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            if (isPastYear) Text("Ano Histórico ($selectedYear)", color = LiquidColors.textSecondary, fontSize = 11.sp)
                        }
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            InvestmentPeriodFilter.entries.forEachIndexed { idx, p ->
                                SegmentedButton(
                                    selected = period == p,
                                    onClick = { period = p },
                                    shape = SegmentedButtonDefaults.itemShape(idx, InvestmentPeriodFilter.entries.size)
                                ) { Text(p.title) }
                            }
                        }

                        LiquidGlassCard(cornerRadius = 18.dp, padding = 14.dp) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Fluxo Mensal & Composição Acumulada", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                if (timeline.all { it.endBalance == 0.0 && it.deposits == 0.0 && it.projectedDeposits == 0.0 }) {
                                    Text("Nenhuma movimentação ou projeção neste período", color = LiquidColors.textSecondary, fontSize = 12.5.sp)
                                } else {
                                    val maxVal = max(100.0, timeline.maxOfOrNull { max(it.endBalance, it.baseAccumulated + it.deposits + it.projectedDeposits) } ?: 100.0)
                                    Canvas(modifier = Modifier.fillMaxWidth().height(180.dp)) {
                                        val w = size.width
                                        val h = size.height
                                        val groupW = w / timeline.size.toFloat()
                                        val barW = min(14.dp.toPx(), groupW * 0.45f)
                                        timeline.forEachIndexed { i, pt ->
                                            val cx = (i + 0.5f) * groupW
                                            val baseH = ((pt.baseAccumulated / maxVal) * h).toFloat()
                                            val depH = ((pt.deposits / maxVal) * h).toFloat()
                                            val projH = ((pt.projectedDeposits / maxVal) * h).toFloat()
                                            var curBottom = h
                                            if (baseH > 1f) {
                                                drawRoundRect(LiquidColors.blue, Offset(cx - barW / 2f, curBottom - baseH), Size(barW, baseH), CornerRadius(3f, 3f))
                                                curBottom -= baseH
                                            }
                                            if (depH > 1f) {
                                                drawRoundRect(LiquidColors.emerald, Offset(cx - barW / 2f, curBottom - depH), Size(barW, depH), CornerRadius(3f, 3f))
                                                curBottom -= depH
                                            }
                                            if (projH > 1f) {
                                                drawRoundRect(LiquidColors.indigo, Offset(cx - barW / 2f, curBottom - projH), Size(barW, projH), CornerRadius(3f, 3f))
                                            }
                                        }
                                    }
                                    Row(modifier = Modifier.fillMaxWidth()) {
                                        timeline.forEach { pt ->
                                            Text(pt.monthLabel.take(3), color = LiquidColors.textSecondary, fontSize = 9.5.sp, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (linkedQuotas.isNotEmpty()) {
                    item {
                        LiquidGlassCard(cornerRadius = 16.dp, padding = 14.dp) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Cotas de Investimento Vinculadas", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                linkedQuotas.forEach { q ->
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(q.name, color = LiquidColors.textSecondary, fontSize = 12.5.sp)
                                        Text(AppFormatters.currency(q.totalPlannedAmount), color = LiquidColors.emerald, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, fontSize = 12.5.sp)
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    Text("Todas as Movimentações (${inv.movements.size})", color = LiquidColors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }

                items(inv.movements.sortedByDescending { it.date }, key = { it.id }) { mov ->
                    val isDep = mov.type == InvestmentMovementType.DEPOSIT
                    LiquidGlassCard(cornerRadius = 14.dp, padding = 12.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(mov.type.title, color = if (isDep) LiquidColors.emerald else LiquidColors.amber, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text(AppFormatters.shortDate(mov.date, store.zone), color = LiquidColors.textSecondary, fontSize = 11.sp)
                                if (mov.notes.isNotBlank()) Text(mov.notes, color = LiquidColors.textSecondary, fontSize = 11.sp)
                            }
                            Text(
                                "${if (isDep) "+" else "-"}${AppFormatters.currency(mov.amount)}",
                                color = if (isDep) LiquidColors.emerald else LiquidColors.amber,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                            IconButton(onClick = { store.deleteInvestmentMovement(inv.id, mov.id) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Excluir", tint = LiquidColors.crimson, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    if (movementTypeSheet != null && inv != null) {
        InvestmentMovementSheet(store = store, investment = inv, initialType = movementTypeSheet!!, onDismiss = { movementTypeSheet = null })
    }
}

@Composable
fun DebtsManagerScreen(
    store: FinancialDataStore,
    onBack: () -> Unit
) {
    val debts by store.debts.collectAsState()
    var showAddSheet by remember { mutableStateOf(false) }
    var settlingDebt by remember { mutableStateOf<DebtItem?>(null) }

    Column(modifier = Modifier.fillMaxSize().background(LiquidColors.background(true))) {
        HubSubTopBar(
            title = "Dívidas & Acordos",
            onBack = onBack,
            trailingIcon = Icons.Rounded.Add,
            onTrailingClick = { showAddSheet = true }
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                LiquidGlassCard(cornerRadius = 18.dp, padding = 16.dp) {
                    Column {
                        Text("Passivo em Dívidas em Aberto", color = LiquidColors.textSecondary, fontSize = 12.sp)
                        Text(AppFormatters.currency(store.totalDebtAmount), color = LiquidColors.crimson, fontSize = 22.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                    }
                }
            }

            if (debts.isEmpty()) {
                item {
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Nenhuma dívida cadastrada!", color = LiquidColors.emerald, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text("Parabéns, seu cadastro não possui pendências registradas.", color = LiquidColors.textSecondary, fontSize = 12.5.sp)
                    }
                }
            } else {
                items(debts, key = { it.id }) { debt ->
                    LiquidGlassCard(cornerRadius = 18.dp, padding = 14.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(debt.name, color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                                    Text(
                                        if (debt.isPaid) "Quitado" else "Em aberto",
                                        color = if (debt.isPaid) LiquidColors.emerald else LiquidColors.crimson,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(AppFormatters.currency(debt.originalAmount), color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                                    debt.negotiatedAmount?.let { neg ->
                                        Text("Acordo: ${AppFormatters.currency(neg)}", color = LiquidColors.emerald, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                    }
                                }
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                                if (!debt.isPaid) {
                                    Button(
                                        onClick = { settlingDebt = debt },
                                        colors = ButtonDefaults.buttonColors(containerColor = LiquidColors.emerald),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                    ) { Text("Registrar Quitação", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                                }
                                IconButton(onClick = { store.deleteDebt(debt.id) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Excluir", tint = LiquidColors.crimson, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddSheet) {
        DebtEditorSheet(store = store, onDismiss = { showAddSheet = false })
    }
    settlingDebt?.let { debt ->
        SettleDebtDialog(store = store, debt = debt, onDismiss = { settlingDebt = null })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DebtEditorSheet(store: FinancialDataStore, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    val parsed = AppFormatters.parseAmount(amountText) ?: 0.0
    val canSave = name.trim().isNotEmpty() && parsed > 0.0

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xFF161B26)) {
        Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss) { Text("Cancelar") }
                Text("Nova Dívida", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold)
                TextButton(
                    enabled = canSave,
                    onClick = {
                        store.createDebt(name = name.trim(), originalAmount = parsed, notes = notes.trim())
                        onDismiss()
                    }
                ) { Text("Salvar", color = LiquidColors.crimson, fontWeight = FontWeight.Bold) }
            }
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Credor / Nome (ex: Cartão Sam's Club, Serasa)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = LiquidColors.textPrimary, unfocusedTextColor = LiquidColors.textPrimary)
            )
            BrlCurrencyTextField(valueText = amountText, onValueChange = { amountText = it }, label = "Valor Original", modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("Observações / Histórico de Negociação") },
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = LiquidColors.textPrimary, unfocusedTextColor = LiquidColors.textPrimary)
            )
        }
    }
}

@Composable
private fun SettleDebtDialog(store: FinancialDataStore, debt: DebtItem, onDismiss: () -> Unit) {
    val accounts by store.accounts.collectAsState()
    var amountText by remember { mutableStateOf(AppFormatters.currency(debt.originalAmount)) }
    var accountId by remember { mutableStateOf(accounts.firstOrNull()?.id) }
    val parsed = AppFormatters.parseAmount(amountText) ?: debt.originalAmount

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF161B26),
        title = { Text("Quitar: ${debt.name}", color = LiquidColors.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                BrlCurrencyTextField(valueText = amountText, onValueChange = { amountText = it }, label = "Valor Negociado", modifier = Modifier.fillMaxWidth())
                SimpleDropdownSelector(
                    label = "Conta de Pagamento",
                    selectedLabel = accounts.firstOrNull { it.id == accountId }?.name ?: "Selecione",
                    options = accounts.map { it.id to it.name },
                    onSelect = { accountId = it }
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = accountId != null && parsed > 0,
                onClick = {
                    accountId?.let { store.markDebtPaid(debt.id, parsed, it) }
                    onDismiss()
                }
            ) { Text("Confirmar Quitação", color = LiquidColors.emerald, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}
