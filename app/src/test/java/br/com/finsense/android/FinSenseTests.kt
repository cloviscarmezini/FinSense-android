package br.com.finsense.android

import br.com.finsense.android.designsystem.AppFormatters
import br.com.finsense.android.models.*
import br.com.finsense.android.services.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

class FinSenseTests {

    private lateinit var tempDir: File
    private lateinit var dbFile: File
    private lateinit var outboxFile: File
    private lateinit var storage: InMemoryKeyValueStorage
    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("finsense_android_tests_").toFile()
        dbFile = File(tempDir, "financial_database.json")
        outboxFile = File(tempDir, "cloud_sync_outbox.json")
        storage = InMemoryKeyValueStorage()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    private fun newStore(): FinancialDataStore =
        FinancialDataStore(
            databaseFile = dbFile,
            attachmentsDir = File(tempDir, "attachments"),
            storage = storage,
            zone = zone
        )

    private fun makeDateMillis(year: Int, month: Int, day: Int, hour: Int = 12): Long =
        LocalDate.of(year, month, day).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun testOfflineFirstPersistenceAndReload() {
        val store = newStore()
        val acc = store.createAccount(name = "Nubank Teste", initialBalance = 1500.0)
        assertEquals(1, store.accounts.value.size)

        val categoryId = store.categories.value.first().id
        val tx = store.createTransaction(
            name = "Compras Supermercado",
            amount = 250.0,
            date = System.currentTimeMillis(),
            type = TransactionType.EXPENSE,
            isPaid = true,
            categoryId = categoryId,
            accountId = acc.id
        )
        store.flushPersistenceToDisk()

        assertEquals(1, store.transactions.value.size)
        assertEquals(1250.0, store.accountBalance(acc.id), 0.001)

        val reloaded = newStore()
        assertEquals(1, reloaded.accounts.value.size)
        assertEquals("Nubank Teste", reloaded.accounts.value.first().name)
        assertEquals(1, reloaded.transactions.value.size)
        assertEquals(tx.id, reloaded.transactions.value.first().id)
        assertEquals(1250.0, reloaded.accountBalance(acc.id), 0.001)
    }

    @Test
    fun testExactDuplicatesPreservedWithDistinctUUIDs() {
        val store = newStore()
        val acc = store.createAccount(name = "Itaú Teste", initialBalance = 500.0)
        val categoryId = store.categories.value.first().id
        val now = System.currentTimeMillis()

        val tx1 = store.createTransaction(
            name = "Café da Manhã",
            amount = 15.50,
            date = now,
            type = TransactionType.EXPENSE,
            isPaid = true,
            categoryId = categoryId,
            accountId = acc.id
        )
        val tx2 = store.createTransaction(
            name = "Café da Manhã",
            amount = 15.50,
            date = now,
            type = TransactionType.EXPENSE,
            isPaid = true,
            categoryId = categoryId,
            accountId = acc.id
        )

        assertNotEquals(tx1.id, tx2.id)
        assertEquals(2, store.transactions.value.size)
        assertEquals(500.0 - 31.0, store.accountBalance(acc.id), 0.001)
    }

    @Test
    fun testIntraMonthCashFlowTroughCutoffAndRecovery() {
        val store = newStore()
        val refNow = makeDateMillis(2026, 11, 1)
        store.simulatedCurrentDateMillis = refNow

        val acc = store.createAccount(name = "Itaú Android", initialBalance = 300.0)
        val expCatId = store.categories.value.first { it.type == TransactionType.EXPENSE }.id
        val incCatId = store.categories.value.first { it.type == TransactionType.INCOME }.id

        val txCut = store.createTransaction(
            name = "Aluguel Android",
            amount = 1500.0,
            date = makeDateMillis(2026, 11, 8),
            type = TransactionType.EXPENSE,
            isPaid = false,
            categoryId = expCatId,
            accountId = acc.id
        )
        val txRec = store.createTransaction(
            name = "Salário Android",
            amount = 3000.0,
            date = makeDateMillis(2026, 11, 26),
            type = TransactionType.INCOME,
            isPaid = false,
            categoryId = incCatId,
            accountId = acc.id
        )

        val analysis = store.buildIntraMonthCashFlowAnalysis(refNow)
        assertTrue(analysis.hasIntraMonthDeficit)
        assertTrue(analysis.isTemporaryTrough)
        assertEquals(1800.0, analysis.closingBalance, 0.01)
        assertEquals(-1200.0, analysis.minimumBalance, 0.01)
        assertEquals(txCut.id, analysis.cutoffTransactionId)
        assertEquals(txRec.id, analysis.recoveryTransactionId)
        assertEquals(8, analysis.riskStartDay)
        assertEquals(26, analysis.riskEndDay)
    }

    @Test
    fun testAmortizationExtraordinarySAC() {
        val store = newStore()
        val acc = store.createAccount(name = "CAIXA", initialBalance = 50000.0)

        val contract = store.createContract(
            kind = CreditContractKind.FINANCING,
            name = "Financiamento Imóvel CAIXA",
            amortizationSystem = AmortizationSystem.SAC,
            totalContractedAmount = 200000.0,
            installmentAmount = 2200.0,
            billingDay = 15,
            totalInstallments = 360,
            monthlyInterestRate = 0.85,
            accountId = acc.id
        )

        assertEquals(200000.0, contract.outstandingBalance ?: 0.0, 0.01)

        store.recordAmortization(
            contractId = contract.id,
            amountPaid = 10000.0,
            mode = AmortizationRecalculationMode.REDUCE_TERM,
            accountId = acc.id
        )

        val updated = store.contracts.value.first()
        assertEquals(190000.0, updated.outstandingBalance ?: 0.0, 0.01)
        assertEquals(10000.0, updated.extraAmortizedTotal, 0.01)
        assertEquals(1, updated.amortizationHistory.size)
        assertEquals(40000.0, store.accountBalance(acc.id), 0.01)
    }

    @Test
    fun testCategoryQuotaRedemptionGeneratesRealTransaction() {
        val store = newStore()
        val acc = store.createAccount(name = "Conta Corrente", initialBalance = 1000.0)
        val categoryId = store.categories.value.first { it.type == TransactionType.EXPENSE }.id

        val now = System.currentTimeMillis()
        val ld = store.localDate(now)

        val quota = store.createQuota(
            name = "Galão de Água 20L",
            categoryId = categoryId,
            plannedQuantity = 4,
            estimatedUnitPrice = 15.0,
            year = ld.year,
            month = ld.monthValue
        )
        assertEquals(4, quota.plannedQuantity)

        store.redeemQuotaUnits(quotaId = quota.id, units = 2, accountId = acc.id, dateMillis = now)

        assertEquals(1, store.transactions.value.size)
        val tx = store.transactions.value.first()
        assertEquals(30.0, tx.amount, 0.01)
        assertEquals(970.0, store.accountBalance(acc.id), 0.01)

        val envelopes = store.calculateQuotaEnvelopes(now)
        assertEquals(2, envelopes.first().consumedUnits)
        assertEquals(2, envelopes.first().pendingUnits)
    }

    @Test
    fun testSyncPushPullSerialization() {
        val mutation = SyncMutationDTO(
            mutationId = UUID.randomUUID(),
            entityName = "bank_accounts",
            entityId = UUID.randomUUID(),
            operation = "UPSERT",
            updatedAt = "2026-11-08T01:00:00Z",
            payload = JSONObject().put("name", "Nubank")
        )

        val request = SyncPushPullRequest(
            clientId = "test-client-id",
            sinceRevision = 42L,
            clientLastSyncRevision = 42L,
            mutations = listOf(mutation)
        )

        val jsonObj = request.toJson()
        val decoded = SyncPushPullRequest.fromJson(jsonObj)

        assertEquals("test-client-id", decoded.clientId)
        assertEquals(42, decoded.sinceRevision)
        assertEquals(42, decoded.clientLastSyncRevision)
        assertEquals(1, decoded.mutations.size)
        assertEquals("bank_accounts", decoded.mutations.first().entityName)
    }

    @Test
    fun testServerPayloadSafeDecoding() {
        val sampleServerJSON = """
        {
            "server_current_revision": 1717,
            "latest_revision": 1717,
            "applied_mutation_ids": [],
            "acknowledged_mutation_ids": [],
            "rejected_mutations": [],
            "server_changes": [
                {
                    "mutation_id": "11111111-1111-1111-1111-111111111111",
                    "entity_name": "financial_transactions",
                    "entity_id": "22222222-2222-2222-2222-222222222222",
                    "operation": "INSERT",
                    "updated_at": "2026-11-08T22:43:21.74302+00:00",
                    "data": {
                        "id": "22222222-2222-2222-2222-222222222222",
                        "user_id": "33333333-3333-3333-3333-333333333333",
                        "account_id": "44444444-4444-4444-4444-444444444444",
                        "category_id": "55555555-5555-5555-5555-555555555555",
                        "name": "Financiamento Imóvel",
                        "details": null,
                        "amount": 2658.04,
                        "date": "2026-11-08T22:43:21.74302+00:00",
                        "type": "expense",
                        "is_paid": false,
                        "statement_occurrence_index": 1,
                        "recurrence_mode": "installment",
                        "created_at": "2026-11-08T22:43:21.74302+00:00"
                    }
                }
            ],
            "deltas": {
                "bank_accounts": [
                    {
                        "id": "44444444-4444-4444-4444-444444444444",
                        "name": "Itaú",
                        "initial_balance": 1500.0,
                        "agency": null,
                        "account_number": null,
                        "created_at": "2026-11-08T22:43:21.724145+00:00"
                    }
                ],
                "financial_transactions": [
                    {
                        "id": "22222222-2222-2222-2222-222222222222",
                        "account_id": "44444444-4444-4444-4444-444444444444",
                        "category_id": "55555555-5555-5555-5555-555555555555",
                        "name": "Financiamento Imóvel",
                        "details": null,
                        "amount": 2658.04,
                        "date": "2026-11-08T22:43:21.74302+00:00",
                        "type": "expense",
                        "is_paid": false,
                        "created_at": "2026-11-08T22:43:21.74302+00:00"
                    }
                ]
            },
            "tombstones": []
        }
        """.trimIndent()

        val response = SyncPushPullResponse.fromJson(JSONObject(sampleServerJSON))
        assertEquals(1717L, response.latestRevision)
        assertEquals(1, response.serverChanges?.size)
        assertEquals(1, response.deltas?.bankAccounts?.size)
        assertEquals(1, response.deltas?.financialTransactions?.size)
        assertEquals("Itaú", response.deltas?.bankAccounts?.first()?.name)
        assertEquals(2658.04, response.deltas?.financialTransactions?.first()?.amount ?: 0.0, 0.001)
        assertEquals(false, response.deltas?.financialTransactions?.first()?.isPaid)
    }

    @Test
    fun testAuthModelsSerialization() {
        val login = LoginRequestDTO(email = "test@finsense.com", password = "secretPassword123")
        val loginJson = login.toJson()
        assertEquals("test@finsense.com", loginJson.getString("email"))
        assertEquals("secretPassword123", loginJson.getString("password"))

        val register = RegisterRequestDTO(email = "novo@finsense.com", password = "pass", fullName = "Usuário Teste")
        val regJson = register.toJson()
        assertEquals("Usuário Teste", regJson.getString("full_name"))
        assertEquals("novo@finsense.com", regJson.getString("email"))

        val authResponseJSON = """
        {
            "access_token": "mock_jwt_token_12345",
            "refresh_token": "mock_refresh_token_67890",
            "token_type": "bearer",
            "expires_in": 3600,
            "user": {
                "id": "11111111-2222-3333-4444-555555555555",
                "email": "teste@finsense.com",
                "full_name": "Maria Silva"
            }
        }
        """.trimIndent()

        val authResponse = AuthResponseDTO.fromJson(JSONObject(authResponseJSON))
        assertEquals("mock_jwt_token_12345", authResponse.accessToken)
        assertEquals("mock_refresh_token_67890", authResponse.refreshToken)
        assertEquals("Maria Silva", authResponse.user.fullName)
        assertEquals("teste@finsense.com", authResponse.user.email)
    }

    @Test
    fun testCloudSyncDisabledWhenUnauthenticated() {
        val store = newStore()
        val auth = AuthService(storage = storage, enableBackgroundLoop = false)
        auth.restoreSession(triggerRenewal = false)
        assertFalse(auth.isAuthenticated.value)

        val sync = CloudSyncService(outboxFile = outboxFile, storage = storage, store = store, authService = auth)
        sync.isEnabled = true
        sync.evaluateInitialStatus()

        assertTrue(
            "Status deveria ser Disabled para usuário não autenticado",
            sync.syncStatus.value is SyncStatus.Disabled
        )
    }

    @Test
    fun testUnifiedFinancialKPISummaryCalculations() {
        val store = newStore()
        val acc = store.createAccount(name = "Conta Corrente", initialBalance = 10000.0)
        val expCategoryId = store.categories.value.first { it.type == TransactionType.EXPENSE }.id
        val provCategoryId = store.categories.value.last { it.type == TransactionType.EXPENSE && it.id != expCategoryId }.id
        val incCategoryId = store.categories.value.first { it.type == TransactionType.INCOME }.id
        val now = makeDateMillis(2026, 11, 15)

        store.createTransaction(
            name = "Salário Mensal",
            amount = 5000.0,
            date = now,
            type = TransactionType.INCOME,
            isPaid = true,
            categoryId = incCategoryId,
            accountId = acc.id
        )
        store.createTransaction(
            name = "Freelance Previsto",
            amount = 3000.0,
            date = now,
            type = TransactionType.INCOME,
            isPaid = false,
            categoryId = incCategoryId,
            accountId = acc.id
        )
        store.createTransaction(
            name = "13º Salário",
            amount = 2000.0,
            date = now,
            type = TransactionType.INCOME,
            isPaid = true,
            categoryId = incCategoryId,
            accountId = acc.id
        )

        store.createTransaction(
            name = "Aluguel Mensal",
            amount = 2500.0,
            date = now,
            type = TransactionType.EXPENSE,
            isPaid = true,
            categoryId = expCategoryId,
            accountId = acc.id
        )
        store.createTransaction(
            name = "Compras Mercado",
            amount = 1500.0,
            date = now,
            type = TransactionType.EXPENSE,
            isPaid = false,
            categoryId = expCategoryId,
            accountId = acc.id
        )

        store.setProvision(categoryId = provCategoryId, amount = 800.0, year = 2026, month = 11, repeatForFutureMonths = true)
        store.createQuota(
            name = "Botijão de Gás",
            categoryId = expCategoryId,
            plannedQuantity = 2,
            estimatedUnitPrice = 100.0,
            year = 2026,
            month = 11,
            repeatForFutureMonths = true
        )

        val summary = store.buildUnifiedFinancialKPISummary(now, isAnnual = false, referenceNowMillis = now)

        assertEquals(7000.0, summary.receivedIncome, 0.01)
        assertEquals(3000.0, summary.pendingIncome, 0.01)
        assertEquals(10000.0, summary.projectedIncome, 0.01)
        assertEquals(8000.0, summary.habitualIncome, 0.01)
        assertEquals(2000.0, summary.extraordinaryIncome, 0.01)

        assertEquals(2500.0, summary.paidExpense, 0.01)
        assertEquals(1500.0, summary.pendingExpense, 0.01)
        assertEquals(4000.0, summary.recordedExpense, 0.01)
        assertEquals(2500.0, summary.fixedExpenses, 0.01)
        assertEquals(1500.0, summary.variableExpenses, 0.01)

        assertEquals(800.0, summary.categoryCeilingsRemaining, 0.01)
        assertEquals(200.0, summary.specificQuotasRemaining, 0.01)
        assertEquals(1000.0, summary.remainingBudgetsAndQuotas, 0.01)

        assertEquals(5000.0, summary.totalPlannedExpenses, 0.01)
        assertEquals(5000.0, summary.surplusAfterPlanning, 0.01)

        assertEquals(10000.0 + 7000.0 - 2500.0, summary.currentAccountBalanceNow, 0.01)
        assertEquals(10000.0 + 10000.0 - 4000.0, summary.projectedAccountBalance, 0.01)
        assertEquals(summary.projectedAccountBalance - 1000.0, summary.balanceIfAllBudgetsConsumed, 0.01)
    }

    @Test
    fun testForwardDeletionScopeForCategoryProvision() {
        val store = newStore()
        val categoryId = store.categories.value.first { it.type == TransactionType.EXPENSE }.id
        val monthM = makeDateMillis(2026, 11, 10)
        val monthM1 = makeDateMillis(2026, 12, 10)
        val monthM2 = makeDateMillis(2027, 1, 10)

        store.setProvision(categoryId = categoryId, amount = 600.0, year = 2026, month = 11, repeatForFutureMonths = true)

        val envMonthM = store.provisionEnvelopes(monthM).firstOrNull { it.category.id == categoryId }
        assertNotNull(envMonthM)
        assertEquals(600.0, envMonthM!!.estimatedAmount, 0.01)

        store.deleteCategoryProvision(categoryId, monthM1, ProvisionDeleteScope.FROM_THIS_MONTH_ONWARD)

        val envStillM = store.provisionEnvelopes(monthM).firstOrNull { it.category.id == categoryId }
        assertNotNull(envStillM)
        assertEquals(600.0, envStillM!!.estimatedAmount, 0.01)

        val envNext1 = store.provisionEnvelopes(monthM1).firstOrNull { it.category.id == categoryId }
        assertTrue(envNext1 == null || envNext1.estimatedAmount == 0.0)

        val envNext2 = store.provisionEnvelopes(monthM2).firstOrNull { it.category.id == categoryId }
        assertTrue(envNext2 == null || envNext2.estimatedAmount == 0.0)
    }

    @Test
    fun testForwardDeletionScopeForCategoryQuota() {
        val store = newStore()
        val categoryId = store.categories.value.first { it.type == TransactionType.EXPENSE }.id
        val monthM = makeDateMillis(2026, 11, 10)
        val monthM1 = makeDateMillis(2026, 12, 10)

        store.createQuota(
            name = "Água Mineral",
            categoryId = categoryId,
            plannedQuantity = 4,
            estimatedUnitPrice = 20.0,
            year = 2026,
            month = 11,
            repeatForFutureMonths = true
        )

        val initialQuota = store.calculateQuotaEnvelopes(monthM).firstOrNull { it.name == "Água Mineral" }
        assertNotNull(initialQuota)
        val seriesId = initialQuota!!.seriesId

        store.deleteCategoryQuota(seriesId, monthM1, ProvisionDeleteScope.FROM_THIS_MONTH_ONWARD)

        val envM = store.calculateQuotaEnvelopes(monthM).firstOrNull { it.seriesId == seriesId }
        assertNotNull(envM)
        assertEquals(4, envM!!.plannedQuantity)

        val envM1 = store.calculateQuotaEnvelopes(monthM1).firstOrNull { it.seriesId == seriesId }
        assertTrue(envM1 == null || envM1.plannedQuantity == 0)
    }

    @Test
    fun testPerennialAuthenticationRetention() {
        storage.putString(AuthService.KEY_ACCESS, "mock_token_abc")
        storage.putString(AuthService.KEY_REFRESH, "mock_refresh_123")
        storage.putString(AuthService.KEY_ACCESS_BACKUP, "mock_token_abc")
        storage.putString(AuthService.KEY_REFRESH_BACKUP, "mock_refresh_123")
        storage.putBoolean(AuthService.KEY_ACTIVE, true)

        val auth = AuthService(storage = storage, enableBackgroundLoop = false)
        auth.restoreSession(triggerRenewal = false)
        assertTrue(auth.isAuthenticated.value)

        // Simula perda da chave primária
        storage.remove(AuthService.KEY_ACCESS)
        auth.restoreSession(triggerRenewal = false)

        // Graças ao backup persistente e sessionActiveKey, a sessão permanece perene
        assertTrue(auth.isAuthenticated.value)
    }

    @Test
    fun testInvestmentTimelineAndStackedPeriodCalculations() {
        val store = newStore()
        val currentLd = store.localDate(store.effectiveCurrentDateMillis)
        val currentYear = currentLd.year
        val acc = store.createAccount(name = "XP Investimentos", initialBalance = 20000.0)

        val inv = store.createInvestment(
            name = "LCI IPCA+",
            groupName = "Renda Fixa",
            investmentAccountId = acc.id,
            balance = 10000.0,
            colorHex = "#10B981"
        )

        store.recordInvestmentMovement(
            investmentId = inv.id,
            type = InvestmentMovementType.DEPOSIT,
            amount = 2000.0,
            sourceAccountId = acc.id,
            dateMillis = store.effectiveCurrentDateMillis,
            notes = "Aporte programado"
        )

        store.saveCategoryQuota(
            seriesId = UUID.randomUUID(),
            name = "Cota LCI",
            categoryId = store.categories.value.first().id,
            plannedQuantity = 1,
            estimatedUnitPrice = 1000.0,
            year = currentYear,
            month = currentLd.monthValue,
            repeatForFutureMonths = true,
            scope = ProvisionEditScope.THIS_AND_FUTURE_MONTHS,
            quotaType = QuotaType.INVESTMENT,
            linkedInvestmentId = inv.id
        )

        val yearTimeline = store.investmentMonthlyTimeline(inv.id, currentYear, InvestmentPeriodFilter.ONE_YEAR)
        assertEquals(12, yearTimeline.size)
        for (pt in yearTimeline) {
            val totalBarHeight = pt.baseAccumulated + pt.deposits + pt.projectedDeposits
            assertEquals(totalBarHeight, pt.endBalance, 0.001)
        }

        val pastYearTimeline = store.investmentMonthlyTimeline(inv.id, currentYear - 1, InvestmentPeriodFilter.ONE_YEAR)
        assertEquals(12, pastYearTimeline.size)
        for (pt in pastYearTimeline) {
            assertEquals(0.0, pt.projectedDeposits, 0.001)
        }
    }

    @Test
    fun testInvestmentInceptionTimelineStartingAtCreation() {
        val store = newStore()
        val targetYear = 2026
        val refNow = makeDateMillis(2026, 9, 1)
        store.simulatedCurrentDateMillis = refNow

        val oct2026 = makeDateMillis(targetYear, 10, 15)
        val nov2026 = makeDateMillis(targetYear, 11, 1)
        val acc = store.createAccount(name = "Banco Inter", initialBalance = 50000.0)

        val invZero = InvestmentItem(
            name = "Fundo Zerado",
            groupName = "Renda Variável",
            investmentAccountId = acc.id,
            balance = 0.0,
            createdAt = oct2026
        )
        val invValue = InvestmentItem(
            name = "Fundo com Saldo Inicial",
            groupName = "Renda Fixa",
            investmentAccountId = acc.id,
            balance = 5000.0,
            createdAt = oct2026
        )
        store.setInvestmentsInternal(listOf(invZero, invValue))

        val timelineZero = store.investmentMonthlyTimeline(invZero.id, targetYear, InvestmentPeriodFilter.ONE_YEAR)
        assertEquals(12, timelineZero.size)
        for (pt in timelineZero) {
            assertEquals(0.0, pt.baseAccumulated, 0.001)
            assertEquals(0.0, pt.endBalance, 0.001)
        }

        val timelineValue = store.investmentMonthlyTimeline(invValue.id, targetYear, InvestmentPeriodFilter.ONE_YEAR)
        assertEquals(12, timelineValue.size)
        for (pt in timelineValue.filter { it.monthNumber < 10 }) {
            assertEquals("Mês anterior (${pt.monthNumber}) zerado", 0.0, pt.baseAccumulated, 0.001)
            assertEquals(0.0, pt.endBalance, 0.001)
        }
        for (pt in timelineValue.filter { it.monthNumber >= 10 }) {
            assertEquals("Base a partir de 10/26", 5000.0, pt.baseAccumulated, 0.001)
            assertEquals(5000.0, pt.endBalance, 0.001)
        }

        store.saveCategoryQuota(
            seriesId = UUID.randomUUID(),
            name = "Cota Mensal Nov",
            categoryId = store.categories.value.first().id,
            plannedQuantity = 1,
            estimatedUnitPrice = 1000.0,
            year = 2026,
            month = 11,
            repeatForFutureMonths = true,
            scope = ProvisionEditScope.THIS_AND_FUTURE_MONTHS,
            quotaType = QuotaType.INVESTMENT,
            linkedInvestmentId = invValue.id
        )

        val timelineWithQuota = store.investmentMonthlyTimeline(invValue.id, targetYear, InvestmentPeriodFilter.ONE_YEAR)
        val m10 = timelineWithQuota.first { it.monthNumber == 10 }
        assertEquals(0.0, m10.projectedDeposits, 0.001)
        assertEquals(5000.0, m10.endBalance, 0.001)

        val m11 = timelineWithQuota.first { it.monthNumber == 11 }
        assertEquals(1000.0, m11.projectedDeposits, 0.001)
    }

    @Test
    fun testFutureInvestmentRedemptionPlanningAndConsolidatedRules() {
        val store = newStore()
        val refToday = makeDateMillis(2026, 11, 15)
        store.simulatedCurrentDateMillis = refToday
        val nextMonth = makeDateMillis(2026, 12, 15)
        val pastMonth = makeDateMillis(2026, 9, 15)

        val acc = store.createAccount(name = "Nubank", initialBalance = 20000.0)
        val inv = InvestmentItem(
            name = "Tesouro Selic",
            groupName = "Renda Fixa",
            investmentAccountId = acc.id,
            balance = 10000.0,
            showInConsolidated = false,
            createdAt = pastMonth
        )
        store.setInvestmentsInternal(listOf(inv))

        store.recordInvestmentMovement(
            investmentId = inv.id,
            type = InvestmentMovementType.WITHDRAWAL,
            amount = 2500.0,
            sourceAccountId = acc.id,
            dateMillis = nextMonth,
            notes = "Previsão de reforma"
        )

        val currentInv = store.investments.value.first { it.id == inv.id }
        assertEquals(10000.0, currentInv.balance, 0.001)

        val futureTx = store.transactions.value.first { it.linkedInvestmentId == inv.id && it.type == TransactionType.INCOME }
        assertFalse(futureTx.isPaid)
        assertFalse(futureTx.ignoreInConsolidated)

        val timeline = store.investmentMonthlyTimeline(inv.id, 2026, InvestmentPeriodFilter.ONE_YEAR)
        val decPt = timeline.first { it.monthNumber == 12 }
        assertEquals(2500.0, decPt.projectedWithdrawals, 0.001)
        assertEquals(7500.0, decPt.endBalance, 0.001)

        store.toggleInvestmentConsolidated(inv.id)
        assertTrue(store.investments.value.first { it.id == inv.id }.showInConsolidated)
        assertTrue(store.transactions.value.first { it.id == futureTx.id }.ignoreInConsolidated)

        store.toggleInvestmentConsolidated(inv.id)
        assertFalse(store.transactions.value.first { it.id == futureTx.id }.ignoreInConsolidated)

        store.deleteTransaction(futureTx.id)
        val finalInv = store.investments.value.first { it.id == inv.id }
        assertEquals(10000.0, finalInv.balance, 0.001)
        assertEquals(0, finalInv.movements.size)
    }

    @Test
    fun testCreditCardInvoiceAllocationClosingAndYearBoundary() {
        val store = newStore()
        val acc = store.createAccount(name = "Conta Nubank", initialBalance = 5000.0)
        val card = store.addCreditCard(
            name = "Cartão Principal",
            totalLimit = 6000.0,
            closingDay = 10,
            bestPurchaseDay = 11,
            dueDay = 17,
            defaultPaymentAccountId = acc.id
        )

        val onClosing = makeDateMillis(2026, 12, 10)
        val onBestDay = makeDateMillis(2026, 12, 11)

        val c1 = CreditCardEngine.allocateInvoice(onClosing, card, zone)
        assertEquals(2026, c1.year)
        assertEquals(12, c1.month)

        val c2 = CreditCardEngine.allocateInvoice(onBestDay, card, zone)
        assertEquals(2027, c2.year)
        assertEquals(1, c2.month)
    }

    @Test
    fun testCreditCardInstallmentsExactCentsCompetenceAndZeroDoubleCounting() {
        val store = newStore()
        val acc = store.createAccount(name = "Conta Itaú", initialBalance = 10000.0)
        val categoryId = store.categories.value.first { it.type == TransactionType.EXPENSE }.id

        val card = store.addCreditCard(
            name = "Cartão Itaú",
            totalLimit = 5000.0,
            closingDay = 25,
            bestPurchaseDay = 26,
            dueDay = 5,
            defaultPaymentAccountId = acc.id
        )

        val purchaseDate = makeDateMillis(2026, 11, 10)
        val created = store.createCreditCardInstallments(
            name = "Compra Notebook",
            totalAmount = 100.0,
            purchaseDateMillis = purchaseDate,
            categoryId = categoryId,
            cardId = card.id,
            installmentsCount = 3
        )

        assertEquals(3, created.size)
        assertEquals(100.0, created.sumOf { it.amount }, 0.001)
        assertEquals(10000.0, store.accountBalance(acc.id), 0.001)
        assertEquals(100.0, store.usedLimit(card.id), 0.001)
        assertEquals(4900.0, store.availableLimit(card.id), 0.001)

        val cycle = CreditCardEngine.allocateInvoice(purchaseDate, card, zone)
        val summaryBefore = store.invoiceSummary(card.id, cycle.year, cycle.month)!!
        assertEquals(created[0].amount, summaryBefore.totalAmount, 0.001)

        val extraTx = store.createTransaction(
            name = "Uber",
            amount = 50.0,
            date = purchaseDate,
            type = TransactionType.EXPENSE,
            isPaid = false,
            categoryId = categoryId,
            accountId = card.id,
            creditCardId = card.id
        )
        assertTrue(extraTx.isCreditCardExpense)

        val summaryUpdated = store.invoiceSummary(card.id, cycle.year, cycle.month)!!
        assertEquals(created[0].amount + 50.0, summaryUpdated.totalAmount, 0.001)

        val breakdownBefore = store.calculateCategoryBreakdown(purchaseDate, isAnnual = false)
        store.payCreditCardInvoice(
            cardId = card.id,
            year = cycle.year,
            month = cycle.month,
            fromAccountId = acc.id,
            amount = summaryUpdated.totalAmount,
            paymentDateMillis = purchaseDate
        )
        assertTrue(store.invoiceSummary(card.id, cycle.year, cycle.month)?.isPaid == true)
        assertEquals(10000.0 - summaryUpdated.totalAmount, store.accountBalance(acc.id), 0.001)
        assertEquals(100.0 - created[0].amount, store.usedLimit(card.id), 0.001)

        val breakdownAfter = store.calculateCategoryBreakdown(purchaseDate, isAnnual = false)
        assertEquals(
            breakdownBefore.sumOf { it.total },
            breakdownAfter.sumOf { it.total },
            0.001
        )

        store.flushPersistenceToDisk()
        val reloaded = newStore()
        assertEquals(1, reloaded.creditCards.value.size)
        assertEquals(3, reloaded.creditCardInvoices.value.size)
        assertTrue(reloaded.creditCardInvoices.value.firstOrNull { it.yearMonthKey == cycle.yearMonthKey }?.isPaid == true)
    }

    @Test
    fun testSyncDeltasContainerDecodesCreditCardsAndInvoices() {
        val json = """
        {
          "credit_cards": [
            {
              "id": "11111111-1111-1111-1111-111111111111",
              "name": "Nubank Ultravioleta",
              "total_limit": 12000.0,
              "closing_day": 5,
              "best_purchase_day": 6,
              "due_day": 12,
              "brand": "Mastercard"
            }
          ],
          "credit_card_invoices": [
            {
              "id": "22222222-2222-2222-2222-222222222222",
              "credit_card_id": "11111111-1111-1111-1111-111111111111",
              "year": 2026,
              "month": 11,
              "is_paid": false
            }
          ]
        }
        """.trimIndent()

        val container = SyncDeltasContainerDTO.fromJson(JSONObject(json))
        assertEquals(1, container.creditCards?.size)
        assertEquals("Nubank Ultravioleta", container.creditCards?.first()?.name)
        assertEquals(1, container.creditCardInvoices?.size)
        assertEquals(202611, container.creditCardInvoices?.first()?.yearMonthKey)
    }

    @Test
    fun testRemoteStatusDetectionUpdatesSyncStatusAndIcon() {
        val json = """
        {
          "latest_revision": 88,
          "has_changes": true,
          "server_reset": false
        }
        """.trimIndent()

        val dto = CloudSyncStatusResponseDTO.fromJson(JSONObject(json))
        assertEquals(88L, dto.latestRevision)
        assertTrue(dto.hasChanges)
        assertFalse(dto.serverReset)

        val store = newStore()
        val syncService = CloudSyncService(outboxFile = outboxFile, storage = storage, store = store)
        syncService.isEnabled = true
        syncService.applyRemoteStatusCheckResult(dto)

        assertTrue(syncService.hasRemoteUpdates.value)
        assertEquals(88L, syncService.remoteLatestRevision.value)
        assertEquals("icloud.and.arrow.down.fill", SyncStatus.RemoteUpdatesAvailable(88L).iconSymbol)

        syncService.applyRemoteStatusCheckResult(CloudSyncStatusResponseDTO(88L, hasChanges = false, serverReset = false))
        assertFalse(syncService.hasRemoteUpdates.value)
    }

    @Test
    fun testIntraMonthNovDecJanScenariosAndTwoLevelAlerts() {
        val store = newStore()
        val refNow = makeDateMillis(2026, 11, 23)
        store.simulatedCurrentDateMillis = refNow

        val acc = store.createAccount(name = "Conta Principal", initialBalance = 200.0)
        val expCatId = store.categories.value.first { it.type == TransactionType.EXPENSE }.id
        val incCatId = store.categories.value.first { it.type == TransactionType.INCOME }.id
        val provCatId = store.categories.value.last { it.type == TransactionType.EXPENSE && it.id != expCatId }.id

        store.createTransaction(name = "Despesa 1", amount = 100.0, date = makeDateMillis(2026, 11, 1), type = TransactionType.EXPENSE, isPaid = true, categoryId = expCatId, accountId = acc.id)
        val novTx2 = store.createTransaction(name = "Despesa 2", amount = 110.0, date = makeDateMillis(2026, 11, 4), type = TransactionType.EXPENSE, isPaid = true, categoryId = expCatId, accountId = acc.id)
        val novRec1 = store.createTransaction(name = "Receita 1", amount = 110.0, date = makeDateMillis(2026, 11, 5), type = TransactionType.INCOME, isPaid = true, categoryId = incCatId, accountId = acc.id)
        store.createTransaction(name = "Despesa 3", amount = 90.0, date = makeDateMillis(2026, 11, 22), type = TransactionType.EXPENSE, isPaid = true, categoryId = expCatId, accountId = acc.id)
        val novTx4 = store.createTransaction(name = "Despesa 4", amount = 50.0, date = makeDateMillis(2026, 11, 25), type = TransactionType.EXPENSE, isPaid = false, categoryId = expCatId, accountId = acc.id)

        val decRec1 = store.createTransaction(name = "Receita Dez", amount = 1000.0, date = makeDateMillis(2026, 12, 1), type = TransactionType.INCOME, isPaid = false, categoryId = incCatId, accountId = acc.id)
        store.createTransaction(name = "Despesa Dez 1", amount = 100.0, date = makeDateMillis(2026, 12, 2), type = TransactionType.EXPENSE, isPaid = false, categoryId = expCatId, accountId = acc.id)
        store.createTransaction(name = "Despesa Dez 2", amount = 400.0, date = makeDateMillis(2026, 12, 5), type = TransactionType.EXPENSE, isPaid = false, categoryId = expCatId, accountId = acc.id)
        store.setProvision(categoryId = provCatId, amount = 900.0, year = 2026, month = 12, repeatForFutureMonths = false)

        val janRec1 = store.createTransaction(name = "Receita Jan", amount = 1040.0, date = makeDateMillis(2027, 1, 1), type = TransactionType.INCOME, isPaid = false, categoryId = incCatId, accountId = acc.id)
        store.createTransaction(name = "Despesa Jan 1", amount = 100.0, date = makeDateMillis(2027, 1, 2), type = TransactionType.EXPENSE, isPaid = false, categoryId = expCatId, accountId = acc.id)
        store.createTransaction(name = "Despesa Jan 2", amount = 400.0, date = makeDateMillis(2027, 1, 5), type = TransactionType.EXPENSE, isPaid = false, categoryId = expCatId, accountId = acc.id)
        val janTx3 = store.createTransaction(name = "Despesa Jan 3", amount = 150.0, date = makeDateMillis(2027, 1, 6), type = TransactionType.EXPENSE, isPaid = false, categoryId = expCatId, accountId = acc.id)
        val janTx4 = store.createTransaction(name = "Despesa Jan 4", amount = 200.0, date = makeDateMillis(2027, 1, 25), type = TransactionType.EXPENSE, isPaid = false, categoryId = expCatId, accountId = acc.id)

        val nov = store.buildIntraMonthCashFlowAnalysis(makeDateMillis(2026, 11, 1), refNow)
        assertEquals(200.0, nov.openingBalance, 0.01)
        assertEquals(-40.0, nov.closingBalance, 0.01)
        assertEquals(setOf(novTx2.id, novTx4.id), nov.cutoffTransactionIds)
        assertEquals(setOf(novRec1.id), nov.recoveryTransactionIds)
        assertEquals(IntraMonthAlertLevel.CONFIRMED_DEFICIT, nov.alertLevel)
        assertEquals("Faltarão ${AppFormatters.currency(40.0)} no dia 25/11", nov.alertSummaryText)

        val dec = store.buildIntraMonthCashFlowAnalysis(makeDateMillis(2026, 12, 1), refNow)
        assertEquals(-40.0, dec.openingBalance, 0.01)
        assertEquals(setOf(decRec1.id), dec.recoveryTransactionIds)
        assertEquals(460.0, dec.closingBalance, 0.01)
        assertEquals(-440.0, dec.closingBalanceWithProvisions, 0.01)
        assertEquals(IntraMonthAlertLevel.POSSIBLE_RISK, dec.alertLevel)
        assertTrue(dec.cutoffTransactionIds.isEmpty())

        val jan = store.buildIntraMonthCashFlowAnalysis(makeDateMillis(2027, 1, 1), refNow)
        assertEquals(-440.0, jan.openingBalance, 0.01)
        assertEquals(setOf(janRec1.id), jan.recoveryTransactionIds)
        assertEquals(setOf(janTx3.id), jan.cutoffTransactionIds)
        assertEquals(setOf(janTx4.id), jan.deepeningDeficitTransactionIds)
        assertEquals(IntraMonthAlertLevel.CONFIRMED_DEFICIT, jan.alertLevel)
        assertEquals(
            "Faltarão ${AppFormatters.currency(50.0)} no dia 06/01 e ${AppFormatters.currency(200.0)} no dia 25/01",
            jan.alertSummaryText
        )
    }

    @Test
    fun testWalletPayCardMatchingAndTransactionRecording() = runBlocking {
        val store = newStore()
        val acc = store.createAccount(name = "Conta Itaú", initialBalance = 2000.0)
        val card = store.addCreditCard(
            name = "Nubank Ultravioleta",
            totalLimit = 10000.0,
            closingDay = 25,
            bestPurchaseDay = 26,
            dueDay = 5,
            defaultPaymentAccountId = acc.id,
            lastFourDigits = "8842"
        )

        val sync = CloudSyncService(outboxFile = outboxFile, storage = storage, store = store)
        val coordinator = WalletPayAutomationCoordinator(storage = storage)
        coordinator.configure(store, sync)
        coordinator.addOrUpdateAlias("Google Card Pessoal", targetCreditCardId = card.id, targetAccountId = null)

        val targetAlias = coordinator.resolveTarget("google card pessoal", store)
        assertEquals(card.id, targetAlias.creditCardId)
        assertFalse(targetAlias.usedFallback)

        val targetDigits = coordinator.resolveTarget("Mastercard 8842", store)
        assertEquals(card.id, targetDigits.creditCardId)
        assertFalse(targetDigits.usedFallback)

        val recorded = coordinator.recordWalletPayTransaction(
            amount = 149.90,
            merchant = "Supermercado Zona Sul",
            cardName = "Nubank",
            date = System.currentTimeMillis(),
            triggerBackgroundSync = false,
            sourceAppTag = "google_wallet"
        )
        assertNotNull(recorded)
        assertEquals(true, recorded!!.needsReview)
        assertEquals("google_wallet", recorded.sourceApp)
        assertEquals(card.id, recorded.creditCardId)
    }

    @Test
    fun testWalletNotificationParser() {
        val parsed = WalletNotificationListenerService.parsePurchaseNotification(
            title = "Supermercado Zona Sul",
            body = "Pagamento de R$ 149,90 aprovado com Mastercard •••• 8842",
            packageName = "com.google.android.apps.walletnfcrel"
        )
        assertNotNull(parsed)
        assertEquals(149.90, parsed!!.amount, 0.001)
        assertEquals("Supermercado Zona Sul", parsed.merchant)
        assertTrue(parsed.cardHint?.contains("8842") == true)
    }

    @Test
    fun testBackendApiClientGzipPushPullAndFlexibleJsonParsing() = runBlocking {
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        try {
            server.createContext("/api/v1/sync/push-pull") { exchange ->
                val json = """{"latest_revision":42,"applied_mutation_ids":[],"server_changes":[]}"""
                val gz = BackendApiClient.gzipCompress(json.toByteArray(Charsets.UTF_8))
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.responseHeaders.add("Content-Encoding", "gzip")
                exchange.sendResponseHeaders(200, gz.size.toLong())
                exchange.responseBody.use { it.write(gz) }
            }
            server.start()

            val client = BackendApiClient(storage)
            val req = SyncPushPullRequest(
                clientId = "test-client",
                sinceRevision = 0L,
                mutations = emptyList()
            )
            val res = client.pushPull(
                baseURL = "http://127.0.0.1:${server.address.port}/api/v1",
                requestPayload = req,
                token = "dummy"
            )
            assertEquals(42L, res.latestRevision)

            // Double-encoded JSON string
            val doubleEncoded = "\"{\\\"latest_revision\\\":7}\""
            assertEquals(7L, BackendApiClient.parseJsonObject(doubleEncoded, "test").optLong("latest_revision"))

            // Plain string throws BackendApiException instead of raw JSONException
            val ex = assertThrows(BackendApiException::class.java) {
                BackendApiClient.parseJsonObject("\"not-a-json-object\"", "test")
            }
            assertTrue(ex.message.contains("Resposta inválida do servidor"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun testSyncMutationDecodesStringifiedPayload() {
        val raw = JSONObject(
            """
            {
              "mutation_id": "${UUID.randomUUID()}",
              "entity_name": "bank_accounts",
              "entity_id": "${UUID.randomUUID()}",
              "operation": "UPSERT",
              "data": "{\"name\":\"Conta Stringified\",\"initial_balance\":100.0}"
            }
            """.trimIndent()
        )
        val dto = SyncMutationDTO.fromJson(raw)
        assertNotNull(dto.resolvedData)
        assertEquals("Conta Stringified", dto.resolvedData?.optString("name"))
    }

    @Test
    fun testIsolatedProfilesAndBidirectionalTransfer() {
        val store = newStore()
        val mainId = store.mainProfile?.id
        assertNotNull(mainId)
        assertTrue(store.isActiveProfileMain)

        val globalAcc = store.createAccount(name = "Conta Global", initialBalance = 2000.0)
        val secondary = store.createSecondaryProfile(name = "Clovis", accentColorHex = "#8B5CF6")
        assertNotNull(secondary.internalAccountId)
        assertEquals(1, store.activeAccounts.size)

        val expCatId = store.categories.value.first { it.type == TransactionType.EXPENSE }.id

        // 1. Repasse Global -> Perfil (previsto)
        val pair = store.createProfileTransfer(
            name = "Mesada Clovis",
            amount = 500.0,
            date = System.currentTimeMillis(),
            isPaid = false,
            categoryId = expCatId,
            sourceAccountId = globalAcc.id,
            targetProfileId = secondary.id
        )
        assertNotNull(pair)
        val (sourceTx, mirrorTx) = pair!!
        assertEquals(mirrorTx.id, sourceTx.linkedProfileTransactionId)
        assertEquals(sourceTx.id, mirrorTx.linkedProfileTransactionId)

        assertEquals(2000.0, store.totalCheckingBalanceNow, 0.01)

        store.switchActiveProfile(secondary.id)
        assertFalse(store.isActiveProfileMain)
        assertEquals(0.0, store.totalCheckingBalanceNow, 0.01)
        val secSummary = store.buildUnifiedFinancialKPISummary(System.currentTimeMillis(), isAnnual = false)
        assertEquals(500.0, secSummary.projectedAccountBalance, 0.01)

        store.switchActiveProfile(mainId!!)
        assertTrue(store.toggleTransactionPaid(sourceTx.id))
        assertEquals(1500.0, store.totalCheckingBalanceNow, 0.01)

        store.switchActiveProfile(secondary.id)
        assertEquals(500.0, store.totalCheckingBalanceNow, 0.01)

        // 2. Devolução Perfil -> Global
        val returnPair = store.createReturnToGlobalTransfer(
            name = "Devolução",
            amount = 150.0,
            date = System.currentTimeMillis(),
            isPaid = true,
            categoryId = expCatId,
            sourceProfileId = secondary.id,
            targetGlobalAccountId = globalAcc.id
        )
        assertNotNull(returnPair)
        assertEquals(350.0, store.totalCheckingBalanceNow, 0.01)

        store.switchActiveProfile(mainId)
        assertEquals(1650.0, store.totalCheckingBalanceNow, 0.01)

        // 3. Exclusão propaga atomicamente
        store.deleteTransaction(returnPair!!.first.id)
        assertEquals(1500.0, store.totalCheckingBalanceNow, 0.01)
    }

    @Test
    fun testInvestmentIncludeInCalculationsDecoupledFromConsolidated() {
        val store = newStore()
        val acc = store.createAccount(name = "Conta Corrente", initialBalance = 1000.0)
        val inv = store.createInvestment(
            name = "Reserva Oculta",
            groupName = "Renda Fixa",
            investmentAccountId = acc.id,
            balance = 5000.0,
            showInConsolidated = false,
            includeInCalculations = true
        )

        assertEquals(0.0, store.consolidatedInvestmentsBalance, 0.01)
        assertEquals(1000.0, store.totalConsolidatedPatrimonyNow, 0.01)
        assertEquals(6000.0, store.accumulatedConsolidatedBalance(System.currentTimeMillis(), includeProjectedUnpaid = true), 0.01)

        val summary = store.buildUnifiedFinancialKPISummary(System.currentTimeMillis(), isAnnual = false)
        assertEquals(6000.0, summary.projectedAccountBalance, 0.01)

        store.toggleInvestmentIncludedInCalculations(inv.id)
        assertEquals(1000.0, store.accumulatedConsolidatedBalance(System.currentTimeMillis(), includeProjectedUnpaid = true), 0.01)
    }

    @Test
    fun testDesktopQuotaSyncPayloadAndLinkedEntityFallbackUpdatesEnvelope() {
        val store = newStore()
        val acc = store.createAccount(name = "Itaú", initialBalance = 1000.0)
        val catId = store.categories.value.first { it.type == TransactionType.EXPENSE }.id
        val dec2026 = makeDateMillis(2026, 12, 10)
        val mainProfId = store.activeProfileId.value

        val seriesId = UUID.randomUUID()
        val ruleJson = org.json.JSONObject(
            """
            {
              "id": "${seriesId}",
              "series_id": "${seriesId}",
              "category_id": "${catId}",
              "name": "Galão de Água",
              "icon_symbol": "drop.fill",
              "year": 2026,
              "month": 12,
              "planned_quantity": 4,
              "estimated_unit_price": 25.0,
              "repeat_for_future_months": true,
              "monthly_overrides": {
                "202612": { "name": "Galão 20L", "planned_quantity": 5, "estimated_unit_price": 28.0 }
              },
              "quota_type": "expense",
              "profile_id": "${mainProfId}"
            }
            """.trimIndent()
        )
        val rule = CategoryQuotaRule.fromJson(ruleJson)
        assertEquals(5, rule.monthlyOverrides?.get(202612)?.plannedQuantity)

        val deltaJson = org.json.JSONObject(
            """
            {
              "category_quota_rules": [ $ruleJson ],
              "financial_transactions": [
                {
                  "id": "${UUID.randomUUID()}",
                  "account_id": "${acc.id}",
                  "category_id": "${catId}",
                  "name": "Galão 20L (2 un.)",
                  "details": "Baixa desktop",
                  "amount": 56.0,
                  "date": "2026-12-10T15:30:45.123456+00:00",
                  "type": "expense",
                  "is_paid": true,
                  "ignore_in_consolidated": false,
                  "recurrence_mode": "single",
                  "statement_occurrence_index": 1,
                  "linked_quota_id": "${seriesId}",
                  "linked_quota_units": 2,
                  "linked_quota_year_month_key": 202612,
                  "transaction_origin": "quotaAllocation",
                  "linked_entity_id": "${seriesId}",
                  "profile_id": "${mainProfId}"
                },
                {
                  "id": "${UUID.randomUUID()}",
                  "account_id": "${acc.id}",
                  "category_id": "${catId}",
                  "name": "Galão 20L (1 un.)",
                  "details": "Baixa legada sem linked_quota_id",
                  "amount": 28.0,
                  "date": "2026-12-11T10:00:00.000000+00:00",
                  "type": "expense",
                  "is_paid": true,
                  "ignore_in_consolidated": false,
                  "recurrence_mode": "single",
                  "statement_occurrence_index": 1,
                  "linked_quota_id": null,
                  "linked_quota_units": 1,
                  "linked_quota_year_month_key": 202612,
                  "transaction_origin": "quotaAllocation",
                  "linked_entity_id": "${seriesId}",
                  "profile_id": "${mainProfId}"
                }
              ]
            }
            """.trimIndent()
        )
        val deltas = SyncDeltasContainerDTO.fromJson(deltaJson)
        val orphanSyncedTx = FinancialTransaction(
            name = "Galão 20L (2 un.)",
            details = "Baixa de cota específica: 2 un. × R$ 28,00",
            amount = 56.0,
            date = dec2026,
            type = TransactionType.EXPENSE,
            isPaid = true,
            categoryId = catId,
            accountId = acc.id,
            linkedQuotaId = null,
            linkedQuotaUnits = null,
            linkedQuotaYearMonthKey = 202612,
            transactionOrigin = TransactionOrigin.STANDARD,
            linkedEntityID = null,
            profileId = mainProfId
        )
        val regularExpenseSameName = FinancialTransaction(
            name = "Galão 20L",
            details = "Compra avulsa",
            amount = 28.0,
            date = dec2026,
            type = TransactionType.EXPENSE,
            isPaid = true,
            categoryId = catId,
            accountId = acc.id,
            linkedQuotaId = null,
            linkedQuotaUnits = null,
            linkedQuotaYearMonthKey = null,
            transactionOrigin = TransactionOrigin.STANDARD,
            linkedEntityID = null,
            profileId = mainProfId
        )
        store.applySyncedSnapshot(
            accounts = store.accounts.value,
            creditCards = store.creditCards.value,
            creditCardInvoices = store.creditCardInvoices.value,
            categories = store.categories.value,
            transactions = deltas.financialTransactions.orEmpty() + orphanSyncedTx + regularExpenseSameName,
            investments = store.investments.value,
            debts = store.debts.value,
            contracts = store.contracts.value,
            amortizationPlans = store.amortizationPlans.value,
            provisions = store.provisions.value,
            categoryQuotas = deltas.categoryQuotaRules.orEmpty()
        )

        val env = store.calculateQuotaEnvelopes(dec2026).first { it.seriesId == seriesId }
        assertEquals(5, env.consumedUnits)
        assertEquals(140.0, env.realizedAmount, 0.01)
        assertEquals(832.0, store.totalConsolidatedPatrimonyNow, 0.01)
    }

    @Test
    fun testSeriesEditAndDeleteScopesForInstallmentsAndRecurring() {
        val store = newStore()
        val acc = store.createAccount("Conta Série", initialBalance = 5000.0)
        val catId = store.categories.value.first { it.type == TransactionType.EXPENSE }.id
        val card = store.addCreditCard("Cartão Série", 5000.0, closingDay = 25, bestPurchaseDay = 26, dueDay = 5, defaultPaymentAccountId = acc.id)
        val jan10 = makeDateMillis(2026, 1, 10)

        // 1. Validar nomenclatura padronizada + série parcelada em conta (4x)
        assertEquals("Editar todas", SeriesEditScope.ALL_IN_SERIES.title)
        assertEquals("Editar somente esta", SeriesEditScope.ONLY_THIS.title)
        assertEquals("Editar desta em diante", SeriesEditScope.THIS_AND_FUTURE.title)
        assertEquals("Remover todas", SeriesDeleteScope.ALL_IN_SERIES.title)
        assertEquals("Remover somente esta", SeriesDeleteScope.ONLY_THIS.title)
        assertEquals("Remover desta em diante", SeriesDeleteScope.THIS_AND_PENDING.title)

        val bankSeriesId = UUID.randomUUID()
        val baseLd = store.localDate(jan10)
        val bankTxs = (1..4).map { idx ->
            val dMillis = baseLd.plusMonths((idx - 1).toLong()).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
            store.createTransaction(
                name = "Curso Android ($idx/4)",
                amount = 100.0,
                date = dMillis,
                type = TransactionType.EXPENSE,
                isPaid = idx == 4,
                categoryId = catId,
                accountId = acc.id,
                recurrenceMode = TransactionRecurrenceMode.INSTALLMENT,
                installmentIndex = idx,
                installmentTotal = 4,
                seriesGroupId = bankSeriesId
            )
        }

        // Editar parcela 2 com THIS_AND_FUTURE (altera 2, 3 e 4; mantém 1 intacta)
        val editP2 = bankTxs[1].copy(name = "Curso Kotlin (2/4)", amount = 150.0)
        store.updateTransaction(editP2, scope = SeriesEditScope.THIS_AND_FUTURE, referenceNowMillis = jan10)

        val afterFuture = store.transactions.value
            .filter { it.seriesGroupId == bankSeriesId }
            .sortedBy { it.installmentIndex ?: 0 }
        assertEquals(4, afterFuture.size)
        assertEquals("Curso Android (1/4)", afterFuture[0].name)
        assertEquals(100.0, afterFuture[0].amount, 0.01)
        assertEquals("Curso Kotlin (2/4)", afterFuture[1].name)
        assertEquals("Curso Kotlin (3/4)", afterFuture[2].name)
        assertEquals("Curso Kotlin (4/4)", afterFuture[3].name)
        assertEquals(150.0, afterFuture[1].amount, 0.01)
        assertEquals(150.0, afterFuture[2].amount, 0.01)
        assertEquals(150.0, afterFuture[3].amount, 0.01)

        // Editar parcela 1 com ONLY_THIS não altera irmãs
        store.updateTransaction(afterFuture[0].copy(amount = 120.0), scope = SeriesEditScope.ONLY_THIS, referenceNowMillis = jan10)
        assertEquals(120.0, store.transactions.value.first { it.id == bankTxs[0].id }.amount, 0.01)
        assertEquals(150.0, store.transactions.value.first { it.id == bankTxs[1].id }.amount, 0.01)

        // Editar parcela 1 com ALL_IN_SERIES altera todas preservando sufixo (i/4)
        val editAll = store.transactions.value.first { it.id == bankTxs[0].id }.copy(name = "Curso Completo (1/4)", amount = 200.0)
        store.updateTransaction(editAll, scope = SeriesEditScope.ALL_IN_SERIES, referenceNowMillis = jan10)
        for (idx in 1..4) {
            val item = store.transactions.value.first { it.seriesGroupId == bankSeriesId && it.installmentIndex == idx }
            assertEquals("Curso Completo ($idx/4)", item.name)
            assertEquals(200.0, item.amount, 0.01)
        }

        // Remover desta em diante na parcela 3 mantém pendentes anteriores (1 e 2) e remove 3 e 4 (mesmo paga)
        store.deleteTransaction(bankTxs[2].id, scope = SeriesDeleteScope.THIS_AND_PENDING)
        val afterFromThird = store.transactions.value
            .filter { it.seriesGroupId == bankSeriesId }
            .sortedBy { it.installmentIndex ?: 0 }
        assertEquals(listOf(1, 2), afterFromThird.map { it.installmentIndex ?: 0 })

        // 2. Recorrente: remover THIS_AND_PENDING a partir da 2ª ocorrência mantém a 1ª (mesmo se pendente) e cancela materialização futura
        val recFirst = store.createTransaction(
            name = "Academia",
            amount = 99.0,
            date = jan10,
            type = TransactionType.EXPENSE,
            isPaid = false,
            categoryId = catId,
            accountId = acc.id,
            recurrenceMode = TransactionRecurrenceMode.RECURRING
        )
        val recSeriesId = recFirst.seriesGroupId!!
        store.ensureRecurringTransactionsMaterialized(makeDateMillis(2026, 6, 30))
        val recItems = store.transactions.value
            .filter { it.seriesGroupId == recSeriesId }
            .sortedBy { it.date }
        assertTrue(recItems.size >= 3)

        store.deleteTransaction(recItems[1].id, scope = SeriesDeleteScope.THIS_AND_PENDING)
        val remainingRec = store.transactions.value.filter { it.seriesGroupId == recSeriesId }
        assertEquals(1, remainingRec.size)
        assertEquals(recFirst.id, remainingRec.first().id)
        assertEquals(true, remainingRec.first().isCanceledRecurringSeries)

        store.ensureRecurringTransactionsMaterialized(makeDateMillis(2026, 12, 31))
        assertEquals(1, store.transactions.value.filter { it.seriesGroupId == recSeriesId }.size)

        // 3. Cartão parcelado: editar todas e excluir todas atualiza limite
        val cardInstallments = store.createCreditCardInstallments(
            name = "Fone Bluetooth",
            totalAmount = 300.0,
            purchaseDateMillis = jan10,
            categoryId = catId,
            cardId = card.id,
            installmentsCount = 3
        )
        val cardFirst = cardInstallments[0]
        store.updateTransaction(cardFirst.copy(name = "Headset Pro (1/3)", amount = 120.0), scope = SeriesEditScope.ALL_IN_SERIES, referenceNowMillis = jan10)
        assertEquals(360.0, store.usedLimit(card.id), 0.01)

        store.deleteTransaction(cardInstallments[1].id, scope = SeriesDeleteScope.ALL_IN_SERIES)
        assertTrue(store.transactions.value.none { it.seriesGroupId == cardFirst.seriesGroupId })
        assertEquals(0.0, store.usedLimit(card.id), 0.01)
    }
}
