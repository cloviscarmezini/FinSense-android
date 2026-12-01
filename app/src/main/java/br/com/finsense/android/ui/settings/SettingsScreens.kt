package br.com.finsense.android.ui.settings

import android.content.ComponentName
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.finsense.android.designsystem.*
import br.com.finsense.android.models.FinancialProfile
import br.com.finsense.android.models.SyncStatus
import br.com.finsense.android.services.*
import br.com.finsense.android.ui.financehub.HubSubTopBar
import br.com.finsense.android.ui.navigation.LiquidTopBar
import br.com.finsense.android.ui.transactions.SimpleDropdownSelector
import kotlinx.coroutines.launch
import java.util.UUID

private enum class SettingsSubDestination {
    MAIN, CLOUD_SYNC, WALLET_PAY, PROFILES
}

@Composable
fun SettingsScreen(
    store: FinancialDataStore,
    syncService: CloudSyncService,
    authService: AuthService,
    walletCoordinator: WalletPayAutomationCoordinator
) {
    var subDest by remember { mutableStateOf(SettingsSubDestination.MAIN) }
    var showAuthSheet by remember { mutableStateOf(false) }
    var showResetSheet by remember { mutableStateOf(false) }
    var showLogoutConfirm by remember { mutableStateOf(false) }

    val isAuth by authService.isAuthenticated.collectAsState()
    val currentUser by authService.currentUser.collectAsState()
    val isSyncEnabled by syncService.isEnabledFlow.collectAsState()
    val hideBalances by store.isHideBalancesEnabled.collectAsState()
    val scope = rememberCoroutineScope()

    when (subDest) {
        SettingsSubDestination.CLOUD_SYNC -> CloudSyncSettingsScreen(
            store = store,
            syncService = syncService,
            onBack = { subDest = SettingsSubDestination.MAIN }
        )
        SettingsSubDestination.WALLET_PAY -> WalletPaySetupScreen(
            store = store,
            coordinator = walletCoordinator,
            onBack = { subDest = SettingsSubDestination.MAIN }
        )
        SettingsSubDestination.PROFILES -> ProfilesManagerScreen(
            store = store,
            onBack = { subDest = SettingsSubDestination.MAIN }
        )
        SettingsSubDestination.MAIN -> {
            Column(modifier = Modifier.fillMaxSize().background(LiquidColors.background(true))) {
                LiquidTopBar(
                    title = "Ajustes",
                    subtitle = "Configurações e conectividade",
                    store = store,
                    syncService = syncService,
                    authService = authService
                )

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Conta / Auth
                    item {
                        if (!isAuth) {
                            LiquidGlassCard(
                                cornerRadius = 18.dp,
                                padding = 16.dp,
                                modifier = Modifier.fillMaxWidth().clickable { showAuthSheet = true }
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Box(
                                        modifier = Modifier.size(44.dp).clip(CircleShape).background(LiquidColors.primaryBlue.copy(alpha = 0.2f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.Person, contentDescription = null, tint = LiquidColors.primaryBlue)
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Entrar ou Criar Conta", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                        Text("Conecte sua conta para habilitar IA e Sincronização", color = LiquidColors.textSecondary, fontSize = 12.sp)
                                    }
                                    Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = LiquidColors.textSecondary)
                                }
                            }
                        } else {
                            val fullName = currentUser?.fullName?.ifBlank { "Usuário FinSense" } ?: "Usuário FinSense"
                            val initials = fullName.split(" ").filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }.ifBlank { "FS" }
                            LiquidGlassCard(cornerRadius = 18.dp, padding = 16.dp) {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Box(
                                            modifier = Modifier.size(44.dp).clip(CircleShape).background(LiquidColors.primaryBlue.copy(alpha = 0.25f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(initials, color = LiquidColors.primaryBlue, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text(fullName, color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                                Box(Modifier.clip(CircleShape).background(LiquidColors.emerald.copy(alpha = 0.16f)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                                                    Text("Online", color = LiquidColors.emerald, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                            Text(currentUser?.email ?: "", color = LiquidColors.textSecondary, fontSize = 12.sp)
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = { showLogoutConfirm = true },
                                        modifier = Modifier.fillMaxWidth(),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = LiquidColors.crimson)
                                    ) {
                                        Text("Encerrar Sessão", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }

                    // Cloud Sync (apenas autenticado)
                    if (isAuth) {
                        item {
                            LiquidGlassCard(
                                cornerRadius = 18.dp,
                                padding = 14.dp,
                                modifier = Modifier.fillMaxWidth().clickable { subDest = SettingsSubDestination.CLOUD_SYNC }
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Box(Modifier.size(38.dp).clip(CircleShape).background(LiquidColors.primaryBlue.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                                        Icon(Icons.Rounded.CloudSync, contentDescription = null, tint = LiquidColors.primaryBlue)
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Sincronização em Nuvem", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                                        Text(
                                            if (isSyncEnabled) "Sincronização ativa • Two-Way Push/Pull" else "Desativada (100% Offline)",
                                            color = LiquidColors.textSecondary,
                                            fontSize = 12.sp
                                        )
                                    }
                                    Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = LiquidColors.textSecondary)
                                }
                            }
                        }
                    }

                    // Perfis Financeiros (Workspaces)
                    item {
                        val profiles by store.profiles.collectAsState()
                        val activeProfileId by store.activeProfileId.collectAsState()
                        val activeProf = remember(profiles, activeProfileId) { store.activeProfile }
                        LiquidGlassCard(
                            cornerRadius = 18.dp,
                            padding = 14.dp,
                            modifier = Modifier.fillMaxWidth().clickable { subDest = SettingsSubDestination.PROFILES }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Box(
                                    Modifier.size(38.dp).clip(CircleShape).background(colorFromHex(activeProf?.accentColorHex ?: "#3B82F6").copy(alpha = 0.18f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.Groups, contentDescription = null, tint = colorFromHex(activeProf?.accentColorHex ?: "#3B82F6"))
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Perfis Financeiros", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                                    Text("${store.selectableProfiles.size} workspaces • Ativo: ${activeProf?.name ?: "Casa"}", color = LiquidColors.textSecondary, fontSize = 12.sp)
                                }
                                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = LiquidColors.textSecondary)
                            }
                        }
                    }

                    // Google Wallet / Notificações de Pagamento
                    item {
                        LiquidGlassCard(
                            cornerRadius = 18.dp,
                            padding = 14.dp,
                            modifier = Modifier.fillMaxWidth().clickable { subDest = SettingsSubDestination.WALLET_PAY }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Box(Modifier.size(38.dp).clip(CircleShape).background(LiquidColors.indigo.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.Contactless, contentDescription = null, tint = LiquidColors.indigo)
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Automação Google Wallet / Pay", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                                    Text("Mapeamento de cartões e captura automática por notificação", color = LiquidColors.textSecondary, fontSize = 12.sp)
                                }
                                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = LiquidColors.textSecondary)
                            }
                        }
                    }

                    // Privacidade
                    item {
                        LiquidGlassCard(cornerRadius = 18.dp, padding = 14.dp) {
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Icon(Icons.Rounded.VisibilityOff, contentDescription = null, tint = LiquidColors.textSecondary)
                                    Text("Ocultar Saldos por Padrão", color = LiquidColors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                }
                                Switch(checked = hideBalances, onCheckedChange = { store.setHideBalancesEnabled(it) })
                            }
                        }
                    }

                    // Reset Database
                    item {
                        LiquidGlassCard(
                            cornerRadius = 18.dp,
                            padding = 14.dp,
                            modifier = Modifier.fillMaxWidth().clickable { showResetSheet = true }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Icon(Icons.Rounded.DeleteForever, contentDescription = null, tint = LiquidColors.crimson)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Recomeçar do Zero", color = LiquidColors.crimson, fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                                    Text("Limpar transações, contas e categorias", color = LiquidColors.textSecondary, fontSize = 12.sp)
                                }
                                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = LiquidColors.textSecondary)
                            }
                        }
                    }

                    // App Info
                    item {
                        LiquidGlassCard(cornerRadius = 18.dp, padding = 14.dp) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                InfoRow("Versão", "1.0.0 (Build 1)")
                                InfoRow("Status da Aplicação", if (isAuth) "Nuvem & IA Ativos" else "100% Local (Offline)")
                                InfoRow("Design System", "Modern Liquid Glass (Material 3)")
                                InfoRow("Arquitetura", "Offline-First Snapshot")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAuthSheet) {
        AuthSheetDialog(
            authService = authService,
            syncService = syncService,
            onDismiss = { showAuthSheet = false }
        )
    }

    if (showResetSheet) {
        ResetFromScratchDialog(
            store = store,
            syncService = syncService,
            authService = authService,
            onDismiss = { showResetSheet = false }
        )
    }

    if (showLogoutConfirm) {
        AlertDialog(
            onDismissRequest = { showLogoutConfirm = false },
            containerColor = Color(0xFF161B26),
            title = { Text("Deseja realmente sair da sua conta?", color = LiquidColors.textPrimary) },
            text = {
                Text(
                    "Ao desconectar, o acesso à IA será pausado e os dados permanecerão salvos localmente no seu dispositivo.",
                    color = LiquidColors.textSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        authService.logout(syncService.baseURLString)
                        syncService.handleAuthChange(false)
                    }
                    showLogoutConfirm = false
                }) { Text("Encerrar Sessão", color = LiquidColors.crimson, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { showLogoutConfirm = false }) { Text("Cancelar") } }
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = LiquidColors.textSecondary, fontSize = 12.5.sp)
        Text(value, color = LiquidColors.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthSheetDialog(
    authService: AuthService,
    syncService: CloudSyncService,
    onDismiss: () -> Unit
) {
    var isRegister by remember { mutableStateOf(false) }
    var fullName by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    val isLoading by authService.isLoading.collectAsState()
    val errorMsg by authService.errorMessage.collectAsState()
    val scope = rememberCoroutineScope()

    val canSubmit = !isLoading && email.trim().isNotEmpty() && password.isNotEmpty() && (!isRegister || fullName.trim().isNotEmpty())

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xFF161B26)) {
        Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (isRegister) "Cadastrar" else "Autenticação", color = LiquidColors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(selected = !isRegister, onClick = { isRegister = false }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("Entrar") }
                SegmentedButton(selected = isRegister, onClick = { isRegister = true }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("Criar Conta") }
            }

            if (isRegister) {
                OutlinedTextField(
                    value = fullName,
                    onValueChange = { fullName = it },
                    label = { Text("Nome Completo") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = LiquidColors.textPrimary, unfocusedTextColor = LiquidColors.textPrimary)
                )
            }
            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("E-mail") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = LiquidColors.textPrimary, unfocusedTextColor = LiquidColors.textPrimary)
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Senha") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = LiquidColors.textPrimary, unfocusedTextColor = LiquidColors.textPrimary)
            )

            errorMsg?.let { err ->
                Text(err, color = LiquidColors.crimson, fontSize = 12.5.sp)
            }

            Button(
                enabled = canSubmit,
                onClick = {
                    scope.launch {
                        val ok = if (isRegister) {
                            authService.register(syncService.baseURLString, fullName, email, password)
                        } else {
                            authService.login(syncService.baseURLString, email, password)
                        }
                        if (ok) {
                            syncService.handleAuthChange(true)
                            onDismiss()
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = LiquidColors.primaryBlue)
            ) {
                if (isLoading) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                } else {
                    Text(if (isRegister) "Cadastrar e Entrar" else "Entrar", fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun CloudSyncSettingsScreen(
    store: FinancialDataStore,
    syncService: CloudSyncService,
    onBack: () -> Unit
) {
    val isEnabled by syncService.isEnabledFlow.collectAsState()
    val syncStatus by syncService.syncStatus.collectAsState()
    val isSyncing by syncService.isSyncing.collectAsState()
    val pending by syncService.pendingMutationsCount.collectAsState()
    val lastSync by syncService.lastSyncDate.collectAsState()
    val hasRemote by syncService.hasRemoteUpdates.collectAsState()
    var showFullUploadConfirm by remember { mutableStateOf(false) }

    val statusText = when (val st = syncStatus) {
        is SyncStatus.Synced -> "Sincronizado"
        is SyncStatus.Syncing -> "Sincronizando..."
        is SyncStatus.RemoteUpdatesAvailable -> "Atualizações na nuvem (rev. ${st.latestRevision})"
        is SyncStatus.OutOfSync -> "${st.pendingCount} pendente(s) • ${st.reason}"
        is SyncStatus.AuthError -> "Erro de autenticação: ${st.message}"
        is SyncStatus.Disabled -> "Desativado"
    }

    Column(modifier = Modifier.fillMaxSize().background(LiquidColors.background(true))) {
        HubSubTopBar(title = "Sincronização em Nuvem", onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                LiquidGlassCard(cornerRadius = 18.dp, padding = 14.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Habilitar Sincronização em Nuvem", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold)
                            Switch(checked = isEnabled, onCheckedChange = { syncService.isEnabled = it })
                        }
                        InfoRow("Estado Atual", statusText)
                        lastSync?.let { InfoRow("Última Sincronização", AppFormatters.dateTime(it, store.zone)) }
                        InfoRow("Mutações Pendentes na Fila", "$pending")
                        InfoRow("Revisão Monotônica do Servidor", "${syncService.lastServerRevision}")
                    }
                }
            }

            item {
                LiquidGlassCard(cornerRadius = 18.dp, padding = 14.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        InfoRow("Ambiente", AppConfiguration.appEnvironment.uppercase())
                        InfoRow("URL da API", syncService.baseURLString)
                        InfoRow("Client ID", syncService.clientId)
                    }
                }
            }

            item {
                Button(
                    onClick = { syncService.performSync() },
                    enabled = isEnabled && !isSyncing,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = LiquidColors.primaryBlue)
                ) {
                    Text(if (hasRemote) "Atualizar da Nuvem" else "Sincronizar Agora", fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { showFullUploadConfirm = true },
                    enabled = isEnabled && !isSyncing,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Enviar Base Local Completa para a Nuvem", color = LiquidColors.amber)
                }
            }
        }
    }

    if (showFullUploadConfirm) {
        AlertDialog(
            onDismissRequest = { showFullUploadConfirm = false },
            containerColor = Color(0xFF161B26),
            title = { Text("Upload da Base Completa", color = LiquidColors.textPrimary) },
            text = { Text("Enfileirar todos os registros locais e enviar ao servidor?", color = LiquidColors.textSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    syncService.queueEntireDatabaseForUpload(store)
                    syncService.performSync()
                    showFullUploadConfirm = false
                }) { Text("Confirmar Envio", color = LiquidColors.primaryBlue, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { showFullUploadConfirm = false }) { Text("Cancelar") } }
        )
    }
}

@Composable
private fun WalletPaySetupScreen(
    store: FinancialDataStore,
    coordinator: WalletPayAutomationCoordinator,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val config by coordinator.configuration.collectAsState()
    val cards by store.creditCards.collectAsState()
    val accounts by store.accounts.collectAsState()

    var aliasName by remember { mutableStateOf("") }
    var targetIsCard by remember { mutableStateOf(true) }
    var selectedCardId by remember { mutableStateOf(cards.firstOrNull()?.id) }
    var selectedAccountId by remember { mutableStateOf(accounts.firstOrNull()?.id) }
    var testAmountText by remember { mutableStateOf(AppFormatters.currency(42.90)) }
    var testMerchant by remember { mutableStateOf("Mercado Teste") }
    var testCardHint by remember { mutableStateOf("") }
    var testFeedback by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val isListenerEnabled = remember(context) {
        val enabled = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: ""
        enabled.contains(ComponentName(context, WalletNotificationListenerService::class.java).flattenToString())
    }

    Column(modifier = Modifier.fillMaxSize().background(LiquidColors.background(true))) {
        HubSubTopBar(title = "Automação Google Wallet / Pay", onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                LiquidGlassCard(cornerRadius = 18.dp, padding = 14.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Como configurar em 3 passos (Android)", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text("Capture compras do Google Wallet e apps bancários automaticamente.", color = LiquidColors.textSecondary, fontSize = 12.sp)
                        Text("1. Toque em 'Abrir Acesso a Notificações' abaixo.", color = LiquidColors.textPrimary, fontSize = 12.5.sp)
                        Text("2. Ative a permissão para 'FinSense • Captura Google Wallet'.", color = LiquidColors.textPrimary, fontSize = 12.5.sp)
                        Text("3. Opcionalmente integre Tasker/Atalhos via deep link finsense://log-purchase?amount=50&merchant=Loja.", color = LiquidColors.textPrimary, fontSize = 12.5.sp)
                        Text(
                            if (isListenerEnabled) "Status: Listener de notificações ATIVO" else "Status: Permissão pendente nas Configurações do Android",
                            color = if (isListenerEnabled) LiquidColors.emerald else LiquidColors.amber,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                        Button(
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = LiquidColors.indigo)
                        ) { Text("Abrir Acesso a Notificações", fontWeight = FontWeight.Bold) }
                    }
                }
            }

            item {
                LiquidGlassCard(cornerRadius = 18.dp, padding = 14.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("De-Para de Cartões da Google Wallet", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                        OutlinedTextField(
                            value = aliasName,
                            onValueChange = { aliasName = it },
                            label = { Text("Nome na Wallet (ex: Itaú Visa 1234)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = LiquidColors.textPrimary, unfocusedTextColor = LiquidColors.textPrimary)
                        )
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            SegmentedButton(selected = targetIsCard, onClick = { targetIsCard = true }, shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text("Cartão de Crédito") }
                            SegmentedButton(selected = !targetIsCard, onClick = { targetIsCard = false }, shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text("Conta Corrente") }
                        }
                        if (targetIsCard) {
                            SimpleDropdownSelector(
                                label = "Cartão de Destino",
                                selectedLabel = cards.firstOrNull { it.id == selectedCardId }?.name ?: "Selecione",
                                options = cards.map { it.id to it.name },
                                onSelect = { selectedCardId = it }
                            )
                        } else {
                            SimpleDropdownSelector(
                                label = "Conta de Destino",
                                selectedLabel = accounts.firstOrNull { it.id == selectedAccountId }?.name ?: "Selecione",
                                options = accounts.map { it.id to it.name },
                                onSelect = { selectedAccountId = it }
                            )
                        }
                        Button(
                            enabled = aliasName.trim().isNotEmpty(),
                            onClick = {
                                coordinator.addOrUpdateAlias(
                                    walletCardName = aliasName,
                                    targetCreditCardId = if (targetIsCard) selectedCardId else null,
                                    targetAccountId = if (!targetIsCard) selectedAccountId else null
                                )
                                aliasName = ""
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = LiquidColors.primaryBlue)
                        ) { Text("Salvar Mapeamento", fontWeight = FontWeight.Bold) }
                    }
                }
            }

            if (config.aliases.isNotEmpty()) {
                items(config.aliases, key = { it.id }) { alias ->
                    val destLabel = alias.targetCreditCardId?.let { cid -> cards.firstOrNull { it.id == cid }?.name?.let { "Cartão: $it" } }
                        ?: alias.targetAccountId?.let { aid -> accounts.firstOrNull { it.id == aid }?.name?.let { "Conta: $it" } }
                        ?: "Destino padrão"
                    LiquidGlassCard(cornerRadius = 14.dp, padding = 12.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(alias.walletCardName, color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold)
                                Text(destLabel, color = LiquidColors.textSecondary, fontSize = 11.5.sp)
                            }
                            IconButton(onClick = { coordinator.removeAlias(alias.id) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Remover", tint = LiquidColors.crimson, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            item {
                LiquidGlassCard(cornerRadius = 18.dp, padding = 14.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Destino Padrão (Fallback)", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Priorizar Cartão de Crédito sem match", color = LiquidColors.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            Switch(
                                checked = config.preferCreditCardFallback,
                                onCheckedChange = { checked -> coordinator.updateConfiguration { it.copy(preferCreditCardFallback = checked) } }
                            )
                        }
                        SimpleDropdownSelector(
                            label = "Cartão Padrão",
                            selectedLabel = cards.firstOrNull { it.id == config.defaultCreditCardId }?.name ?: "Automático (Primeiro Cartão)",
                            options = listOf<Pair<UUID?, String>>(null to "Automático (Primeiro Cartão)") + cards.map { it.id to it.name },
                            onSelect = { id -> coordinator.updateConfiguration { it.copy(defaultCreditCardId = id) } }
                        )
                        SimpleDropdownSelector(
                            label = "Conta Padrão (Débito)",
                            selectedLabel = accounts.firstOrNull { it.id == config.defaultAccountId }?.name ?: "Automático (Primeira Conta)",
                            options = listOf<Pair<UUID?, String>>(null to "Automático (Primeira Conta)") + accounts.map { it.id to it.name },
                            onSelect = { id -> coordinator.updateConfiguration { it.copy(defaultAccountId = id) } }
                        )
                    }
                }
            }

            item {
                LiquidGlassCard(cornerRadius = 18.dp, padding = 14.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Simular Captura Google Wallet", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        BrlCurrencyTextField(valueText = testAmountText, onValueChange = { testAmountText = it }, label = "Valor", modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(
                            value = testMerchant,
                            onValueChange = { testMerchant = it },
                            label = { Text("Estabelecimento") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = LiquidColors.textPrimary, unfocusedTextColor = LiquidColors.textPrimary)
                        )
                        OutlinedTextField(
                            value = testCardHint,
                            onValueChange = { testCardHint = it },
                            label = { Text("Cartão na Wallet (opcional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = LiquidColors.textPrimary, unfocusedTextColor = LiquidColors.textPrimary)
                        )
                        OutlinedButton(
                            onClick = {
                                val amt = AppFormatters.parseAmount(testAmountText) ?: 0.0
                                scope.launch {
                                    val tx = coordinator.recordWalletPayTransaction(
                                        amount = amt,
                                        merchant = testMerchant,
                                        cardName = testCardHint.ifBlank { null },
                                        triggerBackgroundSync = false
                                    )
                                    testFeedback = if (tx != null) "Lançado para revisão: ${tx.name} (${AppFormatters.currency(tx.cleanAmount)})"
                                    else "Informe um valor maior que zero."
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Testar Lançamento Automático", color = LiquidColors.emerald) }
                        testFeedback?.let { Text(it, color = LiquidColors.emerald, fontSize = 12.sp) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResetFromScratchDialog(
    store: FinancialDataStore,
    syncService: CloudSyncService,
    authService: AuthService,
    onDismiss: () -> Unit
) {
    val isAuth by authService.isAuthenticated.collectAsState()
    var resetCloud by remember { mutableStateOf(false) }
    var isResetting by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF161B26),
        title = { Text("Recomeçar do Zero", color = LiquidColors.crimson, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Atenção: Esta ação limpará os dados da sua base no dispositivo.", color = LiquidColors.textSecondary, fontSize = 13.sp)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Zerar dados na nuvem também", color = LiquidColors.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Switch(checked = resetCloud, onCheckedChange = { resetCloud = it }, enabled = isAuth && !isResetting)
                }
                errorMsg?.let { Text(it, color = LiquidColors.crimson, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isResetting,
                onClick = {
                    scope.launch {
                        isResetting = true
                        errorMsg = null
                        try {
                            if (resetCloud && isAuth) {
                                syncService.resetCloudData()
                            }
                            store.resetAllData()
                            onDismiss()
                        } catch (ex: Exception) {
                            errorMsg = "Falha ao zerar dados na nuvem: ${ex.message}"
                        } finally {
                            isResetting = false
                        }
                    }
                }
            ) {
                Text(
                    if (resetCloud && isAuth) "Confirmar e Zerar Base Local e Nuvem" else "Confirmar e Recomeçar do Zero",
                    color = LiquidColors.crimson,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = { TextButton(enabled = !isResetting, onClick = onDismiss) { Text("Cancelar") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfilesManagerScreen(
    store: FinancialDataStore,
    onBack: () -> Unit
) {
    val profiles by store.profiles.collectAsState()
    val activeProfileId by store.activeProfileId.collectAsState()
    var showCreateDialog by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var newAccentHex by remember { mutableStateOf("#8B5CF6") }

    val selectable = remember(profiles) { store.selectableProfiles }
    val archived = remember(profiles) { profiles.filter { it.isArchived } }

    Column(modifier = Modifier.fillMaxSize().background(LiquidColors.background(true))) {
        HubSubTopBar(
            title = "Perfis Financeiros",
            onBack = onBack,
            trailingIcon = Icons.Rounded.Add,
            onTrailingClick = { showCreateDialog = true }
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(selectable, key = { it.id }) { profile ->
                val isActive = profile.id == activeProfileId
                val pColor = colorFromHex(profile.accentColorHex)
                LiquidGlassCard(cornerRadius = 18.dp, padding = 14.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            modifier = Modifier.size(40.dp).clip(CircleShape).background(pColor.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(SymbolIconMapper.resolve(profile.icon), contentDescription = null, tint = pColor)
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(profile.name, color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                if (profile.isMain) {
                                    Text("GLOBAL", color = LiquidColors.primaryBlue, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                                }
                                if (isActive) {
                                    Text("ATIVO", color = LiquidColors.emerald, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            if (!profile.isMain) {
                                val wallet = store.internalWalletAccount(profile.id)
                                val bal = wallet?.let { store.currentBalance(it.id) } ?: 0.0
                                Text("Carteira: ${AppFormatters.currency(bal)}", color = LiquidColors.textSecondary, fontSize = 12.sp)
                            } else {
                                Text("Ledger principal e patrimônio consolidado", color = LiquidColors.textSecondary, fontSize = 12.sp)
                            }
                        }
                        if (!isActive) {
                            OutlinedButton(onClick = { store.switchActiveProfile(profile.id) }) {
                                Text("Ativar", fontSize = 12.sp)
                            }
                        }
                        if (!profile.isMain) {
                            IconButton(onClick = { store.archiveProfile(profile.id) }) {
                                Icon(Icons.Rounded.Archive, contentDescription = "Arquivar", tint = LiquidColors.textSecondary)
                            }
                        }
                    }
                }
            }

            if (archived.isNotEmpty()) {
                item {
                    Text("Arquivados", color = LiquidColors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
                }
                items(archived, key = { it.id }) { profile ->
                    LiquidGlassCard(cornerRadius = 16.dp, padding = 12.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(profile.name, color = LiquidColors.textSecondary, modifier = Modifier.weight(1f))
                            TextButton(onClick = { store.unarchiveProfile(profile.id) }) { Text("Restaurar") }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        val colorChoices = listOf("#8B5CF6", "#10B981", "#F59E0B", "#EC4899", "#06B6D4")
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            containerColor = Color(0xFF161B26),
            title = { Text("Novo Perfil Financeiro", color = LiquidColors.textPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("Nome (ex: Clovis, Brenda)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = LiquidColors.textPrimary, unfocusedTextColor = LiquidColors.textPrimary)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        colorChoices.forEach { hex ->
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(colorFromHex(hex))
                                    .clickable { newAccentHex = hex }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = newName.trim().isNotEmpty(),
                    onClick = {
                        store.createSecondaryProfile(name = newName.trim(), accentColorHex = newAccentHex)
                        newName = ""
                        showCreateDialog = false
                    }
                ) { Text("Criar", color = LiquidColors.emerald, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { showCreateDialog = false }) { Text("Cancelar") } }
        )
    }
}
