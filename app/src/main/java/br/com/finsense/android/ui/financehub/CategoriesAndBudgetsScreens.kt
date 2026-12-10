package br.com.finsense.android.ui.financehub

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.finsense.android.designsystem.*
import br.com.finsense.android.models.*
import br.com.finsense.android.services.*
import br.com.finsense.android.ui.navigation.MonthPickerDialog
import br.com.finsense.android.ui.navigation.PeriodNavigatorBar
import br.com.finsense.android.ui.transactions.SimpleDropdownSelector
import java.util.UUID
import kotlin.math.max

@Composable
fun CategoriesManagerScreen(
    store: FinancialDataStore,
    onBack: () -> Unit
) {
    val categories by store.categories.collectAsState()
    var selectedType by remember { mutableStateOf(TransactionType.EXPENSE) }
    var showSheet by remember { mutableStateOf(false) }
    var editingCategory by remember { mutableStateOf<CategoryItem?>(null) }

    val filtered = remember(categories, selectedType) {
        categories.filter { it.type == selectedType }.sortedBy { it.name }
    }

    Column(modifier = Modifier.fillMaxSize().background(LiquidColors.background(true))) {
        HubSubTopBar(
            title = "Categorias",
            onBack = onBack,
            trailingIcon = Icons.Rounded.Add,
            onTrailingClick = { editingCategory = null; showSheet = true }
        )

        Column(modifier = Modifier.padding(horizontal = 20.dp)) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(selected = selectedType == TransactionType.EXPENSE, onClick = { selectedType = TransactionType.EXPENSE }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("Despesas") }
                SegmentedButton(selected = selectedType == TransactionType.INCOME, onClick = { selectedType = TransactionType.INCOME }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("Receitas") }
            }
            Spacer(Modifier.height(10.dp))
            Text("${selectedType.title}s (${filtered.size})", color = LiquidColors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(filtered, key = { it.id }) { cat ->
                val catColor = colorFromHex(cat.colorHex)
                LiquidGlassCard(
                    cornerRadius = 16.dp,
                    padding = 12.dp,
                    modifier = Modifier.fillMaxWidth().clickable { editingCategory = cat; showSheet = true }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            modifier = Modifier.size(38.dp).clip(CircleShape).background(catColor.copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(SymbolIconMapper.resolve(cat.iconSymbol), contentDescription = null, tint = catColor, modifier = Modifier.size(18.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(cat.name, color = LiquidColors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            if (cat.keywords.isNotEmpty()) {
                                Text(cat.keywords.take(3).joinToString(", "), color = LiquidColors.textSecondary, fontSize = 11.sp)
                            }
                        }
                        IconButton(onClick = { store.deleteCategory(cat.id) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Excluir", tint = LiquidColors.crimson, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }

    if (showSheet) {
        CategoryEditorSheet(
            store = store,
            defaultType = selectedType,
            editingCategory = editingCategory,
            onDismiss = { showSheet = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategoryEditorSheet(
    store: FinancialDataStore,
    defaultType: TransactionType,
    editingCategory: CategoryItem?,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(editingCategory?.name ?: "") }
    var type by remember { mutableStateOf(editingCategory?.type ?: defaultType) }
    var iconSymbol by remember { mutableStateOf(editingCategory?.iconSymbol ?: SymbolIconMapper.categoryIcons.first()) }
    var colorHex by remember { mutableStateOf(editingCategory?.colorHex ?: SymbolIconMapper.categoryPaletteHex.first()) }
    var keywordsText by remember { mutableStateOf(editingCategory?.keywords?.joinToString(", ") ?: "") }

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
                Text(if (editingCategory == null) "Nova Categoria" else "Editar Categoria", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                TextButton(
                    enabled = canSave,
                    onClick = {
                        val kws = keywordsText.split(",").map { it.trim().uppercase() }.filter { it.isNotEmpty() }
                        if (editingCategory != null) {
                            store.updateCategory(editingCategory.copy(name = name.trim(), type = type, iconSymbol = iconSymbol, colorHex = colorHex, keywords = kws))
                        } else {
                            store.createCategory(name = name.trim(), type = type, iconSymbol = iconSymbol, colorHex = colorHex, keywords = kws)
                        }
                        onDismiss()
                    }
                ) { Text("Salvar", color = if (canSave) LiquidColors.primaryBlue else LiquidColors.textSecondary, fontWeight = FontWeight.Bold) }
            }

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(selected = type == TransactionType.EXPENSE, onClick = { type = TransactionType.EXPENSE }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("Despesa") }
                SegmentedButton(selected = type == TransactionType.INCOME, onClick = { type = TransactionType.INCOME }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("Receita") }
            }
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Nome da Categoria") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = LiquidColors.textPrimary, unfocusedTextColor = LiquidColors.textPrimary)
            )
            Text("Ícone", color = LiquidColors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            LazyVerticalGrid(
                columns = GridCells.Fixed(5),
                modifier = Modifier.height(180.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(SymbolIconMapper.categoryIcons) { sym ->
                    val isSel = sym == iconSymbol
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(if (isSel) colorFromHex(colorHex).copy(alpha = 0.3f) else Color.White.copy(alpha = 0.06f))
                            .border(1.dp, if (isSel) colorFromHex(colorHex) else Color.Transparent, CircleShape)
                            .clickable { iconSymbol = sym },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(SymbolIconMapper.resolve(sym), contentDescription = null, tint = if (isSel) colorFromHex(colorHex) else LiquidColors.textPrimary, modifier = Modifier.size(20.dp))
                    }
                }
            }
            Text("Cor", color = LiquidColors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            LazyVerticalGrid(
                columns = GridCells.Fixed(5),
                modifier = Modifier.height(130.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(SymbolIconMapper.categoryPaletteHex) { hex ->
                    val isSel = hex == colorHex
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(colorFromHex(hex))
                            .border(2.5.dp, if (isSel) Color.White else Color.Transparent, CircleShape)
                            .clickable { colorHex = hex }
                    )
                }
            }
            OutlinedTextField(
                value = keywordsText,
                onValueChange = { keywordsText = it },
                label = { Text("Palavras-chave (separadas por vírgula)") },
                placeholder = { Text("Ex: IFOOD, UBER, MERCADO") },
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = LiquidColors.textPrimary, unfocusedTextColor = LiquidColors.textPrimary)
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}

private enum class ProvisionsTab(val title: String) {
    CEILINGS("Tetos por Categoria"),
    QUOTAS("Cotas do Mês")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProvisionsSheetDialog(store: FinancialDataStore, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = LiquidColors.background(true)) {
        Box(modifier = Modifier.fillMaxHeight(0.9f)) {
            ProvisionsScreen(store = store, onBack = onDismiss)
        }
    }
}

@Composable
fun ProvisionsScreen(
    store: FinancialDataStore,
    onBack: () -> Unit
) {
    val selectedMonth by store.selectedMonth.collectAsState()
    val profiles by store.profiles.collectAsState()
    val activeProfileId by store.activeProfileId.collectAsState()
    val provisions by store.provisions.collectAsState()
    val quotas by store.categoryQuotas.collectAsState()
    val transactions by store.transactions.collectAsState()
    val categories by store.categories.collectAsState()

    var activeTab by remember { mutableStateOf(ProvisionsTab.CEILINGS) }
    var showMonthPicker by remember { mutableStateOf(false) }
    var showProvisionSheet by remember { mutableStateOf(false) }
    var editingCategoryForProvision by remember { mutableStateOf<CategoryItem?>(null) }
    var showQuotaSheet by remember { mutableStateOf(false) }
    var editingQuota by remember { mutableStateOf<CategoryQuotaEnvelope?>(null) }
    var redeemQuotaTarget by remember { mutableStateOf<CategoryQuotaEnvelope?>(null) }
    var deleteQuotaTarget by remember { mutableStateOf<CategoryQuotaEnvelope?>(null) }

    val provEnvelopes = remember(selectedMonth, provisions, transactions, categories, profiles, activeProfileId) { store.provisionEnvelopes(selectedMonth) }
    val quotaEnvelopes = remember(selectedMonth, quotas, transactions, categories, profiles, activeProfileId) { store.calculateQuotaEnvelopes(selectedMonth) }
    val totalBudgeted = provEnvelopes.sumOf { it.estimatedAmount } + quotaEnvelopes.sumOf { it.totalPlannedAmount }
    val totalConsumed = provEnvelopes.sumOf { it.realizedAmount } + quotaEnvelopes.sumOf { it.realizedAmount }
    val totalRemaining = provEnvelopes.sumOf { it.remainingProvision } + quotaEnvelopes.sumOf { it.remainingProvision }

    Column(modifier = Modifier.fillMaxSize().background(LiquidColors.background(true))) {
        HubSubTopBar(
            title = "Previsões & Tetos",
            onBack = onBack,
            trailingIcon = Icons.Rounded.Add,
            onTrailingClick = {
                if (activeTab == ProvisionsTab.CEILINGS) {
                    editingCategoryForProvision = null
                    showProvisionSheet = true
                } else {
                    editingQuota = null
                    showQuotaSheet = true
                }
            }
        )

        PeriodNavigatorBar(
            title = AppFormatters.monthYear(selectedMonth),
            onPrevious = { store.changeMonth(-1) },
            onNext = { store.changeMonth(1) },
            onSelectPeriod = { showMonthPicker = true }
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                LiquidGlassCard(cornerRadius = 20.dp, padding = 16.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Resumo do Mês", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold)
                            Text("${provEnvelopes.size} teto(s) • ${quotaEnvelopes.size} cota(s)", color = LiquidColors.textSecondary, fontSize = 11.5.sp)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column {
                                Text("Total Orçado", color = LiquidColors.textSecondary, fontSize = 11.sp)
                                Text(AppFormatters.currency(totalBudgeted), color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("Consumido", color = LiquidColors.textSecondary, fontSize = 11.sp)
                                Text(AppFormatters.currency(totalConsumed), color = LiquidColors.crimson, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("Restante", color = LiquidColors.textSecondary, fontSize = 11.sp)
                                Text(AppFormatters.currency(totalRemaining), color = LiquidColors.indigo, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                            }
                        }
                    }
                }
            }

            item {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    ProvisionsTab.entries.forEachIndexed { idx, tab ->
                        SegmentedButton(
                            selected = activeTab == tab,
                            onClick = { activeTab = tab },
                            shape = SegmentedButtonDefaults.itemShape(idx, ProvisionsTab.entries.size)
                        ) { Text(tab.title, fontSize = 12.5.sp) }
                    }
                }
            }

            if (activeTab == ProvisionsTab.CEILINGS) {
                if (provEnvelopes.isEmpty()) {
                    item {
                        LiquidGlassCard(cornerRadius = 18.dp, padding = 16.dp, modifier = Modifier.fillMaxWidth()) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Nenhum teto configurado para este mês", color = LiquidColors.textSecondary)
                                Button(
                                    onClick = { editingCategoryForProvision = null; showProvisionSheet = true },
                                    colors = ButtonDefaults.buttonColors(containerColor = LiquidColors.purple)
                                ) { Text("Definir Novo Teto") }
                            }
                        }
                    }
                } else {
                    items(provEnvelopes, key = { it.id }) { env ->
                        val catColor = colorFromHex(env.category.colorHex)
                        val stColor = colorFromHex(env.statusLevel.colorHex)
                        LiquidGlassCard(
                            cornerRadius = 16.dp,
                            padding = 14.dp,
                            modifier = Modifier.fillMaxWidth().clickable {
                                editingCategoryForProvision = env.category
                                showProvisionSheet = true
                            }
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(SymbolIconMapper.resolve(env.category.iconSymbol), contentDescription = null, tint = catColor, modifier = Modifier.size(18.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(env.category.name, color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        if (env.isInheritedFromPreviousMonth.value) {
                                            Text("Recorrente de mês anterior", color = LiquidColors.textSecondary, fontSize = 10.5.sp)
                                        }
                                    }
                                    Box(Modifier.clip(CircleShape).background(stColor.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 3.dp)) {
                                        Text(env.statusLevel.rawValue, color = stColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                LinearProgressIndicator(
                                    progress = { env.progressRatio.toFloat().coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                                    color = stColor,
                                    trackColor = Color.White.copy(alpha = 0.08f)
                                )
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Gasto Real: ${AppFormatters.currency(env.realizedAmount)}", color = LiquidColors.textSecondary, fontSize = 11.5.sp)
                                    Text("Teto Mensal: ${AppFormatters.currency(env.estimatedAmount)}", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, fontSize = 11.5.sp)
                                }
                            }
                        }
                    }
                }
            } else {
                if (quotaEnvelopes.isEmpty()) {
                    item {
                        LiquidGlassCard(cornerRadius = 18.dp, padding = 16.dp, modifier = Modifier.fillMaxWidth()) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Nenhuma cota configurada", color = LiquidColors.textSecondary)
                                Button(
                                    onClick = { editingQuota = null; showQuotaSheet = true },
                                    colors = ButtonDefaults.buttonColors(containerColor = LiquidColors.primaryBlue)
                                ) { Text("Cadastrar Nova Cota") }
                            }
                        }
                    }
                } else {
                    items(quotaEnvelopes, key = { it.id }) { env ->
                        QuotaEnvelopeCard(
                            env = env,
                            onEdit = { editingQuota = env; showQuotaSheet = true },
                            onRedeem = { redeemQuotaTarget = env },
                            onDelete = { deleteQuotaTarget = env }
                        )
                    }
                }
            }
        }
    }

    if (showMonthPicker) {
        MonthPickerDialog(selectedMonth, { store.setSelectedMonth(it) }, { showMonthPicker = false })
    }
    if (showProvisionSheet) {
        ProvisionEditorSheet(store = store, preselectedCategory = editingCategoryForProvision, onDismiss = { showProvisionSheet = false })
    }
    if (showQuotaSheet) {
        QuotaEditorSheet(store = store, existingEnvelope = editingQuota, onDismiss = { showQuotaSheet = false })
    }
    redeemQuotaTarget?.let { env ->
        RedeemQuotaSheet(store = store, envelope = env, onDismiss = { redeemQuotaTarget = null })
    }
    deleteQuotaTarget?.let { env ->
        QuotaDeleteScopeDialog(store = store, envelope = env, selectedMonth = selectedMonth, onDismiss = { deleteQuotaTarget = null })
    }
}

@Composable
fun CategoryQuotasScreen(
    store: FinancialDataStore,
    onBack: () -> Unit
) {
    val selectedMonth by store.selectedMonth.collectAsState()
    val profiles by store.profiles.collectAsState()
    val activeProfileId by store.activeProfileId.collectAsState()
    val quotas by store.categoryQuotas.collectAsState()
    val transactions by store.transactions.collectAsState()
    val categories by store.categories.collectAsState()

    var showMonthPicker by remember { mutableStateOf(false) }
    var showQuotaSheet by remember { mutableStateOf(false) }
    var editingQuota by remember { mutableStateOf<CategoryQuotaEnvelope?>(null) }
    var redeemTarget by remember { mutableStateOf<CategoryQuotaEnvelope?>(null) }
    var deleteTarget by remember { mutableStateOf<CategoryQuotaEnvelope?>(null) }

    val envelopes = remember(selectedMonth, quotas, transactions, categories, profiles, activeProfileId) {
        store.calculateQuotaEnvelopes(selectedMonth)
    }

    Column(modifier = Modifier.fillMaxSize().background(LiquidColors.background(true))) {
        HubSubTopBar(
            title = "Cotas por Categoria",
            onBack = onBack,
            trailingIcon = Icons.Rounded.Add,
            onTrailingClick = { editingQuota = null; showQuotaSheet = true }
        )

        PeriodNavigatorBar(
            title = AppFormatters.monthYear(selectedMonth),
            onPrevious = { store.changeMonth(-1) },
            onNext = { store.changeMonth(1) },
            onSelectPeriod = { showMonthPicker = true }
        )

        Spacer(Modifier.height(8.dp))

        if (envelopes.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Inventory2, contentDescription = null, tint = LiquidColors.textSecondary.copy(alpha = 0.5f), modifier = Modifier.size(44.dp))
                    Text("Nenhuma cota cadastrada", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold)
                    Text("Cadastre cotas recorrentes como Gás, Faxina, Delivery ou Galões de Água.", color = LiquidColors.textSecondary, fontSize = 12.5.sp)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(envelopes, key = { it.id }) { env ->
                    QuotaEnvelopeCard(
                        env = env,
                        onEdit = { editingQuota = env; showQuotaSheet = true },
                        onRedeem = { redeemTarget = env },
                        onDelete = { deleteTarget = env }
                    )
                }
            }
        }
    }

    if (showMonthPicker) MonthPickerDialog(selectedMonth, { store.setSelectedMonth(it) }, { showMonthPicker = false })
    if (showQuotaSheet) QuotaEditorSheet(store = store, existingEnvelope = editingQuota, onDismiss = { showQuotaSheet = false })
    redeemTarget?.let { RedeemQuotaSheet(store = store, envelope = it, onDismiss = { redeemTarget = null }) }
    deleteTarget?.let { QuotaDeleteScopeDialog(store = store, envelope = it, selectedMonth = selectedMonth, onDismiss = { deleteTarget = null }) }
}

@Composable
private fun QuotaEnvelopeCard(
    env: CategoryQuotaEnvelope,
    onEdit: () -> Unit,
    onRedeem: () -> Unit,
    onDelete: () -> Unit
) {
    val isInv = env.quotaType == QuotaType.INVESTMENT
    val accent = if (isInv) LiquidColors.emerald else colorFromHex(env.statusColorHex)

    LiquidGlassCard(cornerRadius = 18.dp, padding = 14.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(SymbolIconMapper.resolve(env.iconSymbol), contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(env.name, color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        if (isInv) {
                            Box(Modifier.clip(CircleShape).background(LiquidColors.emerald.copy(alpha = 0.16f)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                                Text("INVESTIMENTO", color = LiquidColors.emerald, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Text(
                        if (isInv) "Total Planejado: ${AppFormatters.currency(env.totalPlannedAmount)}"
                        else "${env.consumedUnits} de ${env.plannedQuantity} consumidas • Unitário: ${AppFormatters.currency(env.estimatedUnitPrice)}",
                        color = LiquidColors.textSecondary,
                        fontSize = 11.5.sp
                    )
                }
                Box(Modifier.clip(CircleShape).background(accent.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 3.dp)) {
                    Text(env.statusTitle, color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }

            LinearProgressIndicator(
                progress = { env.progressRatio.toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                color = accent,
                trackColor = Color.White.copy(alpha = 0.08f)
            )

            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Restante: ${AppFormatters.currency(env.remainingProvision)}",
                    color = LiquidColors.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onEdit) { Icon(Icons.Rounded.Edit, contentDescription = "Editar", tint = LiquidColors.primaryBlue, modifier = Modifier.size(18.dp)) }
                IconButton(onClick = onDelete) { Icon(Icons.Rounded.Delete, contentDescription = "Excluir", tint = LiquidColors.crimson, modifier = Modifier.size(18.dp)) }
                Button(
                    onClick = onRedeem,
                    colors = ButtonDefaults.buttonColors(containerColor = accent),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(if (isInv) "Aportar" else "Baixar Cota", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProvisionEditorSheet(
    store: FinancialDataStore,
    preselectedCategory: CategoryItem?,
    onDismiss: () -> Unit
) {
    val selectedMonth by store.selectedMonth.collectAsState()
    val categories by store.categories.collectAsState()
    val expenseCats = categories.filter { it.type == TransactionType.EXPENSE }
    val ld = store.localDate(selectedMonth)
    val existingEnv = preselectedCategory?.let { cat -> store.provisionEnvelopes(selectedMonth).firstOrNull { it.category.id == cat.id } }

    var catId by remember { mutableStateOf(preselectedCategory?.id ?: expenseCats.firstOrNull()?.id) }
    var amountText by remember { mutableStateOf(if (existingEnv != null) AppFormatters.currency(existingEnv.estimatedAmount) else "") }
    var repeatFuture by remember { mutableStateOf(true) }
    var showDeleteScopeDialog by remember { mutableStateOf(false) }

    val parsedAmount = AppFormatters.parseAmount(amountText) ?: 0.0

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xFF161B26)) {
        Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss) { Text("Cancelar") }
                Text("Definir Meta de Teto", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold)
                TextButton(
                    enabled = catId != null && parsedAmount > 0,
                    onClick = {
                        catId?.let { store.setProvision(it, parsedAmount, ld.year, ld.monthValue, repeatFuture) }
                        onDismiss()
                    }
                ) { Text("Salvar", color = LiquidColors.purple, fontWeight = FontWeight.Bold) }
            }

            if (preselectedCategory != null) {
                Text("Categoria: ${preselectedCategory.name}", color = LiquidColors.textPrimary, fontWeight = FontWeight.SemiBold)
            } else {
                SimpleDropdownSelector(
                    label = "Categoria",
                    selectedLabel = expenseCats.firstOrNull { it.id == catId }?.name ?: "Selecione",
                    options = expenseCats.map { it.id to it.name },
                    onSelect = { catId = it }
                )
            }

            BrlCurrencyTextField(valueText = amountText, onValueChange = { amountText = it }, label = "Valor Previsto", modifier = Modifier.fillMaxWidth())

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Repetir para os próximos meses", color = LiquidColors.textPrimary)
                Switch(checked = repeatFuture, onCheckedChange = { repeatFuture = it })
            }

            if (preselectedCategory != null) {
                OutlinedButton(
                    onClick = { showDeleteScopeDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = LiquidColors.crimson)
                ) { Text("Excluir Teto de Gastos") }
            }
        }
    }

    if (showDeleteScopeDialog && preselectedCategory != null) {
        AlertDialog(
            onDismissRequest = { showDeleteScopeDialog = false },
            containerColor = Color(0xFF161B26),
            title = { Text("Excluir Teto: ${preselectedCategory.name}", color = LiquidColors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        store.deleteCategoryProvision(preselectedCategory.id, selectedMonth, ProvisionDeleteScope.ONLY_THIS_MONTH)
                        showDeleteScopeDialog = false; onDismiss()
                    }) { Text("Excluir somente deste mês", color = LiquidColors.textPrimary) }
                    TextButton(onClick = {
                        store.deleteCategoryProvision(preselectedCategory.id, selectedMonth, ProvisionDeleteScope.FROM_THIS_MONTH_ONWARD)
                        showDeleteScopeDialog = false; onDismiss()
                    }) { Text("Excluir deste mês em diante", color = LiquidColors.amber) }
                    TextButton(onClick = {
                        store.deleteCategoryProvision(preselectedCategory.id, selectedMonth, ProvisionDeleteScope.ALL_OCCURRENCES)
                        showDeleteScopeDialog = false; onDismiss()
                    }) { Text("Excluir todas as ocorrências", color = LiquidColors.crimson) }
                }
            },
            confirmButton = { TextButton(onClick = { showDeleteScopeDialog = false }) { Text("Cancelar") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuotaEditorSheet(
    store: FinancialDataStore,
    existingEnvelope: CategoryQuotaEnvelope?,
    onDismiss: () -> Unit
) {
    val selectedMonth by store.selectedMonth.collectAsState()
    val categories by store.categories.collectAsState()
    val investments by store.investments.collectAsState()
    val ld = store.localDate(selectedMonth)
    val expenseCats = categories.filter { it.type == TransactionType.EXPENSE }

    var quotaType by remember { mutableStateOf(existingEnvelope?.quotaType ?: QuotaType.EXPENSE) }
    var name by remember { mutableStateOf(existingEnvelope?.name ?: "") }
    var catId by remember { mutableStateOf(existingEnvelope?.category?.id ?: expenseCats.firstOrNull()?.id) }
    var invId by remember { mutableStateOf(existingEnvelope?.linkedInvestmentId ?: investments.firstOrNull()?.id) }
    var qty by remember { mutableIntStateOf(existingEnvelope?.plannedQuantity ?: 1) }
    var priceText by remember { mutableStateOf(if (existingEnvelope != null) AppFormatters.currency(existingEnvelope.estimatedUnitPrice) else "") }
    var repeatFuture by remember { mutableStateOf(existingEnvelope?.repeatForFutureMonths ?: true) }
    var showScopeChoice by remember { mutableStateOf(false) }

    val parsedPrice = AppFormatters.parseAmount(priceText) ?: 0.0
    val isInv = quotaType == QuotaType.INVESTMENT
    val canSave = parsedPrice > 0.0 && (if (isInv) invId != null else name.trim().isNotEmpty() && catId != null)

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xFF161B26)) {
        Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss) { Text("Cancelar") }
                Text(
                    if (existingEnvelope == null) (if (isInv) "Novo Planejamento" else "Nova Cota")
                    else (if (isInv) "Editar Planejamento" else "Editar Cota"),
                    color = LiquidColors.textPrimary,
                    fontWeight = FontWeight.Bold
                )
                TextButton(
                    enabled = canSave,
                    onClick = {
                        if (existingEnvelope != null && existingEnvelope.repeatForFutureMonths) {
                            showScopeChoice = true
                        } else if (existingEnvelope != null) {
                            val resolvedName = if (isInv) "Aporte ${investments.firstOrNull { it.id == invId }?.name ?: "Investimento"}" else name.trim()
                            store.saveCategoryQuota(
                                seriesId = existingEnvelope.seriesId,
                                name = resolvedName,
                                categoryId = catId ?: store.investmentDepositCategoryId(),
                                plannedQuantity = if (isInv) 1 else qty,
                                estimatedUnitPrice = parsedPrice,
                                year = ld.year,
                                month = ld.monthValue,
                                repeatForFutureMonths = repeatFuture,
                                scope = ProvisionEditScope.THIS_AND_FUTURE_MONTHS,
                                quotaType = quotaType,
                                linkedInvestmentId = if (isInv) invId else null
                            )
                            onDismiss()
                        } else {
                            val resolvedName = if (isInv) "Aporte ${investments.firstOrNull { it.id == invId }?.name ?: "Investimento"}" else name.trim()
                            store.createQuota(
                                name = resolvedName,
                                categoryId = catId ?: store.investmentDepositCategoryId(),
                                plannedQuantity = if (isInv) 1 else qty,
                                estimatedUnitPrice = parsedPrice,
                                year = ld.year,
                                month = ld.monthValue,
                                repeatForFutureMonths = repeatFuture,
                                quotaType = quotaType,
                                linkedInvestmentId = if (isInv) invId else null
                            )
                            onDismiss()
                        }
                    }
                ) { Text("Salvar", color = LiquidColors.primaryBlue, fontWeight = FontWeight.Bold) }
            }

            if (existingEnvelope == null) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(selected = !isInv, onClick = { quotaType = QuotaType.EXPENSE }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("Cota de Despesa", fontSize = 12.sp) }
                    SegmentedButton(selected = isInv, onClick = { quotaType = QuotaType.INVESTMENT }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("Planej. Investimento", fontSize = 12.sp) }
                }
            }

            if (isInv) {
                if (investments.isEmpty()) {
                    Text("Nenhum investimento cadastrado. Cadastre um investimento primeiro.", color = LiquidColors.crimson, fontSize = 12.5.sp)
                } else {
                    SimpleDropdownSelector(
                        label = "Investimento de Destino",
                        selectedLabel = investments.firstOrNull { it.id == invId }?.name ?: "Selecione",
                        options = investments.map { it.id to it.name },
                        onSelect = { invId = it }
                    )
                }
            } else {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nome (ex: Botijão de Gás, Faxina)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = LiquidColors.textPrimary, unfocusedTextColor = LiquidColors.textPrimary)
                )
                SimpleDropdownSelector(
                    label = "Categoria",
                    selectedLabel = expenseCats.firstOrNull { it.id == catId }?.name ?: "Selecione",
                    options = expenseCats.map { it.id to it.name },
                    onSelect = { catId = it }
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Quantidade Mensal: $qty", color = LiquidColors.textPrimary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { if (qty > 1) qty-- }) { Text("-") }
                        OutlinedButton(onClick = { if (qty < 100) qty++ }) { Text("+") }
                    }
                }
            }

            BrlCurrencyTextField(
                valueText = priceText,
                onValueChange = { priceText = it },
                label = if (isInv) "Valor a Guardar" else "Preço Unitário Estimado",
                modifier = Modifier.fillMaxWidth()
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Repetir para os meses seguintes", color = LiquidColors.textPrimary)
                Switch(checked = repeatFuture, onCheckedChange = { repeatFuture = it })
            }
        }
    }

    if (showScopeChoice && existingEnvelope != null) {
        AlertDialog(
            onDismissRequest = { showScopeChoice = false },
            containerColor = Color(0xFF161B26),
            title = { Text("Escopo da Alteração da Cota", color = LiquidColors.textPrimary) },
            text = {
                val resolvedName = if (isInv) "Aporte ${investments.firstOrNull { it.id == invId }?.name ?: "Investimento"}" else name.trim()
                Column {
                    TextButton(onClick = {
                        store.saveCategoryQuota(
                            existingEnvelope.seriesId, resolvedName, catId ?: store.investmentDepositCategoryId(),
                            if (isInv) 1 else qty, parsedPrice, ld.year, ld.monthValue, repeatFuture,
                            ProvisionEditScope.ONLY_THIS_MONTH, quotaType, if (isInv) invId else null
                        )
                        showScopeChoice = false; onDismiss()
                    }) { Text("Aplicar somente a este mês", color = LiquidColors.textPrimary) }
                    TextButton(onClick = {
                        store.saveCategoryQuota(
                            existingEnvelope.seriesId, resolvedName, catId ?: store.investmentDepositCategoryId(),
                            if (isInv) 1 else qty, parsedPrice, ld.year, ld.monthValue, repeatFuture,
                            ProvisionEditScope.THIS_AND_FUTURE_MONTHS, quotaType, if (isInv) invId else null
                        )
                        showScopeChoice = false; onDismiss()
                    }) { Text("Aplicar a este e a todos os meses futuros", color = LiquidColors.primaryBlue) }
                }
            },
            confirmButton = { TextButton(onClick = { showScopeChoice = false }) { Text("Cancelar") } }
        )
    }
}

@Composable
private fun RedeemQuotaSheet(
    store: FinancialDataStore,
    envelope: CategoryQuotaEnvelope,
    onDismiss: () -> Unit
) {
    val profiles by store.profiles.collectAsState()
    val activeProfileId by store.activeProfileId.collectAsState()
    val allAccounts by store.accounts.collectAsState()
    val accounts = remember(allAccounts, profiles, activeProfileId) { store.activeAccounts }
    val selectedMonth by store.selectedMonth.collectAsState()
    val isInv = envelope.quotaType == QuotaType.INVESTMENT
    var units by remember(envelope.id) { mutableIntStateOf(1) }
    val initialPrice = if (isInv) max(0.01, envelope.remainingProvision.takeIf { it > 0 } ?: envelope.estimatedUnitPrice) else envelope.estimatedUnitPrice
    var totalText by remember(envelope.id) { mutableStateOf(AppFormatters.currency(initialPrice)) }
    var accountId by remember(envelope.id, accounts) { mutableStateOf(accounts.firstOrNull()?.id) }

    val parsedTotal = AppFormatters.parseAmount(totalText) ?: initialPrice
    val effectiveRedeemDate = if (store.yearMonthKey(store.effectiveCurrentDateMillis) == store.yearMonthKey(selectedMonth)) {
        store.effectiveCurrentDateMillis
    } else {
        selectedMonth
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF161B26),
        title = { Text(if (isInv) "Realizar Aporte" else "Dar Baixa em Cota", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(envelope.name, color = LiquidColors.primaryBlue, fontWeight = FontWeight.Bold)
                if (!isInv) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Unidades: $units", color = LiquidColors.textPrimary)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                if (units > 1) {
                                    units--
                                    totalText = AppFormatters.currency(envelope.estimatedUnitPrice * units)
                                }
                            }) { Text("-") }
                            OutlinedButton(onClick = {
                                if (units < 10) {
                                    units++
                                    totalText = AppFormatters.currency(envelope.estimatedUnitPrice * units)
                                }
                            }) { Text("+") }
                        }
                    }
                }
                BrlCurrencyTextField(
                    valueText = totalText,
                    onValueChange = { totalText = it },
                    label = if (isInv) "Valor a Aportar" else "Valor Total a Debitar",
                    modifier = Modifier.fillMaxWidth()
                )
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
                enabled = accountId != null && parsedTotal > 0,
                onClick = {
                    accountId?.let { accId ->
                        val unitOverride = parsedTotal / units.toDouble()
                        store.redeemQuotaUnits(envelope.ruleId, units, accId, effectiveRedeemDate, unitOverride)
                    }
                    onDismiss()
                }
            ) { Text(if (isInv) "Confirmar Aporte" else "Confirmar Baixa", color = LiquidColors.emerald, fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

@Composable
private fun QuotaDeleteScopeDialog(
    store: FinancialDataStore,
    envelope: CategoryQuotaEnvelope,
    selectedMonth: Long,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF161B26),
        title = { Text("Excluir Cota: ${envelope.name}", color = LiquidColors.textPrimary) },
        text = {
            Column {
                TextButton(onClick = { store.deleteCategoryQuota(envelope.seriesId, selectedMonth, ProvisionDeleteScope.ONLY_THIS_MONTH); onDismiss() }) {
                    Text("Excluir somente deste mês", color = LiquidColors.textPrimary)
                }
                TextButton(onClick = { store.deleteCategoryQuota(envelope.seriesId, selectedMonth, ProvisionDeleteScope.FROM_THIS_MONTH_ONWARD); onDismiss() }) {
                    Text("Excluir deste mês em diante", color = LiquidColors.amber)
                }
                TextButton(onClick = { store.deleteCategoryQuota(envelope.seriesId, selectedMonth, ProvisionDeleteScope.ALL_OCCURRENCES); onDismiss() }) {
                    Text("Excluir todas as ocorrências", color = LiquidColors.crimson)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}
