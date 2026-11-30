package br.com.finsense.android

import android.app.Application
import br.com.finsense.android.services.*
import java.io.File

class FinSenseApplication : Application() {
    lateinit var storage: KeyValueStorage
        private set
    lateinit var apiClient: BackendApiClient
        private set
    lateinit var authService: AuthService
        private set
    lateinit var dataStore: FinancialDataStore
        private set
    lateinit var syncService: CloudSyncService
        private set
    lateinit var walletCoordinator: WalletPayAutomationCoordinator
        private set

    override fun onCreate() {
        super.onCreate()
        storage = AndroidPreferencesStorage(this)
        apiClient = BackendApiClient(storage)
        authService = AuthService(storage = storage, apiClient = apiClient, enableBackgroundLoop = true)

        val dbFile = File(filesDir, "financial_database.json")
        val attachmentsDir = File(filesDir, "Attachments")
        dataStore = FinancialDataStore(databaseFile = dbFile, attachmentsDir = attachmentsDir, storage = storage)

        val outboxFile = File(filesDir, "sync_outbox_queue.json")
        syncService = CloudSyncService(
            outboxFile = outboxFile,
            storage = storage,
            apiClient = apiClient,
            store = dataStore,
            authService = authService
        )
        dataStore.cloudSyncService = syncService

        walletCoordinator = WalletPayAutomationCoordinator(storage).also {
            it.configure(dataStore, syncService)
        }
    }
}
