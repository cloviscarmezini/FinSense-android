package br.com.finsense.android.ui.transactions

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.finsense.android.designsystem.*
import br.com.finsense.android.models.*
import br.com.finsense.android.services.*
import br.com.finsense.android.ui.financehub.CreditCardsManagerScreen
import br.com.finsense.android.ui.financehub.PayCreditCardInvoiceDialog
import br.com.finsense.android.ui.navigation.LiquidTopBar
import br.com.finsense.android.ui.navigation.MonthPickerDialog
import br.com.finsense.android.ui.navigation.PeriodNavigatorBar
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlin.math.abs

enum class TransactionFilterTab(val label: String) {
    ALL("Todos"),
    EXPENSES("Despesas"),
    INCOMES("Receitas"),
    PENDING("Pendentes")
}

enum class TransactionsViewMode(val label: String) {
    COMPETENCE("Competência"),
    CASH("Caixa / Conferência")
}

enum class ExtratoSortOrder(val rawValue: String, val title: String, val shortTitle: String) {
    DATE_DESCENDING("date_desc", "Data (Mais recentes)", "Mais recentes"),
    DATE_ASCENDING("date_asc", "Data (Mais antigas)", "Mais antigas"),
    AMOUNT_DESCENDING("amount_desc", "Maior valor", "Maior valor"),
    AMOUNT_ASCENDING("amount_asc", "Menor valor", "Menor valor"),
    NAME_ASCENDING("name_asc", "Nome (A–Z)", "Nome (A–Z)");

    companion object {
        fun fromRaw(raw: String?): ExtratoSortOrder = entries.firstOrNull { it.rawValue == raw } ?: DATE_DESCENDING
    }
}

private data class DayGroup(
    val date: LocalDate,
    val dateMillis: Long,
    val transactions: List<FinancialTransaction>,
    val netAmount: Double
)

private data class InvoiceCacheKey(val cardId: UUID, val yearMonthKey: Int)

private data class InvoicePaymentDialogContext(
    val card: CreditCard,
    val summary: CreditCardInvoiceSummary
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TransactionsListScreen(
    store: FinancialDataStore,
    syncService: CloudSyncService,
    authService: AuthService,
    isCurrentlyVisible: Boolean = true
) {
    val selectedMonth by store.selectedMonth.collectAsState()
    val profiles by store.profiles.collectAsState()
    val activeProfileId by store.activeProfileId.collectAsState()
    val transactions by store.transactions.collectAsState()
    val allAccounts by store.accounts.collectAsState()
    val accounts = remember(allAccounts, profiles, activeProfileId) { store.activeAccounts }
    val cards by store.creditCards.collectAsState()
    val invoices by store.creditCardInvoices.collectAsState()
    val categories by store.categories.collectAsState()
    val plans by store.amortizationPlans.collectAsState()
    val scenario by store.budgetProjectionScenario.collectAsState()
    val provisions by store.provisions.collectAsState()
    val quotas by store.categoryQuotas.collectAsState()

    var selectedFilter by remember { mutableStateOf(TransactionFilterTab.ALL) }
    var viewMode by remember { mutableStateOf(TransactionsViewMode.COMPETENCE) }
    var creditCardShortcut by remember { mutableStateOf<Pair<UUID, Int>?>(null) }
    var sortOrder by remember {
        mutableStateOf(ExtratoSortOrder.fromRaw(store.storage.getString("extrato_sort_order")))
    }

    // Filtros não persistentes: resetam ao sair da aba Extrato
    var selectedCategoryFilter by remember { mutableStateOf<UUID?>(null) }
    var selectedAccountFilter by remember { mutableStateOf<UUID?>(null) }
    var selectedCreditCardFilter by remember { mutableStateOf<UUID?>(null) }
    var onlyNeedsReviewFilter by remember { mutableStateOf(false) }

    var isFilterSheetPresented by remember { mutableStateOf(false) }
    var searchText by remember { mutableStateOf("") }
    var isSearchVisible by remember { mutableStateOf(false) }
    val searchFocusRequester = remember { FocusRequester() }

    var showMonthPicker by remember { mutableStateOf(false) }
    var showAddSheet by remember { mutableStateOf(false) }
    var editingTransaction by remember { mutableStateOf<FinancialTransaction?>(null) }
    var confirmingInstallmentPaymentTx by remember { mutableStateOf<FinancialTransaction?>(null) }
    var payingInvoiceContext by remember { mutableStateOf<InvoicePaymentDialogContext?>(null) }
    var transactionPendingPaymentToggle by remember { mutableStateOf<FinancialTransaction?>(null) }
    var transactionPendingDeletion by remember { mutableStateOf<FinancialTransaction?>(null) }

    var isBulkSelectionMode by remember { mutableStateOf(false) }
    var selectedTransactionIds by remember { mutableStateOf<Set<UUID>>(emptySet()) }
    var showBulkPaymentConfirmation by remember { mutableStateOf(false) }

    LaunchedEffect(isCurrentlyVisible) {
        if (!isCurrentlyVisible && !isFilterSheetPresented && !showAddSheet && !showMonthPicker &&
            editingTransaction == null && confirmingInstallmentPaymentTx == null && payingInvoiceContext == null
        ) {
            selectedCategoryFilter = null
            selectedAccountFilter = null
            selectedCreditCardFilter = null
            onlyNeedsReviewFilter = false
        }
    }

    LaunchedEffect(isSearchVisible) {
        if (isSearchVisible) {
            delay(60)
            runCatching { searchFocusRequester.requestFocus() }
        }
    }

    val activeFiltersCount = remember(selectedCategoryFilter, selectedAccountFilter, selectedCreditCardFilter, onlyNeedsReviewFilter) {
        var c = 0
        if (selectedCategoryFilter != null) c++
        if (selectedAccountFilter != null) c++
        if (selectedCreditCardFilter != null) c++
        if (onlyNeedsReviewFilter) c++
        c
    }

    val summary = remember(selectedMonth, transactions, accounts, cards, provisions, quotas, plans, scenario) {
        store.buildUnifiedFinancialKPISummary(selectedMonth, isAnnual = false)
    }

    val intraAnalysis = remember(selectedMonth, transactions, accounts, provisions, quotas, plans, scenario) {
        store.buildIntraMonthCashFlowAnalysis(selectedMonth)
    }

    val groupedDays = remember(
        selectedMonth, transactions, selectedFilter, viewMode, sortOrder,
        selectedCategoryFilter, selectedAccountFilter, selectedCreditCardFilter, onlyNeedsReviewFilter, searchText, scenario, plans
    ) {
        var list = store.transactionsForMonth(selectedMonth).filter { store.isTransactionVisibleInCurrentScenario(it) }
        list = when (selectedFilter) {
            TransactionFilterTab.ALL -> list
            TransactionFilterTab.EXPENSES -> list.filter { it.type == TransactionType.EXPENSE }
            TransactionFilterTab.INCOMES -> list.filter { it.type == TransactionType.INCOME }
            TransactionFilterTab.PENDING -> list.filter { !it.isPaid }
        }
        if (viewMode == TransactionsViewMode.CASH) {
            list = list.filter { !it.isCreditCardExpense }
        }
        selectedCategoryFilter?.let { catId -> list = list.filter { it.categoryId == catId } }
        selectedAccountFilter?.let { accId -> list = list.filter { it.accountId == accId } }
        selectedCreditCardFilter?.let { cardId -> list = list.filter { it.creditCardId == cardId } }
        if (onlyNeedsReviewFilter) {
            list = list.filter { it.needsReview == true }
        }
        if (searchText.isNotBlank()) {
            val q = searchText.trim().lowercase()
            list = list.filter { tx ->
                tx.name.lowercase().contains(q) ||
                    tx.details.lowercase().contains(q) ||
                    (store.creditCard(tx.creditCardId)?.name?.lowercase()?.contains(q) == true) ||
                    String.format("%.2f", tx.cleanAmount).contains(q)
            }
        }
        val byDay = list.groupBy { store.localDate(it.date) }
        val sortedDates = if (sortOrder == ExtratoSortOrder.DATE_ASCENDING) {
            byDay.keys.sorted()
        } else {
            byDay.keys.sortedDescending()
        }
        sortedDates.map { ld ->
            val items = byDay[ld].orEmpty()
            val sortedItems = when (sortOrder) {
                ExtratoSortOrder.DATE_DESCENDING -> items.sortedByDescending { it.date }
                ExtratoSortOrder.DATE_ASCENDING -> items.sortedBy { it.date }
                ExtratoSortOrder.AMOUNT_DESCENDING -> items.sortedByDescending { store.effectiveTransactionAmount(it) }
                ExtratoSortOrder.AMOUNT_ASCENDING -> items.sortedBy { store.effectiveTransactionAmount(it) }
                ExtratoSortOrder.NAME_ASCENDING -> items.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            }
            val dayNet = sortedItems.sumOf { store.effectiveSignedTransactionAmount(it) }
            val repMillis = sortedItems.firstOrNull()?.date ?: ld.atTime(12, 0).atZone(store.zone).toInstant().toEpochMilli()
            DayGroup(ld, repMillis, sortedItems, dayNet)
        }
    }

    val invoiceStatusMap = remember(groupedDays, cards, invoices) {
        val map = mutableMapOf<InvoiceCacheKey, CreditCardInvoiceStatus>()
        val refNow = store.effectiveCurrentDateMillis
        for (group in groupedDays) {
            for (tx in group.transactions) {
                if (!tx.isCreditCardExpense) continue
                val cardId = tx.creditCardId ?: continue
                val ym = tx.creditCardInvoiceYearMonthKey ?: continue
                val key = InvoiceCacheKey(cardId, ym)
                if (map.containsKey(key)) continue
                val card = store.creditCard(cardId) ?: continue
                val isPaid = invoices.firstOrNull { it.creditCardId == cardId && it.yearMonthKey == ym }?.isPaid ?: false
                val (y, m) = CreditCardEngine.yearMonthComponents(ym)
                map[key] = CreditCardEngine.invoiceStatus(isPaid, y, m, card, refNow, store.zone)
            }
        }
        map
    }

    val pendingVisible = remember(groupedDays, scenario, plans) {
        groupedDays.flatMap { it.transactions }.filter {
            !it.isPaid && !it.isCreditCardExpense && store.transactionProjectionStatus(it) != ProjectedInstallmentStatus.SHADOWED
        }
    }
    val selectedPending = remember(pendingVisible, selectedTransactionIds) {
        pendingVisible.filter { it.id in selectedTransactionIds }
    }
    val selectedPendingTotal = remember(selectedPending) {
        selectedPending.sumOf { store.effectiveTransactionAmount(it) }
    }

    val shortcut = creditCardShortcut
    if (shortcut != null) {
        CreditCardsManagerScreen(
            store = store,
            initialCardId = shortcut.first,
            initialInvoiceKey = shortcut.second,
            onBack = { creditCardShortcut = null }
        )
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(LiquidColors.background(true))
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Cabeçalho fixo enxuto sem animação de ocultar/mostrar
            LiquidTopBar(
                title = "Extrato",
                store = store,
                syncService = syncService,
                authService = authService,
                trailingIcon = Icons.Rounded.Add,
                onTrailingClick = { showAddSheet = true }
            )

            PeriodNavigatorBar(
                title = AppFormatters.monthYear(selectedMonth),
                onPrevious = { store.changeMonth(-1) },
                onNext = { store.changeMonth(1) },
                onSelectPeriod = { showMonthPicker = true }
            )

            Spacer(Modifier.height(6.dp))

            if (isBulkSelectionMode) {
                BulkSelectionHeaderBar(
                    visiblePending = pendingVisible,
                    selectedIds = selectedTransactionIds,
                    selectedCount = selectedPending.size,
                    onToggleSelectAll = {
                        val pendingIds = pendingVisible.map { it.id }.toSet()
                        selectedTransactionIds = if (pendingIds.isNotEmpty() && selectedTransactionIds.containsAll(pendingIds)) {
                            selectedTransactionIds - pendingIds
                        } else {
                            selectedTransactionIds + pendingIds
                        }
                    },
                    onCancel = {
                        isBulkSelectionMode = false
                        selectedTransactionIds = emptySet()
                    }
                )
                Spacer(Modifier.height(6.dp))
            }

            if (isSearchVisible || searchText.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(LiquidColors.cardFill(true))
                        .border(0.8.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = LiquidColors.textSecondary, modifier = Modifier.size(18.dp))
                    TextField(
                        value = searchText,
                        onValueChange = { searchText = it },
                        placeholder = { Text("Buscar por nome, conta ou valor...", fontSize = 13.5.sp, color = LiquidColors.textSecondary) },
                        singleLine = true,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            focusedTextColor = LiquidColors.textPrimary,
                            unfocusedTextColor = LiquidColors.textPrimary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(searchFocusRequester)
                    )
                    if (searchText.isNotEmpty()) {
                        IconButton(onClick = { searchText = "" }) {
                            Icon(Icons.Rounded.Cancel, contentDescription = "Limpar busca", tint = LiquidColors.textSecondary, modifier = Modifier.size(18.dp))
                        }
                    } else if (isSearchVisible) {
                        TextButton(onClick = { isSearchVisible = false }) {
                            Text("Cancelar", color = LiquidColors.primaryBlue, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
            }

            // Lista Única Nativa: Resumo + Alerta + Controles + Transações por dia
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    top = 4.dp,
                    bottom = if (isBulkSelectionMode) 96.dp else 28.dp
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Card Unificado de Resumo do Filtro
                item(key = "summary_card") {
                    UnifiedExtratoSummaryCard(summary = summary, selectedFilter = selectedFilter)
                }

                // Banner Vale Intramês (2 Níveis)
                if (intraAnalysis.alertLevel != IntraMonthAlertLevel.NONE && !store.isMonthPriorToCurrent(selectedMonth)) {
                    item(key = "intramonth_banner") {
                        IntraMonthAlertBanner(analysis = intraAnalysis)
                    }
                }

                // Controles Integrados (Segmented Tipo + Ordenar + Filtros + Buscar)
                item(key = "extrato_controls") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            TransactionFilterTab.entries.forEachIndexed { idx, tab ->
                                SegmentedButton(
                                    selected = selectedFilter == tab,
                                    onClick = { selectedFilter = tab },
                                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = TransactionFilterTab.entries.size)
                                ) {
                                    Text(tab.label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }

                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            TransactionsViewMode.entries.forEachIndexed { idx, mode ->
                                SegmentedButton(
                                    selected = viewMode == mode,
                                    onClick = { viewMode = mode },
                                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = TransactionsViewMode.entries.size)
                                ) {
                                    Text(mode.label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }

                        ExtratoUtilityControlsRow(
                            sortOrder = sortOrder,
                            onSelectSort = { chosen ->
                                sortOrder = chosen
                                store.storage.putString("extrato_sort_order", chosen.rawValue)
                            },
                            activeFiltersCount = activeFiltersCount,
                            onOpenFilters = { isFilterSheetPresented = true },
                            isSearchActive = isSearchVisible || searchText.isNotEmpty(),
                            onToggleSearch = {
                                if (isSearchVisible || searchText.isNotEmpty()) {
                                    searchText = ""
                                    isSearchVisible = false
                                } else {
                                    isSearchVisible = true
                                }
                            }
                        )

                        if (store.activeCreditCards.isNotEmpty()) {
                            InvoiceStatusStrip(
                                store = store,
                                selectedMonthMillis = selectedMonth,
                                onSelectInvoice = { cardId, ymKey ->
                                    creditCardShortcut = cardId to ymKey
                                }
                            )
                        }
                    }
                }

                if (groupedDays.isEmpty()) {
                    item(key = "empty_state") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 44.dp, bottom = 64.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Rounded.Inbox, contentDescription = null, tint = LiquidColors.textSecondary.copy(alpha = 0.4f), modifier = Modifier.size(44.dp))
                            Text("Nenhuma transação encontrada", color = LiquidColors.textSecondary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                } else {
                    groupedDays.forEach { group ->
                        item(key = "hdr_${group.date}") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp, start = 4.dp, end = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = AppFormatters.dayGroupHeader(group.dateMillis, store.zone),
                                    color = LiquidColors.textSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = AppFormatters.currency(group.netAmount),
                                    color = if (group.netAmount >= 0) LiquidColors.emerald else LiquidColors.textSecondary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }

                        items(group.transactions, key = { it.id }) { tx ->
                            val cachedInvStatus = if (tx.isCreditCardExpense && tx.creditCardId != null && tx.creditCardInvoiceYearMonthKey != null) {
                                invoiceStatusMap[InvoiceCacheKey(tx.creditCardId, tx.creditCardInvoiceYearMonthKey)]
                            } else null

                            SwipeableTransactionItem(
                                transaction = tx,
                                store = store,
                                intraMonthAnalysis = intraAnalysis,
                                precomputedInvoiceStatus = cachedInvStatus,
                                isBulkSelectionMode = isBulkSelectionMode,
                                isSelected = tx.id in selectedTransactionIds,
                                onTap = {
                                    if (isBulkSelectionMode) {
                                        val eligible = !tx.isPaid && !tx.isCreditCardExpense &&
                                            store.transactionProjectionStatus(tx) != ProjectedInstallmentStatus.SHADOWED
                                        if (eligible) {
                                            selectedTransactionIds = if (tx.id in selectedTransactionIds) {
                                                selectedTransactionIds - tx.id
                                            } else {
                                                selectedTransactionIds + tx.id
                                            }
                                        }
                                    } else {
                                        editingTransaction = tx
                                    }
                                },
                                onLongPress = {
                                    isBulkSelectionMode = true
                                    if (!tx.isPaid && !tx.isCreditCardExpense &&
                                        store.transactionProjectionStatus(tx) != ProjectedInstallmentStatus.SHADOWED
                                    ) {
                                        selectedTransactionIds = selectedTransactionIds + tx.id
                                    }
                                },
                                onTogglePaid = {
                                    if (tx.isCardInvoicePayment && !tx.isPaid && tx.creditCardId != null) {
                                        val card = store.creditCard(tx.creditCardId)
                                        if (card != null) {
                                            val ld = store.localDate(tx.date)
                                            val ymKey = tx.creditCardInvoiceYearMonthKey ?: (ld.year * 100 + ld.monthValue)
                                            val (y, m) = CreditCardEngine.yearMonthComponents(ymKey)
                                            val invSum = store.invoiceSummary(card.id, y, m)
                                            if (invSum != null) {
                                                payingInvoiceContext = InvoicePaymentDialogContext(card, invSum)
                                                return@SwipeableTransactionItem
                                            }
                                        }
                                    }
                                    if (!tx.isPaid && store.installmentCorrectionBreakdown(tx) != null) {
                                        confirmingInstallmentPaymentTx = tx
                                    } else {
                                        transactionPendingPaymentToggle = tx
                                    }
                                },
                                onRequestDelete = { transactionPendingDeletion = tx },
                                onTapCardBadge = { cardId, ymKey -> creditCardShortcut = cardId to ymKey }
                            )
                        }
                    }
                }
            }
        }

        // Barra Flutuante de Pagamento em Massa
        if (isBulkSelectionMode) {
            BulkSelectionBottomBar(
                selectedCount = selectedPending.size,
                totalAmount = selectedPendingTotal,
                onConfirmClick = { showBulkPaymentConfirmation = true },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            )
        }
    }

    if (showMonthPicker) {
        MonthPickerDialog(
            selectedMillis = selectedMonth,
            onSelectMonthMillis = { store.setSelectedMonth(it) },
            onDismiss = { showMonthPicker = false }
        )
    }

    if (showAddSheet) {
        TransactionDetailSheet(store = store, onDismiss = { showAddSheet = false })
    }

    editingTransaction?.let { tx ->
        TransactionDetailSheet(
            store = store,
            editingTransaction = tx,
            onDismiss = { editingTransaction = null }
        )
    }

    if (isFilterSheetPresented) {
        ExtratoFiltersSheet(
            store = store,
            selectedCategoryId = selectedCategoryFilter,
            selectedAccountId = selectedAccountFilter,
            selectedCreditCardId = selectedCreditCardFilter,
            onlyNeedsReview = onlyNeedsReviewFilter,
            onApply = { cat, acc, card, review ->
                selectedCategoryFilter = cat
                selectedAccountFilter = acc
                selectedCreditCardFilter = card
                onlyNeedsReviewFilter = review
                isFilterSheetPresented = false
            },
            onDismiss = { isFilterSheetPresented = false }
        )
    }

    confirmingInstallmentPaymentTx?.let { tx ->
        ConfirmInstallmentPaymentDialog(
            store = store,
            transaction = tx,
            onDismiss = { confirmingInstallmentPaymentTx = null }
        )
    }

    payingInvoiceContext?.let { ctx ->
        PayCreditCardInvoiceDialog(
            store = store,
            card = ctx.card,
            summary = ctx.summary,
            onDismiss = { payingInvoiceContext = null }
        )
    }

    transactionPendingPaymentToggle?.let { tx ->
        val title = if (tx.isPaid) {
            if (tx.type == TransactionType.EXPENSE) "Desfazer Pagamento?" else "Desfazer Recebimento?"
        } else {
            if (tx.type == TransactionType.EXPENSE) "Confirmar Pagamento?" else "Confirmar Recebimento?"
        }
        val base = "\"${tx.name}\" • ${AppFormatters.currency(store.effectiveTransactionAmount(tx))} • ${AppFormatters.shortDate(tx.date, store.zone)}"
        val msg = when {
            tx.isPaid -> "$base\n\nA transação voltará a ficar como ${if (tx.type == TransactionType.EXPENSE) "não paga" else "não recebida"}."
            store.isDateInFuture(tx.date) -> "$base\n\nEsta transação está agendada para o futuro. Ao confirmar, ela será marcada como ${if (tx.type == TransactionType.EXPENSE) "paga" else "recebida"} e movida para a data de hoje (${AppFormatters.shortDate(System.currentTimeMillis(), store.zone)})."
            else -> "$base\n\nDeseja marcar como ${if (tx.type == TransactionType.EXPENSE) "paga" else "recebida"}?"
        }
        AlertDialog(
            onDismissRequest = { transactionPendingPaymentToggle = null },
            containerColor = Color(0xFF161B26),
            title = { Text(title, color = LiquidColors.textPrimary) },
            text = { Text(msg, color = LiquidColors.textSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    store.toggleTransactionPaid(tx.id)
                    transactionPendingPaymentToggle = null
                }) {
                    Text(
                        if (tx.isPaid) "Desfazer" else if (tx.type == TransactionType.EXPENSE) "Confirmar Pagamento" else "Confirmar Recebimento",
                        color = LiquidColors.emerald,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { transactionPendingPaymentToggle = null }) {
                    Text("Cancelar", color = LiquidColors.textSecondary)
                }
            }
        )
    }

    if (showBulkPaymentConfirmation) {
        val count = selectedPending.size
        val hasExp = selectedPending.any { it.type == TransactionType.EXPENSE }
        val hasInc = selectedPending.any { it.type == TransactionType.INCOME }
        val title = when {
            hasExp && !hasInc -> "Confirmar Pagamento em Massa?"
            hasInc && !hasExp -> "Confirmar Recebimento em Massa?"
            else -> "Confirmar Liquidação em Massa?"
        }
        AlertDialog(
            onDismissRequest = { showBulkPaymentConfirmation = false },
            containerColor = Color(0xFF161B26),
            title = { Text(title, color = LiquidColors.textPrimary) },
            text = {
                Text(
                    "$count transação(ões) pendente(s) selecionada(s) • Total: ${AppFormatters.currency(selectedPendingTotal)}. Deseja confirmar?",
                    color = LiquidColors.textSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    store.markTransactionsPaid(selectedTransactionIds.toList())
                    isBulkSelectionMode = false
                    selectedTransactionIds = emptySet()
                    showBulkPaymentConfirmation = false
                }) {
                    Text("Confirmar ($count)", color = LiquidColors.emerald, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showBulkPaymentConfirmation = false }) {
                    Text("Cancelar", color = LiquidColors.textSecondary)
                }
            }
        )
    }

    transactionPendingDeletion?.let { tx ->
        AlertDialog(
            onDismissRequest = { transactionPendingDeletion = null },
            containerColor = Color(0xFF161B26),
            title = { Text("Excluir Transação?", color = LiquidColors.textPrimary) },
            text = {
                Text(
                    "\"${tx.name}\" • ${AppFormatters.currency(store.effectiveTransactionAmount(tx))} • ${AppFormatters.shortDate(tx.date, store.zone)}\n\nDeseja realmente excluir esta transação?",
                    color = LiquidColors.textSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    selectedTransactionIds = selectedTransactionIds - tx.id
                    store.deleteTransaction(tx.id)
                    transactionPendingDeletion = null
                }) {
                    Text("Excluir", color = LiquidColors.crimson, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { transactionPendingDeletion = null }) {
                    Text("Cancelar", color = LiquidColors.textSecondary)
                }
            }
        )
    }
}

@Composable
private fun UnifiedExtratoSummaryCard(
    summary: UnifiedFinancialKPISummary,
    selectedFilter: TransactionFilterTab
) {
    val (lTitle, lAmt, lColor, lIcon, rTitle, rAmt, rColor, rIcon) = when (selectedFilter) {
        TransactionFilterTab.ALL -> Octet(
            "Saldo em contas", summary.currentAccountBalanceNow, LiquidColors.primaryBlue, Icons.Rounded.AccountBalance,
            if (summary.isPast) "Resultado fechado" else "Balanço do mês", summary.transactionsNetBalance,
            if (summary.transactionsNetBalance >= 0) LiquidColors.emerald else LiquidColors.crimson, Icons.Rounded.TrendingUp
        )
        TransactionFilterTab.EXPENSES -> Octet(
            "Total pago", summary.paidExpense, LiquidColors.crimson, Icons.Rounded.CreditCard,
            "Total pendente", summary.pendingExpense, if (summary.pendingExpense > 0) LiquidColors.crimson else LiquidColors.emerald, Icons.Rounded.Schedule
        )
        TransactionFilterTab.INCOMES -> Octet(
            "Total de receitas", summary.projectedIncome, LiquidColors.emerald, Icons.Rounded.ArrowCircleDown,
            "Total recebido", summary.receivedIncome, Color(0xFF059669), Icons.Rounded.CheckCircle
        )
        TransactionFilterTab.PENDING -> Octet(
            "Despesas pendentes", summary.pendingExpense, LiquidColors.crimson, Icons.Rounded.Error,
            "Receitas pendentes", summary.pendingIncome, LiquidColors.emerald, Icons.Rounded.HourglassBottom
        )
    }

    LiquidGlassCard(cornerRadius = 16.dp, padding = 12.dp) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SummaryMetricColumn(lTitle, lAmt, lColor, lIcon, Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(32.dp)
                    .background(Color.White.copy(alpha = 0.12f))
            )
            SummaryMetricColumn(rTitle, rAmt, rColor, rIcon, Modifier.weight(1f))
        }
    }
}

private data class Octet<A, B, C, D, E, F, G, H>(
    val a: A, val b: B, val c: C, val d: D, val e: E, val f: F, val g: G, val h: H
)

@Composable
private fun SummaryMetricColumn(
    title: String,
    amount: Double,
    color: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(12.dp))
            Text(title, color = LiquidColors.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(
            text = AppFormatters.currency(amount),
            color = LiquidColors.textPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun IntraMonthAlertBanner(analysis: IntraMonthCashFlowAnalysis) {
    val isConfirmed = analysis.alertLevel == IntraMonthAlertLevel.CONFIRMED_DEFICIT
    val accent = if (isConfirmed) LiquidColors.crimson else LiquidColors.amber
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(accent.copy(alpha = 0.10f))
            .border(0.9.dp, accent.copy(alpha = 0.32f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = if (isConfirmed) Icons.Rounded.Warning else Icons.Rounded.Error,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(16.dp)
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = when {
                    isConfirmed && analysis.isTemporaryTrough -> "Vale de caixa intramês"
                    isConfirmed -> "Falta de caixa confirmada"
                    else -> "Possibilidade de caixa negativo"
                },
                color = accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = analysis.alertSummaryText ?: "Faltará saldo no período",
                color = LiquidColors.textSecondary,
                fontSize = 10.5.sp
            )
        }
        IntraMonthSparkline(
            analysis = analysis,
            modifier = Modifier
                .width(84.dp)
                .height(22.dp)
        )
    }
}

@Composable
private fun ExtratoUtilityControlsRow(
    sortOrder: ExtratoSortOrder,
    onSelectSort: (ExtratoSortOrder) -> Unit,
    activeFiltersCount: Int,
    onOpenFilters: () -> Unit,
    isSearchActive: Boolean,
    onToggleSearch: () -> Unit
) {
    var sortMenuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .background(LiquidColors.cardFill(true))
                    .border(0.8.dp, Color.White.copy(alpha = 0.2f), CircleShape)
                    .clickable { sortMenuExpanded = true }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(Icons.Rounded.SwapVert, contentDescription = null, tint = LiquidColors.textPrimary, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(5.dp))
                Text(
                    text = "Ordenar: ${sortOrder.shortTitle}",
                    color = LiquidColors.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.width(3.dp))
                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = LiquidColors.textPrimary, modifier = Modifier.size(14.dp))
            }
            DropdownMenu(
                expanded = sortMenuExpanded,
                onDismissRequest = { sortMenuExpanded = false }
            ) {
                ExtratoSortOrder.entries.forEach { order ->
                    DropdownMenuItem(
                        text = { Text(order.title) },
                        trailingIcon = {
                            if (sortOrder == order) Icon(Icons.Rounded.Check, contentDescription = null)
                        },
                        onClick = {
                            onSelectSort(order)
                            sortMenuExpanded = false
                        }
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(if (activeFiltersCount > 0) LiquidColors.primaryBlue else LiquidColors.cardFill(true))
                .border(0.8.dp, if (activeFiltersCount > 0) Color.Transparent else Color.White.copy(alpha = 0.2f), CircleShape)
                .clickable(onClick = onOpenFilters)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                Icons.Rounded.FilterList,
                contentDescription = null,
                tint = if (activeFiltersCount > 0) Color.White else LiquidColors.textPrimary,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = if (activeFiltersCount > 0) "Filtros ($activeFiltersCount)" else "Filtros",
                color = if (activeFiltersCount > 0) Color.White else LiquidColors.textPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(if (isSearchActive) LiquidColors.primaryBlue else LiquidColors.cardFill(true))
                .border(0.8.dp, if (isSearchActive) Color.Transparent else Color.White.copy(alpha = 0.2f), CircleShape)
                .clickable(onClick = onToggleSearch),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Rounded.Search,
                contentDescription = "Buscar transações",
                tint = if (isSearchActive) Color.White else LiquidColors.textPrimary,
                modifier = Modifier.size(17.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeableTransactionItem(
    transaction: FinancialTransaction,
    store: FinancialDataStore,
    intraMonthAnalysis: IntraMonthCashFlowAnalysis?,
    precomputedInvoiceStatus: CreditCardInvoiceStatus?,
    isBulkSelectionMode: Boolean,
    isSelected: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onTogglePaid: () -> Unit,
    onRequestDelete: () -> Unit,
    onTapCardBadge: ((UUID, Int) -> Unit)? = null
) {
    if (isBulkSelectionMode) {
        TransactionRowCard(
            transaction = transaction,
            store = store,
            intraMonthAnalysis = intraMonthAnalysis,
            precomputedInvoiceStatus = precomputedInvoiceStatus,
            isBulkSelectionMode = true,
            isSelected = isSelected,
            onTap = onTap,
            onLongPress = onLongPress,
            onTogglePaid = onTogglePaid,
            onTapCardBadge = onTapCardBadge
        )
    } else {
        val dismissState = rememberSwipeToDismissBoxState(
            confirmValueChange = { value ->
                if (value == SwipeToDismissBoxValue.EndToStart) {
                    onRequestDelete()
                }
                false // Não descarta o card antes da confirmação do usuário
            }
        )
        SwipeToDismissBox(
            state = dismissState,
            enableDismissFromStartToEnd = false,
            backgroundContent = {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(16.dp))
                        .background(LiquidColors.crimson.copy(alpha = 0.85f))
                        .padding(horizontal = 20.dp),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Excluir", tint = Color.White)
                        Text("Excluir", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
            }
        ) {
            TransactionRowCard(
                transaction = transaction,
                store = store,
                intraMonthAnalysis = intraMonthAnalysis,
                precomputedInvoiceStatus = precomputedInvoiceStatus,
                isBulkSelectionMode = false,
                isSelected = false,
                onTap = onTap,
                onLongPress = onLongPress,
                onTogglePaid = onTogglePaid,
                onTapCardBadge = onTapCardBadge
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun TransactionRowCard(
    transaction: FinancialTransaction,
    store: FinancialDataStore,
    intraMonthAnalysis: IntraMonthCashFlowAnalysis?,
    precomputedInvoiceStatus: CreditCardInvoiceStatus?,
    isBulkSelectionMode: Boolean,
    isSelected: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    onTogglePaid: () -> Unit,
    onTapCardBadge: ((UUID, Int) -> Unit)? = null
) {
    val cat = store.category(transaction.categoryId)
    val acc = store.account(transaction.accountId)
    val card = store.creditCard(transaction.creditCardId)
    val projStatus = store.transactionProjectionStatus(transaction)
    val isFullPayoff = store.isPlannedAmortizationFullPayoff(transaction)
    val effectiveAmount = store.effectiveTransactionAmount(transaction)
    val isShadowed = projStatus == ProjectedInstallmentStatus.SHADOWED
    val correctionBreakdown = store.installmentCorrectionBreakdown(transaction)
    val isEligibleForBulk = !transaction.isPaid && !isShadowed && !transaction.isCreditCardExpense
    val isCutoff = intraMonthAnalysis?.cutoffTransactionIds?.contains(transaction.id) == true
    val isDeepening = intraMonthAnalysis?.deepeningDeficitTransactionIds?.contains(transaction.id) == true
    val isRecovery = intraMonthAnalysis?.recoveryTransactionIds?.contains(transaction.id) == true
    val isInDeficitZone = intraMonthAnalysis?.deficitZoneTransactionIds?.contains(transaction.id) == true
    val runningBalance = intraMonthAnalysis?.runningBalanceByTransactionId?.get(transaction.id)

    val borderOverride = when {
        isBulkSelectionMode && isSelected -> LiquidColors.emerald.copy(alpha = 0.85f)
        isInDeficitZone -> LiquidColors.crimson.copy(alpha = 0.55f)
        isFullPayoff -> LiquidColors.emerald.copy(alpha = 0.55f)
        else -> null
    }

    LiquidGlassCard(
        cornerRadius = 16.dp,
        padding = 12.dp,
        borderColor = borderOverride,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF141923))
            .alpha(if (isBulkSelectionMode && !isEligibleForBulk) 0.55f else 1f)
            .combinedClickable(
                onClick = onTap,
                onLongClick = onLongPress
            )
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (isCutoff) {
                IntraBannerChip(Icons.Rounded.ContentCut, "LINHA DE CORTE — Saldo fica negativo aqui", LiquidColors.crimson)
            } else if (isDeepening) {
                IntraBannerChip(Icons.Rounded.Warning, "CAIXA NEGATIVO — Agrava o déficit", LiquidColors.crimson)
            } else if (isRecovery) {
                IntraBannerChip(Icons.Rounded.TrendingUp, "CAIXA NORMALIZADO", LiquidColors.emerald)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isBulkSelectionMode) {
                    Icon(
                        imageVector = when {
                            isEligibleForBulk && isSelected -> Icons.Rounded.CheckCircle
                            isEligibleForBulk -> Icons.Rounded.RadioButtonUnchecked
                            transaction.isPaid -> Icons.Rounded.CheckCircle
                            else -> Icons.Rounded.RemoveCircleOutline
                        },
                        contentDescription = null,
                        tint = when {
                            isEligibleForBulk && isSelected -> LiquidColors.emerald
                            isEligibleForBulk -> LiquidColors.textSecondary.copy(alpha = 0.7f)
                            else -> LiquidColors.textSecondary.copy(alpha = 0.35f)
                        },
                        modifier = Modifier.size(22.dp)
                    )
                }

                val catColor = if (isFullPayoff) LiquidColors.emerald else colorFromHex(cat?.colorHex ?: "#3B82F6")
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(catColor.copy(alpha = 0.18f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isFullPayoff) Icons.Rounded.CheckCircle else SymbolIconMapper.resolve(cat?.iconSymbol),
                        contentDescription = null,
                        tint = catColor,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = transaction.name,
                        color = when {
                            isShadowed -> LiquidColors.textSecondary
                            isFullPayoff -> LiquidColors.emerald
                            else -> LiquidColors.textPrimary
                        },
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        textDecoration = if (isShadowed) TextDecoration.LineThrough else null,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (acc != null) {
                        Text(acc.name, color = LiquidColors.textSecondary, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else if (card != null && transaction.isCreditCardExpense) {
                        Text("💳 ${card.name}", color = colorFromHex(card.colorHex), fontSize = 11.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = AppFormatters.currency(effectiveAmount),
                        color = when {
                            isShadowed || isFullPayoff || transaction.type == TransactionType.INCOME -> LiquidColors.emerald
                            else -> LiquidColors.textPrimary
                        },
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1
                    )

                    if (isShadowed) {
                        Text(
                            text = AppFormatters.currency(transaction.cleanAmount),
                            color = LiquidColors.textSecondary,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            textDecoration = TextDecoration.LineThrough
                        )
                    } else if (transaction.isCreditCardExpense) {
                        val invComps: Pair<Int, Int>? = when {
                            transaction.creditCardInvoiceYearMonthKey != null ->
                                CreditCardEngine.yearMonthComponents(transaction.creditCardInvoiceYearMonthKey)
                            transaction.creditCardId != null && card != null -> {
                                val alloc = CreditCardEngine.allocateInvoice(transaction.date, card, store.zone)
                                alloc.year to alloc.month
                            }
                            else -> null
                        }
                        val invStatus = precomputedInvoiceStatus ?: invComps?.let { (y, m) ->
                            transaction.creditCardId?.let { cid -> store.invoiceSummary(cid, y, m)?.status }
                        } ?: CreditCardInvoiceStatus.OPEN
                        val shortLabel = invComps?.let { (y, m) -> CreditCardEngine.shortInvoiceLabel(y, m) } ?: ""
                        val badgeText = when (invStatus) {
                            CreditCardInvoiceStatus.OPEN -> if (shortLabel.isEmpty()) "Fatura · Aberta" else "Fatura $shortLabel · Aberta"
                            CreditCardInvoiceStatus.CLOSED -> if (shortLabel.isEmpty()) "Fatura · Fechada" else "Fatura $shortLabel · Fechada"
                            CreditCardInvoiceStatus.PAID -> if (shortLabel.isEmpty()) "Fatura · Paga ✓" else "Fatura $shortLabel · Paga ✓"
                        }
                        val stColor = when (invStatus) {
                            CreditCardInvoiceStatus.OPEN -> Color(0xFF94A3B8)
                            CreditCardInvoiceStatus.CLOSED -> Color(0xFFF59E0B)
                            CreditCardInvoiceStatus.PAID -> Color(0xFF10B981)
                        }
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(stColor.copy(alpha = if (invStatus == CreditCardInvoiceStatus.OPEN) 0.10f else 0.13f))
                                .border(0.75.dp, stColor.copy(alpha = if (invStatus == CreditCardInvoiceStatus.OPEN) 0.22f else 0.30f), CircleShape)
                                .clickable {
                                    if (transaction.creditCardId != null && invComps != null) {
                                        onTapCardBadge?.invoke(transaction.creditCardId, invComps.first * 100 + invComps.second)
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 3.5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = when (invStatus) {
                                    CreditCardInvoiceStatus.PAID -> Icons.Rounded.CheckCircle
                                    CreditCardInvoiceStatus.CLOSED -> Icons.Rounded.ErrorOutline
                                    CreditCardInvoiceStatus.OPEN -> Icons.Rounded.CreditCard
                                },
                                contentDescription = null,
                                tint = stColor,
                                modifier = Modifier.size(11.dp)
                            )
                            Text(badgeText, color = stColor, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                        }
                    } else if (!isBulkSelectionMode) {
                        val isPaid = transaction.isPaid
                        val isInvPay = transaction.isCardInvoicePayment
                        val label = when {
                            isPaid && transaction.type == TransactionType.EXPENSE -> "Pago"
                            isPaid -> "Recebido"
                            isInvPay -> "Pagar Fatura"
                            transaction.type == TransactionType.EXPENSE -> "Pagar"
                            else -> "Receber"
                        }
                        val bg = when {
                            isPaid -> LiquidColors.emerald.copy(alpha = 0.16f)
                            isInvPay -> LiquidColors.indigo
                            transaction.type == TransactionType.EXPENSE -> LiquidColors.primaryBlue
                            else -> LiquidColors.emerald
                        }
                        val fg = if (isPaid) LiquidColors.emerald else Color.White
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(bg)
                                .clickable(onClick = onTogglePaid)
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = if (isPaid) Icons.Rounded.CheckCircle else if (transaction.type == TransactionType.EXPENSE) Icons.Rounded.CreditCard else Icons.Rounded.ArrowCircleDown,
                                contentDescription = null,
                                tint = fg,
                                modifier = Modifier.size(11.dp)
                            )
                            Text(label, color = fg, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    if (runningBalance != null) {
                        Text(
                            text = "Saldo: ${AppFormatters.currency(runningBalance)}",
                            color = if (runningBalance < -0.005) LiquidColors.crimson else LiquidColors.textSecondary,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }

            // Badges em FlowRow (sem esmagar textos)
            val badgeList = buildList<Pair<String, Color>> {
                if (transaction.isCreditCardExpense && transaction.creditCardInvoiceYearMonthKey != null) {
                    val (y, m) = CreditCardEngine.yearMonthComponents(transaction.creditCardInvoiceYearMonthKey)
                    add("Fatura ${CreditCardEngine.shortInvoiceLabel(y, m)}" to LiquidColors.indigo)
                } else if (transaction.isCardInvoicePayment) {
                    add("Pagamento de Fatura" to LiquidColors.indigo)
                }
                transaction.installmentBadge?.let { add(it to LiquidColors.textSecondary) }
                when {
                    isFullPayoff -> add("Liquidação Planejada (Quitação Total)" to LiquidColors.emerald)
                    projStatus == ProjectedInstallmentStatus.PENDING_AMORTIZATION -> add("Amortização Planejada" to LiquidColors.purple)
                    isShadowed -> add("Suprimida pelo Plano (R$ 0,00)" to LiquidColors.emerald)
                    transaction.needsReview == true -> add("Revisar" to LiquidColors.indigo)
                    !transaction.isPaid -> add("Pendente" to LiquidColors.amber)
                }
            }
            if (badgeList.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    badgeList.forEach { (text, color) ->
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(color.copy(alpha = 0.16f))
                                .padding(horizontal = 7.dp, vertical = 2.5.dp)
                        ) {
                            Text(text, color = color, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            if (correctionBreakdown != null) {
                val msg = if (correctionBreakdown.confirmedRealCorrectionAmount != null && transaction.isPaid) {
                    "Base: ${AppFormatters.currency(correctionBreakdown.baseRegisteredAmount)} • Juros/Correção Efetivada: +${AppFormatters.currency(correctionBreakdown.confirmedRealCorrectionAmount)}"
                } else {
                    "Base: ${AppFormatters.currency(correctionBreakdown.baseRegisteredAmount)} • Projeção (+${correctionBreakdown.futureMonthStep}m): +${AppFormatters.currency(correctionBreakdown.projectedCorrectionAmount)}"
                }
                Text(
                    text = msg,
                    color = if (transaction.isPaid && correctionBreakdown.confirmedRealCorrectionAmount != null) LiquidColors.emerald else LiquidColors.amber,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun IntraBannerChip(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, color: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(11.dp))
        Text(text, color = color, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun BulkSelectionHeaderBar(
    visiblePending: List<FinancialTransaction>,
    selectedIds: Set<UUID>,
    selectedCount: Int,
    onToggleSelectAll: () -> Unit,
    onCancel: () -> Unit
) {
    val allSelected = visiblePending.isNotEmpty() && visiblePending.all { it.id in selectedIds }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(LiquidColors.cardFill(true))
            .border(1.dp, LiquidColors.primaryBlue.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = if (allSelected) "Desmarcar" else "Selecionar Pendentes",
            color = LiquidColors.primaryBlue,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clickable(enabled = visiblePending.isNotEmpty(), onClick = onToggleSelectAll)
        )
        Text("$selectedCount selecionada(s)", color = LiquidColors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(
            text = "Cancelar",
            color = LiquidColors.crimson,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clickable(onClick = onCancel)
        )
    }
}

@Composable
private fun BulkSelectionBottomBar(
    selectedCount: Int,
    totalAmount: Double,
    onConfirmClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    LiquidGlassCard(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = 20.dp,
        padding = 12.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("$selectedCount pendente(s)", color = LiquidColors.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text(AppFormatters.currency(totalAmount), color = LiquidColors.emerald, fontSize = 14.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
            }
            Button(
                onClick = onConfirmClick,
                enabled = selectedCount > 0,
                colors = ButtonDefaults.buttonColors(containerColor = LiquidColors.emerald),
                shape = CircleShape
            ) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    if (selectedCount > 0) "Pagar / Receber ($selectedCount)" else "Selecione pendentes",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExtratoFiltersSheet(
    store: FinancialDataStore,
    selectedCategoryId: UUID?,
    selectedAccountId: UUID?,
    selectedCreditCardId: UUID?,
    onlyNeedsReview: Boolean,
    onApply: (UUID?, UUID?, UUID?, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val categories by store.categories.collectAsState()
    val accounts by store.accounts.collectAsState()
    val cards by store.creditCards.collectAsState()

    var catId by remember { mutableStateOf(selectedCategoryId) }
    var accId by remember { mutableStateOf(selectedAccountId) }
    var cardId by remember { mutableStateOf(selectedCreditCardId) }
    var needsReview by remember { mutableStateOf(onlyNeedsReview) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF161B26)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Filtros do Extrato", color = LiquidColors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                TextButton(onClick = { onApply(catId, accId, cardId, needsReview) }) {
                    Text("Aplicar", color = LiquidColors.primaryBlue, fontWeight = FontWeight.Bold)
                }
            }

            SimpleDropdownSelector(
                label = "Categoria",
                selectedLabel = categories.firstOrNull { it.id == catId }?.name ?: "Todas as categorias",
                options = listOf<Pair<UUID?, String>>(null to "Todas as categorias") + categories.sortedBy { it.name }.map { it.id to it.name },
                onSelect = { catId = it }
            )

            SimpleDropdownSelector(
                label = "Conta Bancária",
                selectedLabel = accounts.firstOrNull { it.id == accId }?.name ?: "Todas as contas",
                options = listOf<Pair<UUID?, String>>(null to "Todas as contas") + accounts.sortedBy { it.name }.map { it.id to it.name },
                onSelect = { accId = it }
            )

            if (cards.isNotEmpty()) {
                SimpleDropdownSelector(
                    label = "Cartão de Crédito",
                    selectedLabel = cards.firstOrNull { it.id == cardId }?.name ?: "Todos os cartões",
                    options = listOf<Pair<UUID?, String>>(null to "Todos os cartões") + cards.sortedBy { it.name }.map { it.id to it.name },
                    onSelect = { cardId = it }
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Apenas transações para revisar", color = LiquidColors.textPrimary, fontSize = 14.sp)
                Switch(checked = needsReview, onCheckedChange = { needsReview = it })
            }

            OutlinedButton(
                onClick = {
                    catId = null; accId = null; cardId = null; needsReview = false
                    onApply(null, null, null, false)
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = LiquidColors.crimson)
            ) {
                Text("Limpar Filtros")
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
fun <T> SimpleDropdownSelector(
    label: String,
    selectedLabel: String,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedTextField(
            value = selectedLabel,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null) },
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = true },
            enabled = false,
            colors = OutlinedTextFieldDefaults.colors(
                disabledTextColor = LiquidColors.textPrimary,
                disabledBorderColor = Color.White.copy(alpha = 0.22f),
                disabledLabelColor = LiquidColors.textSecondary,
                disabledTrailingIconColor = LiquidColors.textSecondary
            )
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (value, text) ->
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        onSelect(value)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun ConfirmInstallmentPaymentDialog(
    store: FinancialDataStore,
    transaction: FinancialTransaction,
    onDismiss: () -> Unit
) {
    val breakdown = store.installmentCorrectionBreakdown(transaction)
    val base = breakdown?.baseRegisteredAmount ?: transaction.baseInstallmentRegisteredAmount ?: transaction.cleanAmount
    val proj = breakdown?.projectedCorrectionAmount ?: transaction.projectedInstallmentCorrectionAmount ?: maxOf(0.0, transaction.cleanAmount - base)
    var paidText by remember { mutableStateOf(AppFormatters.currency(transaction.cleanAmount)) }
    val parsed = AppFormatters.parseAmount(paidText) ?: transaction.cleanAmount
    val effectiveCorr = maxOf(0.0, parsed - base)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF161B26),
        title = { Text("Confirmar Pagamento", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Parcela Base: ${AppFormatters.currency(base)}", color = LiquidColors.textSecondary, fontSize = 13.sp)
                Text("Correção Projetada: +${AppFormatters.currency(proj)}", color = LiquidColors.amber, fontSize = 13.sp)
                BrlCurrencyTextField(
                    valueText = paidText,
                    onValueChange = { paidText = it },
                    label = "Valor Real Final Pago",
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "Juros/Correção Efetivada: +${AppFormatters.currency(effectiveCorr)}",
                    color = LiquidColors.emerald,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { paidText = AppFormatters.currency(base + proj) }, modifier = Modifier.weight(1f)) {
                        Text("Usar Projetado", fontSize = 11.5.sp)
                    }
                    OutlinedButton(onClick = { paidText = AppFormatters.currency(base) }, modifier = Modifier.weight(1f)) {
                        Text("Usar Base", fontSize = 11.5.sp)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    store.confirmContractInstallmentPayment(transaction.id, parsed)
                    onDismiss()
                },
                enabled = parsed > 0
            ) {
                Text("Confirmar e Pagar", color = LiquidColors.emerald, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar", color = LiquidColors.textSecondary)
            }
        }
    )
}

private data class InvoiceStripChipItem(
    val key: String,
    val card: CreditCard,
    val yearMonthKey: Int,
    val summary: CreditCardInvoiceSummary,
    val isDueInSelectedMonth: Boolean,
    val dueDayText: String
)

@Composable
private fun InvoiceStatusStrip(
    store: FinancialDataStore,
    selectedMonthMillis: Long,
    onSelectInvoice: (UUID, Int) -> Unit
) {
    val cards by store.creditCards.collectAsState()
    val invoices by store.creditCardInvoices.collectAsState()
    val transactions by store.transactions.collectAsState()

    val chips = remember(selectedMonthMillis, cards, invoices, transactions) {
        val ld = store.localDate(selectedMonthMillis)
        val selYear = ld.year
        val selMonth = ld.monthValue
        val selYM = selYear * 100 + selMonth
        val monthTxs = store.transactionsForMonth(selectedMonthMillis)
        val fmt = DateTimeFormatter.ofPattern("dd/MM")

        val items = mutableListOf<InvoiceStripChipItem>()
        val seen = mutableSetOf<String>()

        for (card in store.activeCreditCards) {
            val dueSum = store.invoiceSummary(card.id, selYear, selMonth)
            if (dueSum != null && (dueSum.totalAmount > 0.001 || dueSum.isPaid)) {
                val key = "${card.id}_$selYM"
                if (seen.add(key)) {
                    items.add(
                        InvoiceStripChipItem(
                            key = key,
                            card = card,
                            yearMonthKey = selYM,
                            summary = dueSum,
                            isDueInSelectedMonth = true,
                            dueDayText = Instant.ofEpochMilli(dueSum.dueDate).atZone(store.zone).toLocalDate().format(fmt)
                        )
                    )
                }
            }

            val formingKeys = monthTxs.mapNotNull { tx ->
                if (tx.isCreditCardExpense && tx.creditCardId == card.id) tx.creditCardInvoiceYearMonthKey else null
            }.distinct().sorted()

            for (ym in formingKeys) {
                if (ym == selYM) continue
                val key = "${card.id}_$ym"
                if (!seen.add(key)) continue
                val (y, m) = CreditCardEngine.yearMonthComponents(ym)
                val formSum = store.invoiceSummary(card.id, y, m)
                if (formSum != null && (formSum.totalAmount > 0.001 || formSum.isPaid)) {
                    items.add(
                        InvoiceStripChipItem(
                            key = key,
                            card = card,
                            yearMonthKey = ym,
                            summary = formSum,
                            isDueInSelectedMonth = false,
                            dueDayText = Instant.ofEpochMilli(formSum.dueDate).atZone(store.zone).toLocalDate().format(fmt)
                        )
                    )
                }
            }
        }

        items.sortedWith(
            compareByDescending<InvoiceStripChipItem> { it.isDueInSelectedMonth }
                .thenBy { it.yearMonthKey }
                .thenBy { it.card.name }
        )
    }

    if (chips.isEmpty()) return

    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(chips, key = { it.key }) { item ->
            val st = item.summary.status
            val stLabel = when (st) {
                CreditCardInvoiceStatus.PAID -> "Paga"
                CreditCardInvoiceStatus.CLOSED -> "Fechada"
                CreditCardInvoiceStatus.OPEN -> "Aberta"
            }
            val stColor = when (st) {
                CreditCardInvoiceStatus.PAID -> Color(0xFF10B981)
                CreditCardInvoiceStatus.CLOSED -> Color(0xFFF59E0B)
                CreditCardInvoiceStatus.OPEN -> Color(0xFF94A3B8)
            }
            val icon = when (st) {
                CreditCardInvoiceStatus.PAID -> Icons.Rounded.CheckCircle
                CreditCardInvoiceStatus.CLOSED -> Icons.Rounded.ErrorOutline
                CreditCardInvoiceStatus.OPEN -> Icons.Rounded.CreditCard
            }

            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(stColor.copy(alpha = 0.10f))
                    .border(0.75.dp, stColor.copy(alpha = 0.26f), CircleShape)
                    .clickable { onSelectInvoice(item.card.id, item.yearMonthKey) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(icon, contentDescription = null, tint = stColor, modifier = Modifier.size(12.dp))
                Text(
                    text = "${item.card.name} (Venc. ${item.dueDayText})",
                    color = LiquidColors.textPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "· $stLabel · ${AppFormatters.currency(item.summary.totalAmount)}",
                    color = stColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}
