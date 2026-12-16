package br.com.finsense.android.ui.financehub

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.finsense.android.designsystem.*
import br.com.finsense.android.models.*
import br.com.finsense.android.services.*
import br.com.finsense.android.ui.transactions.SimpleDropdownSelector
import br.com.finsense.android.ui.transactions.TransactionDetailSheet
import java.time.Instant
import java.util.UUID
import kotlin.math.max

@Composable
fun HubSubTopBar(
    title: String,
    onBack: () -> Unit,
    trailingIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onTrailingClick: (() -> Unit)? = null,
    secondaryIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onSecondaryClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.Rounded.ArrowBack, contentDescription = "Voltar", tint = LiquidColors.textPrimary)
        }
        Text(
            text = title,
            color = LiquidColors.textPrimary,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (secondaryIcon != null && onSecondaryClick != null) {
            IconButton(onClick = onSecondaryClick) {
                Icon(secondaryIcon, contentDescription = null, tint = LiquidColors.primaryBlue)
            }
        }
        if (trailingIcon != null && onTrailingClick != null) {
            IconButton(onClick = onTrailingClick) {
                Icon(trailingIcon, contentDescription = "Adicionar", tint = LiquidColors.primaryBlue)
            }
        }
    }
}

@Composable
fun AccountsManagerScreen(
    store: FinancialDataStore,
    onBack: () -> Unit,
    onOpenCreditCards: () -> Unit
) {
    val profiles by store.profiles.collectAsState()
    val activeProfileId by store.activeProfileId.collectAsState()
    val allAccounts by store.accounts.collectAsState()
    val accounts = remember(allAccounts, profiles, activeProfileId) { store.activeAccounts }
    val cards by store.creditCards.collectAsState()
    val transactions by store.transactions.collectAsState()

    var menuExpanded by remember { mutableStateOf(false) }
    var showAccountSheet by remember { mutableStateOf(false) }
    var editingAccount by remember { mutableStateOf<BankAccount?>(null) }
    var showCardSheet by remember { mutableStateOf(false) }
    var editingCard by remember { mutableStateOf<CreditCard?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LiquidColors.background(true))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "Voltar", tint = LiquidColors.textPrimary)
            }
            Text("Contas & Cartões", color = LiquidColors.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = "Adicionar", tint = LiquidColors.primaryBlue)
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text("Nova Conta Bancária") },
                        onClick = { menuExpanded = false; editingAccount = null; showAccountSheet = true }
                    )
                    if (store.isActiveProfileMain) {
                        DropdownMenuItem(
                            text = { Text("Novo Cartão de Crédito") },
                            onClick = { menuExpanded = false; editingCard = null; showCardSheet = true }
                        )
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text("Contas Cadastradas (${accounts.size})", color = LiquidColors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }

            items(accounts, key = { it.id }) { acc ->
                val bal = remember(acc, transactions) { store.accountBalance(acc.id) }
                val accColor = colorFromHex(acc.colorHex)
                LiquidGlassCard(
                    cornerRadius = 16.dp,
                    padding = 12.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { editingAccount = acc; showAccountSheet = true }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            modifier = Modifier.size(38.dp).clip(CircleShape).background(accColor.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(SymbolIconMapper.resolve(acc.iconSymbol), contentDescription = null, tint = accColor, modifier = Modifier.size(18.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(acc.name, color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            if (acc.agency.isNotBlank() || acc.accountNumber.isNotBlank()) {
                                Text("Ag: ${acc.agency} • CC: ${acc.accountNumber}", color = LiquidColors.textSecondary, fontSize = 11.sp)
                            }
                            Text("Inicial: ${AppFormatters.currency(acc.initialBalance)}", color = LiquidColors.textSecondary, fontSize = 11.sp)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(AppFormatters.currency(bal), color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, fontSize = 13.5.sp)
                            IconButton(onClick = { store.deleteAccount(acc.id) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Excluir", tint = LiquidColors.crimson, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            item {
                Spacer(Modifier.height(6.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Cartões de Crédito (${cards.size})", color = LiquidColors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    TextButton(onClick = onOpenCreditCards) {
                        Text("Ver Faturas e Limites", color = LiquidColors.indigo, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (cards.isEmpty()) {
                item {
                    LiquidGlassCard(
                        cornerRadius = 16.dp,
                        padding = 14.dp,
                        modifier = Modifier.fillMaxWidth().clickable { editingCard = null; showCardSheet = true }
                    ) {
                        Column {
                            Text("Adicionar Cartão de Crédito", color = LiquidColors.indigo, fontWeight = FontWeight.Bold)
                            Text("Compras no regime de competência e faturas automáticas", color = LiquidColors.textSecondary, fontSize = 12.sp)
                        }
                    }
                }
            } else {
                items(cards, key = { it.id }) { card ->
                    val avail = store.availableLimit(card.id)
                    val used = store.usedLimit(card.id)
                    val cColor = colorFromHex(card.colorHex)
                    LiquidGlassCard(
                        cornerRadius = 16.dp,
                        padding = 12.dp,
                        modifier = Modifier.fillMaxWidth().clickable { editingCard = card; showCardSheet = true }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(
                                modifier = Modifier.size(38.dp).clip(CircleShape).background(cColor.copy(alpha = 0.2f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.CreditCard, contentDescription = null, tint = cColor, modifier = Modifier.size(18.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(card.name, color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text("${card.brand.rawValue} • Fecha dia ${card.cleanClosingDay} • Vence dia ${card.cleanDueDay}", color = LiquidColors.textSecondary, fontSize = 11.sp)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(AppFormatters.currency(avail), color = if (avail >= 0) LiquidColors.greenAvailable else LiquidColors.crimson, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                                Text("Usado: ${AppFormatters.compactCurrency(used)}", color = LiquidColors.textSecondary, fontSize = 10.5.sp)
                                IconButton(onClick = { store.deleteCreditCard(card.id) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Excluir", tint = LiquidColors.crimson, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
                }
            }
        }
    }

    if (showAccountSheet) {
        AccountEditorSheet(store = store, editingAccount = editingAccount, onDismiss = { showAccountSheet = false })
    }
    if (showCardSheet) {
        CreditCardEditorSheet(store = store, existingCard = editingCard, onDismiss = { showCardSheet = false })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountEditorSheet(
    store: FinancialDataStore,
    editingAccount: BankAccount? = null,
    onDismiss: () -> Unit
) {
    var presetId by remember { mutableStateOf(editingAccount?.bankPresetId) }
    var name by remember { mutableStateOf(editingAccount?.name ?: "") }
    var balanceText by remember { mutableStateOf(if (editingAccount != null) AppFormatters.currency(editingAccount.initialBalance) else "") }
    var agency by remember { mutableStateOf(editingAccount?.agency ?: "") }
    var accountNumber by remember { mutableStateOf(editingAccount?.accountNumber ?: "") }
    var iconSymbol by remember { mutableStateOf(editingAccount?.iconSymbol ?: "building.columns.fill") }
    var colorHex by remember { mutableStateOf(editingAccount?.colorHex ?: "#EC7000") }

    val canSave = name.trim().isNotEmpty()

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xFF161B26)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss) { Text("Cancelar", color = LiquidColors.textSecondary) }
                Text(if (editingAccount == null) "Nova Conta" else "Editar Conta", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                TextButton(
                    enabled = canSave,
                    onClick = {
                        val bal = AppFormatters.parseCurrencyInput(balanceText)
                        if (editingAccount != null) {
                            store.updateAccount(
                                editingAccount.copy(
                                    name = name.trim(),
                                    bankPresetId = presetId,
                                    iconSymbol = iconSymbol,
                                    colorHex = colorHex,
                                    initialBalance = bal,
                                    agency = agency.trim(),
                                    accountNumber = accountNumber.trim()
                                )
                            )
                        } else {
                            store.createAccount(
                                name = name.trim(),
                                bankPresetId = presetId,
                                iconSymbol = iconSymbol,
                                colorHex = colorHex,
                                initialBalance = bal,
                                agency = agency.trim(),
                                accountNumber = accountNumber.trim()
                            )
                        }
                        onDismiss()
                    }
                ) {
                    Text("Salvar", color = if (canSave) LiquidColors.primaryBlue else LiquidColors.textSecondary, fontWeight = FontWeight.Bold)
                }
            }

            SimpleDropdownSelector(
                label = "Banco ou Carteira",
                selectedLabel = BrazilianBanksCatalog.preset(presetId)?.name ?: "Personalizado",
                options = listOf<Pair<String?, String>>(null to "Personalizado") + BrazilianBanksCatalog.presets.map { it.id to it.name },
                onSelect = { chosen ->
                    presetId = chosen
                    BrazilianBanksCatalog.preset(chosen)?.let { p ->
                        if (editingAccount == null || name.isBlank()) name = p.name
                        iconSymbol = p.symbolName
                        colorHex = p.primaryHex
                    }
                }
            )

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Nome da Conta") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = LiquidColors.textPrimary, unfocusedTextColor = LiquidColors.textPrimary)
            )
            BrlCurrencyTextField(valueText = balanceText, onValueChange = { balanceText = it }, label = "Saldo Inicial", modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                value = agency,
                onValueChange = { agency = it },
                label = { Text("Agência (opcional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = LiquidColors.textPrimary, unfocusedTextColor = LiquidColors.textPrimary)
            )
            OutlinedTextField(
                value = accountNumber,
                onValueChange = { accountNumber = it },
                label = { Text("Número da Conta (opcional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = LiquidColors.textPrimary, unfocusedTextColor = LiquidColors.textPrimary)
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
fun CreditCardsManagerScreen(
    store: FinancialDataStore,
    initialCardId: UUID? = null,
    initialInvoiceKey: Int? = null,
    onBack: () -> Unit
) {
    val cards by store.creditCards.collectAsState()
    val invoices by store.creditCardInvoices.collectAsState()
    val transactions by store.transactions.collectAsState()

    var selectedTabIndex by remember { mutableIntStateOf(0) } // 0 = Ativos, 1 = Arquivados
    val activeCards = remember(cards) { cards.filter { !it.isArchived } }
    val archivedCards = remember(cards) { cards.filter { it.isArchived } }
    val displayedCards = if (selectedTabIndex == 0) activeCards else archivedCards

    var selectedCardId by remember(initialCardId, displayedCards) {
        mutableStateOf(initialCardId?.takeIf { id -> displayedCards.any { it.id == id } } ?: displayedCards.firstOrNull()?.id)
    }
    var selectedYmKey by remember(initialInvoiceKey) { mutableStateOf(initialInvoiceKey) }
    var showAddCardSheet by remember { mutableStateOf(false) }
    var editingCard by remember { mutableStateOf<CreditCard?>(null) }
    var showNewPurchaseForCard by remember { mutableStateOf<UUID?>(null) }
    var editingTx by remember { mutableStateOf<FinancialTransaction?>(null) }
    var advancingTx by remember { mutableStateOf<FinancialTransaction?>(null) }
    var confirmDeleteTx by remember { mutableStateOf<FinancialTransaction?>(null) }
    var payInvoiceSummary by remember { mutableStateOf<CreditCardInvoiceSummary?>(null) }
    var confirmArchiveCard by remember { mutableStateOf<CreditCard?>(null) }
    var confirmDeleteCard by remember { mutableStateOf<CreditCard?>(null) }

    val selectedCard = displayedCards.firstOrNull { it.id == selectedCardId } ?: displayedCards.firstOrNull()
    val relevantSummaries = remember(selectedCard, invoices, transactions) {
        selectedCard?.let { store.relevantInvoiceSummaries(it.id) } ?: emptyList()
    }
    val activeSummary = remember(selectedCard, selectedYmKey, relevantSummaries) {
        val currentCycle = selectedCard?.let { store.currentInvoiceCycle(it.id) }
        relevantSummaries.firstOrNull { it.yearMonthKey == selectedYmKey }
            ?: relevantSummaries.firstOrNull { it.yearMonthKey == currentCycle?.yearMonthKey }
            ?: relevantSummaries.firstOrNull()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LiquidColors.background(true))
    ) {
        HubSubTopBar(
            title = "Cartões de Crédito",
            onBack = onBack,
            trailingIcon = Icons.Rounded.Add,
            onTrailingClick = { editingCard = null; showAddCardSheet = true }
        )

        if (cards.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                LiquidGlassCard(cornerRadius = 20.dp, padding = 20.dp) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.CreditCard, contentDescription = null, tint = LiquidColors.indigo, modifier = Modifier.size(44.dp))
                        Text("Nenhum Cartão Cadastrado", color = LiquidColors.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "Compras no cartão entram no orçamento por competência e debitam sua conta apenas no pagamento da fatura.",
                            color = LiquidColors.textSecondary,
                            fontSize = 12.5.sp
                        )
                        Button(
                            onClick = { editingCard = null; showAddCardSheet = true },
                            colors = ButtonDefaults.buttonColors(containerColor = LiquidColors.indigo)
                        ) { Text("Cadastrar Cartão") }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = selectedTabIndex == 0,
                            onClick = {
                                selectedTabIndex = 0
                                selectedCardId = activeCards.firstOrNull()?.id
                                selectedYmKey = null
                            },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                        ) { Text("Ativos (${activeCards.size})", fontSize = 12.5.sp) }
                        SegmentedButton(
                            selected = selectedTabIndex == 1,
                            onClick = {
                                selectedTabIndex = 1
                                selectedCardId = archivedCards.firstOrNull()?.id
                                selectedYmKey = null
                            },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                        ) {
                            Text(
                                if (archivedCards.isNotEmpty()) "Arquivados (${archivedCards.size})" else "Arquivados",
                                fontSize = 12.5.sp
                            )
                        }
                    }
                }

                if (displayedCards.isEmpty()) {
                    item {
                        LiquidGlassCard(cornerRadius = 18.dp, padding = 20.dp) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                Icon(
                                    if (selectedTabIndex == 1) Icons.Rounded.Archive else Icons.Rounded.CreditCard,
                                    contentDescription = null,
                                    tint = LiquidColors.textSecondary,
                                    modifier = Modifier.size(30.dp)
                                )
                                Text(
                                    if (selectedTabIndex == 1) "Nenhum Cartão Arquivado" else "Nenhum Cartão Ativo",
                                    color = LiquidColors.textPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                )
                                Text(
                                    if (selectedTabIndex == 1) "Cartões arquivados mantêm faturas e parcelas futuras até a quitação."
                                    else "Todos os seus cartões estão arquivados.",
                                    color = LiquidColors.textSecondary,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }

                if (selectedCard != null) {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(displayedCards, key = { it.id }) { card ->
                            val isSel = card.id == selectedCard.id
                            val avail = store.availableLimit(card.id)
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (isSel) colorFromHex(card.colorHex) else LiquidColors.cardFill(true))
                                    .border(0.8.dp, Color.White.copy(alpha = 0.2f), CircleShape)
                                    .clickable { selectedCardId = card.id; selectedYmKey = null }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(card.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                Text("Disp: ${AppFormatters.compactCurrency(avail)}", color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp)
                            }
                        }
                    }
                }

                // Hero Card
                item {
                    val used = store.usedLimit(selectedCard.id)
                    val avail = store.availableLimit(selectedCard.id)
                    val ratio = if (selectedCard.cleanTotalLimit > 0) (used / selectedCard.cleanTotalLimit).toFloat().coerceIn(0f, 1f) else 0f
                    val cardColor = colorFromHex(selectedCard.colorHex)
                    val payBankName = store.account(selectedCard.defaultPaymentAccountId)?.name ?: "Automática"

                    LiquidGlassCard(cornerRadius = 20.dp, padding = 16.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.CreditCard, contentDescription = null, tint = cardColor)
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${selectedCard.name} • ${selectedCard.brand.shortBadge}", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                    Text("Fecha ${selectedCard.cleanClosingDay} • Melhor compra ${selectedCard.cleanBestPurchaseDay} • Vence ${selectedCard.cleanDueDay}", color = LiquidColors.textSecondary, fontSize = 11.sp)
                                    Text("Débito fatura: $payBankName", color = LiquidColors.textSecondary, fontSize = 11.sp)
                                }
                                if (selectedCard.isArchived) {
                                    IconButton(onClick = { store.unarchiveCreditCard(selectedCard.id) }) {
                                        Icon(Icons.Rounded.Unarchive, contentDescription = "Desarquivar", tint = LiquidColors.emerald, modifier = Modifier.size(18.dp))
                                    }
                                } else {
                                    IconButton(onClick = { editingCard = selectedCard; showAddCardSheet = true }) {
                                        Icon(Icons.Rounded.Edit, contentDescription = "Editar", tint = LiquidColors.primaryBlue, modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = { confirmArchiveCard = selectedCard }) {
                                        Icon(Icons.Rounded.Archive, contentDescription = "Arquivar", tint = LiquidColors.amber, modifier = Modifier.size(18.dp))
                                    }
                                }
                                IconButton(onClick = { confirmDeleteCard = selectedCard }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Excluir", tint = LiquidColors.crimson, modifier = Modifier.size(18.dp))
                                }
                            }

                            LinearProgressIndicator(
                                progress = { ratio },
                                modifier = Modifier.fillMaxWidth().height(7.dp).clip(CircleShape),
                                color = if (ratio > 0.85f) LiquidColors.crimson else cardColor,
                                trackColor = Color.White.copy(alpha = 0.1f)
                            )

                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column {
                                    Text("Limite Total", color = LiquidColors.textSecondary, fontSize = 10.5.sp)
                                    Text(AppFormatters.currency(selectedCard.cleanTotalLimit), color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, fontSize = 12.5.sp)
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("Utilizado", color = LiquidColors.textSecondary, fontSize = 10.5.sp)
                                    Text(AppFormatters.currency(used), color = LiquidColors.amber, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, fontSize = 12.5.sp)
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text("Disponível", color = LiquidColors.textSecondary, fontSize = 10.5.sp)
                                    Text(AppFormatters.currency(avail), color = LiquidColors.greenAvailable, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, fontSize = 12.5.sp)
                                }
                            }

                            if (!selectedCard.isArchived) {
                                Button(
                                    onClick = { showNewPurchaseForCard = selectedCard.id },
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.buttonColors(containerColor = LiquidColors.indigo),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Lançar Compra neste Cartão", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                // Invoice Browser
                item {
                    Text("Faturas (Histórico, Atual e Parcelas Futuras)", color = LiquidColors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(relevantSummaries, key = { it.yearMonthKey }) { inv ->
                            val isSel = inv.yearMonthKey == activeSummary?.yearMonthKey
                            val stColor = colorFromHex(inv.status.colorHex)
                            Column(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(if (isSel) stColor.copy(alpha = 0.24f) else LiquidColors.cardFill(true))
                                    .border(1.dp, if (isSel) stColor else Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                                    .clickable { selectedYmKey = inv.yearMonthKey }
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Box(Modifier.size(7.dp).clip(CircleShape).background(stColor))
                                    Text(CreditCardEngine.shortInvoiceLabel(inv.year, inv.month), color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                                Text(AppFormatters.currency(inv.totalAmount), color = LiquidColors.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 11.5.sp)
                            }
                        }
                    }
                }

                // Invoice Detail
                activeSummary?.let { inv ->
                    item {
                        val stColor = colorFromHex(inv.status.colorHex)
                        LiquidGlassCard(cornerRadius = 18.dp, padding = 14.dp) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "Fatura ${CreditCardEngine.shortInvoiceLabel(inv.year, inv.month)}",
                                        color = LiquidColors.textPrimary,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Box(Modifier.clip(CircleShape).background(stColor.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 3.dp)) {
                                        Text(inv.status.rawValue, color = stColor, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Text(
                                    "Fechamento: ${AppFormatters.shortDate(inv.closingDate, store.zone)} • Vence: ${AppFormatters.shortDate(inv.dueDate, store.zone)}",
                                    color = LiquidColors.textSecondary,
                                    fontSize = 11.5.sp
                                )
                                Text(
                                    "Total: ${AppFormatters.currency(inv.totalAmount)}",
                                    color = LiquidColors.textPrimary,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )

                                if (inv.isPaid) {
                                    val pDate = inv.paidDate?.let { AppFormatters.shortDate(it, store.zone) } ?: ""
                                    val pAcc = store.account(inv.paidFromAccountId)?.name ?: "Conta"
                                    Text("Paga em $pDate via $pAcc", color = LiquidColors.emerald, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                } else if (inv.totalAmount > 0.001) {
                                    Button(
                                        onClick = { payInvoiceSummary = inv },
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = ButtonDefaults.buttonColors(containerColor = LiquidColors.emerald)
                                    ) {
                                        Text("Pagar Fatura", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }

                    if (inv.transactions.isEmpty()) {
                        item {
                            Text("Nenhuma compra lançada neste ciclo.", color = LiquidColors.textSecondary, fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp))
                        }
                    } else {
                        items(inv.transactions, key = { it.id }) { tx ->
                            var menuExpanded by remember { mutableStateOf(false) }
                            val hasFuture = remember(tx, transactions, inv.yearMonthKey) {
                                store.futureCreditCardInstallments(tx, inv.yearMonthKey).isNotEmpty()
                            }
                            LiquidGlassCard(
                                cornerRadius = 14.dp,
                                padding = 12.dp,
                                modifier = Modifier.fillMaxWidth().clickable { editingTx = tx }
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(tx.name, color = LiquidColors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                                        Text(AppFormatters.shortDate(tx.date, store.zone), color = LiquidColors.textSecondary, fontSize = 11.sp)
                                    }
                                    Text(AppFormatters.currency(tx.cleanAmount), color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                                    Box {
                                        IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(32.dp)) {
                                            Icon(Icons.Rounded.MoreVert, contentDescription = "Ações", tint = LiquidColors.textSecondary, modifier = Modifier.size(18.dp))
                                        }
                                        DropdownMenu(
                                            expanded = menuExpanded,
                                            onDismissRequest = { menuExpanded = false },
                                            containerColor = Color(0xFF1E2433)
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text("Editar lançamento", color = LiquidColors.textPrimary) },
                                                leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null, tint = LiquidColors.textSecondary) },
                                                onClick = {
                                                    menuExpanded = false
                                                    editingTx = tx
                                                }
                                            )
                                            if (hasFuture) {
                                                DropdownMenuItem(
                                                    text = { Text("Adiantar parcelas", color = LiquidColors.indigo) },
                                                    leadingIcon = { Icon(Icons.Rounded.FastForward, contentDescription = null, tint = LiquidColors.indigo) },
                                                    onClick = {
                                                        menuExpanded = false
                                                        advancingTx = tx
                                                    }
                                                )
                                            }
                                            DropdownMenuItem(
                                                text = { Text("Excluir lançamento", color = LiquidColors.crimson) },
                                                leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null, tint = LiquidColors.crimson) },
                                                onClick = {
                                                    menuExpanded = false
                                                    confirmDeleteTx = tx
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                }
            }
        }
    }

    if (showAddCardSheet) {
        CreditCardEditorSheet(store = store, existingCard = editingCard, onDismiss = { showAddCardSheet = false })
    }
    showNewPurchaseForCard?.let { cid ->
        TransactionDetailSheet(store = store, initialCreditCardId = cid, onDismiss = { showNewPurchaseForCard = null })
    }
    editingTx?.let { tx ->
        TransactionDetailSheet(store = store, editingTransaction = tx, onDismiss = { editingTx = null })
    }
    advancingTx?.let { tx ->
        val targetYm = activeSummary?.yearMonthKey ?: store.resolvedCreditCardInvoiceKey(tx)
        if (targetYm != null) {
            AdvanceInstallmentsDialog(
                store = store,
                transaction = tx,
                targetYearMonthKey = targetYm,
                onDismiss = { advancingTx = null }
            )
        }
    }
    confirmDeleteTx?.let { tx ->
        val targetYm = activeSummary?.yearMonthKey ?: store.resolvedCreditCardInvoiceKey(tx) ?: 0
        AlertDialog(
            onDismissRequest = { confirmDeleteTx = null },
            containerColor = Color(0xFF161B26),
            title = { Text("Excluir Compra no Cartão?", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Deseja excluir \"${tx.name}\" (${AppFormatters.currency(tx.cleanAmount)})? O total da fatura será recalculado automaticamente.",
                        color = LiquidColors.textSecondary,
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(4.dp))
                    if (tx.seriesGroupId != null) {
                        Button(
                            onClick = {
                                store.deleteCreditCardInstallmentSeries(tx)
                                confirmDeleteTx = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = LiquidColors.crimson)
                        ) {
                            Text("Remover todas", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = {
                                store.deleteTransaction(tx.id)
                                confirmDeleteTx = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = LiquidColors.crimson)
                        ) {
                            Text("Remover somente esta", fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(
                            onClick = {
                                store.deleteCreditCardInstallmentsFromInvoice(tx, targetYm)
                                confirmDeleteTx = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = LiquidColors.crimson)
                        ) {
                            Text("Remover desta em diante", fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        OutlinedButton(
                            onClick = {
                                store.deleteTransaction(tx.id)
                                confirmDeleteTx = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = LiquidColors.crimson)
                        ) {
                            Text("Remover somente esta", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { confirmDeleteTx = null }) {
                    Text("Cancelar", color = LiquidColors.textSecondary)
                }
            }
        )
    }
    if (payInvoiceSummary != null && selectedCard != null) {
        PayCreditCardInvoiceDialog(store = store, card = selectedCard, summary = payInvoiceSummary!!, onDismiss = { payInvoiceSummary = null })
    }
    confirmArchiveCard?.let { card ->
        val openDebt = store.usedLimit(card.id)
        AlertDialog(
            onDismissRequest = { confirmArchiveCard = null },
            containerColor = Color(0xFF161B26),
            title = { Text("Arquivar Cartão?", color = LiquidColors.textPrimary) },
            text = {
                Text(
                    if (openDebt > 0.01) "\"${card.name}\" será movido para Arquivados e bloqueado para novas compras. Saldo em aberto de ${AppFormatters.currency(openDebt)} continuará ativo nas faturas."
                    else "\"${card.name}\" será movido para Arquivados e bloqueado para novas compras.",
                    color = LiquidColors.textSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    store.archiveCreditCard(card.id)
                    confirmArchiveCard = null
                }) { Text("Arquivar", color = LiquidColors.amber, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { confirmArchiveCard = null }) { Text("Cancelar") }
            }
        )
    }
    confirmDeleteCard?.let { card ->
        val (txCount, openDebt) = store.creditCardDeletionImpact(card.id)
        AlertDialog(
            onDismissRequest = { confirmDeleteCard = null },
            containerColor = Color(0xFF161B26),
            title = { Text("Excluir Cartão Permanentemente?", color = LiquidColors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Esta ação é irreversível: removerá \"${card.name}\", $txCount transação(ões) e ${AppFormatters.currency(openDebt)} em aberto, além de todas as faturas vinculadas.",
                        color = LiquidColors.textSecondary
                    )
                    if (!card.isArchived) {
                        OutlinedButton(
                            onClick = {
                                store.archiveCreditCard(card.id)
                                confirmDeleteCard = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Arquivar em vez de excluir") }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    store.deleteCreditCard(card.id)
                    confirmDeleteCard = null
                }) { Text("Excluir", color = LiquidColors.crimson, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteCard = null }) { Text("Cancelar") }
            }
        )
    }
}

@Composable
fun AdvanceInstallmentsDialog(
    store: FinancialDataStore,
    transaction: FinancialTransaction,
    targetYearMonthKey: Int,
    onDismiss: () -> Unit
) {
    val futureInstallments = remember(transaction, targetYearMonthKey) {
        store.futureCreditCardInstallments(transaction, targetYearMonthKey)
    }
    val maxCount = max(1, futureInstallments.size)
    var advanceCount by remember { mutableIntStateOf(1) }
    val clampedCount = advanceCount.coerceIn(1, maxCount)
    val selectedToAdvance = futureInstallments.take(clampedCount)
    val remainingAfterAdvance = futureInstallments.drop(clampedCount)

    val (targetYear, targetMonth) = CreditCardEngine.yearMonthComponents(targetYearMonthKey)
    val targetInvoiceLabel = CreditCardEngine.fullInvoiceLabel(targetYear, targetMonth)
    val nextYM = CreditCardEngine.addMonths(1, targetYear, targetMonth)
    val nextInvoiceLabel = CreditCardEngine.shortInvoiceLabel(nextYM.year, nextYM.month)
    val advancedTotal = CreditCardEngine.exactSum(selectedToAdvance.map { it.cleanAmount })

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF161B26),
        title = { Text("Adiantar Parcelas", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(transaction.name, color = LiquidColors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(
                    "${futureInstallments.size} parcela(s) futura(s) disponível(is)",
                    color = LiquidColors.textSecondary,
                    fontSize = 12.sp
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Parcelas a adiantar:", color = LiquidColors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalIconButton(
                            onClick = { if (clampedCount > 1) advanceCount = clampedCount - 1 },
                            enabled = clampedCount > 1,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Rounded.Remove, contentDescription = "Diminuir", modifier = Modifier.size(16.dp))
                        }
                        Text(
                            "${clampedCount}x",
                            color = LiquidColors.indigo,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        FilledTonalIconButton(
                            onClick = { if (clampedCount < maxCount) advanceCount = clampedCount + 1 },
                            enabled = clampedCount < maxCount,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "Aumentar", modifier = Modifier.size(16.dp))
                        }
                    }
                }

                if (futureInstallments.size > 1) {
                    val presets = listOf(1, minOf(2, futureInstallments.size), futureInstallments.size).distinct()
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        presets.forEach { preset ->
                            FilterChip(
                                selected = clampedCount == preset,
                                onClick = { advanceCount = preset },
                                label = {
                                    Text(
                                        if (preset == futureInstallments.size) "Todas (${preset}x)" else "${preset}x",
                                        fontSize = 12.sp
                                    )
                                }
                            )
                        }
                    }
                }

                Text(
                    "${selectedToAdvance.size} parcela(s) serão movidas para $targetInvoiceLabel (${AppFormatters.currency(advancedTotal)}).",
                    color = LiquidColors.emerald,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium
                )

                if (remainingAfterAdvance.isNotEmpty()) {
                    Text(
                        "As ${remainingAfterAdvance.size} parcela(s) restante(s) serão adiantadas consecutivamente a partir de $nextInvoiceLabel.",
                        color = LiquidColors.textSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = futureInstallments.isNotEmpty(),
                onClick = {
                    store.advanceCreditCardInstallments(transaction, targetYearMonthKey, clampedCount)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = LiquidColors.indigo)
            ) {
                Text("Confirmar", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar", color = LiquidColors.textSecondary)
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreditCardEditorSheet(
    store: FinancialDataStore,
    existingCard: CreditCard? = null,
    onDismiss: () -> Unit
) {
    val accounts by store.accounts.collectAsState()
    var presetId by remember { mutableStateOf<String?>(existingCard?.bankPresetId ?: "nubank") }
    var name by remember { mutableStateOf(existingCard?.name ?: "") }
    var limitText by remember { mutableStateOf(if (existingCard != null) AppFormatters.currency(existingCard.cleanTotalLimit) else "") }
    var brand by remember { mutableStateOf(existingCard?.brand ?: CreditCardBrand.MASTERCARD) }
    var last4 by remember { mutableStateOf(existingCard?.lastFourDigits ?: "") }
    var closingDay by remember { mutableIntStateOf(existingCard?.cleanClosingDay ?: 25) }
    var bestPurchaseDay by remember { mutableIntStateOf(existingCard?.cleanBestPurchaseDay ?: CreditCardEngine.suggestedBestPurchaseDay(25)) }
    var bestDayCustomized by remember { mutableStateOf(existingCard != null) }
    var dueDay by remember { mutableIntStateOf(existingCard?.cleanDueDay ?: 5) }
    var payAccountId by remember { mutableStateOf(existingCard?.defaultPaymentAccountId) }
    var colorHex by remember { mutableStateOf(existingCard?.colorHex ?: "#820AD1") }

    val parsedLimit = AppFormatters.parseAmount(limitText) ?: 0.0
    val canSave = name.trim().isNotEmpty() && parsedLimit > 0.0

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xFF161B26)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss) { Text("Cancelar", color = LiquidColors.textSecondary) }
                Text(if (existingCard == null) "Novo Cartão" else "Editar Cartão", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                TextButton(
                    enabled = canSave,
                    onClick = {
                        if (existingCard != null) {
                            store.updateCreditCard(
                                existingCard.copy(
                                    name = name.trim(),
                                    totalLimit = parsedLimit,
                                    closingDay = closingDay,
                                    bestPurchaseDay = bestPurchaseDay,
                                    dueDay = dueDay,
                                    defaultPaymentAccountId = payAccountId,
                                    brand = brand,
                                    bankPresetId = presetId,
                                    colorHex = colorHex,
                                    lastFourDigits = last4
                                )
                            )
                        } else {
                            store.addCreditCard(
                                name = name.trim(),
                                totalLimit = parsedLimit,
                                closingDay = closingDay,
                                bestPurchaseDay = bestPurchaseDay,
                                dueDay = dueDay,
                                defaultPaymentAccountId = payAccountId,
                                brand = brand,
                                bankPresetId = presetId,
                                colorHex = colorHex,
                                lastFourDigits = last4
                            )
                        }
                        onDismiss()
                    }
                ) { Text("Salvar", color = if (canSave) LiquidColors.indigo else LiquidColors.textSecondary, fontWeight = FontWeight.Bold) }
            }

            SimpleDropdownSelector(
                label = "Banco Emissor (Opcional)",
                selectedLabel = BrazilianBanksCatalog.preset(presetId)?.name ?: "Personalizado",
                options = listOf<Pair<String?, String>>(null to "Personalizado") + BrazilianBanksCatalog.presets.map { it.id to it.name },
                onSelect = { chosen ->
                    presetId = chosen
                    BrazilianBanksCatalog.preset(chosen)?.let { colorHex = it.primaryHex }
                }
            )
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Nome do Cartão (ex: Cartão Principal)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = LiquidColors.textPrimary, unfocusedTextColor = LiquidColors.textPrimary)
            )
            BrlCurrencyTextField(valueText = limitText, onValueChange = { limitText = it }, label = "Limite Total", modifier = Modifier.fillMaxWidth())
            SimpleDropdownSelector(
                label = "Bandeira",
                selectedLabel = brand.rawValue,
                options = CreditCardBrand.entries.map { it to it.rawValue },
                onSelect = { brand = it }
            )
            OutlinedTextField(
                value = last4,
                onValueChange = { last4 = AppFormatters.formatDigitsOnly(it, 4) },
                label = { Text("Últimos 4 dígitos (opcional)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = LiquidColors.textPrimary, unfocusedTextColor = LiquidColors.textPrimary)
            )
            DayStepperRow("Fechamento: dia $closingDay", closingDay) { next ->
                closingDay = next
                if (!bestDayCustomized) bestPurchaseDay = CreditCardEngine.suggestedBestPurchaseDay(next)
            }
            DayStepperRow("Melhor dia de compra: dia $bestPurchaseDay", bestPurchaseDay) { next ->
                bestPurchaseDay = next
                bestDayCustomized = true
            }
            DayStepperRow("Vencimento: dia $dueDay", dueDay) { dueDay = it }

            SimpleDropdownSelector(
                label = "Conta para Pagamento",
                selectedLabel = accounts.firstOrNull { it.id == payAccountId }?.name ?: "Conta principal automática",
                options = listOf<Pair<UUID?, String>>(null to "Conta principal automática") + accounts.map { it.id to it.name },
                onSelect = { payAccountId = it }
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun DayStepperRow(label: String, value: Int, minVal: Int = 1, maxVal: Int = 31, onChange: (Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = LiquidColors.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { if (value > minVal) onChange(value - 1) }) { Text("-") }
            OutlinedButton(onClick = { if (value < maxVal) onChange(value + 1) }) { Text("+") }
        }
    }
}

@Composable
fun PayCreditCardInvoiceDialog(
    store: FinancialDataStore,
    card: CreditCard,
    summary: CreditCardInvoiceSummary,
    onDismiss: () -> Unit
) {
    val accounts by store.accounts.collectAsState()
    var accountId by remember { mutableStateOf(card.defaultPaymentAccountId ?: accounts.firstOrNull()?.id) }
    var amountText by remember { mutableStateOf(AppFormatters.currency(summary.totalAmount)) }
    val parsedAmount = AppFormatters.parseAmount(amountText) ?: summary.totalAmount

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF161B26),
        title = { Text("Pagar Fatura", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${card.name} • ${CreditCardEngine.shortInvoiceLabel(summary.year, summary.month)}", color = LiquidColors.indigo, fontWeight = FontWeight.Bold)
                Text("Vencimento: ${AppFormatters.shortDate(summary.dueDate, store.zone)}", color = LiquidColors.textSecondary, fontSize = 12.sp)
                SimpleDropdownSelector(
                    label = "Conta de Origem",
                    selectedLabel = accounts.firstOrNull { it.id == accountId }?.let { "${it.name} (${AppFormatters.compactCurrency(store.accountBalance(it.id))})" } ?: "Selecione",
                    options = accounts.map { it.id to "${it.name} (${AppFormatters.compactCurrency(store.accountBalance(it.id))})" },
                    onSelect = { accountId = it }
                )
                BrlCurrencyTextField(valueText = amountText, onValueChange = { amountText = it }, label = "Valor Pago", modifier = Modifier.fillMaxWidth())
                Text(
                    "O pagamento debita a conta bancária e restaura imediatamente o limite do cartão sem duplicar categorias.",
                    color = LiquidColors.textSecondary,
                    fontSize = 11.sp
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = accountId != null && parsedAmount > 0,
                onClick = {
                    accountId?.let { accId ->
                        store.payCreditCardInvoice(card.id, summary.year, summary.month, accId, parsedAmount)
                    }
                    onDismiss()
                }
            ) { Text("Confirmar", color = LiquidColors.emerald, fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar", color = LiquidColors.textSecondary) }
        }
    )
}
