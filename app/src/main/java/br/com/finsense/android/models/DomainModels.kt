package br.com.finsense.android.models

import br.com.finsense.android.models.JsonUtils.formatIsoUtc
import br.com.finsense.android.models.JsonUtils.optBoolDual
import br.com.finsense.android.models.JsonUtils.optDateMillisDual
import br.com.finsense.android.models.JsonUtils.optDoubleDual
import br.com.finsense.android.models.JsonUtils.optIntDual
import br.com.finsense.android.models.JsonUtils.optIntDoubleMapDual
import br.com.finsense.android.models.JsonUtils.optIntSetDual
import br.com.finsense.android.models.JsonUtils.optStringDual
import br.com.finsense.android.models.JsonUtils.optStringListDual
import br.com.finsense.android.models.JsonUtils.optUuidDual
import br.com.finsense.android.models.JsonUtils.putIfNotNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max

data class BankPreset(
    val id: String,
    val name: String,
    val shortCode: String,
    val monogram: String,
    val primaryHex: String,
    val secondaryHex: String,
    val symbolName: String
)

object BrazilianBanksCatalog {
    val presets: List<BankPreset> = listOf(
        BankPreset("itau", "Itaú Unibanco", "341", "itaú", "#EC7000", "#003399", "building.columns.fill"),
        BankPreset("nubank", "Nubank", "260", "nu", "#820AD1", "#4B0082", "creditcard.fill"),
        BankPreset("santander", "Santander", "033", "SAN", "#EC0000", "#990000", "flame.fill"),
        BankPreset("bradesco", "Bradesco", "237", "BRA", "#CC092F", "#8A0620", "building.2.fill"),
        BankPreset("bb", "Banco do Brasil", "001", "BB", "#F8D117", "#0038A8", "banknote.fill"),
        BankPreset("caixa", "Caixa Econômica", "104", "CEF", "#005CA9", "#F39200", "xmark.square.fill"),
        BankPreset("inter", "Banco Inter", "077", "inter", "#FF7A00", "#CC6200", "globe.americas.fill"),
        BankPreset("c6", "C6 Bank", "336", "C6", "#242424", "#555555", "circle.hexagongrid.fill"),
        BankPreset("btg", "BTG Pactual", "208", "BTG", "#001E62", "#0047BB", "chart.bar.xaxis"),
        BankPreset("mercadopago", "Mercado Pago", "323", "MP", "#009EE3", "#005E8A", "hands.sparkles.fill"),
        BankPreset("picpay", "PicPay", "380", "Pic", "#11C76F", "#0B8449", "qrcode.viewfinder"),
        BankPreset("xp", "XP Investimentos", "348", "XP", "#1C1C1E", "#EAB308", "chart.line.uptrend.xyaxis"),
        BankPreset("sicredi", "Sicredi", "748", "SIC", "#3FA110", "#266309", "leaf.fill"),
        BankPreset("sicoob", "Sicoob", "756", "SCB", "#003641", "#00AE9D", "triangle.fill"),
        BankPreset("safra", "Banco Safra", "422", "SAF", "#1B2432", "#C5A059", "shield.fill"),
        BankPreset("neon", "Neon", "735", "NEON", "#00E5FF", "#0077FF", "sparkles"),
        BankPreset("carteira", "Carteira Física / Espécie", "000", "R$", "#10B981", "#047857", "wallet.pass.fill")
    )

    fun preset(id: String?): BankPreset? = if (id == null) null else presets.firstOrNull { it.id == id }
}

data class FinancialProfile(
    val id: UUID = UUID.randomUUID(),
    val name: String,
    val icon: String = "person.crop.circle.fill",
    val accentColorHex: String = "#3B82F6",
    val isMain: Boolean = false,
    val internalAccountId: UUID? = null,
    val isArchived: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
) {
    fun toJson(snakeCase: Boolean = false): JSONObject {
        val obj = JSONObject().apply {
            put("id", id.toString())
            put("name", name)
            put("icon", icon)
            put("accentColorHex", accentColorHex)
            put("isMain", isMain)
            putIfNotNull("internalAccountId", internalAccountId?.toString())
            put("isArchived", isArchived)
            put("createdAt", formatIsoUtc(createdAt))
        }
        return if (snakeCase) JsonUtils.toSnakeCaseJson(obj) as JSONObject else obj
    }

    companion object {
        fun fromJson(obj: JSONObject): FinancialProfile = FinancialProfile(
            id = obj.optUuidDual("id", "id") ?: UUID.randomUUID(),
            name = obj.optStringDual("name", "name") ?: "Perfil",
            icon = obj.optStringDual("icon", "icon") ?: "person.crop.circle.fill",
            accentColorHex = obj.optStringDual("accentColorHex", "accent_color_hex") ?: "#3B82F6",
            isMain = obj.optBoolDual("isMain", "is_main") ?: false,
            internalAccountId = obj.optUuidDual("internalAccountId", "internal_account_id"),
            isArchived = obj.optBoolDual("isArchived", "is_archived") ?: false,
            createdAt = obj.optDateMillisDual("createdAt", "created_at") ?: System.currentTimeMillis()
        )
    }
}

data class BankAccount(
    val id: UUID = UUID.randomUUID(),
    val name: String,
    val bankPresetId: String? = null,
    val customImagePath: String? = null,
    val iconSymbol: String = "building.columns.fill",
    val colorHex: String = "#EC7000",
    val initialBalance: Double = 0.0,
    val agency: String = "",
    val accountNumber: String = "",
    val currencyCode: String = "BRL",
    val profileId: UUID? = null,
    val createdAt: Long = System.currentTimeMillis()
) {
    fun toJson(snakeCase: Boolean = false): JSONObject {
        val obj = JSONObject().apply {
            put("id", id.toString())
            put("name", name)
            putIfNotNull("bankPresetId", bankPresetId)
            putIfNotNull("customImagePath", customImagePath)
            put("iconSymbol", iconSymbol)
            put("colorHex", colorHex)
            put("initialBalance", initialBalance)
            put("agency", agency)
            put("accountNumber", accountNumber)
            put("currencyCode", currencyCode)
            putIfNotNull("profileId", profileId?.toString())
            put("createdAt", formatIsoUtc(createdAt))
        }
        return if (snakeCase) JsonUtils.toSnakeCaseJson(obj) as JSONObject else obj
    }

    companion object {
        fun fromJson(obj: JSONObject): BankAccount = BankAccount(
            id = obj.optUuidDual("id", "id") ?: UUID.randomUUID(),
            name = obj.optStringDual("name", "name") ?: "",
            bankPresetId = obj.optStringDual("bankPresetId", "bank_preset_id"),
            customImagePath = obj.optStringDual("customImagePath", "custom_image_path"),
            iconSymbol = obj.optStringDual("iconSymbol", "icon_symbol") ?: "building.columns.fill",
            colorHex = obj.optStringDual("colorHex", "color_hex") ?: "#EC7000",
            initialBalance = obj.optDoubleDual("initialBalance", "initial_balance") ?: 0.0,
            agency = obj.optStringDual("agency", "agency") ?: "",
            accountNumber = obj.optStringDual("accountNumber", "account_number") ?: "",
            currencyCode = obj.optStringDual("currencyCode", "currency_code") ?: "BRL",
            profileId = obj.optUuidDual("profileId", "profile_id"),
            createdAt = obj.optDateMillisDual("createdAt", "created_at") ?: System.currentTimeMillis()
        )
    }
}

enum class TransactionType(val rawValue: String, val title: String) {
    EXPENSE("expense", "Despesa"),
    INCOME("income", "Receita");

    companion object {
        fun fromRaw(raw: String?): TransactionType = entries.firstOrNull { it.rawValue == raw } ?: EXPENSE
    }
}

data class CategoryItem(
    val id: UUID = UUID.randomUUID(),
    val name: String,
    val type: TransactionType,
    val iconSymbol: String = "folder.fill",
    val colorHex: String = "#64748B",
    val keywords: List<String> = emptyList(),
    val isSystemDefault: Boolean = false
) {
    fun toJson(snakeCase: Boolean = false): JSONObject {
        val obj = JSONObject().apply {
            put("id", id.toString())
            put("name", name)
            put("type", type.rawValue)
            put("iconSymbol", iconSymbol)
            put("colorHex", colorHex)
            put("keywords", JSONArray(keywords))
            put("isSystemDefault", isSystemDefault)
        }
        return if (snakeCase) JsonUtils.toSnakeCaseJson(obj) as JSONObject else obj
    }

    companion object {
        fun fromJson(obj: JSONObject): CategoryItem = CategoryItem(
            id = obj.optUuidDual("id", "id") ?: UUID.randomUUID(),
            name = obj.optStringDual("name", "name") ?: "",
            type = TransactionType.fromRaw(obj.optStringDual("type", "type")),
            iconSymbol = obj.optStringDual("iconSymbol", "icon_symbol") ?: "folder.fill",
            colorHex = obj.optStringDual("colorHex", "color_hex") ?: "#64748B",
            keywords = obj.optStringListDual("keywords", "keywords") ?: emptyList(),
            isSystemDefault = obj.optBoolDual("isSystemDefault", "is_system_default") ?: false
        )
    }
}

object DefaultCategoriesCatalog {
    fun buildInitialCategories(): List<CategoryItem> = listOf(
        CategoryItem(UUID.fromString("10000000-0000-0000-0000-000000000001"), "Supermercado & Atacado", TransactionType.EXPENSE, "cart.fill", "#F97316", listOf("DELTA", "SAMS", "ATACADAO", "ASSAI", "CARREFOUR", "PAO DE ACUCAR", "MERCADO"), true),
        CategoryItem(UUID.fromString("10000000-0000-0000-0000-000000000002"), "Alimentação & Delivery", TransactionType.EXPENSE, "fork.knife", "#EF4444", listOf("99 FOOD", "IFOOD", "KFC", "PIZZI", "DOCER", "ACAIF", "CACAU", "BACIO", "FRANG", "MACAR", "CEVAD", "SOPHI", "WANDO", "MR MI", "KCOWO", "MAJO", "CAPPT", "RESTAURANTE", "LANCHONETE", "PADARIA", "LANCHE", "LANCHES", "HAMBURGUER"), true),
        CategoryItem(UUID.fromString("10000000-0000-0000-0000-000000000003"), "Moradia & Condomínio", TransactionType.EXPENSE, "house.fill", "#6366F1", listOf("CONDOMI", "BBZ ADMINISTRACAO", "ALUGUEL", "IPTU", "CASA", "OBRAM", "REFORMA"), true),
        CategoryItem(UUID.fromString("10000000-0000-0000-0000-000000000004"), "Energia, Água & Gás", TransactionType.EXPENSE, "bolt.fill", "#EAB308", listOf("CPFL", "COMGAS", "S.PIRACICAB", "SABESP", "ENEL", "LUZ", "AGUA", "GAS"), true),
        CategoryItem(UUID.fromString("10000000-0000-0000-0000-000000000005"), "Telefonia & Internet", TransactionType.EXPENSE, "wifi", "#06B6D4", listOf("VIVO", "CLARO", "TELEFONICA", "TIM", "INTERNET", "CELULAR"), true),
        CategoryItem(UUID.fromString("10000000-0000-0000-0000-000000000006"), "Transporte & Mobilidade", TransactionType.EXPENSE, "bus.fill", "#3B82F6", listOf("UBER", "99POP", "MOBIFACIL", "PEDAGIO", "PASSAGEM", "METRO", "ONIBUS"), true),
        CategoryItem(UUID.fromString("10000000-0000-0000-0000-000000000007"), "Combustível & Automóvel", TransactionType.EXPENSE, "fuelpump.fill", "#0EA5E9", listOf("AUTO", "AUTOZ", "POSTO", "IPIRANGA", "SHELL", "ESTACIONAMENTO", "OFICINA", "IPVA", "GASOLINA", "COMBUSTIVEL", "ETANOL", "ABASTECIMENTO"), true),
        CategoryItem(UUID.fromString("10000000-0000-0000-0000-000000000019"), "Lazer & Entretenimento", TransactionType.EXPENSE, "gamecontroller.fill", "#A855F7", listOf("LAZER", "CINEMA", "TEATRO", "SHOW", "PASSEIO", "PARQUE", "VIAGEM", "INGRESSO", "JOGOS", "ENTRETENIMENTO"), true),
        CategoryItem(UUID.fromString("10000000-0000-0000-0000-000000000008"), "Compras & E-Commerce", TransactionType.EXPENSE, "bag.fill", "#EC4899", listOf("MARKETP", "AMAZON", "HAVAN", "PAGAR ME", "LOJAS", "VOLLU", "L4U", "MP R", "SHOPEE", "MERCADO LIVRE"), true),
        CategoryItem(UUID.fromString("10000000-0000-0000-0000-000000000009"), "Pets & Veterinário", TransactionType.EXPENSE, "pawprint.fill", "#84CC16", listOf("COBAS", "PETZ", "AGROM", "VETERINAR", "PET"), true),
        CategoryItem(UUID.fromString("10000000-0000-0000-0000-000000000010"), "Educação & Cursos", TransactionType.EXPENSE, "graduationcap.fill", "#8B5CF6", listOf("VSTP EDUCAC", "ESCOLA", "FACULDADE", "CURSO", "LIVRO", "EDUCAC"), true),
        CategoryItem(UUID.fromString("10000000-0000-0000-0000-000000000011"), "Saúde & Farmácia", TransactionType.EXPENSE, "cross.case.fill", "#14B8A6", listOf("DROGASIL", "DROGA", "RAIA", "FARMACIA", "MEDICO", "UNIMED", "HOSPITAL", "EVO V"), true),
        CategoryItem(UUID.fromString("10000000-0000-0000-0000-000000000018"), "Cuidado Pessoal & Estética", TransactionType.EXPENSE, "scissors", "#EC4899", listOf("CABELELEIRO", "CABELEIREIRO", "BARBEARIA", "SALAO", "ESTETICA", "CUIDADO PESSOAL", "BELEZA", "MANICURE", "COSMETICO"), true),
        CategoryItem(UUID.fromString("10000000-0000-0000-0000-000000000012"), "Cartão de Crédito & Boletos", TransactionType.EXPENSE, "creditcard.fill", "#F43F5E", listOf("BRADESCARD", "FATURA", "PAG BOLETO", "CARTAO"), true),
        CategoryItem(UUID.fromString("10000000-0000-0000-0000-000000000013"), "Empréstimos & Financiamentos", TransactionType.EXPENSE, "banknote.fill", "#FB7185", listOf("CONSIGNADO", "FINANCIAMENTO", "PARCELA EMPRESTIMO"), true),
        CategoryItem(UUID.fromString("10000000-0000-0000-0000-000000000014"), "Aportes e investimentos", TransactionType.EXPENSE, "chart.line.uptrend.xyaxis", "#6366F1", listOf("APORTE", "INVESTIMENTO", "CDB", "POUPANCA", "COFRINHO"), true),
        CategoryItem(UUID.fromString("10000000-0000-0000-0000-000000000016"), "Quitação de Dívidas", TransactionType.EXPENSE, "checkmark.shield.fill", "#DC2626", listOf("DIVIDA", "ACORDO", "SERASA", "NEGOCIACAO"), true),
        CategoryItem(UUID.fromString("10000000-0000-0000-0000-000000000017"), "Outras Despesas", TransactionType.EXPENSE, "ellipsis.circle.fill", "#94A3B8", emptyList(), true),

        CategoryItem(UUID.fromString("20000000-0000-0000-0000-000000000001"), "Salário & Remuneração", TransactionType.INCOME, "banknote.fill", "#10B981", listOf("SALARIO", "REMUNERACAO", "PRO-LABORE", "PAGTO SALARIO"), true),
        CategoryItem(UUID.fromString("20000000-0000-0000-0000-000000000002"), "PIX Recebido & Transferências", TransactionType.INCOME, "arrow.down.left.circle.fill", "#22C55E", listOf("PIX TRANSF", "RECEBIDO"), true),
        CategoryItem(UUID.fromString("20000000-0000-0000-0000-000000000003"), "Resgate de Investimentos & Cofrinhos", TransactionType.INCOME, "arrow.uturn.backward.circle.fill", "#06B6D4", listOf("RESGATE COFRINHOS", "RESGATE CDB", "RESGATE"), true),
        CategoryItem(UUID.fromString("20000000-0000-0000-0000-000000000004"), "Rendimentos & Dividendos", TransactionType.INCOME, "chart.line.uptrend.xyaxis", "#14B8A6", listOf("REND PAGO", "RENDIMENTO", "DIVIDENDO", "JUROS"), true),
        CategoryItem(UUID.fromString("20000000-0000-0000-0000-000000000005"), "Reembolso & Estorno", TransactionType.INCOME, "arrow.counterclockwise.circle.fill", "#3B82F6", listOf("DEV PIX", "ESTORNO", "REEMBOLSO", "DEVOLUCAO"), true),
        CategoryItem(UUID.fromString("20000000-0000-0000-0000-000000000006"), "Outras Receitas", TransactionType.INCOME, "plus.circle.fill", "#84CC16", emptyList(), true)
    )
}

enum class InvestmentMovementType(val rawValue: String, val title: String) {
    DEPOSIT("deposit", "Aporte"),
    WITHDRAWAL("withdrawal", "Resgate");

    companion object {
        fun fromRaw(raw: String?): InvestmentMovementType = entries.firstOrNull { it.rawValue == raw } ?: DEPOSIT
    }
}

data class InvestmentMovement(
    val id: UUID = UUID.randomUUID(),
    val type: InvestmentMovementType = InvestmentMovementType.DEPOSIT,
    val amount: Double,
    val date: Long = System.currentTimeMillis(),
    val sourceAccountId: UUID,
    val investmentAccountId: UUID,
    val notes: String = "",
    val generatedTransactionId: UUID? = null
) {
    fun toJson(snakeCase: Boolean = false): JSONObject {
        val obj = JSONObject().apply {
            put("id", id.toString())
            put("type", type.rawValue)
            put("amount", abs(amount))
            put("date", formatIsoUtc(date))
            put("sourceAccountId", sourceAccountId.toString())
            put("investmentAccountId", investmentAccountId.toString())
            put("notes", notes)
            putIfNotNull("generatedTransactionId", generatedTransactionId?.toString())
        }
        return if (snakeCase) JsonUtils.toSnakeCaseJson(obj) as JSONObject else obj
    }

    companion object {
        fun fromJson(obj: JSONObject): InvestmentMovement = InvestmentMovement(
            id = obj.optUuidDual("id", "id") ?: UUID.randomUUID(),
            type = InvestmentMovementType.fromRaw(obj.optStringDual("type", "type")),
            amount = abs(obj.optDoubleDual("amount", "amount") ?: 0.0),
            date = obj.optDateMillisDual("date", "date") ?: System.currentTimeMillis(),
            sourceAccountId = obj.optUuidDual("sourceAccountId", "source_account_id") ?: UUID.randomUUID(),
            investmentAccountId = obj.optUuidDual("investmentAccountId", "investment_account_id") ?: UUID.randomUUID(),
            notes = obj.optStringDual("notes", "notes") ?: "",
            generatedTransactionId = obj.optUuidDual("generatedTransactionId", "generated_transaction_id")
        )
    }
}

data class InvestmentItem(
    val id: UUID = UUID.randomUUID(),
    val name: String,
    val groupName: String = "",
    val investmentAccountId: UUID,
    val balance: Double = 0.0,
    val showInConsolidated: Boolean = true,
    val includeInCalculations: Boolean = showInConsolidated,
    val iconSymbol: String = "chart.line.uptrend.xyaxis",
    val colorHex: String = "#10B981",
    val notes: String = "",
    val currencyCode: String = "BRL",
    val movements: List<InvestmentMovement> = emptyList(),
    val createdAt: Long = System.currentTimeMillis()
) {
    val countsInProjectedCalculations: Boolean
        get() = showInConsolidated || includeInCalculations

    fun toJson(snakeCase: Boolean = false): JSONObject {
        val obj = JSONObject().apply {
            put("id", id.toString())
            put("name", name)
            put("groupName", groupName)
            put("investmentAccountId", investmentAccountId.toString())
            put("balance", balance)
            put("showInConsolidated", showInConsolidated)
            put("includeInCalculations", includeInCalculations)
            put("iconSymbol", iconSymbol)
            put("colorHex", colorHex)
            put("notes", notes)
            put("currencyCode", currencyCode)
            put("movements", JSONArray(movements.map { it.toJson(false) }))
            put("createdAt", formatIsoUtc(createdAt))
        }
        return if (snakeCase) JsonUtils.toSnakeCaseJson(obj) as JSONObject else obj
    }

    companion object {
        fun fromJson(obj: JSONObject): InvestmentItem {
            val movArr = obj.optJSONArray("movements") ?: JSONArray()
            val movements = buildList {
                for (i in 0 until movArr.length()) {
                    movArr.optJSONObject(i)?.let { add(InvestmentMovement.fromJson(it)) }
                }
            }
            val decodedConsolidated = obj.optBoolDual("showInConsolidated", "show_in_consolidated") ?: true
            val decodedIncludeInCalculations = obj.optBoolDual("includeInCalculations", "include_in_calculations") ?: decodedConsolidated
            return InvestmentItem(
                id = obj.optUuidDual("id", "id") ?: UUID.randomUUID(),
                name = obj.optStringDual("name", "name") ?: "",
                groupName = obj.optStringDual("groupName", "group_name") ?: "",
                investmentAccountId = obj.optUuidDual("investmentAccountId", "investment_account_id") ?: UUID.randomUUID(),
                balance = obj.optDoubleDual("balance", "balance") ?: 0.0,
                showInConsolidated = decodedConsolidated,
                includeInCalculations = decodedIncludeInCalculations,
                iconSymbol = obj.optStringDual("iconSymbol", "icon_symbol") ?: "chart.line.uptrend.xyaxis",
                colorHex = obj.optStringDual("colorHex", "color_hex") ?: "#10B981",
                notes = obj.optStringDual("notes", "notes") ?: "",
                currencyCode = obj.optStringDual("currencyCode", "currency_code") ?: "BRL",
                movements = movements,
                createdAt = obj.optDateMillisDual("createdAt", "created_at") ?: System.currentTimeMillis()
            )
        }
    }
}

enum class InvestmentPeriodFilter(val months: Int, val title: String) {
    THREE_MONTHS(3, "3M"),
    SIX_MONTHS(6, "6M"),
    ONE_YEAR(12, "1A")
}

data class InvestmentMonthlyMovementPoint(
    val id: Int,
    val monthNumber: Int,
    val year: Int,
    val monthLabel: String,
    val baseAccumulated: Double,
    val deposits: Double,
    val projectedDeposits: Double,
    val withdrawals: Double,
    val projectedWithdrawals: Double,
    val endBalance: Double
)

data class DebtItem(
    val id: UUID = UUID.randomUUID(),
    val name: String,
    val customImagePath: String? = null,
    val bankPresetId: String? = null,
    val iconSymbol: String = "creditcard.trianglebadge.exclamationmark",
    val colorHex: String = "#EF4444",
    val originalAmount: Double,
    val contractedDate: Long? = null,
    val notes: String = "",
    val isPaid: Boolean = false,
    val negotiatedAmount: Double? = null,
    val paidDate: Long? = null,
    val paidFromAccountId: UUID? = null,
    val paymentTransactionId: UUID? = null,
    val createdAt: Long = System.currentTimeMillis()
) {
    fun toJson(snakeCase: Boolean = false): JSONObject {
        val obj = JSONObject().apply {
            put("id", id.toString())
            put("name", name)
            putIfNotNull("customImagePath", customImagePath)
            putIfNotNull("bankPresetId", bankPresetId)
            put("iconSymbol", iconSymbol)
            put("colorHex", colorHex)
            put("originalAmount", abs(originalAmount))
            if (contractedDate != null) put("contractedDate", formatIsoUtc(contractedDate))
            put("notes", notes)
            put("isPaid", isPaid)
            putIfNotNull("negotiatedAmount", negotiatedAmount)
            if (paidDate != null) put("paidDate", formatIsoUtc(paidDate))
            putIfNotNull("paidFromAccountId", paidFromAccountId?.toString())
            putIfNotNull("paymentTransactionId", paymentTransactionId?.toString())
            put("createdAt", formatIsoUtc(createdAt))
        }
        return if (snakeCase) JsonUtils.toSnakeCaseJson(obj) as JSONObject else obj
    }

    companion object {
        fun fromJson(obj: JSONObject): DebtItem = DebtItem(
            id = obj.optUuidDual("id", "id") ?: UUID.randomUUID(),
            name = obj.optStringDual("name", "name") ?: "",
            customImagePath = obj.optStringDual("customImagePath", "custom_image_path"),
            bankPresetId = obj.optStringDual("bankPresetId", "bank_preset_id"),
            iconSymbol = obj.optStringDual("iconSymbol", "icon_symbol") ?: "creditcard.trianglebadge.exclamationmark",
            colorHex = obj.optStringDual("colorHex", "color_hex") ?: "#EF4444",
            originalAmount = abs(obj.optDoubleDual("originalAmount", "original_amount") ?: 0.0),
            contractedDate = obj.optDateMillisDual("contractedDate", "contracted_date"),
            notes = obj.optStringDual("notes", "notes") ?: "",
            isPaid = obj.optBoolDual("isPaid", "is_paid") ?: false,
            negotiatedAmount = obj.optDoubleDual("negotiatedAmount", "negotiated_amount"),
            paidDate = obj.optDateMillisDual("paidDate", "paid_date"),
            paidFromAccountId = obj.optUuidDual("paidFromAccountId", "paid_from_account_id"),
            paymentTransactionId = obj.optUuidDual("paymentTransactionId", "payment_transaction_id"),
            createdAt = obj.optDateMillisDual("createdAt", "created_at") ?: System.currentTimeMillis()
        )
    }
}

enum class ProvisionEditScope(val rawValue: String) {
    ONLY_THIS_MONTH("onlyThisMonth"),
    THIS_AND_FUTURE_MONTHS("thisAndFutureMonths")
}

enum class ProvisionDeleteScope(val rawValue: String) {
    ONLY_THIS_MONTH("onlyThisMonth"),
    FROM_THIS_MONTH_ONWARD("fromThisMonthOnward"),
    ALL_OCCURRENCES("allOccurrences")
}

enum class ProvisionStatusLevel(val rawValue: String, val colorHex: String) {
    NORMAL("Normal", "#10B981"),
    WARNING("Alerta", "#F59E0B"),
    EXCEEDED("Estourado", "#EF4444")
}

data class CategoryProvision(
    val id: UUID = UUID.randomUUID(),
    val categoryId: UUID,
    val year: Int,
    val month: Int,
    val estimatedAmount: Double,
    val repeatForFutureMonths: Boolean = true,
    val monthlyOverrides: Map<Int, Double>? = null,
    val excludedYearMonthKeys: Set<Int>? = null,
    val profileId: UUID? = null,
    val createdAt: Long = System.currentTimeMillis()
) {
    val cleanMonth: Int get() = month.coerceIn(1, 12)
    val cleanAmount: Double get() = max(0.0, estimatedAmount)
    val yearMonthKey: Int get() = year * 100 + cleanMonth

    fun toJson(snakeCase: Boolean = false): JSONObject {
        val obj = JSONObject().apply {
            put("id", id.toString())
            put("categoryId", categoryId.toString())
            put("year", year)
            put("month", cleanMonth)
            put("estimatedAmount", cleanAmount)
            put("repeatForFutureMonths", repeatForFutureMonths)
            if (monthlyOverrides != null) {
                val mapObj = JSONObject()
                monthlyOverrides.forEach { (k, v) -> mapObj.put(k.toString(), v) }
                put("monthlyOverrides", mapObj)
            }
            if (excludedYearMonthKeys != null) {
                put("excludedYearMonthKeys", JSONArray(excludedYearMonthKeys.toList()))
            }
            putIfNotNull("profileId", profileId?.toString())
            put("createdAt", formatIsoUtc(createdAt))
        }
        return if (snakeCase) JsonUtils.toSnakeCaseJson(obj) as JSONObject else obj
    }

    companion object {
        fun fromJson(obj: JSONObject): CategoryProvision = CategoryProvision(
            id = obj.optUuidDual("id", "id") ?: UUID.randomUUID(),
            categoryId = obj.optUuidDual("categoryId", "category_id") ?: UUID.randomUUID(),
            year = obj.optIntDual("year", "year") ?: 2026,
            month = (obj.optIntDual("month", "month") ?: 1).coerceIn(1, 12),
            estimatedAmount = abs(obj.optDoubleDual("estimatedAmount", "estimated_amount") ?: 0.0),
            repeatForFutureMonths = obj.optBoolDual("repeatForFutureMonths", "repeat_for_future_months") ?: true,
            monthlyOverrides = obj.optIntDoubleMapDual("monthlyOverrides", "monthly_overrides"),
            excludedYearMonthKeys = obj.optIntSetDual("excludedYearMonthKeys", "excluded_year_month_keys"),
            profileId = obj.optUuidDual("profileId", "profile_id"),
            createdAt = obj.optDateMillisDual("createdAt", "created_at") ?: System.currentTimeMillis()
        )
    }
}

data class CategoryProvisionEnvelope(
    val id: UUID,
    val provisionId: UUID,
    val category: CategoryItem,
    val year: Int,
    val month: Int,
    val estimatedAmount: Double,
    val realizedAmount: Double,
    val remainingProvision: Double,
    val exceededAmount: Double,
    val progressRatio: Double,
    val statusLevel: ProvisionStatusLevel,
    val isInheritedFromPreviousMonth: BoolBox = BoolBox(false)
)

@JvmInline value class BoolBox(val value: Boolean)

enum class QuotaType(val rawValue: String, val title: String) {
    EXPENSE("expense", "Cota de Despesa"),
    INVESTMENT("investment", "Planejamento de Investimento");

    companion object {
        fun fromRaw(raw: String?): QuotaType = entries.firstOrNull { it.rawValue == raw } ?: EXPENSE
    }
}

data class CategoryQuotaMonthlyOverride(
    val name: String? = null,
    val plannedQuantity: Int,
    val estimatedUnitPrice: Double
) {
    fun toJson(snakeCase: Boolean = false): JSONObject {
        val obj = JSONObject().apply {
            putIfNotNull("name", name)
            put("plannedQuantity", max(0, plannedQuantity))
            put("estimatedUnitPrice", max(0.0, estimatedUnitPrice))
        }
        return if (snakeCase) JsonUtils.toSnakeCaseJson(obj) as JSONObject else obj
    }

    companion object {
        fun fromJson(obj: JSONObject): CategoryQuotaMonthlyOverride = CategoryQuotaMonthlyOverride(
            name = obj.optStringDual("name", "name"),
            plannedQuantity = max(0, obj.optIntDual("plannedQuantity", "planned_quantity") ?: 0),
            estimatedUnitPrice = max(0.0, obj.optDoubleDual("estimatedUnitPrice", "estimated_unit_price") ?: 0.0)
        )
    }
}

data class CategoryQuotaRule(
    val id: UUID = UUID.randomUUID(),
    val seriesId: UUID = id,
    val categoryId: UUID,
    val name: String,
    val iconSymbol: String = "shippingbox.fill",
    val year: Int,
    val month: Int,
    val plannedQuantity: Int,
    val estimatedUnitPrice: Double,
    val repeatForFutureMonths: Boolean = true,
    val monthlyOverrides: Map<Int, CategoryQuotaMonthlyOverride>? = null,
    val excludedYearMonthKeys: Set<Int>? = null,
    val quotaType: QuotaType = QuotaType.EXPENSE,
    val linkedInvestmentId: UUID? = null,
    val profileId: UUID? = null,
    val createdAt: Long = System.currentTimeMillis()
) {
    val cleanMonth: Int get() = month.coerceIn(1, 12)
    val yearMonthKey: Int get() = year * 100 + cleanMonth
    val totalPlannedAmount: Double get() = max(0, plannedQuantity).toDouble() * max(0.0, estimatedUnitPrice)

    fun toJson(snakeCase: Boolean = false): JSONObject {
        val obj = JSONObject().apply {
            put("id", id.toString())
            put("seriesId", seriesId.toString())
            put("categoryId", categoryId.toString())
            put("name", name)
            put("iconSymbol", iconSymbol)
            put("year", year)
            put("month", cleanMonth)
            put("plannedQuantity", max(0, plannedQuantity))
            put("estimatedUnitPrice", max(0.0, estimatedUnitPrice))
            put("repeatForFutureMonths", repeatForFutureMonths)
            if (monthlyOverrides != null) {
                val mapObj = JSONObject()
                monthlyOverrides.forEach { (k, v) -> mapObj.put(k.toString(), v.toJson(false)) }
                put("monthlyOverrides", mapObj)
            }
            if (excludedYearMonthKeys != null) {
                put("excludedYearMonthKeys", JSONArray(excludedYearMonthKeys.toList()))
            }
            put("quotaType", quotaType.rawValue)
            putIfNotNull("linkedInvestmentId", linkedInvestmentId?.toString())
            putIfNotNull("profileId", profileId?.toString())
            put("createdAt", formatIsoUtc(createdAt))
        }
        return if (snakeCase) JsonUtils.toSnakeCaseJson(obj) as JSONObject else obj
    }

    companion object {
        fun fromJson(obj: JSONObject): CategoryQuotaRule {
            val id = obj.optUuidDual("id", "id") ?: UUID.randomUUID()
            val overridesRaw = obj.optJSONObject("monthlyOverrides") ?: obj.optJSONObject("monthly_overrides")
            val overrides = overridesRaw?.let { raw ->
                buildMap {
                    val keys = raw.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val ym = k.toIntOrNull() ?: continue
                        raw.optJSONObject(k)?.let { put(ym, CategoryQuotaMonthlyOverride.fromJson(it)) }
                    }
                }
            }
            return CategoryQuotaRule(
                id = id,
                seriesId = obj.optUuidDual("seriesId", "series_id") ?: id,
                categoryId = obj.optUuidDual("categoryId", "category_id") ?: UUID.randomUUID(),
                name = obj.optStringDual("name", "name") ?: "",
                iconSymbol = obj.optStringDual("iconSymbol", "icon_symbol") ?: "shippingbox.fill",
                year = obj.optIntDual("year", "year") ?: 2026,
                month = (obj.optIntDual("month", "month") ?: 1).coerceIn(1, 12),
                plannedQuantity = max(0, obj.optIntDual("plannedQuantity", "planned_quantity") ?: 0),
                estimatedUnitPrice = max(0.0, obj.optDoubleDual("estimatedUnitPrice", "estimated_unit_price") ?: 0.0),
                repeatForFutureMonths = obj.optBoolDual("repeatForFutureMonths", "repeat_for_future_months") ?: true,
                monthlyOverrides = overrides,
                excludedYearMonthKeys = obj.optIntSetDual("excludedYearMonthKeys", "excluded_year_month_keys"),
                quotaType = QuotaType.fromRaw(obj.optStringDual("quotaType", "quota_type")),
                linkedInvestmentId = obj.optUuidDual("linkedInvestmentId", "linked_investment_id"),
                profileId = obj.optUuidDual("profileId", "profile_id"),
                createdAt = obj.optDateMillisDual("createdAt", "created_at") ?: System.currentTimeMillis()
            )
        }
    }
}

data class CategoryQuotaEnvelope(
    val id: UUID,
    val ruleId: UUID,
    val seriesId: UUID,
    val name: String,
    val iconSymbol: String,
    val category: CategoryItem,
    val year: Int,
    val month: Int,
    val plannedQuantity: Int,
    val estimatedUnitPrice: Double,
    val totalPlannedAmount: Double,
    val consumedUnits: Int,
    val realizedAmount: Double,
    val remainingProvision: Double,
    val exceededAmount: Double,
    val progressRatio: Double,
    val repeatForFutureMonths: Boolean,
    val quotaType: QuotaType = QuotaType.EXPENSE,
    val linkedInvestmentId: UUID? = null,
    val linkedInvestment: InvestmentItem? = null
) {
    val pendingUnits: Int get() = max(0, plannedQuantity - consumedUnits)

    val statusTitle: String
        get() = when {
            exceededAmount > 0.01 -> "Estourado"
            pendingUnits == 0 -> "Concluída"
            else -> "Ativa"
        }

    val statusColorHex: String
        get() = when {
            exceededAmount > 0.01 -> "#EF4444"
            pendingUnits == 0 -> "#10B981"
            else -> "#0284C7"
        }
}

enum class FinancialTemporalContext(val rawValue: String) {
    PAST_MONTH("pastMonth"),
    CURRENT_MONTH("currentMonth"),
    FUTURE_MONTH("futureMonth"),
    PAST_YEAR("pastYear"),
    CURRENT_YEAR("currentYear"),
    FUTURE_YEAR("futureYear");

    val isClosed: Boolean get() = this == PAST_MONTH || this == PAST_YEAR
    val isPast: Boolean get() = isClosed
    val isAnnual: Boolean get() = this == PAST_YEAR || this == CURRENT_YEAR || this == FUTURE_YEAR
}

data class UnifiedFinancialKPISummary(
    val temporalContext: FinancialTemporalContext,
    val isAnnual: Boolean,
    val referenceDate: Long,
    val receivedIncome: Double,
    val pendingIncome: Double,
    val pendingIncomeOverdue: Double,
    val pendingIncomeOnTime: Double,
    val unrecordedExpectedIncome: Double,
    val projectedIncome: Double,
    val habitualIncome: Double,
    val extraordinaryIncome: Double,
    val topIncomeSourceName: String?,
    val topIncomeSourceAmount: Double,
    val topIncomeSourcePercentage: Double,
    val paidExpense: Double,
    val pendingExpense: Double,
    val overdueExpenses: Double,
    val onTimePendingExpenses: Double,
    val recordedExpense: Double,
    val fixedExpenses: Double,
    val variableExpenses: Double,
    val fixedExpensesPercentage: Double,
    val variableExpensesPercentage: Double,
    val categoryCeilingsRemaining: Double,
    val specificQuotasRemaining: Double,
    val remainingBudgetsAndQuotas: Double,
    val totalBudgetsOverrun: Double,
    val hasBudgetOverrun: Boolean,
    val totalPlannedExpenses: Double,
    val surplusAfterPlanning: Double,
    val operationalNetBalance: Double,
    val currentAccountBalanceNow: Double,
    val projectedAccountBalance: Double,
    val balanceIfAllBudgetsConsumed: Double,
    val consolidatedEntries: Double,
    val consolidatedExits: Double,
    val transactionsNetBalance: Double,
    val totalPendingVolume: Double,
    val paidTransactionsCount: Int,
    val pendingTransactionsCount: Int,
    val validTransactionsCount: Int
) {
    val isPast: Boolean get() = temporalContext.isPast
    val isClosed: Boolean get() = temporalContext.isClosed

    val projectedAccountBalanceTitle: String
        get() = when (temporalContext) {
            FinancialTemporalContext.PAST_MONTH -> "Saldo Final do Mês"
            FinancialTemporalContext.CURRENT_MONTH -> "Saldo Previsto Fim do Mês"
            FinancialTemporalContext.FUTURE_MONTH -> "Saldo Previsto no Mês"
            FinancialTemporalContext.PAST_YEAR -> "Saldo Final do Ano"
            FinancialTemporalContext.CURRENT_YEAR -> "Saldo Previsto Fim do Ano"
            FinancialTemporalContext.FUTURE_YEAR -> "Saldo Previsto no Ano"
        }
}
