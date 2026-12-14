package com.loreexe.spendy.data

import com.loreexe.spendy.data.local.ArchiveAccount
import com.loreexe.spendy.data.local.ArchiveAutomation
import com.loreexe.spendy.data.local.ArchiveCategory
import com.loreexe.spendy.data.local.ArchiveOperation
import com.loreexe.spendy.data.local.ArchivePosition
import com.loreexe.spendy.data.local.ArchiveProfile
import com.loreexe.spendy.data.local.ArchiveSavings
import com.loreexe.spendy.data.local.ArchiveTag
import com.loreexe.spendy.data.local.ArchiveTransaction
import com.loreexe.spendy.data.local.LocalArchive
import com.loreexe.spendy.data.local.LocalArchiveData
import com.loreexe.spendy.data.model.AutomationData
import com.loreexe.spendy.data.model.CategoryData
import com.loreexe.spendy.data.model.InvestmentOperationData
import com.loreexe.spendy.data.model.NewAutomation
import com.loreexe.spendy.data.model.NewCategory
import com.loreexe.spendy.data.model.NewInvestmentOperation
import com.loreexe.spendy.data.model.NewInvestmentPosition
import com.loreexe.spendy.data.model.NewTransaction
import com.loreexe.spendy.data.model.TransactionData
import com.loreexe.spendy.util.normalizeTime
import com.loreexe.spendy.util.parsePriceToMicros
import java.time.OffsetDateTime
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Converte un'operazione locale nella richiesta verso il backend mantenendo
 * la regola «due valori su tre» per buy/sell/opening e «solo importo» per il
 * dividendo (senza quantità/prezzo unitario).
 */
internal fun localOperationToNewOperation(operation: InvestmentOperationData): NewInvestmentOperation {
    if (operation.kind == "dividend") {
        return NewInvestmentOperation(
            kind = "dividend",
            date = operation.date,
            quantity = null,
            unitPrice = null,
            totalCents = null,
            commissionCents = null,
            amountCents = operation.cashCents,
            description = operation.description,
        )
    }
    fun positive(raw: String?): String? = raw
        ?.trim()
        ?.takeIf { it.isNotEmpty() && (it.toBigDecimalOrNull()?.signum() ?: 0) > 0 }
    val quantity = positive(operation.quantity)
    val unitPrice = positive(operation.unitPrice)
    val gross = operation.grossCents?.takeIf { it > 0 }
    val quantityOut: String?
    val unitPriceOut: String?
    val totalOut: Long?
    when {
        quantity != null && unitPrice != null -> {
            quantityOut = quantity
            unitPriceOut = unitPrice
            totalOut = null
        }
        quantity != null && gross != null -> {
            quantityOut = quantity
            unitPriceOut = null
            totalOut = gross
        }
        unitPrice != null && gross != null -> {
            quantityOut = null
            unitPriceOut = unitPrice
            totalOut = gross
        }
        else -> error(
            "L'operazione ${operation.uuid} non ha due valori validi tra quantità, " +
                "prezzo e controvalore.",
        )
    }
    return NewInvestmentOperation(
        kind = operation.kind,
        date = operation.date,
        quantity = quantityOut,
        unitPrice = unitPriceOut,
        totalCents = totalOut,
        commissionCents = if (operation.kind == "opening") null else operation.commissionCents,
        amountCents = null,
        description = operation.description,
    )
}

/**
 * Copia manuale dell'archivio locale verso il server e viceversa.
 *
 * La copia è di tipo «sostituzione»: verso il server richiede un profilo server
 * vuoto, verso il locale sostituisce l'archivio locale in un'unica transazione
 * dopo aver scaricato e validato tutti i dati remoti. Unione con conflitti
 * campo per campo non è ancora implementata.
 */
@Singleton
class MigrationManager @Inject constructor(
    private val remote: RemoteFinanceRepository,
    private val local: LocalFinanceRepository,
) {
    suspend fun localToServer(): Result<String> = runCatching {
        val localAccounts = local.accounts().getOrThrow()
        val initialBalances = local.initialBalances()
        val localCategories = local.categories().getOrThrow()
        val localTags = local.tags().getOrThrow()
        val localSavings = local.savings().getOrThrow()
        val localTransactions = local.transactions().getOrThrow()
        val localPortfolio = local.investments().getOrThrow()
        val localAutomations = local.automations().getOrThrow()

        // Preflight completo prima di qualsiasi scrittura sul server: nessun
        // payload invalido e nessun fallimento dopo la creazione parziale del
        // profilo server per dati locali incoerenti.
        val localAccountUuids = localAccounts.map { it.uuid }.toSet()
        val localCategoryUuids = localCategories.map { it.uuid }.toSet()
        val localSavingsUuids = localSavings.map { it.uuid }.toSet()
        localSavings.forEach { container ->
            if (container.backingAccountUuid !in localAccountUuids) {
                error("Conto di appoggio del salvadanaio ${container.name} non trovato.")
            }
        }
        val sourceTransactions = localTransactions.filter { it.kind in setOf("income", "expense", "transfer") }
        sourceTransactions.forEach { transaction ->
            if (transaction.amountCents <= 0) {
                error("Importo non valido per il movimento ${transaction.uuid}.")
            }
            when (transaction.kind) {
                "income" -> {
                    val account = transaction.accountUuid
                    if (account.isNullOrBlank() || account !in localAccountUuids) {
                        error("L'entrata ${transaction.uuid} non indica un conto locale valido.")
                    }
                }
                "expense" -> {
                    if (!transaction.savingsUuid.isNullOrBlank()) {
                        if (transaction.savingsUuid !in localSavingsUuids) {
                            error("La spesa ${transaction.uuid} indica un salvadanaio locale inesistente.")
                        }
                    } else {
                        val account = transaction.accountUuid
                        if (account.isNullOrBlank() || account !in localAccountUuids) {
                            error("La spesa ${transaction.uuid} non indica un conto locale valido.")
                        }
                    }
                }
                "transfer" -> {
                    val fromAccount = transaction.fromAccountUuid
                    val fromSavings = transaction.fromSavingsUuid
                    val toAccount = transaction.toAccountUuid
                    val toSavings = transaction.toSavingsUuid
                    val sourceOk = (fromAccount != null) xor (fromSavings != null)
                    val targetOk = (toAccount != null) xor (toSavings != null)
                    if (!sourceOk || !targetOk) {
                        error("Il trasferimento ${transaction.uuid} non indica origine e destinazione.")
                    }
                    if (fromAccount != null && fromAccount !in localAccountUuids) {
                        error("Il trasferimento ${transaction.uuid} indica un conto di origine inesistente.")
                    }
                    if (toAccount != null && toAccount !in localAccountUuids) {
                        error("Il trasferimento ${transaction.uuid} indica un conto di destinazione inesistente.")
                    }
                    if (fromSavings != null && fromSavings !in localSavingsUuids) {
                        error("Il trasferimento ${transaction.uuid} indica un salvadanaio di origine inesistente.")
                    }
                    if (toSavings != null && toSavings !in localSavingsUuids) {
                        error("Il trasferimento ${transaction.uuid} indica un salvadanaio di destinazione inesistente.")
                    }
                    if (fromAccount != null && toAccount != null && fromAccount == toAccount) {
                        error("Il trasferimento ${transaction.uuid} ha origine e destinazione uguali.")
                    }
                }
            }
            transaction.categoryUuid?.let { category ->
                if (category !in localCategoryUuids) {
                    error("Il movimento ${transaction.uuid} indica una categoria locale inesistente.")
                }
            }
        }
        localAutomations.forEach { automation ->
            if (automation.kind !in setOf("expense", "transfer")) {
                error("Tipo di automazione locale non valido: ${automation.kind}.")
            }
            if (automation.sourceAccountUuid !in localAccountUuids) {
                error("L'automazione ${automation.uuid} indica un conto locale inesistente.")
            }
            if (automation.kind == "transfer") {
                if (automation.savingsUuid.isNullOrBlank() || automation.savingsUuid !in localSavingsUuids) {
                    error("L'automazione ${automation.uuid} indica un salvadanaio locale inesistente.")
                }
            } else if (!automation.savingsUuid.isNullOrBlank()) {
                error("Una spesa ricorrente non può usare un salvadanaio.")
            }
        }
        val preparedOperations = localPortfolio.positions.associateWith { position ->
            val detail = local.investmentDetail(position).getOrThrow()
            val operations = detail.operations
                .sortedWith(compareBy({ if (it.kind == "opening") 0 else 1 }, { it.date }, { it.uuid }))
            operations.forEach { operation ->
                // Valida in anticipo due-su-tre / solo importo per il
                // dividendo, così un errore non lascia il profilo server a metà.
                investmentOperationRequest(localOperationToNewOperation(operation))
            }
            operations
        }

        val serverAccounts = remote.accounts().getOrThrow()
        val serverTransactions = remote.transactions().getOrThrow()
        if (serverAccounts.isNotEmpty() ||
            serverTransactions.isNotEmpty() ||
            remote.savings().getOrThrow().isNotEmpty() ||
            remote.investments().getOrThrow().positions.isNotEmpty() ||
            remote.automations().getOrThrow().isNotEmpty()
        ) {
            error(
                "Il profilo server non è vuoto. La copia verso il server richiede " +
                    "un profilo vuoto; esporta o svuota prima i dati del server.",
            )
        }

        try {
            remoteWriteLocalToServer(
                localAccounts = localAccounts,
                initialBalances = initialBalances,
                localCategories = localCategories,
                localTags = localTags,
                localSavings = localSavings,
                sourceTransactions = sourceTransactions,
                localPortfolio = localPortfolio,
                preparedOperations = preparedOperations,
                localAutomations = localAutomations,
            )
        } catch (error: Throwable) {
            throw IllegalStateException(
                "Copia verso il server interrotta: l'archivio locale non è stato " +
                    "modificato, ma il profilo server potrebbe essere parziale. " +
                    (error.message ?: "Errore sconosciuto."),
                error,
            )
        }
    }

    private suspend fun remoteWriteLocalToServer(
        localAccounts: List<com.loreexe.spendy.data.model.AccountData>,
        initialBalances: Map<String, Long>,
        localCategories: List<CategoryData>,
        localTags: List<com.loreexe.spendy.data.model.TagData>,
        localSavings: List<com.loreexe.spendy.data.model.SavingsData>,
        sourceTransactions: List<TransactionData>,
        localPortfolio: com.loreexe.spendy.data.model.InvestmentPortfolioData,
        preparedOperations: Map<com.loreexe.spendy.data.model.InvestmentPositionData, List<InvestmentOperationData>>,
        localAutomations: List<AutomationData>,
    ): String {
        val localAccountToServer = mutableMapOf<String, String>()
        localAccounts.forEach { account ->
            val created = remote.createAccountDto(
                account.name.trim(),
                account.type,
                account.color,
                initialBalances[account.uuid] ?: 0L,
            )
            localAccountToServer[account.uuid] = created.uuid
            if (account.archived) {
                remote.updateAccount(
                    mapAccountDto(created),
                    created.name,
                    created.type,
                    created.color,
                    true,
                ).getOrThrow()
            }
        }

        val serverCategoryByLowerName = remote.categories().getOrThrow()
            .associateBy { it.name.lowercase() }
            .toMutableMap()
        val localCategoryToServer = mutableMapOf<String, String>()
        localCategories.forEach { category ->
            val existing = serverCategoryByLowerName[category.name.lowercase()]
            if (existing != null) {
                localCategoryToServer[category.uuid] = existing.uuid
            } else {
                val created = remote.createCategoryDto(NewCategory(category.name, category.icon))
                localCategoryToServer[category.uuid] = created.uuid
                serverCategoryByLowerName[category.name.lowercase()] = CategoryData(
                    id = created.id,
                    uuid = created.uuid,
                    name = created.name,
                    isPreset = created.isPreset,
                    isDefault = created.isDefault,
                    icon = com.loreexe.spendy.data.model.CategoryIcons.normalize(created.icon),
                )
            }
        }

        val serverTagNames = remote.tags().getOrThrow().map { it.name.lowercase() }.toMutableSet()
        localTags.forEach { tag ->
            if (tag.name.lowercase() !in serverTagNames) {
                remote.createTagDto(tag.name)
                serverTagNames += tag.name.lowercase()
            }
        }

        val localSavingsToServer = mutableMapOf<String, String>()
        localSavings.forEach { container ->
            val backing = localAccountToServer[container.backingAccountUuid]
                ?: error("Conto di appoggio del salvadanaio ${container.name} non trovato.")
            val created = remote.createSavingsDto(container.name, backing)
            localSavingsToServer[container.uuid] = created.uuid
        }

        fun mapAccount(uuid: String?): String? =
            uuid?.let { localAccountToServer[it] ?: error("Conto locale non mappato.") }

        fun mapSavings(uuid: String?): String? =
            uuid?.let { localSavingsToServer[it] ?: error("Salvadanaio locale non mappato.") }

        var movedTransactions = 0
        sourceTransactions.forEach { transaction ->
            val categoryUuid = transaction.categoryUuid?.let {
                localCategoryToServer[it] ?: error("Categoria locale non mappata.")
            }
            val request = when (transaction.kind) {
                "income" -> NewTransaction(
                    kind = "income",
                    date = transaction.date,
                    description = transaction.description,
                    amountCents = transaction.amountCents,
                    accountUuid = mapAccount(transaction.accountUuid),
                    categoryUuid = categoryUuid,
                    tags = transaction.tags,
                    time = normalizeTime(transaction.time),
                )
                "expense" -> NewTransaction(
                    kind = "expense",
                    date = transaction.date,
                    description = transaction.description,
                    amountCents = transaction.amountCents,
                    accountUuid = if (transaction.savingsUuid == null) {
                        mapAccount(transaction.accountUuid)
                    } else {
                        null
                    },
                    savingsUuid = mapSavings(transaction.savingsUuid),
                    categoryUuid = categoryUuid,
                    tags = transaction.tags,
                    time = normalizeTime(transaction.time),
                )
                else -> NewTransaction(
                    kind = "transfer",
                    date = transaction.date,
                    description = transaction.description,
                    amountCents = transaction.amountCents,
                    fromAccountUuid = mapAccount(transaction.fromAccountUuid),
                    toAccountUuid = mapAccount(transaction.toAccountUuid),
                    fromSavingsUuid = mapSavings(transaction.fromSavingsUuid),
                    toSavingsUuid = mapSavings(transaction.toSavingsUuid),
                    categoryUuid = categoryUuid,
                    tags = transaction.tags,
                    time = normalizeTime(transaction.time),
                )
            }
            remote.createTransaction(request).getOrThrow()
            movedTransactions += 1
        }

        var movedOperations = 0
        localPortfolio.positions.forEach { position ->
            val created = remote.createInvestmentPositionDto(
                NewInvestmentPosition(
                    name = position.name.trim(),
                    category = position.category,
                    identifier = position.identifier.trim(),
                    currentPrice = position.currentPrice,
                    openingQuantity = null,
                    openingUnitPrice = null,
                    openingTotalCents = null,
                    openingDate = "",
                ),
            )
            val operations = preparedOperations.getValue(position)
            operations.forEach { operation ->
                remote.createInvestmentOperationOnServer(
                    created.id,
                    localOperationToNewOperation(operation),
                )
                movedOperations += 1
            }
            if (position.archived) {
                remote.setInvestmentArchivedOnServer(created.id, true)
            }
        }

        localAutomations.forEach { automation ->
            remote.createAutomation(
                NewAutomation(
                    kind = automation.kind,
                    savingsUuid = if (automation.kind == "transfer") {
                        mapSavings(automation.savingsUuid)
                    } else {
                        null
                    },
                    sourceAccountUuid = mapAccount(automation.sourceAccountUuid) ?: "",
                    amountCents = automation.amountCents,
                    description = automation.description,
                    intervalCount = automation.intervalCount,
                    intervalUnit = automation.intervalUnit,
                    anchorDay = automation.anchorDay,
                    advanceNoticeDays = automation.advanceNoticeDays,
                    nextRunOn = automation.nextRunOn,
                    status = automation.status,
                ),
            ).getOrThrow()
        }

        return "Copia completata: ${localAccounts.size} conti, $movedTransactions movimenti, " +
            "$movedOperations operazioni, ${localAutomations.size} automazioni."
    }

    suspend fun serverToLocal(): Result<String> = runCatching {
        val serverAccounts = remote.accounts().getOrThrow()
        val serverCategories = remote.categories().getOrThrow()
        val serverTags = remote.tags().getOrThrow()
        val serverSavings = remote.savings().getOrThrow()
        val serverTransactions = remote.transactions().getOrThrow()
        val serverPortfolio = remote.investments().getOrThrow()
        val serverAutomations = remote.automations().getOrThrow()
        // Scarica e valida TUTTI i dettagli degli investimenti prima di
        // toccare l'archivio locale.
        val details = serverPortfolio.positions.associateWith { position ->
            remote.investmentDetail(position).getOrThrow()
        }

        val accountByUuid = serverAccounts.associateBy { it.uuid }
        val deltas = mutableMapOf<String, Long>()
        fun addDelta(uuid: String?, delta: Long) {
            if (uuid != null) deltas[uuid] = (deltas[uuid] ?: 0L) + delta
        }
        serverTransactions.forEach { transaction ->
            val savingsExpense = transaction.kind == "expense" &&
                transaction.savingsUuid != null
            when (transaction.kind) {
                "income" -> addDelta(transaction.accountUuid, transaction.amountCents)
                "expense" -> if (!savingsExpense) {
                    addDelta(transaction.accountUuid, -transaction.amountCents)
                }
                "transfer" -> {
                    addDelta(transaction.fromAccountUuid, -transaction.amountCents)
                    addDelta(transaction.toAccountUuid, transaction.amountCents)
                }
            }
        }
        val archiveAccounts = serverAccounts.map { account ->
            ArchiveAccount(
                uuid = account.uuid,
                name = account.name,
                type = account.type,
                color = account.color,
                initialBalanceCents = account.balanceCents - (deltas[account.uuid] ?: 0L),
                archived = account.archived,
            )
        }
        val categoryByUuid = serverCategories
            .filter { it.uuid.isNotBlank() }
            .associateBy { it.uuid }
            .toMutableMap()
        serverTransactions.forEach { transaction ->
            val uuid = transaction.categoryUuid
            if (!uuid.isNullOrBlank() && uuid !in categoryByUuid) {
                categoryByUuid[uuid] = CategoryData(
                    id = 0,
                    uuid = uuid,
                    name = transaction.categoryName ?: "Altro",
                    isPreset = false,
                    isDefault = false,
                    icon = transaction.categoryIcon,
                )
            }
        }
        val archiveCategories = categoryByUuid.values.map {
            ArchiveCategory(
                uuid = it.uuid,
                name = it.name,
                isDefault = it.isDefault,
                icon = com.loreexe.spendy.data.model.CategoryIcons.normalize(it.icon),
            )
        }
        val archiveTags = serverTags
            .filter { it.uuid.isNotBlank() }
            .map { ArchiveTag(uuid = it.uuid, name = it.name) }
        val savingsUuids = serverSavings.map { it.uuid }.toSet()
        val archiveSavings = serverSavings.map { container ->
            val backing = container.backingAccountUuid
                ?.takeIf { it.isNotBlank() && it in accountByUuid }
                ?: error("Conto di appoggio del salvadanaio ${container.name} non trovato.")
            ArchiveSavings(
                uuid = container.uuid,
                name = container.name,
                backingAccountUuid = backing,
            )
        }
        val archiveTransactions = serverTransactions.map { transaction ->
            val savingsExpense = transaction.kind == "expense" &&
                transaction.savingsUuid != null
            ArchiveTransaction(
                uuid = transaction.uuid,
                kind = transaction.kind,
                date = transaction.date,
                description = transaction.description,
                amountCents = transaction.amountCents,
                accountUuid = if (savingsExpense) null else transaction.accountUuid,
                categoryUuid = transaction.categoryUuid,
                tags = transaction.tags.joinToString(","),
                fromAccountUuid = transaction.fromAccountUuid,
                toAccountUuid = transaction.toAccountUuid,
                savingsUuid = transaction.savingsUuid,
                fromSavingsUuid = transaction.fromSavingsUuid,
                toSavingsUuid = transaction.toSavingsUuid,
                time = normalizeTime(transaction.time),
            )
        }
        val archivePositions = serverPortfolio.positions.map { position ->
            ArchivePosition(
                uuid = position.uuid,
                name = position.name,
                category = position.category,
                identifier = position.identifier,
                currentPriceMicros = parsePriceToMicros(position.currentPrice),
                archived = position.archived,
            )
        }
        val archiveOperations = serverPortfolio.positions.flatMap { position ->
            details.getValue(position).operations.map { operation ->
                val kind = operation.kind
                val isDividend = kind == "dividend"
                ArchiveOperation(
                    uuid = operation.uuid,
                    positionUuid = position.uuid,
                    kind = kind,
                    date = operation.date,
                    quantity = if (isDividend) "0.00000000" else operation.quantity,
                    unitPrice = if (isDividend) "0.00000000" else operation.unitPrice,
                    grossAmountCents = if (isDividend) null else operation.grossCents,
                    commissionCents = if (isDividend || kind == "opening") {
                        0
                    } else {
                        operation.commissionCents
                    },
                    cashAmountCents = when (kind) {
                        "buy" -> -kotlin.math.abs(operation.cashCents)
                        "sell", "dividend" -> kotlin.math.abs(operation.cashCents)
                        else -> 0L
                    },
                    description = operation.description,
                )
            }
        }
        val archiveAutomations = serverAutomations.map { automation ->
            ArchiveAutomation(
                uuid = automation.uuid,
                kind = automation.kind,
                savingsUuid = automation.savingsUuid,
                sourceAccountUuid = automation.sourceAccountUuid,
                amountCents = automation.amountCents,
                description = automation.description,
                intervalCount = automation.intervalCount,
                intervalUnit = automation.intervalUnit,
                anchorDay = automation.anchorDay,
                advanceNoticeDays = automation.advanceNoticeDays,
                nextRunOn = automation.nextRunOn,
                status = automation.status,
            )
        }
        val data = LocalArchiveData(
            generatoIl = OffsetDateTime.now().toString(),
            profile = ArchiveProfile(),
            accounts = archiveAccounts,
            categories = archiveCategories,
            tags = archiveTags,
            savings = archiveSavings,
            transactions = archiveTransactions,
            positions = archivePositions,
            operations = archiveOperations,
            automations = archiveAutomations,
        )
        // Validazione completa in memoria PRIMA di cancellare l'archivio locale.
        LocalArchive.validate(data)
        local.restoreArchiveData(data).getOrThrow()
        "Copia completata: ${serverAccounts.size} conti, ${archiveTransactions.size} movimenti, " +
            "${archiveOperations.size} operazioni."
    }
}
