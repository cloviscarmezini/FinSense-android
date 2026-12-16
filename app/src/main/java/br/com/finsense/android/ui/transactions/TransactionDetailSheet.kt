package br.com.finsense.android.ui.transactions

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.finsense.android.designsystem.*
import br.com.finsense.android.models.*
import br.com.finsense.android.services.*
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.round

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionDetailSheet(
    store: FinancialDataStore,
    editingTransaction: FinancialTransaction? = null,
    initialCreditCardId: UUID? = null,
    onDismiss: () -> Unit
) {
    val profiles by store.profiles.collectAsState()
    val activeProfileId by store.activeProfileId.collectAsState()
    val allAccounts by store.accounts.collectAsState()
    val accounts = remember(allAccounts, profiles, activeProfileId) { store.activeAccounts }
    val allCards by store.creditCards.collectAsState()
    val cards = remember(allCards, editingTransaction) {
        if (editingTransaction == null) allCards.filter { !it.isArchived } else allCards
    }
    val categories by store.categories.collectAsState()

    var name by remember { mutableStateOf(editingTransaction?.name ?: "") }
    var details by remember { mutableStateOf(editingTransaction?.details ?: "") }
    var amountText by remember {
        mutableStateOf(
            if (editingTransaction != null) AppFormatters.currency(editingTransaction.cleanAmount) else ""
        )
    }
    var type by remember { mutableStateOf(editingTransaction?.type ?: TransactionType.EXPENSE) }
    var dateMillis by remember { mutableStateOf(editingTransaction?.date ?: store.selectedMonth.value) }
    var isPaid by remember { mutableStateOf(editingTransaction?.isPaid ?: true) }
    var useCreditCard by remember {
        mutableStateOf(
            if (editingTransaction != null) editingTransaction.isCreditCardExpense
            else initialCreditCardId != null
        )
    }
    var selectedCardId by remember {
        mutableStateOf(editingTransaction?.creditCardId ?: initialCreditCardId ?: cards.firstOrNull()?.id)
    }
    var selectedAccountId by remember {
        mutableStateOf(editingTransaction?.accountId ?: accounts.firstOrNull()?.id)
    }
    var selectedCategoryId by remember {
        mutableStateOf(
            editingTransaction?.categoryId
                ?: categories.firstOrNull { it.type == type }?.id
                ?: categories.firstOrNull()?.id
        )
    }
    var recurrenceMode by remember {
        mutableStateOf(editingTransaction?.recurrenceMode ?: TransactionRecurrenceMode.SINGLE)
    }
    var recurrenceFreq by remember {
        mutableStateOf(editingTransaction?.recurrenceFrequency ?: RecurrenceFrequency.MONTHLY)
    }
    var installmentsCount by remember { mutableIntStateOf(editingTransaction?.installmentTotal ?: 2) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var pendingSeriesUpdate by remember { mutableStateOf<FinancialTransaction?>(null) }
    var isProfileTransfer by remember { mutableStateOf(false) }
    var selectedTargetProfileId by remember { mutableStateOf(store.secondaryProfiles.firstOrNull()?.id) }
    var isReturnToGlobal by remember { mutableStateOf(false) }
    var selectedReturnGlobalAccountId by remember {
        mutableStateOf(allAccounts.firstOrNull { (it.profileId ?: store.mainProfile?.id) == store.mainProfile?.id }?.id)
    }

    val parsedAmount = AppFormatters.parseAmount(amountText) ?: 0.0
    val usesCardNow = type == TransactionType.EXPENSE && useCreditCard && selectedCardId != null
    val canSave = name.trim().isNotEmpty() && parsedAmount > 0.0

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF161B26)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) {
                    Text("Cancelar", color = LiquidColors.textSecondary)
                }
                Text(
                    text = if (editingTransaction == null) "Nova Transação" else "Editar Lançamento",
                    color = LiquidColors.textPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                TextButton(
                    enabled = canSave,
                    onClick = {
                        val catId = selectedCategoryId ?: categories.firstOrNull { it.type == type }?.id ?: UUID.randomUUID()
                        val accId = selectedAccountId ?: accounts.firstOrNull()?.id ?: UUID.randomUUID()

                        if (editingTransaction != null) {
                            val updated = editingTransaction.copy(
                                name = name.trim(),
                                details = details.trim(),
                                amount = abs(parsedAmount),
                                date = dateMillis,
                                type = type,
                                isPaid = if (usesCardNow) false else isPaid,
                                categoryId = catId,
                                accountId = if (usesCardNow) (selectedCardId ?: accId) else accId,
                                creditCardId = if (usesCardNow) selectedCardId else null,
                                creditCardInvoiceYearMonthKey = if (usesCardNow) editingTransaction.creditCardInvoiceYearMonthKey else null,
                                recurrenceMode = recurrenceMode,
                                recurrenceFrequency = if (recurrenceMode == TransactionRecurrenceMode.RECURRING) recurrenceFreq else null,
                                needsReview = false
                            )
                            if (updated.isPartOfSeries) {
                                pendingSeriesUpdate = updated
                                return@TextButton
                            }
                            store.updateTransaction(updated, SeriesEditScope.ONLY_THIS)
                        } else if (usesCardNow && selectedCardId != null) {
                            val count = if (recurrenceMode == TransactionRecurrenceMode.INSTALLMENT) max(2, installmentsCount) else 1
                            store.createCreditCardInstallments(
                                name = name.trim(),
                                details = details.trim(),
                                totalAmount = parsedAmount,
                                purchaseDateMillis = dateMillis,
                                categoryId = catId,
                                cardId = selectedCardId!!,
                                installmentsCount = count
                            )
                        } else if (recurrenceMode == TransactionRecurrenceMode.INSTALLMENT && type == TransactionType.EXPENSE && installmentsCount > 1) {
                            val parts = CreditCardEngine.splitInstallmentsExactCents(parsedAmount, installmentsCount)
                            val groupId = UUID.randomUUID()
                            val baseLd = store.localDate(dateMillis)
                            parts.forEachIndexed { idx, partAmt ->
                                val occMillis = baseLd.plusMonths(idx.toLong()).atTime(12, 0).atZone(store.zone).toInstant().toEpochMilli()
                                store.createTransaction(
                                    name = "${name.trim()} (${idx + 1}/$installmentsCount)",
                                    details = details.trim(),
                                    amount = partAmt,
                                    date = occMillis,
                                    type = TransactionType.EXPENSE,
                                    isPaid = idx == 0 && isPaid,
                                    categoryId = catId,
                                    accountId = accId,
                                    recurrenceMode = TransactionRecurrenceMode.INSTALLMENT,
                                    installmentIndex = idx + 1,
                                    installmentTotal = installmentsCount,
                                    seriesGroupId = groupId
                                )
                            }
                        } else if (isProfileTransfer && type == TransactionType.EXPENSE && store.isActiveProfileMain && selectedTargetProfileId != null) {
                            store.createProfileTransfer(
                                name = name.trim(),
                                details = details.trim(),
                                amount = parsedAmount,
                                date = dateMillis,
                                isPaid = isPaid,
                                categoryId = catId,
                                sourceAccountId = accId,
                                targetProfileId = selectedTargetProfileId!!,
                                recurrenceMode = if (recurrenceMode == TransactionRecurrenceMode.RECURRING) TransactionRecurrenceMode.RECURRING else TransactionRecurrenceMode.SINGLE
                            )
                        } else if (isReturnToGlobal && type == TransactionType.EXPENSE && !store.isActiveProfileMain && selectedReturnGlobalAccountId != null) {
                            store.createReturnToGlobalTransfer(
                                name = name.trim(),
                                details = details.trim(),
                                amount = parsedAmount,
                                date = dateMillis,
                                isPaid = isPaid,
                                categoryId = catId,
                                sourceProfileId = activeProfileId,
                                targetGlobalAccountId = selectedReturnGlobalAccountId!!,
                                recurrenceMode = if (recurrenceMode == TransactionRecurrenceMode.RECURRING) TransactionRecurrenceMode.RECURRING else TransactionRecurrenceMode.SINGLE
                            )
                        } else {
                            store.createTransaction(
                                name = name.trim(),
                                details = details.trim(),
                                amount = parsedAmount,
                                date = dateMillis,
                                type = type,
                                isPaid = isPaid,
                                categoryId = catId,
                                accountId = accId,
                                recurrenceMode = recurrenceMode,
                                recurrenceFrequency = if (recurrenceMode == TransactionRecurrenceMode.RECURRING) recurrenceFreq else null
                            )
                        }
                        onDismiss()
                    }
                ) {
                    Text(
                        "Salvar",
                        color = if (canSave) LiquidColors.primaryBlue else LiquidColors.textSecondary,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Dados Principais
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                TransactionType.entries.forEachIndexed { idx, t ->
                    SegmentedButton(
                        selected = type == t,
                        onClick = {
                            type = t
                            if (t == TransactionType.INCOME) {
                                useCreditCard = false
                                if (recurrenceMode == TransactionRecurrenceMode.INSTALLMENT) {
                                    recurrenceMode = TransactionRecurrenceMode.SINGLE
                                }
                            }
                            selectedCategoryId = categories.firstOrNull { it.type == t }?.id
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = 2)
                    ) {
                        Text(t.title, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Descrição (ex: Supermercado, Aluguel)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = LiquidColors.primaryBlue,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.22f),
                    focusedTextColor = LiquidColors.textPrimary,
                    unfocusedTextColor = LiquidColors.textPrimary
                )
            )

            BrlCurrencyTextField(
                valueText = amountText,
                onValueChange = { amountText = it },
                label = "Valor",
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedButton(
                onClick = { showDatePicker = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Data: ${AppFormatters.shortDate(dateMillis, store.zone)}", color = LiquidColors.textPrimary)
            }

            if (!usesCardNow) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (type == TransactionType.EXPENSE) "Já Liquidado (Pago)" else "Já Recebido",
                        color = LiquidColors.textPrimary,
                        fontSize = 14.sp
                    )
                    Switch(checked = isPaid, onCheckedChange = { isPaid = it })
                }
            }

            // Classificação: Meio de Pagamento + Conta/Cartão + Categoria
            if (type == TransactionType.EXPENSE && store.isActiveProfileMain && cards.isNotEmpty()) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = !useCreditCard,
                        onClick = { useCreditCard = false },
                        shape = SegmentedButtonDefaults.itemShape(0, 2)
                    ) { Text("Conta Bancária", fontSize = 12.5.sp) }
                    SegmentedButton(
                        selected = useCreditCard,
                        onClick = { useCreditCard = true },
                        shape = SegmentedButtonDefaults.itemShape(1, 2)
                    ) { Text("Cartão de Crédito", fontSize = 12.5.sp) }
                }
            }

            if (usesCardNow) {
                val activeCard = cards.firstOrNull { it.id == selectedCardId } ?: cards.firstOrNull()
                SimpleDropdownSelector(
                    label = "Cartão de Crédito",
                    selectedLabel = activeCard?.name ?: "Selecione",
                    options = cards.map { it.id to it.name },
                    onSelect = { selectedCardId = it }
                )
                activeCard?.let { card ->
                    val cycle = CreditCardEngine.allocateInvoice(dateMillis, card, store.zone)
                    val avail = store.availableLimit(card.id)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(LiquidColors.indigo.copy(alpha = 0.12f))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            "Fatura de destino: ${CreditCardEngine.shortInvoiceLabel(cycle.year, cycle.month)} • Vencimento em ${AppFormatters.shortDate(cycle.dueDate, store.zone)}",
                            color = LiquidColors.textPrimary,
                            fontSize = 11.5.sp
                        )
                        Text(
                            "Disp: ${AppFormatters.currency(avail)}",
                            color = if (avail >= parsedAmount) LiquidColors.greenAvailable else LiquidColors.amber,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            } else {
                SimpleDropdownSelector(
                    label = "Conta Bancária",
                    selectedLabel = accounts.firstOrNull { it.id == selectedAccountId }?.name ?: "Selecione uma conta",
                    options = accounts.map { it.id to it.name },
                    onSelect = { selectedAccountId = it }
                )
            }

            if (editingTransaction == null && type == TransactionType.EXPENSE && !usesCardNow) {
                val secondaryProfs = store.secondaryProfiles
                if (store.isActiveProfileMain && secondaryProfs.isNotEmpty()) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Destinar a um Perfil", color = LiquidColors.textPrimary, fontSize = 13.5.sp)
                        Switch(checked = isProfileTransfer, onCheckedChange = { isProfileTransfer = it })
                    }
                    if (isProfileTransfer) {
                        val tId = selectedTargetProfileId ?: secondaryProfs.first().id
                        SimpleDropdownSelector(
                            label = "Perfil Destino",
                            selectedLabel = secondaryProfs.firstOrNull { it.id == tId }?.name ?: "Selecione",
                            options = secondaryProfs.map { it.id to it.name },
                            onSelect = { selectedTargetProfileId = it }
                        )
                    }
                } else if (!store.isActiveProfileMain) {
                    val mainId = store.mainProfile?.id
                    val globalAccounts = allAccounts.filter { (it.profileId ?: mainId) == mainId }
                    if (globalAccounts.isNotEmpty()) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Devolver para Global", color = LiquidColors.textPrimary, fontSize = 13.5.sp)
                            Switch(checked = isReturnToGlobal, onCheckedChange = { isReturnToGlobal = it })
                        }
                        if (isReturnToGlobal) {
                            val gId = selectedReturnGlobalAccountId ?: globalAccounts.first().id
                            SimpleDropdownSelector(
                                label = "Conta Global Destino",
                                selectedLabel = globalAccounts.firstOrNull { it.id == gId }?.name ?: "Selecione",
                                options = globalAccounts.map { it.id to it.name },
                                onSelect = { selectedReturnGlobalAccountId = it }
                            )
                        }
                    }
                }
            }

            val typedCategories = categories.filter { it.type == type }
            SimpleDropdownSelector(
                label = "Categoria",
                selectedLabel = typedCategories.firstOrNull { it.id == selectedCategoryId }?.name ?: "Selecione",
                options = typedCategories.map { it.id to it.name },
                onSelect = { selectedCategoryId = it }
            )

            // Recorrência & Parcelamento
            if (editingTransaction == null) {
                val modes = listOf(TransactionRecurrenceMode.SINGLE, TransactionRecurrenceMode.INSTALLMENT, TransactionRecurrenceMode.RECURRING)
                    .filter { !(type == TransactionType.INCOME && it == TransactionRecurrenceMode.INSTALLMENT) }

                SimpleDropdownSelector(
                    label = "Recorrência & Parcelamento",
                    selectedLabel = if (recurrenceMode == TransactionRecurrenceMode.RECURRING) "Recorrente Mensal" else recurrenceMode.title,
                    options = modes.map { it to if (it == TransactionRecurrenceMode.RECURRING) "Recorrente Mensal" else it.title },
                    onSelect = { recurrenceMode = it }
                )

                if (recurrenceMode == TransactionRecurrenceMode.INSTALLMENT && type == TransactionType.EXPENSE) {
                    if (usesCardNow) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(2, 3, 6, 10, 12).forEach { preset ->
                                FilterChip(
                                    selected = installmentsCount == preset,
                                    onClick = { installmentsCount = preset },
                                    label = { Text("${preset}x", fontSize = 12.sp) }
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Parcelas: ${installmentsCount}x", color = LiquidColors.textPrimary, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { if (installmentsCount > 2) installmentsCount-- }) { Text("-") }
                            OutlinedButton(onClick = { if (installmentsCount < 120) installmentsCount++ }) { Text("+") }
                        }
                    }
                    if (parsedAmount > 0) {
                        val perParcel = round((parsedAmount / installmentsCount.toDouble()) * 100.0) / 100.0
                        Text(
                            if (usesCardNow) "${installmentsCount}x de ${AppFormatters.currency(perParcel)} (divisão exata em centavos nas próximas faturas)"
                            else "${installmentsCount}x de ${AppFormatters.currency(perParcel)}",
                            color = LiquidColors.textSecondary,
                            fontSize = 11.5.sp
                        )
                    }
                }
            }

            // Observações
            OutlinedTextField(
                value = details,
                onValueChange = { details = it },
                label = { Text("Observações (detalhes adicionais)") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = LiquidColors.primaryBlue,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.22f),
                    focusedTextColor = LiquidColors.textPrimary,
                    unfocusedTextColor = LiquidColors.textPrimary
                )
            )

            // Excluir ao fim (abaixo de Observações)
            if (editingTransaction != null) {
                Button(
                    onClick = { showDeleteConfirm = true },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = LiquidColors.crimson.copy(alpha = 0.18f), contentColor = LiquidColors.crimson),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Excluir Transação", fontWeight = FontWeight.Bold)
                }
            }

            Spacer(Modifier.height(20.dp))
        }
    }

    if (showDatePicker) {
        val dateState = rememberDatePickerState(initialSelectedDateMillis = dateMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    dateState.selectedDateMillis?.let { selectedUtc ->
                        val utcLd = Instant.ofEpochMilli(selectedUtc).atZone(java.time.ZoneOffset.UTC).toLocalDate()
                        dateMillis = utcLd.atTime(12, 0).atZone(store.zone).toInstant().toEpochMilli()
                    }
                    showDatePicker = false
                }) { Text("Confirmar", color = LiquidColors.primaryBlue) }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("Cancelar") }
            }
        ) {
            DatePicker(state = dateState)
        }
    }

    pendingSeriesUpdate?.let { updatedTx ->
        SeriesScopeChoiceDialog(
            title = "Como deseja aplicar a alteração?",
            message = "Este lançamento faz parte de uma série (${updatedTx.recurrenceMode.title.lowercase()}). Escolha onde aplicar o novo valor de ${AppFormatters.currency(updatedTx.cleanAmount)} e as demais alterações:",
            options = listOf(
                SeriesEditScope.ALL_IN_SERIES.title to LiquidColors.primaryBlue,
                SeriesEditScope.ONLY_THIS.title to LiquidColors.primaryBlue,
                SeriesEditScope.THIS_AND_FUTURE.title to LiquidColors.primaryBlue
            ),
            onSelect = { index ->
                val chosenScope = when (index) {
                    0 -> SeriesEditScope.ALL_IN_SERIES
                    1 -> SeriesEditScope.ONLY_THIS
                    else -> SeriesEditScope.THIS_AND_FUTURE
                }
                store.updateTransaction(updatedTx, chosenScope)
                pendingSeriesUpdate = null
                onDismiss()
            },
            onDismiss = { pendingSeriesUpdate = null }
        )
    }

    if (showDeleteConfirm && editingTransaction != null) {
        if (editingTransaction.isPartOfSeries) {
            SeriesScopeChoiceDialog(
                title = "Como deseja remover este lançamento?",
                message = "O lançamento \"${editingTransaction.name}\" (${AppFormatters.currency(store.effectiveTransactionAmount(editingTransaction))}) faz parte de uma série (${editingTransaction.recurrenceMode.title.lowercase()}). Escolha como deseja excluir:",
                options = listOf(
                    SeriesDeleteScope.ALL_IN_SERIES.title to LiquidColors.crimson,
                    SeriesDeleteScope.ONLY_THIS.title to LiquidColors.crimson,
                    SeriesDeleteScope.THIS_AND_PENDING.title to LiquidColors.crimson
                ),
                onSelect = { index ->
                    val chosenScope = when (index) {
                        0 -> SeriesDeleteScope.ALL_IN_SERIES
                        1 -> SeriesDeleteScope.ONLY_THIS
                        else -> SeriesDeleteScope.THIS_AND_PENDING
                    }
                    store.deleteTransaction(editingTransaction.id, chosenScope)
                    showDeleteConfirm = false
                    onDismiss()
                },
                onDismiss = { showDeleteConfirm = false }
            )
        } else {
            AlertDialog(
                onDismissRequest = { showDeleteConfirm = false },
                containerColor = Color(0xFF161B26),
                title = { Text("Excluir Transação?", color = LiquidColors.textPrimary) },
                text = { Text("Deseja realmente excluir \"${editingTransaction.name}\"?", color = LiquidColors.textSecondary) },
                confirmButton = {
                    TextButton(onClick = {
                        store.deleteTransaction(editingTransaction.id, SeriesDeleteScope.ONLY_THIS)
                        showDeleteConfirm = false
                        onDismiss()
                    }) {
                        Text("Excluir", color = LiquidColors.crimson, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteConfirm = false }) {
                        Text("Cancelar", color = LiquidColors.textSecondary)
                    }
                }
            )
        }
    }
}

@Composable
internal fun SeriesScopeChoiceDialog(
    title: String,
    message: String,
    options: List<Pair<String, Color>>,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF161B26),
        title = { Text(title, color = LiquidColors.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(message, color = LiquidColors.textSecondary, fontSize = 13.5.sp)
                Spacer(Modifier.height(2.dp))
                options.forEachIndexed { idx, (label, tint) ->
                    OutlinedButton(
                        onClick = { onSelect(idx) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, tint.copy(alpha = 0.45f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = tint.copy(alpha = 0.12f),
                            contentColor = tint
                        )
                    ) {
                        Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar", color = LiquidColors.textSecondary)
            }
        }
    )
}
