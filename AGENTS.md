# Manifesto do Agente Antigravity — FinSense Android

> **Documento Canônico de Arquitetura, Regras de Negócio e Diretrizes de Engenharia para Agentes Autônomos**  
> **Escopo:** Aplicativo Mobile Android (`FinSense-android`)  
> **Linguagem / Stack:** Kotlin 2.x / Jetpack Compose / Material 3 / Liquid Glassmorphism / Gradle  
> **Repositório:** `FinSense-android` (Android App)

---

## ⚠️ Instruções Obrigatórias e Inegociáveis para Qualquer Agente

1. **Revisão e Manutenção Contínua deste Manifesto:**  
   Sempre que implementar novas telas, ajustar componentes de UI, alterar modelos de dados ou modificar regras de negócio, você **DEVE** revisar e atualizar este manifesto (`AGENTS.md`), mantendo-o sincronizado com o código.
2. **Commits Semânticos Obrigatórios & Proibição de `git push`:**  
   Toda alteração de código ou configuração deve ser acompanhada de commit semântico no padrão *Conventional Commits* (ex.: `feat:`, `fix:`, `refactor:`, `test:`, `docs:`, `perf:`). **NUNCA execute `git push`** sob hipótese alguma para branches remotas; os commits devem permanecer estritamente no repositório local.
3. **Validação de Compilação e Testes no Android (Gradle):**  
   Antes de finalizar tarefas, execute o build do projeto (`./gradlew assembleDebug`) e valide a suíte de testes unitários com `./gradlew testDebugUnitTest`.
4. **Fidelidade ao Design System Liquid Glass (Material 3):**  
   O app adota o sistema visual *Modern Liquid Glass* adaptado ao ecossistema Android (Material 3 + Edge-to-Edge): cards translúcidos com bordas especulares suaves, navegação inferior nativa com `HorizontalPager` para swipe horizontal fluido entre telas, contraste acessível e gestos nativos (`SwipeToDismissBox`, `combinedClickable`) sem conflito de toques em botões de ação rápida.
5. **Paridade com a API, Desktop e iOS:**  
   Novas entidades ou campos adicionados ao aplicativo Android devem manter paridade estrita com as mutações e esquemas do `FinSense-api`, `FinSense` Desktop e `FinSense-ios`.

---

## 1. Visão Geral da Arquitetura do App Android

```
FinSense-android (Mobile App)
├── app/
│   ├── build.gradle.kts
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── res/                         # Ícones adaptativos, strings, themes (Edge-to-Edge Dark)
│       │   └── java/br/com/finsense/android/
│       │       ├── MainActivity.kt          # Entry point Edge-to-Edge & Deep Links finsense://
│       │       ├── FinSenseApplication.kt   # Inicialização da Store, Auth e CloudSync
│       │       ├── designsystem/
│       │       │   ├── ColorTokens.kt       # Paleta semântica LiquidColors & Color(hex)
│       │       │   ├── Formatters.kt        # AppFormatters (BRL R$, datas pt_BR, máscaras)
│       │       │   ├── IconMapper.kt        # Mapeamento SF Symbols / chaves -> Material Rounded Icons
│       │       │   ├── LiquidGlass.kt       # LiquidGlassCard, LiquidKPICard, Sparkline
│       │       │   └── BrlCurrencyField.kt  # Campo monetário com entrada direita-para-esquerda
│       │       ├── models/
│       │       │   ├── AuthModels.kt
│       │       │   ├── DomainModels.kt      # BankAccount, CategoryItem, Investment, Debt, Provision, Quota
│       │       │   ├── CreditCardModels.kt  # CreditCard, CreditCardInvoice, Status & Summary
│       │       │   ├── CreditContractModels.kt # CreditContract, AmortizationPlan, Financing, Loan
│       │       │   ├── FinancialTransaction.kt # Transações, Vale Intramês, DailyCashFlowPoint, Alertas
│       │       │   ├── CloudSyncModels.kt   # LocalSyncMutation, DTOs Push-Pull e Status Check
│       │       │   └── JsonUtils.kt         # Helpers JSON snake_case / camelCase & ISO-8601
│       │       ├── services/
│       │       │   ├── KeyValueStorage.kt   # Persistência, AppConfiguration e in-memory test storage
│       │       │   ├── BackendApiClient.kt  # HTTP client, retry backoff, warm-up /health, Gzip
│       │       │   ├── AuthService.kt       # Sessão JWT perene e loop de renovação automática
│       │       │   ├── CloudSyncService.kt  # Outbox offline-first, two-way delta sync & status ETag
│       │       │   ├── CreditCardEngine.kt  # Alocação de faturas, melhor dia, parcelas em centavos
│       │       │   ├── AmortizationEngine.kt # Motores SAC / PRICE / Caixa TP & LoanProjectionEngine
│       │       │   ├── ContractDocumentImportService.kt # Extrator PDF/Texto (Santander DDC / Caixa)
│       │       │   ├── WalletPayAutomationService.kt    # Matching alias/cartão/conta Google Wallet
│       │       │   ├── WalletNotificationListenerService.kt # Listener opcional de notificações Wallet/Banco
│       │       │   ├── FinancialDataStore.kt            # Store central StateFlow + persistência JSON atômica
│       │       │   ├── FinancialDataStoreContracts.kt   # Investimentos, dívidas, contratos e amortização
│       │       │   └── FinancialDataStoreAnalytics.kt   # KPIs unificados, vale intramês, provisões e cotas
│       │       └── ui/
│       │           ├── navigation/NavigationComponents.kt # Tab bar, HorizontalPager, TopBar, PeriodBar
│       │           ├── dashboard/           # DashboardScreen.kt & DashboardCharts.kt
│       │           ├── transactions/        # TransactionsListScreen.kt & TransactionDetailSheet.kt
│       │           ├── financehub/          # FinanceHubScreen, AccountsAndCardsScreens, CategoriesAndBudgetsScreens, InvestmentsAndDebtsScreens, CreditContractsScreen
│       │           └── settings/SettingsScreens.kt # Settings, Auth, CloudSync, WalletPaySetup & Reset
│       └── test/java/br/com/finsense/android/
│           └── FinSenseTests.kt             # Suíte automatizada de 25 testes unitários (paridade iOS + parser)
├── gradle/libs.versions.toml                # Catálogo centralizado de dependências Android/Kotlin
├── scripts/distribute.sh                    # Automação de build Release e assinatura APK em dist/
└── build.gradle.kts
```

---

## 2. Catálogo de Regras de Negócio e Funcionalidades no Android

### 2.1. Cartão de Crédito (Competência vs. Caixa)
- **Regime de Competência:** Compras no cartão impactam o orçamento e as categorias na data da compra.
- **Clareza Visual em Transações (`TransactionsListScreen`):**
  - Badges explícitas de ciclo (`Fatura Mar/27 · Aberta` passiva em cinza-ardósia, `Fatura Fev/27 · Fechada` em âmbar, `Fatura Jan/27 · Paga ✓` em esmeralda) com toque direto para `CreditCardsManagerScreen`, e alternador `Competência` vs. `Caixa / Conferência` dentro do modal **Filtros do Extrato** (`ExtratoFiltersSheet`).
- **Regime de Caixa:** Compras no cartão **não afetam** o saldo disponível da conta bancária no momento da compra. A saída real de dinheiro ocorre **exclusivamente quando a fatura é paga** (`isCreditCardInvoicePayment = true`).
- **Alocação Inteligente de Faturas:**
  - Compras efetuadas a partir do melhor dia de compra (`bestPurchaseDay`) caem automaticamente na fatura do mês seguinte.
  - Compras parceladas dividem o valor em centavos exatos entre as faturas seguintes; as primeiras parcelas absorvem os centavos restantes.
  - O pagamento da fatura restaura imediatamente o limite do cartão (`usedLimit`) e não duplica as despesas por categoria nos relatórios.
  - **Gestão de Parcelas na Fatura (`CreditCardsScreen`):**
    - É possível excluir uma compra parcelada **da fatura selecionada em diante** (`deleteCreditCardInstallmentsFromInvoice`), além de excluir somente a parcela atual ou todas as parcelas.
    - É possível **adiantar parcelas futuras** (`advanceCreditCardInstallments`) escolhendo a quantidade desejada para mover à fatura selecionada, com adiantamento consecutivo das parcelas restantes para as faturas seguintes.
  - **Arquivamento (*Soft Archive*) & Exclusão em Cascata:**
    - `CreditCard` possui `isArchived` e `archivedAt`; cartões arquivados ficam na aba `Arquivados`, ocultos dos seletores de nova compra e sem somar no limite disponível, preservando faturas e parcelas futuras.
    - `deleteCreditCard` executa exclusão em cascata atômica de cartão, faturas e transações vinculadas.

### 2.2. Visibilidade do Descasamento de Caixa (Vale Intramês)
- **Ancoragem no Acumulado Consolidado Anterior:**
  - O cálculo do saldo diário cronológico parte de `accumulatedConsolidatedBalance(throughMonth: prevMonthEnd, includeProjectedUnpaid: !isClosed)`.
  - O cálculo em meses futuros respeita as provisões acumuladas anteriores sem duplicar as provisões do mês selecionado na linha do tempo das transações.
- **Dois Níveis de Alerta no Card de Saldo Previsto e no Extrato:**
  1. **`.CONFIRMED_DEFICIT` (Criticidade Alta, Vermelho `#EF4444`):**
     - Ocorre quando há déficit em transações futuras ou não resolvidas até hoje (`!isResolvedByToday`), ou saldo final negativo.
  2. **`.POSSIBLE_RISK` (Criticidade Menor, Laranja `#F59E0B`):**
     - Ocorre quando as transações agendadas fecham positivas, mas as previsões de gastos do mês podem levar o caixa ao negativo.
  3. **`.NONE`:**
     - Saldo positivo em todo o mês ou vale ocorrido no passado já normalizado por receita até hoje.
- **Indicadores Visuais no Extrato (`TransactionsListScreen`):**
  - Banner `LINHA DE CORTE — Saldo fica negativo aqui`, `CAIXA NEGATIVO — Agrava o déficit`, `CAIXA NORMALIZADO`, saldo acumulado por item e sparkline destacando a zona negativa.

### 2.3. Empréstimos, Financiamentos e Planejador de Amortização (SAC, PRICE e Caixa TP)
- Modelagem completa com projeção determinística (`LoanProjectionEngine`) em `BigDecimal`, suporte a plano manual/automático (`%` da sobra), supressão/shadowing de parcelas quitadas por plano e correção projetada/efetivada Caixa TP.
- Importação de documentos PDF/Texto para contratos **Consignado Santander (DDC)** e **Evolução Caixa Habitação**.

### 2.4. Orçamentos, Tetos e Cotas
- Gestão de provisões por categoria e cotas de itens/investimentos com escopos temporais (`.ONLY_THIS_MONTH`, `.FROM_THIS_MONTH_ONWARD`, `.ALL_OCCURRENCES` e `.THIS_AND_FUTURE_MONTHS`).
- `calculateQuotaEnvelopes` realiza matching em 2 passadas (`seriesRuleIds`/`linkedEntityID` e fallback seguro por metadados de baixa + título normalizado caso `linked_quota_id` venha nulo ou divergente do servidor, inferindo unidades de `"(N un.)"` / `"(Nx)"` se `linkedQuotaUnits` faltar), `redeemQuotaUnits` vincula explicitamente `profileId`, e `ProvisionsScreen` / `CategoryQuotasScreen` observam `activeProfileId` e `investments` nos hooks `remember`.

### 2.5. Sincronização Cloud Two-Way Manual & Offline-First
- Persistência atômica offline-first em `financial_database.json` e fila de mutações `sync_outbox_queue.json`.
- **Sincronização estritamente manual:** ocorre apenas quando habilitada e acionada manualmente nas Configurações, pelo botão de sincronização no cabeçalho ou via pull-to-refresh no topo do Dashboard (`PullToRefreshBox`).
- Protocolo bidirecional com `/api/v1/sync/status` (ETag), `/api/v1/sync/push-pull` (compressão Gzip > 2KB + warm-up `/health`) e `/api/v1/sync/reset`.

### 2.6. Automação Google Wallet / Pagamentos por Notificação & Deep Link
- `WalletNotificationListenerService` (opcional, habilitado pelo usuário nas configurações de acesso a notificações do Android) e intent deep link `finsense://log-purchase` capturam valor, estabelecimento, cartão/conta e data.
- `WalletPayAutomationCoordinator` aplica o mesmo algoritmo de matching (alias, nome do cartão, últimos 4 dígitos, bandeira, conta e fallback), cria lançamento com `needsReview = true` e `sourceApp = "google_wallet"`, grava em disco de forma síncrona e dispara sync em segundo plano se habilitada.

### 2.7. Perfis Financeiros Isolados (Workspaces) & Repasse Bidirecional
- `FinancialProfile` (sincronizado via `financial_profiles`) isola contas, transações, provisões, cotas, fluxo de caixa e KPIs por `profileId`, mantendo categorias globais compartilhadas.
- Perfis secundários recebem Carteira Interna desacoplada (`internalAccountId`) e suportam repasses bidirecionais (`Global ↔ Perfil`) espelhados atomicamente via `linkedProfileTransactionId` e `TransactionOrigin.PROFILE_TRANSFER`.
- Em perfis secundários, módulos globais (cartões de crédito, investimentos, dívidas, empréstimos e financiamentos) ficam ocultos.

### 2.8. Investimentos: "Exibir no consolidado" vs. "Contabilizar nos cálculos"
- `InvestmentItem` possui `includeInCalculations` (default `true` ou igual ao `showInConsolidated` em dados legados) e `countsInProjectedCalculations` (`showInConsolidated || includeInCalculations`).
- Permite ocultar o ativo do saldo consolidado atual mantendo-o nas projeções futuras (ex.: "Saldo Previsto Fim do Mês").

### 2.9. Edição e Remoção em Escopo para Séries (Parceladas, Repetidas e Recorrentes)
- `SeriesEditScope` (`"Editar todas"`, `"Editar somente esta"`, `"Editar desta em diante"`) e `SeriesDeleteScope` (`"Remover todas"`, `"Remover somente esta"`, `"Remover desta em diante"`) permitem editar ou remover séries em `FinancialDataStore.updateTransaction(..., scope)` e `deleteTransaction(..., scope)`, com seleção via `SeriesScopeChoiceDialog` em `TransactionDetailSheet`, `TransactionsListScreen` e `CreditCardsScreen`.
- Na edição em lote, sufixos `(i/N)` são preservados por parcela, mudanças de dia ajustam datas respeitando o último dia do mês destino, faturas de cartão afetadas são ressincronizadas e transferências espelhadas de perfis sincronizam atomicamente.
- Na remoção `THIS_AND_PENDING` (`"Remover desta em diante"`), são removidas estritamente as ocorrências da selecionada em diante (mesmo que futuras estejam pagas e sem tocar em pendentes de meses anteriores); em séries recorrentes (`RECURRING`), os itens restantes recebem `isCanceledRecurringSeries = true` para interromper a materialização de meses futuros.

---

## 3. Instruções de Build e Execução de Testes no Android

```bash
# Compilar APK Debug
./gradlew assembleDebug

# Executar todos os testes unitários
./gradlew testDebugUnitTest

# Verificação de Lint (opcional)
./gradlew lintDebug
```
