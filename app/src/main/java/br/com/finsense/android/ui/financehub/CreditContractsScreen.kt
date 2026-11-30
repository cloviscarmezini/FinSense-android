package br.com.finsense.android.ui.financehub

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.finsense.android.designsystem.*
import br.com.finsense.android.models.*
import br.com.finsense.android.services.*
import br.com.finsense.android.ui.transactions.SimpleDropdownSelector
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

@Composable
fun CreditContractsScreen(
    store: FinancialDataStore,
    kind: CreditContractKind?,
    onBack: () -> Unit
) {
    val contracts by store.contracts.collectAsState()
    val plans by store.amortizationPlans.collectAsState()
    val transactions by store.transactions.collectAsState()

    var showNewContractSheet by remember { mutableStateOf(false) }
    var showImportSheet by remember { mutableStateOf(false) }
    var simulatingContract by remember { mutableStateOf<CreditContract?>(null) }
    var settlingContract by remember { mutableStateOf<CreditContract?>(null) }
    var plannerContract by remember { mutableStateOf<CreditContract?>(null) }
    var confirmDeleteContract by remember { mutableStateOf<CreditContract?>(null) }
    var reschedulingItem by remember { mutableStateOf<Pair<UUID, PlannedAmortization>?>(null) }

    val filtered = remember(contracts, kind) {
        if (kind == null) contracts else contracts.filter { it.kind == kind }
    }

    val screenTitle = when (kind) {
        CreditContractKind.LOAN -> "Empréstimos"
        CreditContractKind.FINANCING -> "Financiamentos"
        null -> "Financiamentos & Empréstimos"
    }

    Column(modifier = Modifier.fillMaxSize().background(LiquidColors.background(true))) {
        HubSubTopBar(
            title = screenTitle,
            onBack = onBack,
            secondaryIcon = Icons.Rounded.DocumentScanner,
            onSecondaryClick = { showImportSheet = true },
            trailingIcon = Icons.Rounded.Add,
            onTrailingClick = { showNewContractSheet = true }
        )

        if (filtered.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(
                        if (kind == CreditContractKind.FINANCING) Icons.Rounded.Home else Icons.Rounded.Payments,
                        contentDescription = null,
                        tint = LiquidColors.amber.copy(alpha = 0.6f),
                        modifier = Modifier.size(46.dp)
                    )
                    Text(
                        when (kind) {
                            CreditContractKind.LOAN -> "Nenhum empréstimo cadastrado"
                            CreditContractKind.FINANCING -> "Nenhum financiamento cadastrado"
                            null -> "Nenhum contrato cadastrado"
                        },
                        color = LiquidColors.textPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        when (kind) {
                            CreditContractKind.LOAN -> "Cadastre seu empréstimo consignado, pessoal ou outros."
                            CreditContractKind.FINANCING -> "Cadastre seu financiamento imobiliário ou veicular."
                            null -> "Adicione um contrato ou importe o PDF do banco."
                        },
                        color = LiquidColors.textSecondary,
                        fontSize = 12.5.sp
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(filtered, key = { it.id }) { contract ->
                    val payoffBal = remember(contract, transactions) { store.currentContractPayoffBalance(contract) }
                    val remCount = remember(contract, transactions) { store.contractRemainingInstallmentsCount(contract) }
                    val paidNat = remember(contract, transactions) { store.contractPaidNaturalInstallmentsCount(contract) }
                    val origTotal = contract.cleanOriginalTotalInstallments
                    val eliminatedCount = max(0, origTotal - (paidNat + remCount))
                    val plan = plans.firstOrNull { it.contractId == contract.id }
                    val expiredItems = plan?.items?.filter { it.status == PlannedAmortizationStatus.EXPIRED }.orEmpty()
                    val pendingPlanItems = plan?.items?.filter { it.status == PlannedAmortizationStatus.PENDING }.orEmpty()
                    val accent = if (contract.kind == CreditContractKind.FINANCING) LiquidColors.amber else LiquidColors.emerald

                    LiquidGlassCard(cornerRadius = 18.dp, padding = 14.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(SymbolIconMapper.resolve(contract.iconSymbol), contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(contract.name, color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                                        if (contract.isSettled) {
                                            Box(Modifier.clip(CircleShape).background(LiquidColors.emerald.copy(alpha = 0.2f)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                                                Text("QUITADO", color = LiquidColors.emerald, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                    Text(
                                        "${contract.subtypeDisplayName} • ${contract.amortizationSystem.shortTitle} • Dia ${contract.cleanBillingDay}" +
                                            if (contract.bankDueDay != null && contract.bankDueDay != contract.cleanBillingDay) " (Venc. Banco: Dia ${contract.bankDueDay})" else "",
                                        color = LiquidColors.textSecondary,
                                        fontSize = 11.sp
                                    )
                                }
                                IconButton(onClick = { confirmDeleteContract = contract }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Excluir", tint = LiquidColors.crimson, modifier = Modifier.size(18.dp))
                                }
                            }

                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column {
                                    Text("Saldo Devedor", color = LiquidColors.textSecondary, fontSize = 10.5.sp)
                                    Text(AppFormatters.currency(payoffBal), color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("Parcela Devida", color = LiquidColors.textSecondary, fontSize = 10.5.sp)
                                    Text(AppFormatters.currency(contract.installmentAmount), color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text("Taxa de Juros", color = LiquidColors.textSecondary, fontSize = 10.5.sp)
                                    Text(String.format("%.2f%% a.m.", contract.cleanMonthlyInterestRate), color = LiquidColors.amber, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                }
                            }

                            // Barra segmentada de progresso
                            val pNatRatio = if (origTotal > 0) (paidNat.toFloat() / origTotal.toFloat()).coerceIn(0f, 1f) else 0f
                            val pAmortRatio = if (origTotal > 0) (eliminatedCount.toFloat() / origTotal.toFloat()).coerceIn(0f, 1f - pNatRatio) else 0f
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.08f))
                            ) {
                                if (pNatRatio > 0f) Box(Modifier.fillMaxHeight().weight(pNatRatio).background(accent))
                                if (pAmortRatio > 0f) Box(Modifier.fillMaxHeight().weight(pAmortRatio).background(LiquidColors.emerald))
                                val remRatio = max(0.0001f, 1f - pNatRatio - pAmortRatio)
                                Box(Modifier.fillMaxHeight().weight(remRatio))
                            }
                            Text(
                                "$paidNat pagas • $eliminatedCount amortizadas • $remCount restantes",
                                color = LiquidColors.textSecondary,
                                fontSize = 11.sp
                            )

                            if (contract.extraAmortizedTotal > 0.01) {
                                Text(
                                    "Amortizado extra: ${AppFormatters.currency(contract.extraAmortizedTotal)} ($eliminatedCount parcelas eliminadas)",
                                    color = LiquidColors.emerald,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            // Aportes vencidos do plano
                            expiredItems.forEach { expItem ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(LiquidColors.crimson.copy(alpha = 0.14f))
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        "Amortização Planejada Vencida em ${AppFormatters.shortDate(expItem.date, store.zone)}: ${AppFormatters.currency(expItem.amountDouble)}",
                                        color = LiquidColors.crimson,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        TextButton(onClick = { store.confirmPlannedAmortizationPayment(contract.id, expItem.id) }) {
                                            Text("Confirmar que paguei", fontSize = 11.sp, color = LiquidColors.emerald)
                                        }
                                        TextButton(onClick = { reschedulingItem = contract.id to expItem }) {
                                            Text("Reagendar", fontSize = 11.sp, color = LiquidColors.primaryBlue)
                                        }
                                        TextButton(onClick = { store.skipExpiredAmortization(contract.id, expItem.id) }) {
                                            Text("Descartar", fontSize = 11.sp, color = LiquidColors.textSecondary)
                                        }
                                    }
                                }
                            }

                            if (pendingPlanItems.isNotEmpty()) {
                                val sim = store.projectionForContract(contract.id, plan)
                                Text(
                                    if (sim?.doesPlanAchieveFullPayoff == true) "Plano Ativo: Quitação Total Projetada (${sim.monthsSaved}m poupados)"
                                    else "Plano de Amortização Ativo (${pendingPlanItems.size} aportes)",
                                    color = LiquidColors.purple,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            if (!contract.isSettled) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = { plannerContract = contract },
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                                    ) {
                                        Text(if (pendingPlanItems.isEmpty()) "Planejar" else "Ver Plano", fontSize = 11.5.sp, color = LiquidColors.purple, fontWeight = FontWeight.Bold)
                                    }
                                    Button(
                                        onClick = { simulatingContract = contract },
                                        modifier = Modifier.weight(1f),
                                        colors = ButtonDefaults.buttonColors(containerColor = accent),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                                    ) {
                                        Text("Amortizar", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                    }
                                    OutlinedButton(
                                        onClick = { settlingContract = contract },
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                                    ) {
                                        Text("Quitar", fontSize = 11.5.sp, color = LiquidColors.emerald, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewContractSheet) {
        ContractEditorSheet(store = store, defaultKind = kind ?: CreditContractKind.FINANCING, onDismiss = { showNewContractSheet = false })
    }
    if (showImportSheet) {
        ImportCreditContractDocumentSheet(store = store, expectedKind = kind ?: CreditContractKind.LOAN, onDismiss = { showImportSheet = false })
    }
    simulatingContract?.let { c ->
        AmortizationSimulatorSheet(store = store, contract = c, onDismiss = { simulatingContract = null })
    }
    settlingContract?.let { c ->
        SettleContractDialog(store = store, contract = c, onDismiss = { settlingContract = null })
    }
    plannerContract?.let { c ->
        AmortizationPlannerSheet(
            store = store,
            contract = c,
            onOpenManualAmort = { plannerContract = null; simulatingContract = c },
            onDismiss = { plannerContract = null }
        )
    }
    confirmDeleteContract?.let { c ->
        AlertDialog(
            onDismissRequest = { confirmDeleteContract = null },
            containerColor = Color(0xFF161B26),
            title = { Text("Excluir Contrato", color = LiquidColors.textPrimary) },
            text = { Text("Remover \"${c.name}\" e todas as parcelas e planos vinculados?", color = LiquidColors.textSecondary) },
            confirmButton = {
                TextButton(onClick = { store.deleteContract(c.id); confirmDeleteContract = null }) {
                    Text("Excluir", color = LiquidColors.crimson, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteContract = null }) { Text("Cancelar") } }
        )
    }
    reschedulingItem?.let { (cId, item) ->
        val dateState = rememberDatePickerState(initialSelectedDateMillis = System.currentTimeMillis())
        DatePickerDialog(
            onDismissRequest = { reschedulingItem = null },
            confirmButton = {
                TextButton(onClick = {
                    dateState.selectedDateMillis?.let { utc ->
                        val ld = Instant.ofEpochMilli(utc).atZone(java.time.ZoneOffset.UTC).toLocalDate()
                        store.rescheduleExpiredAmortization(cId, item.id, ld.atTime(12, 0).atZone(store.zone).toInstant().toEpochMilli())
                    }
                    reschedulingItem = null
                }) { Text("Reagendar", color = LiquidColors.primaryBlue) }
            },
            dismissButton = { TextButton(onClick = { reschedulingItem = null }) { Text("Cancelar") } }
        ) { DatePicker(state = dateState) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ContractEditorSheet(
    store: FinancialDataStore,
    defaultKind: CreditContractKind,
    onDismiss: () -> Unit
) {
    val accounts by store.accounts.collectAsState()
    var kind by remember { mutableStateOf(defaultKind) }
    var name by remember { mutableStateOf("") }
    var system by remember { mutableStateOf(AmortizationSystem.PRICE) }
    var amountText by remember { mutableStateOf("") }
    var installmentText by remember { mutableStateOf("") }
    var totalInstallments by remember { mutableIntStateOf(36) }
    var rateText by remember { mutableStateOf("1,20") }
    var billingDay by remember { mutableIntStateOf(10) }
    var accountId by remember { mutableStateOf(accounts.firstOrNull()?.id) }

    val parsedAmount = AppFormatters.parseAmount(amountText) ?: 0.0
    val parsedInst = AppFormatters.parseAmount(installmentText) ?: 0.0
    val parsedRate = AppFormatters.parseAmount(rateText) ?: 0.0
    val canSave = name.trim().isNotEmpty() && parsedAmount > 0 && parsedInst > 0 && accountId != null

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xFF161B26)) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss) { Text("Cancelar") }
                Text("Novo Contrato", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold)
                TextButton(
                    enabled = canSave,
                    onClick = {
                        accountId?.let { accId ->
                            store.createContract(kind, name.trim(), system, parsedAmount, parsedInst, billingDay, totalInstallments, parsedRate, accId)
                        }
                        onDismiss()
                    }
                ) { Text("Salvar", color = LiquidColors.primaryBlue, fontWeight = FontWeight.Bold) }
            }

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(selected = kind == CreditContractKind.FINANCING, onClick = { kind = CreditContractKind.FINANCING }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("Financiamento") }
                SegmentedButton(selected = kind == CreditContractKind.LOAN, onClick = { kind = CreditContractKind.LOAN }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("Empréstimo") }
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Identificação") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = LiquidColors.textPrimary, unfocusedTextColor = LiquidColors.textPrimary)
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(selected = system == AmortizationSystem.SAC, onClick = { system = AmortizationSystem.SAC }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("SAC") }
                SegmentedButton(selected = system == AmortizationSystem.PRICE, onClick = { system = AmortizationSystem.PRICE }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("PRICE") }
            }
            BrlCurrencyTextField(valueText = amountText, onValueChange = { amountText = it }, label = "Saldo Financiado", modifier = Modifier.fillMaxWidth())
            BrlCurrencyTextField(valueText = installmentText, onValueChange = { installmentText = it }, label = "Valor da Parcela", modifier = Modifier.fillMaxWidth())
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Prazo: $totalInstallments parcelas", color = LiquidColors.textPrimary)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { if (totalInstallments > 6) totalInstallments -= 6 }) { Text("-6") }
                    OutlinedButton(onClick = { if (totalInstallments < 420) totalInstallments += 6 }) { Text("+6") }
                }
            }
            OutlinedTextField(
                value = rateText,
                onValueChange = { rateText = it },
                label = { Text("Taxa de Juros Mensal (% a.m.)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = LiquidColors.textPrimary, unfocusedTextColor = LiquidColors.textPrimary)
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Dia do Vencimento: $billingDay", color = LiquidColors.textPrimary)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { if (billingDay > 1) billingDay-- }) { Text("-") }
                    OutlinedButton(onClick = { if (billingDay < 31) billingDay++ }) { Text("+") }
                }
            }
            SimpleDropdownSelector(
                label = "Conta Bancária",
                selectedLabel = accounts.firstOrNull { it.id == accountId }?.name ?: "Selecione",
                options = accounts.map { it.id to it.name },
                onSelect = { accountId = it }
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SettleContractDialog(store: FinancialDataStore, contract: CreditContract, onDismiss: () -> Unit) {
    val accounts by store.accounts.collectAsState()
    val payoff = store.currentContractPayoffBalance(contract)
    var amountText by remember { mutableStateOf(AppFormatters.currency(payoff)) }
    var accountId by remember { mutableStateOf(contract.accountId) }
    val parsed = AppFormatters.parseAmount(amountText) ?: payoff

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF161B26),
        title = { Text("Quitar Contrato", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Saldo Devedor Atual: ${AppFormatters.currency(payoff)}", color = LiquidColors.textSecondary, fontSize = 12.5.sp)
                BrlCurrencyTextField(valueText = amountText, onValueChange = { amountText = it }, label = "Valor Final", modifier = Modifier.fillMaxWidth())
                SimpleDropdownSelector(
                    label = "Conta de Débito",
                    selectedLabel = accounts.firstOrNull { it.id == accountId }?.name ?: "Conta",
                    options = accounts.map { it.id to it.name },
                    onSelect = { accountId = it }
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = parsed > 0,
                onClick = { store.settleContract(contract.id, parsed, accountId); onDismiss() }
            ) { Text("Confirmar Quitação", color = LiquidColors.emerald, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AmortizationSimulatorSheet(store: FinancialDataStore, contract: CreditContract, onDismiss: () -> Unit) {
    val accounts by store.accounts.collectAsState()
    val curBalance = store.currentContractPayoffBalance(contract)
    val curRem = store.contractRemainingInstallmentsCount(contract)
    var extraText by remember { mutableStateOf(AppFormatters.currency(5000.0)) }
    var mode by remember { mutableStateOf(AmortizationRecalculationMode.REDUCE_TERM) }
    var accountId by remember { mutableStateOf(contract.accountId) }
    var showConfirm by remember { mutableStateOf(false) }

    val extra = AppFormatters.parseAmount(extraText) ?: 5000.0
    val effectiveMode = if (contract.kind == CreditContractKind.LOAN) AmortizationRecalculationMode.REDUCE_TERM else mode
    val previewBalance: Double
    val previewRem: Int
    val previewInst: Double
    val previewSaved: Double
    if (contract.kind == CreditContractKind.FINANCING) {
        val sim = AmortizationEngine.simulateExtraAmortization(
            curBalance, contract.effectiveAnnualNominalRate, contract.effectiveBaseInstallmentPrice,
            contract.installmentAmount, contract.effectiveAdminFee, contract.effectiveInsuranceFee,
            curRem, extra, mode = effectiveMode
        )
        previewBalance = sim.newBalance; previewRem = sim.newRemainingInstallments; previewInst = sim.newTotalInstallment; previewSaved = sim.estimatedTotalInterestSaved
    } else {
        val sim = LoanAmortizationEngine.simulateExtraAmortization(
            curBalance, contract.cleanMonthlyInterestRate, contract.installmentAmount, curRem, extra, mode = effectiveMode
        )
        previewBalance = sim.newBalance; previewRem = sim.newRemainingInstallments; previewInst = sim.newInstallmentAmount; previewSaved = sim.estimatedTotalInterestSaved
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xFF161B26)) {
        Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Simulador de Amortização", color = LiquidColors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            BrlCurrencyTextField(valueText = extraText, onValueChange = { extraText = it }, label = "Valor a Amortizar", modifier = Modifier.fillMaxWidth())

            if (contract.kind == CreditContractKind.FINANCING) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(selected = mode == AmortizationRecalculationMode.REDUCE_TERM, onClick = { mode = AmortizationRecalculationMode.REDUCE_TERM }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("Reduzir Prazo") }
                    SegmentedButton(selected = mode == AmortizationRecalculationMode.REDUCE_INSTALLMENT, onClick = { mode = AmortizationRecalculationMode.REDUCE_INSTALLMENT }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("Reduzir Parcela") }
                }
            }

            LiquidGlassCard(cornerRadius = 14.dp, padding = 12.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Novo Saldo Devedor: ${AppFormatters.currency(previewBalance)}", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold)
                    Text("Novo Prazo Estimado: $previewRem parcela(s) (${max(0, curRem - previewRem)} eliminadas)", color = LiquidColors.textSecondary, fontSize = 12.5.sp)
                    Text("Nova Parcela Estimada: ${AppFormatters.currency(previewInst)}", color = LiquidColors.textSecondary, fontSize = 12.5.sp)
                    Text("Economia Total em Juros: ${AppFormatters.currency(previewSaved)}", color = LiquidColors.emerald, fontWeight = FontWeight.Bold)
                }
            }

            SimpleDropdownSelector(
                label = "Conta de Débito",
                selectedLabel = accounts.firstOrNull { it.id == accountId }?.name ?: "Conta",
                options = accounts.map { it.id to it.name },
                onSelect = { accountId = it }
            )

            Button(
                onClick = { showConfirm = true },
                enabled = extra > 0,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = LiquidColors.emerald)
            ) { Text("Efetivar Amortização Agora", fontWeight = FontWeight.Bold) }
        }
    }

    if (showConfirm) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            containerColor = Color(0xFF161B26),
            title = { Text("Confirmar Amortização", color = LiquidColors.textPrimary) },
            text = { Text("Debitar ${AppFormatters.currency(extra)} para amortizar \"${contract.name}\"?", color = LiquidColors.textSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    store.amortizeContract(contract.id, extra, effectiveMode, accountId)
                    showConfirm = false
                    onDismiss()
                }) { Text("Confirmar", color = LiquidColors.emerald, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { showConfirm = false }) { Text("Cancelar") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImportCreditContractDocumentSheet(
    store: FinancialDataStore,
    expectedKind: CreditContractKind,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val accounts by store.accounts.collectAsState()
    var rawText by remember { mutableStateOf("") }
    var parsed by remember { mutableStateOf<ParsedCreditContractDocument?>(null) }
    var accountId by remember { mutableStateOf(accounts.firstOrNull()?.id) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val extracted = ContractDocumentImportService.extractText(context, uri)
            rawText = extracted
            if (extracted.isNotBlank()) {
                parsed = ContractDocumentImportService.parseContractDocumentText(extracted, expectedKind, store.zone)
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xFF161B26)) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss) { Text("Cancelar") }
                Text("Importar Contrato", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold)
                TextButton(
                    enabled = parsed != null && accountId != null,
                    onClick = {
                        val p = parsed!!
                        store.createCreditContract(
                            kind = p.kind,
                            name = p.name,
                            contractNumber = p.contractNumber,
                            loanSubtype = p.loanSubtype,
                            financingSubtype = p.financingSubtype,
                            amortizationSystem = p.amortizationSystem,
                            totalContractedAmount = p.totalContractedAmount,
                            outstandingBalance = p.outstandingBalance,
                            installmentAmount = p.installmentAmount,
                            billingDay = p.billingDay,
                            totalInstallments = p.totalInstallments,
                            monthlyInterestRate = p.monthlyInterestRate,
                            accountId = accountId!!,
                            pastInstallmentsElapsedAtCreation = p.paidInstallmentsCount,
                            firstFutureBillingDateMillis = p.firstFutureBillingDate,
                            annualNominalInterestRate = p.annualNominalInterestRate,
                            indexationRate = p.indexationRate,
                            adminFee = p.adminFee,
                            insuranceFee = p.insuranceFee,
                            baseInstallmentAmount = p.baseInstallmentAmount,
                            bankDueDay = p.bankDueDay,
                            referenceDateMillis = p.referenceDate,
                            maturityDateMillis = p.maturityDate,
                            scheduledInstallments = p.scheduledInstallments,
                            averageMonthlyInstallmentGrowth = p.averageMonthlyInstallmentGrowth,
                            notes = p.extractedNotes
                        )
                        onDismiss()
                    }
                ) { Text("Importar", color = LiquidColors.emerald, fontWeight = FontWeight.Bold) }
            }

            Button(
                onClick = { launcher.launch(arrayOf("application/pdf", "text/plain")) },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = LiquidColors.primaryBlue)
            ) {
                Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Selecionar PDF ou Texto do Contrato")
            }

            OutlinedTextField(
                value = rawText,
                onValueChange = { rawText = it },
                label = { Text("Colar ou Editar Texto Extraído") },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = LiquidColors.textPrimary, unfocusedTextColor = LiquidColors.textPrimary)
            )

            OutlinedButton(
                onClick = { parsed = ContractDocumentImportService.parseContractDocumentText(rawText, expectedKind, store.zone) },
                enabled = rawText.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Processar Texto") }

            parsed?.let { p ->
                LiquidGlassCard(cornerRadius = 14.dp, padding = 12.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(p.name, color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold)
                        Text("${p.institutionName} • ${p.amortizationSystem.shortTitle}", color = LiquidColors.textSecondary, fontSize = 12.sp)
                        Text("Saldo Quitação: ${AppFormatters.currency(p.outstandingBalance)} • Parcela: ${AppFormatters.currency(p.installmentAmount)}", color = LiquidColors.emerald, fontSize = 12.sp)
                        Text("Pagas: ${p.paidInstallmentsCount} • Restantes: ${p.remainingInstallmentsCount} • Taxa: ${String.format("%.2f%% a.m.", p.monthlyInterestRate)}", color = LiquidColors.textSecondary, fontSize = 11.5.sp)
                    }
                }
            }

            SimpleDropdownSelector(
                label = "Conta Bancária",
                selectedLabel = accounts.firstOrNull { it.id == accountId }?.name ?: "Selecione",
                options = accounts.map { it.id to it.name },
                onSelect = { accountId = it }
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AmortizationPlannerSheet(
    store: FinancialDataStore,
    contract: CreditContract,
    onOpenManualAmort: () -> Unit,
    onDismiss: () -> Unit
) {
    val existingPlan = store.amortizationPlan(contract.id)
    var draftPlan by remember(existingPlan) {
        mutableStateOf(
            existingPlan ?: AmortizationPlan(
                contractId = contract.id,
                billingDay = contract.cleanBillingDay,
                defaultRecalculationMode = AmortizationRecalculationMode.REDUCE_TERM
            )
        )
    }
    var contribDateMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    var contribAmountText by remember { mutableStateOf(AppFormatters.currency(2000.0)) }
    var contribMode by remember { mutableStateOf(AmortizationRecalculationMode.REDUCE_TERM) }
    var contribSource by remember { mutableStateOf(AmortizationFundingSource.CASH) }
    var incomePct by remember { mutableFloatStateOf(draftPlan.cleanIncomeCommitment.toFloat()) }

    val proj = remember(contract, draftPlan) { store.projectionForContract(contract.id, draftPlan) }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xFF161B26)) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss) { Text("Fechar") }
                Text("Planejar Amortização", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold)
                TextButton(
                    enabled = draftPlan.items.isNotEmpty(),
                    onClick = { store.saveAmortizationPlan(draftPlan); onDismiss() }
                ) { Text("Salvar", color = LiquidColors.purple, fontWeight = FontWeight.Bold) }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = onOpenManualAmort) { Text("Amortização Manual", color = LiquidColors.primaryBlue, fontSize = 12.sp) }
                if (existingPlan != null) {
                    TextButton(onClick = { store.deleteAmortizationPlan(contract.id); onDismiss() }) {
                        Text("Remover Plano", color = LiquidColors.crimson, fontSize = 12.sp)
                    }
                }
            }

            // 3-Card Journey Summary
            proj?.let { p ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LiquidGlassCard(modifier = Modifier.weight(1f), cornerRadius = 12.dp, padding = 10.dp) {
                        Column {
                            Text("1. INÍCIO", color = LiquidColors.textSecondary, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                            Text(AppFormatters.compactCurrency(p.currentRealBalance.toDouble()), color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                            Text("${p.originalRemainingMonths}m", color = LiquidColors.textSecondary, fontSize = 10.5.sp)
                        }
                    }
                    LiquidGlassCard(modifier = Modifier.weight(1f), cornerRadius = 12.dp, padding = 10.dp) {
                        Column {
                            Text("2. PLANO", color = LiquidColors.purple, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                            Text(AppFormatters.compactCurrency(p.totalExtraAmortized.toDouble()), color = LiquidColors.purple, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                            Text("Econ: ${AppFormatters.compactCurrency(p.totalInterestSaved.toDouble())}", color = LiquidColors.emerald, fontSize = 10.sp)
                        }
                    }
                    LiquidGlassCard(modifier = Modifier.weight(1f), cornerRadius = 12.dp, padding = 10.dp) {
                        Column {
                            Text("3. FIM", color = LiquidColors.emerald, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                            Text(if (p.doesPlanAchieveFullPayoff) "QUITADO!" else AppFormatters.compactCurrency(p.projectedFinalBalanceAfterPlan.toDouble()), color = LiquidColors.emerald, fontWeight = FontWeight.Bold)
                            Text("${p.monthsSaved}m poupados", color = LiquidColors.textSecondary, fontSize = 10.sp)
                        }
                    }
                }
            }

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                AmortizationPlanGenerationMode.entries.forEachIndexed { idx, gm ->
                    SegmentedButton(
                        selected = draftPlan.generationMode == gm,
                        onClick = { draftPlan = draftPlan.copy(generationMode = gm) },
                        shape = SegmentedButtonDefaults.itemShape(idx, 2)
                    ) { Text(gm.rawValue, fontSize = 11.5.sp) }
                }
            }

            if (draftPlan.generationMode == AmortizationPlanGenerationMode.MANUAL) {
                BrlCurrencyTextField(valueText = contribAmountText, onValueChange = { contribAmountText = it }, label = "Valor do Aporte", modifier = Modifier.fillMaxWidth())
                if (contract.kind == CreditContractKind.FINANCING) {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        AmortizationFundingSource.entries.forEachIndexed { idx, src ->
                            SegmentedButton(selected = contribSource == src, onClick = { contribSource = src }, shape = SegmentedButtonDefaults.itemShape(idx, 2)) {
                                Text(if (src == AmortizationFundingSource.CASH) "Dinheiro" else "FGTS", fontSize = 11.5.sp)
                            }
                        }
                    }
                }
                Button(
                    onClick = {
                        val amt = AppFormatters.parseAmount(contribAmountText) ?: 0.0
                        if (amt > 0) {
                            val newItem = PlannedAmortization(
                                contractId = contract.id,
                                date = contribDateMillis,
                                amount = LoanProjectionEngine.toDecimal(amt),
                                source = contribSource,
                                mode = contribMode
                            )
                            draftPlan = draftPlan.copy(items = draftPlan.items + newItem)
                            contribDateMillis = Instant.ofEpochMilli(contribDateMillis).atZone(store.zone).toLocalDate().plusMonths(1)
                                .atTime(12, 0).atZone(store.zone).toInstant().toEpochMilli()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = LiquidColors.purple)
                ) { Text("Adicionar Aporte ao Plano") }
            } else {
                Text("Alocar da Sobra Mensal: ${incomePct.toInt()}%", color = LiquidColors.textPrimary, fontWeight = FontWeight.SemiBold)
                Slider(value = incomePct, onValueChange = { incomePct = it }, valueRange = 5f..100f)
                Button(
                    onClick = {
                        store.generateAutomaticAmortizationPlan(
                            contract.id, contract.cleanBillingDay, BigDecimal.valueOf(incomePct.toDouble()),
                            contribMode, BigDecimal.ZERO
                        )?.let { draftPlan = it }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = LiquidColors.purple)
                ) { Text("Gerar Aportes com ${incomePct.toInt()}% da Sobra") }
            }

            if (draftPlan.items.isNotEmpty()) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Aportes Planejados (${draftPlan.items.size})", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold)
                    TextButton(onClick = { draftPlan = draftPlan.copy(items = emptyList()) }) { Text("Limpar Todos", color = LiquidColors.crimson, fontSize = 11.5.sp) }
                }
                draftPlan.items.forEach { item ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.05f)).padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${AppFormatters.shortDate(item.date, store.zone)} • ${AppFormatters.currency(item.amountDouble)}", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                            Text(item.source.rawValue, color = LiquidColors.textSecondary, fontSize = 11.sp)
                        }
                        IconButton(onClick = { draftPlan = draftPlan.copy(items = draftPlan.items.filterNot { it.id == item.id }) }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Remover", tint = LiquidColors.crimson, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            proj?.let { p ->
                Text("Evolução Mês a Mês e Aportes (36 meses)", color = LiquidColors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                p.timeline.take(36).forEach { row ->
                    val isShadow = row.status == ProjectedInstallmentStatus.SHADOWED
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "${AppFormatters.shortDate(row.date, store.zone)} • ${if (row.kind == LoanTimelineEventKind.PLANNED_AMORTIZATION) "Aporte" else "Parc. ${row.installmentIndex ?: ""}"}",
                            color = if (isShadow) LiquidColors.textSecondary else LiquidColors.textPrimary,
                            fontSize = 11.5.sp,
                            textDecoration = if (isShadow) TextDecoration.LineThrough else null
                        )
                        Text(
                            if (isShadow) "Eliminada" else "Saldo: ${AppFormatters.currency(row.finalBalance.toDouble())}",
                            color = if (isShadow) LiquidColors.emerald else LiquidColors.textSecondary,
                            fontSize = 11.5.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
