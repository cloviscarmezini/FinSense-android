package br.com.finsense.android

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import br.com.finsense.android.designsystem.AppFormatters
import br.com.finsense.android.designsystem.LiquidColors
import br.com.finsense.android.ui.dashboard.DashboardScreen
import br.com.finsense.android.ui.financehub.FinanceHubDestination
import br.com.finsense.android.ui.financehub.FinanceHubScreen
import br.com.finsense.android.ui.navigation.AppTab
import br.com.finsense.android.ui.navigation.SplashOverlayScreen
import br.com.finsense.android.ui.settings.SettingsScreen
import br.com.finsense.android.ui.transactions.TransactionsListScreen
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

        val app = application as FinSenseApplication
        handleDeepLinkIntent(intent, app)

        setContent {
            val darkScheme = darkColorScheme(
                primary = LiquidColors.primaryBlue,
                background = LiquidColors.background(true),
                surface = LiquidColors.cardFill(true),
                onPrimary = Color.White,
                onBackground = LiquidColors.textPrimary,
                onSurface = LiquidColors.textPrimary
            )

            MaterialTheme(colorScheme = darkScheme) {
                FinSenseRootScreen(app = app)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDeepLinkIntent(intent, application as FinSenseApplication)
    }

    private fun handleDeepLinkIntent(intent: Intent?, app: FinSenseApplication) {
        val data: Uri = intent?.data ?: return
        if (data.scheme != "finsense" || data.host != "log-purchase") return
        val amountRaw = data.getQueryParameter("amount") ?: return
        val amount = AppFormatters.parseAmount(amountRaw) ?: amountRaw.toDoubleOrNull() ?: return
        val merchant = data.getQueryParameter("merchant") ?: "Compra Google Wallet"
        val card = data.getQueryParameter("card")
        lifecycleScope.launch {
            app.walletCoordinator.recordWalletPayTransaction(
                amount = amount,
                merchant = merchant,
                cardName = card,
                triggerBackgroundSync = true
            )
        }
    }
}

@Composable
fun FinSenseRootScreen(app: FinSenseApplication) {
    var showSplash by remember { mutableStateOf(true) }
    val tabs = AppTab.entries
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { tabs.size })
    val scope = rememberCoroutineScope()
    var hubExternalDestination by remember { mutableStateOf<FinanceHubDestination?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(LiquidColors.background(true))
    ) {
        Scaffold(
            containerColor = LiquidColors.background(true),
            bottomBar = {
                // NavigationBar nativa Material 3 com estética Liquid Glass + sincronizada com HorizontalPager (swipe entre abas estilo Apple Music)
                NavigationBar(
                    containerColor = Color(0xE0121824),
                    tonalElevation = 0.dp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                        .border(
                            0.8.dp,
                            Color.White.copy(alpha = 0.14f),
                            RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
                        )
                ) {
                    tabs.forEachIndexed { idx, tab ->
                        val selected = pagerState.currentPage == idx
                        NavigationBarItem(
                            selected = selected,
                            onClick = { scope.launch { pagerState.animateScrollToPage(idx) } },
                            icon = { Icon(tab.icon, contentDescription = tab.title) },
                            label = {
                                Text(
                                    text = tab.title,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Color.White,
                                selectedTextColor = LiquidColors.primaryBlue,
                                indicatorColor = LiquidColors.primaryBlue,
                                unselectedIconColor = LiquidColors.textSecondary,
                                unselectedTextColor = LiquidColors.textSecondary
                            )
                        )
                    }
                }
            }
        ) { innerPadding ->
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) { page ->
                when (tabs[page]) {
                    AppTab.DASHBOARD -> DashboardScreen(
                        store = app.dataStore,
                        syncService = app.syncService,
                        authService = app.authService,
                        onNavigateToCreditCards = { cardId ->
                            hubExternalDestination = FinanceHubDestination.CreditCards(cardId)
                            scope.launch { pagerState.animateScrollToPage(AppTab.FINANCE_HUB.ordinal) }
                        }
                    )
                    AppTab.TRANSACTIONS -> TransactionsListScreen(
                        store = app.dataStore,
                        syncService = app.syncService,
                        authService = app.authService,
                        isCurrentlyVisible = pagerState.currentPage == AppTab.TRANSACTIONS.ordinal
                    )
                    AppTab.FINANCE_HUB -> FinanceHubScreen(
                        store = app.dataStore,
                        syncService = app.syncService,
                        authService = app.authService,
                        externalDestination = hubExternalDestination,
                        onConsumeExternalDestination = { hubExternalDestination = null }
                    )
                    AppTab.SETTINGS -> SettingsScreen(
                        store = app.dataStore,
                        syncService = app.syncService,
                        authService = app.authService,
                        walletCoordinator = app.walletCoordinator
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = showSplash,
            exit = fadeOut(tween(350))
        ) {
            SplashOverlayScreen(onFinished = { showSplash = false })
        }
    }
}
