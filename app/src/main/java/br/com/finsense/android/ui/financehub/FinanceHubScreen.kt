package br.com.finsense.android.ui.financehub

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.finsense.android.designsystem.*
import br.com.finsense.android.models.CreditContractKind
import br.com.finsense.android.services.*
import br.com.finsense.android.ui.navigation.LiquidTopBar
import br.com.finsense.android.ui.settings.ProfilesManagerScreen
import java.util.UUID

sealed class FinanceHubDestination {
    data object Hub : FinanceHubDestination()
    data object Profiles : FinanceHubDestination()
    data object Accounts : FinanceHubDestination()
    data class CreditCards(val initialCardId: UUID? = null) : FinanceHubDestination()
    data object Categories : FinanceHubDestination()
    data object Investments : FinanceHubDestination()
    data object Debts : FinanceHubDestination()
    data object Loans : FinanceHubDestination()
    data object Financings : FinanceHubDestination()
    data object Provisions : FinanceHubDestination()
    data object Quotas : FinanceHubDestination()
}

@Composable
fun FinanceHubScreen(
    store: FinancialDataStore,
    syncService: CloudSyncService,
    authService: AuthService,
    externalDestination: FinanceHubDestination? = null,
    onConsumeExternalDestination: () -> Unit = {}
) {
    var currentDest by remember { mutableStateOf<FinanceHubDestination>(FinanceHubDestination.Hub) }

    LaunchedEffect(externalDestination) {
        if (externalDestination != null) {
            currentDest = externalDestination
            onConsumeExternalDestination()
        }
    }

    when (val dest = currentDest) {
        is FinanceHubDestination.Profiles -> ProfilesManagerScreen(
            store = store,
            onBack = { currentDest = FinanceHubDestination.Hub }
        )
        is FinanceHubDestination.Accounts -> AccountsManagerScreen(
            store = store,
            onBack = { currentDest = FinanceHubDestination.Hub },
            onOpenCreditCards = { currentDest = FinanceHubDestination.CreditCards(null) }
        )
        is FinanceHubDestination.CreditCards -> CreditCardsManagerScreen(
            store = store,
            initialCardId = dest.initialCardId,
            onBack = { currentDest = FinanceHubDestination.Hub }
        )
        is FinanceHubDestination.Categories -> CategoriesManagerScreen(store = store, onBack = { currentDest = FinanceHubDestination.Hub })
        is FinanceHubDestination.Investments -> InvestmentsManagerScreen(store = store, onBack = { currentDest = FinanceHubDestination.Hub })
        is FinanceHubDestination.Debts -> DebtsManagerScreen(store = store, onBack = { currentDest = FinanceHubDestination.Hub })
        is FinanceHubDestination.Loans -> CreditContractsScreen(store = store, kind = CreditContractKind.LOAN, onBack = { currentDest = FinanceHubDestination.Hub })
        is FinanceHubDestination.Financings -> CreditContractsScreen(store = store, kind = CreditContractKind.FINANCING, onBack = { currentDest = FinanceHubDestination.Hub })
        is FinanceHubDestination.Provisions -> ProvisionsScreen(store = store, onBack = { currentDest = FinanceHubDestination.Hub })
        is FinanceHubDestination.Quotas -> CategoryQuotasScreen(store = store, onBack = { currentDest = FinanceHubDestination.Hub })
        is FinanceHubDestination.Hub -> FinanceHubRootContent(
            store = store,
            syncService = syncService,
            authService = authService,
            onNavigate = { currentDest = it }
        )
    }
}

@Composable
private fun FinanceHubRootContent(
    store: FinancialDataStore,
    syncService: CloudSyncService,
    authService: AuthService,
    onNavigate: (FinanceHubDestination) -> Unit
) {
    val profiles by store.profiles.collectAsState()
    val activeProfileId by store.activeProfileId.collectAsState()
    val allAccounts by store.accounts.collectAsState()
    val accounts = remember(allAccounts, profiles, activeProfileId) { store.activeAccounts }
    val cards by store.creditCards.collectAsState()
    val categories by store.categories.collectAsState()
    val investments by store.investments.collectAsState()
    val debts by store.debts.collectAsState()
    val contracts by store.contracts.collectAsState()
    val quotas by store.categoryQuotas.collectAsState()
    val transactions by store.transactions.collectAsState()

    val totalAccBal = remember(accounts, transactions, activeProfileId) { store.totalCurrentBalance }
    val cardsAvailLimit = remember(cards, transactions) { store.totalCreditCardsAvailableLimit }
    val totalInv = remember(investments) { store.totalInvestedAmount }
    val unpaidDebts = debts.count { !it.isPaid }
    val debtOpenAmt = remember(debts) { store.totalDebtAmount }
    val loanCount = contracts.count { !it.isSettled && it.kind == CreditContractKind.LOAN }
    val finCount = contracts.count { !it.isSettled && it.kind == CreditContractKind.FINANCING }

    Column(modifier = Modifier.fillMaxSize().background(LiquidColors.background(true))) {
        LiquidTopBar(
            title = "Hub Financeiro",
            subtitle = "Gestão completa de módulos e patrimônio",
            store = store,
            syncService = syncService,
            authService = authService
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                val activeProf = store.activeProfile
                HubNavigationCard(
                    title = "Perfis Financeiros",
                    subtitle = "${store.selectableProfiles.size} workspaces • Ativo: ${activeProf?.name ?: "Casa"}",
                    icon = Icons.Rounded.Groups,
                    colorHex = activeProf?.accentColorHex ?: "#3B82F6",
                    onClick = { onNavigate(FinanceHubDestination.Profiles) }
                )
            }
            item {
                HubNavigationCard(
                    title = "Contas Bancárias",
                    subtitle = "${accounts.size} contas • Saldo: ${AppFormatters.currency(totalAccBal)}",
                    icon = Icons.Rounded.AccountBalance,
                    colorHex = "#0284C7",
                    onClick = { onNavigate(FinanceHubDestination.Accounts) }
                )
            }
            if (store.isActiveProfileMain) {
                item {
                    HubNavigationCard(
                        title = "Cartões de Crédito",
                        subtitle = "${cards.size} cartão/cartões • Limite disp.: ${AppFormatters.currency(cardsAvailLimit)}",
                        icon = Icons.Rounded.CreditCard,
                        colorHex = "#6366F1",
                        onClick = { onNavigate(FinanceHubDestination.CreditCards(null)) }
                    )
                }
            }
            item {
                HubNavigationCard(
                    title = "Categorias de Transações",
                    subtitle = "${categories.size} categorias cadastradas",
                    icon = Icons.Rounded.GridView,
                    colorHex = "#6366F1",
                    onClick = { onNavigate(FinanceHubDestination.Categories) }
                )
            }
            if (store.isActiveProfileMain) {
                item {
                    HubNavigationCard(
                        title = "Investimentos & Carteiras",
                        subtitle = "${investments.size} ativos • Total: ${AppFormatters.currency(totalInv)}",
                        icon = Icons.Rounded.TrendingUp,
                        colorHex = "#10B981",
                        onClick = { onNavigate(FinanceHubDestination.Investments) }
                    )
                }
                item {
                    HubNavigationCard(
                        title = "Dívidas & Acordos",
                        subtitle = "$unpaidDebts em aberto • Total: ${AppFormatters.currency(debtOpenAmt)}",
                        icon = Icons.Rounded.GppMaybe,
                        colorHex = "#EF4444",
                        onClick = { onNavigate(FinanceHubDestination.Debts) }
                    )
                }
                item {
                    HubNavigationCard(
                        title = "Empréstimos",
                        subtitle = "$loanCount ativos • Consignado e Pessoal",
                        icon = Icons.Rounded.Payments,
                        colorHex = "#10B981",
                        onClick = { onNavigate(FinanceHubDestination.Loans) }
                    )
                }
                item {
                    HubNavigationCard(
                        title = "Financiamentos",
                        subtitle = "$finCount ativos • Imóvel e Carro (SAC/PRICE)",
                        icon = Icons.Rounded.Home,
                        colorHex = "#F59E0B",
                        onClick = { onNavigate(FinanceHubDestination.Financings) }
                    )
                }
            }
            item {
                HubNavigationCard(
                    title = "Metas & Provisões",
                    subtitle = "Teto mensal por categoria e orçamento",
                    icon = Icons.Rounded.Inbox,
                    colorHex = "#8B5CF6",
                    onClick = { onNavigate(FinanceHubDestination.Provisions) }
                )
            }
            item {
                HubNavigationCard(
                    title = "Cotas por Categoria",
                    subtitle = "${quotas.size} cotas ativas com baixa automática",
                    icon = Icons.Rounded.Inventory2,
                    colorHex = "#EC4899",
                    onClick = { onNavigate(FinanceHubDestination.Quotas) }
                )
            }
        }
    }
}

@Composable
private fun HubNavigationCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    colorHex: String,
    onClick: () -> Unit
) {
    val accent = colorFromHex(colorHex)
    LiquidGlassCard(
        cornerRadius = 18.dp,
        padding = 14.dp,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier.size(42.dp).clip(CircleShape).background(accent.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = LiquidColors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(subtitle, color = LiquidColors.textSecondary, fontSize = 12.sp)
            }
            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = LiquidColors.textSecondary)
        }
    }
}
