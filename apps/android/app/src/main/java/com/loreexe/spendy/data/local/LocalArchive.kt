package com.loreexe.spendy.data.local

import com.loreexe.spendy.util.DEFAULT_MOVEMENT_TIME
import com.loreexe.spendy.util.isTimeValid
import com.loreexe.spendy.util.normalizeTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@Serializable
data class ArchiveProfile(
    val firstName: String = "",
    val lastName: String = "",
    val email: String = "",
    val username: String = "",
    val createdAt: Long = 0,
)

@Serializable
data class ArchiveAccount(
    val uuid: String,
    val name: String,
    val type: String = "cash",
    val color: String = "",
    val initialBalanceCents: Long = 0,
    val archived: Boolean = false,
)

@Serializable
data class ArchiveTransaction(
    val uuid: String,
    val kind: String,
    val date: String,
    val description: String,
    val amountCents: Long,
    val accountUuid: String? = null,
    val categoryUuid: String? = null,
    val tags: String = "",
    val fromAccountUuid: String? = null,
    val toAccountUuid: String? = null,
    val savingsUuid: String? = null,
    val fromSavingsUuid: String? = null,
    val toSavingsUuid: String? = null,
    val time: String = DEFAULT_MOVEMENT_TIME,
)

@Serializable
data class ArchiveCategory(
    val uuid: String,
    val name: String,
    val isDefault: Boolean = false,
    val icon: String = "tag",
)

@Serializable
data class ArchiveTag(val uuid: String, val name: String)

@Serializable
data class ArchiveSavings(
    val uuid: String,
    val name: String,
    val backingAccountUuid: String,
    val closingTransactionUuid: String? = null,
)

@Serializable
data class ArchivePosition(
    val uuid: String,
    val name: String,
    val category: String,
    val identifier: String,
    val currentPriceMicros: Long? = null,
    val archived: Boolean = false,
)

@Serializable
data class ArchiveOperation(
    val uuid: String,
    val positionUuid: String,
    val kind: String,
    val date: String,
    val quantity: String,
    val unitPrice: String,
    val grossAmountCents: Long? = null,
    val commissionCents: Long = 0,
    val cashAmountCents: Long = 0,
    val description: String = "",
)

@Serializable
data class ArchiveAutomation(
    val uuid: String,
    val kind: String,
    val savingsUuid: String? = null,
    val sourceAccountUuid: String? = null,
    val amountCents: Long,
    val description: String = "",
    val intervalCount: Int = 1,
    val intervalUnit: String = "month",
    val anchorDay: Int = 1,
    val advanceNoticeDays: Int = 3,
    val nextRunOn: String,
    val status: String = "active",
)

@Serializable
data class LocalArchiveData(
    /** Schema corrente dell'archivio locale; 1 è importabile con i default. */
    val schema: Int = CURRENT_SCHEMA,
    val tipo: String = "spendy-archivio-locale",
    val generatoIl: String = "",
    val profile: ArchiveProfile = ArchiveProfile(),
    val accounts: List<ArchiveAccount> = emptyList(),
    val categories: List<ArchiveCategory> = emptyList(),
    val tags: List<ArchiveTag> = emptyList(),
    val savings: List<ArchiveSavings> = emptyList(),
    val transactions: List<ArchiveTransaction> = emptyList(),
    val positions: List<ArchivePosition> = emptyList(),
    val operations: List<ArchiveOperation> = emptyList(),
    val automations: List<ArchiveAutomation> = emptyList(),
) {
    companion object {
        const val CURRENT_SCHEMA: Int = 2
    }
}

data class CsvRow(
    val date: String,
    val description: String,
    val category: String,
    val account: String,
    val amountCents: Long,
    val kind: String,
    val time: String = DEFAULT_MOVEMENT_TIME,
)

object LocalArchive {
    private val json = Json { ignoreUnknownKeys = true }
    private const val ARCHIVE_NAME = "spendy-archivio-locale.json"
    private const val MANIFEST_NAME = "manifest.json"
    private val italianDate = DateTimeFormatter.ofPattern("dd-MM-yyyy")

    // ------------------------------------------------------------------ CSV

    fun exportCsv(
        accounts: List<LocalAccountEntity>,
        categories: List<LocalCategoryEntity>,
        transactions: List<LocalTransactionEntity>,
    ): ByteArray {
        val accountNames = accounts.associate { it.uuid to it.name }
        val categoryNames = categories.associate { it.uuid to it.name }
        val buffer = StringBuilder().append('\uFEFF')
        fun appendRow(cells: List<String>) {
            buffer.append(
                cells.joinToString(";") { cell ->
                    if (cell.contains(';') || cell.contains('"') || cell.contains('\n') || cell.contains('\r')) {
                        "\"" + cell.replace("\"", "\"\"") + "\""
                    } else {
                        cell
                    }
                },
            )
            buffer.append("\r\n")
        }
        appendRow(listOf("data", "descrizione", "categoria", "conto", "importo", "ora"))
        fun money(cents: Long): String = String.format(java.util.Locale.US, "%.2f", cents / 100.0).replace('.', ',')
        fun day(iso: String): String =
            runCatching { LocalDate.parse(iso).format(italianDate) }.getOrDefault(iso)
        fun ora(transaction: LocalTransactionEntity): String = normalizeTime(transaction.time)
        fun label(kind: String): String = when (kind) {
            "income" -> "Entrata"
            "transfer" -> "Trasferimento"
            else -> "Spesa"
        }
        transactions
            .filter { it.kind in setOf("income", "expense", "transfer") }
            .sortedBy { it.date }
            .forEach { operation ->
                val category = operation.categoryUuid
                    ?.let { categoryNames[it] }
                    ?: label(operation.kind)
                when (operation.kind) {
                    "transfer" -> {
                        operation.fromAccountUuid?.let { uuid ->
                            accountNames[uuid]?.let {
                                appendRow(
                                    listOf(
                                        day(operation.date),
                                        operation.description,
                                        category,
                                        it,
                                        money(-operation.amountCents),
                                        ora(operation),
                                    ),
                                )
                            }
                        }
                        operation.toAccountUuid?.let { uuid ->
                            accountNames[uuid]?.let {
                                appendRow(
                                    listOf(
                                        day(operation.date),
                                        operation.description,
                                        category,
                                        it,
                                        money(operation.amountCents),
                                        ora(operation),
                                    ),
                                )
                            }
                        }
                    }
                    "income" -> operation.accountUuid?.let { uuid ->
                        accountNames[uuid]?.let {
                            appendRow(
                                listOf(
                                    day(operation.date),
                                    operation.description,
                                    category,
                                    it,
                                    money(operation.amountCents),
                                    ora(operation),
                                ),
                            )
                        }
                    }
                    "expense" -> operation.accountUuid?.let { uuid ->
                        accountNames[uuid]?.let {
                            appendRow(
                                listOf(
                                    day(operation.date),
                                    operation.description,
                                    category,
                                    it,
                                    money(-operation.amountCents),
                                    ora(operation),
                                ),
                            )
                        }
                    }
                }
            }
        return buffer.toString().toByteArray(Charsets.UTF_8)
    }

    fun parseCsv(bytes: ByteArray): List<CsvRow> {
        val text = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
        val rows = mutableListOf<CsvRow>()
        var header: List<String>? = null
        parseCsvLines(text).forEach { cells ->
            if (cells.all { it.isBlank() }) return@forEach
            if (header == null) {
                header = cells.map { it.trim().lowercase() }
                return@forEach
            }
            val current = header ?: return@forEach
            fun value(name: String): String {
                val index = current.indexOf(name)
                return if (index >= 0 && index < cells.size) cells[index].trim() else ""
            }
            val rawDate = value("data")
            val amount = parseAmount(value("importo")) ?: return@forEach
            if (rawDate.isBlank() || amount == 0L) return@forEach
            // La data deve essere valida (ISO o uno dei formati italiani
            // supportati): le righe con date impossibili vengono scartate.
            val date = normalizeDate(rawDate) ?: return@forEach
            // Ora opzionale (formato a 6 colonne): riga scartata se non valida,
            // default 12:00 per i file a 5 colonne dei client precedenti.
            val rawTime = value("ora")
            val time = when {
                rawTime.isBlank() -> DEFAULT_MOVEMENT_TIME
                isTimeValid(rawTime) -> normalizeTime(rawTime)
                else -> return@forEach
            }
            rows += CsvRow(
                date = date,
                description = value("descrizione"),
                category = value("categoria"),
                account = value("conto"),
                amountCents = amount,
                kind = if (amount < 0) "expense" else "income",
                time = time,
            )
        }
        return rows
    }

    private fun parseCsvLines(text: String): List<List<String>> {
        val result = mutableListOf<List<String>>()
        var cells = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var index = 0
        while (index < text.length) {
            val char = text[index]
            when {
                quoted && char == '"' && index + 1 < text.length && text[index + 1] == '"' -> {
                    cell.append('"')
                    index += 1
                }
                char == '"' -> quoted = !quoted
                !quoted && char == ';' -> {
                    cells += cell.toString()
                    cell.clear()
                }
                !quoted && (char == '\n' || char == '\r') -> {
                    if (char == '\r' && index + 1 < text.length && text[index + 1] == '\n') {
                        index += 1
                    }
                    cells += cell.toString()
                    cell.clear()
                    result += cells
                    cells = mutableListOf()
                }
                else -> cell.append(char)
            }
            index += 1
        }
        if (cell.isNotEmpty() || cells.isNotEmpty()) {
            cells += cell.toString()
            result += cells
        }
        return result
    }

    internal fun normalizeDate(value: String): String? {
        val text = value.trim()
        if (text.isEmpty()) return null
        runCatching { LocalDate.parse(text) }.onSuccess { return it.toString() }
        listOf("dd-MM-uuuu", "dd/MM/uuuu", "uuuu/MM/dd", "dd.MM.uuuu").forEach { pattern ->
            runCatching {
                LocalDate.parse(
                    text,
                    DateTimeFormatter.ofPattern(pattern).withResolverStyle(java.time.format.ResolverStyle.STRICT),
                )
            }.onSuccess { return it.toString() }
        }
        return null
    }

    internal fun normalizeArchiveDate(value: String): String? = normalizeDate(value)

    fun parseAmount(value: String): Long? {
        val text = value.trim().replace("€", "").replace(" ", "")
        if (text.isEmpty()) return null
        val normalized = if (text.contains(",")) {
            text.replace(".", "").replace(",", ".")
        } else {
            text
        }
        return runCatching {
            java.math.BigDecimal(normalized)
                .setScale(2, java.math.RoundingMode.HALF_UP)
                .movePointRight(2)
                .longValueExact()
        }.getOrNull()
    }

    // -------------------------------------------------------------- archive

    fun buildArchive(data: LocalArchiveData): ByteArray {
        val payload = json.encodeToString(data).toByteArray(Charsets.UTF_8)
        val manifest = kotlinx.serialization.json.buildJsonObject {
            put("schema", kotlinx.serialization.json.JsonPrimitive(data.schema.toString()))
            put("tipo", kotlinx.serialization.json.JsonPrimitive("spendy-archivio-locale"))
            put("generato_il", kotlinx.serialization.json.JsonPrimitive(data.generatoIl))
            put(
                "file",
                kotlinx.serialization.json.buildJsonObject {
                    put(
                        ARCHIVE_NAME,
                        kotlinx.serialization.json.buildJsonObject {
                            put(
                                "sha256",
                                kotlinx.serialization.json.JsonPrimitive(sha256(payload)),
                            )
                            put("byte", kotlinx.serialization.json.JsonPrimitive(payload.size))
                        },
                    )
                },
            )
        }.toString().toByteArray(Charsets.UTF_8)
        val buffer = ByteArrayOutputStream()
        ZipOutputStream(buffer).use { zip ->
            zip.putNextEntry(ZipEntry(MANIFEST_NAME))
            zip.write(manifest)
            zip.closeEntry()
            zip.putNextEntry(ZipEntry(ARCHIVE_NAME))
            zip.write(payload)
            zip.closeEntry()
        }
        return buffer.toByteArray()
    }

    fun readArchive(bytes: ByteArray): LocalArchiveData {
        val entries = mutableMapOf<String, ByteArray>()
        runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    entries[entry.name] = zip.readBytes()
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        }.getOrElse { error("L'archivio ZIP non è valido.") }
        val payload = entries[ARCHIVE_NAME]
            ?: error("L'archivio non contiene i dati di Spendy.")
        val manifestBytes = entries[MANIFEST_NAME]
            ?: error("L'archivio non contiene manifest.json.")
        val manifest = runCatching {
            json.parseToJsonElement(manifestBytes.toString(Charsets.UTF_8))
        }.getOrNull() as? kotlinx.serialization.json.JsonObject
            ?: error("Il manifest dell'archivio non è valido.")
        val fileEntry = (manifest["file"] as? kotlinx.serialization.json.JsonObject)
            ?.get(ARCHIVE_NAME) as? kotlinx.serialization.json.JsonObject
            ?: error("Il manifest non descrive i dati dell'archivio.")
        val expectedHash = (fileEntry["sha256"] as? kotlinx.serialization.json.JsonPrimitive)
            ?.content?.lowercase()
            ?: error("Il manifest non contiene il checksum dei dati.")
        require(sha256(payload) == expectedHash) {
            "I dati dell'archivio non corrispondono al checksum del manifest."
        }
        val expectedSize = (fileEntry["byte"] as? kotlinx.serialization.json.JsonPrimitive)
            ?.content?.toLongOrNull()
            ?: error("Il manifest non contiene la dimensione dei dati.")
        require(expectedSize == payload.size.toLong()) {
            "La dimensione dei dati dell'archivio non corrisponde al manifest."
        }
        val manifestSchema = (manifest["schema"] as? kotlinx.serialization.json.JsonPrimitive)
            ?.content?.toIntOrNull()
        val data = runCatching {
            json.decodeFromString<LocalArchiveData>(payload.toString(Charsets.UTF_8))
        }.getOrElse { error("I dati dell'archivio non sono leggibili: ${it.message}") }
        require(data.tipo == "spendy-archivio-locale") {
            "L'archivio non è un archivio locale di Spendy."
        }
        require(data.schema in 1..LocalArchiveData.CURRENT_SCHEMA) {
            "L'archivio usa uno schema più recente (${data.schema}) di questa versione dell'app."
        }
        if (manifestSchema != null) {
            require(manifestSchema == data.schema) {
                "Lo schema del manifest non corrisponde ai dati dell'archivio."
            }
        }
        validate(data)
        return data
    }

    /** Valida in memoria schema, riferimenti, duplicati e saldi storici. */
    fun validate(data: LocalArchiveData) {
        require(data.tipo == "spendy-archivio-locale") {
            "L'archivio non è un archivio locale di Spendy."
        }
        require(data.schema in 1..LocalArchiveData.CURRENT_SCHEMA) {
            "L'archivio usa uno schema più recente (${data.schema}) di questa versione dell'app."
        }
        fun fail(message: String): Nothing = error(message)
        fun requireUnique(label: String, uuids: List<String>) {
            val duplicates = uuids.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
            require(duplicates.isEmpty()) {
                "L'archivio contiene UUID duplicati in $label: ${duplicates.joinToString()}."
            }
            require(uuids.none { it.isBlank() }) {
                "L'archivio contiene un elemento senza UUID in $label."
            }
        }
        requireUnique("conti", data.accounts.map { it.uuid })
        requireUnique("categorie", data.categories.map { it.uuid })
        requireUnique("tag", data.tags.map { it.uuid })
        requireUnique("salvadanai", data.savings.map { it.uuid })
        requireUnique("movimenti", data.transactions.map { it.uuid })
        requireUnique("posizioni", data.positions.map { it.uuid })
        requireUnique("operazioni", data.operations.map { it.uuid })
        requireUnique("automazioni", data.automations.map { it.uuid })

        val accountUuids = data.accounts.map { it.uuid }.toSet()
        val categoryUuids = data.categories.map { it.uuid }.toSet()
        val savingsUuids = data.savings.map { it.uuid }.toSet()
        val positionUuids = data.positions.map { it.uuid }.toSet()

        data.accounts.forEach { account ->
            if (account.uuid.isBlank()) fail("Conto senza UUID nell'archivio.")
            if (account.initialBalanceCents < 0) {
                fail("L'archivio renderebbe negativo il saldo del conto «${account.name}».")
            }
        }
        data.savings.forEach { container ->
            if (container.backingAccountUuid !in accountUuids) {
                fail(
                    "Il conto di appoggio del salvadanaio «${container.name}» " +
                        "non esiste nell'archivio.",
                )
            }
            container.closingTransactionUuid?.let { closing ->
                require(closing.isNotBlank()) { "Riferimento di chiusura non valido." }
            }
        }
        val allowedKinds = setOf(
            "income",
            "expense",
            "transfer",
            "opening",
            "investment_buy",
            "investment_sell",
            "investment_dividend",
        )
        data.transactions.forEach { transaction ->
            val day = runCatching { LocalDate.parse(transaction.date) }.getOrNull()
                ?: fail(
                    "Data non valida per il movimento «${transaction.description}»: " +
                        "${transaction.date}.",
                )
            if (transaction.date != day.toString()) {
                fail("Data non ISO per il movimento «${transaction.description}».")
            }
            if (transaction.kind !in allowedKinds) {
                fail("Tipo di movimento non valido: ${transaction.kind}.")
            }
            if (transaction.amountCents <= 0) {
                fail("Importo non valido per il movimento «${transaction.description}».")
            }
            if (!isTimeValid(transaction.time)) {
                fail("Ora non valida per il movimento «${transaction.description}».")
            }
            transaction.accountUuid?.let {
                if (it !in accountUuids) {
                    fail("Il movimento ${transaction.uuid} indica un conto inesistente.")
                }
            }
            transaction.fromAccountUuid?.let {
                if (it !in accountUuids) {
                    fail("Il movimento ${transaction.uuid} indica un conto di origine inesistente.")
                }
            }
            transaction.toAccountUuid?.let {
                if (it !in accountUuids) {
                    fail("Il movimento ${transaction.uuid} indica un conto di destinazione inesistente.")
                }
            }
            transaction.savingsUuid?.let {
                if (it !in savingsUuids) {
                    fail("Il movimento ${transaction.uuid} indica un salvadanaio inesistente.")
                }
            }
            transaction.fromSavingsUuid?.let {
                if (it !in savingsUuids) {
                    fail("Il movimento ${transaction.uuid} indica un salvadanaio di origine inesistente.")
                }
            }
            transaction.toSavingsUuid?.let {
                if (it !in savingsUuids) {
                    fail("Il movimento ${transaction.uuid} indica un salvadanaio di destinazione inesistente.")
                }
            }
            transaction.categoryUuid?.let {
                if (it !in categoryUuids) {
                    fail("Il movimento ${transaction.uuid} indica una categoria inesistente.")
                }
            }
            when (transaction.kind) {
                "income" -> if (transaction.accountUuid == null) {
                    fail("L'entrata ${transaction.uuid} non indica il conto.")
                }
                "expense" -> if (transaction.accountUuid == null && transaction.savingsUuid == null) {
                    fail("La spesa ${transaction.uuid} non indica conto o salvadanaio.")
                }
                "transfer" -> {
                    val sourceOk = transaction.fromAccountUuid != null || transaction.fromSavingsUuid != null
                    val targetOk = transaction.toAccountUuid != null || transaction.toSavingsUuid != null
                    if (!sourceOk || !targetOk) {
                        fail("Il trasferimento ${transaction.uuid} non indica origine e destinazione.")
                    }
                }
            }
        }

        data.positions.forEach { position ->
            if (position.uuid.isBlank()) fail("Posizione senza UUID nell'archivio.")
            if (position.currentPriceMicros != null && position.currentPriceMicros < 0) {
                fail("Prezzo corrente negativo per la posizione «${position.name}».")
            }
        }
        val operationKinds = setOf("opening", "buy", "sell", "dividend")
        data.operations.forEach { operation ->
            if (operation.positionUuid !in positionUuids) {
                fail("L'operazione ${operation.uuid} indica una posizione inesistente.")
            }
            if (operation.kind !in operationKinds) {
                fail("Tipo di operazione di investimento non valido: ${operation.kind}.")
            }
            val day = runCatching { LocalDate.parse(operation.date) }.getOrNull()
                ?: fail("Data non valida per l'operazione ${operation.uuid}.")
            if (operation.date != day.toString()) {
                fail("Data non ISO per l'operazione ${operation.uuid}.")
            }
            if (operation.kind == "dividend" && operation.cashAmountCents <= 0) {
                fail("Importo non valido per il dividendo ${operation.uuid}.")
            }
        }

        val automationKinds = setOf("expense", "transfer")
        data.automations.forEach { automation ->
            if (automation.kind !in automationKinds) {
                fail("Tipo di automazione non valido: ${automation.kind}.")
            }
            if (automation.amountCents <= 0) {
                fail("Importo non valido per l'automazione ${automation.uuid}.")
            }
            val nextRun = runCatching { LocalDate.parse(automation.nextRunOn) }.getOrNull()
                ?: fail("Data non valida per l'automazione ${automation.uuid}.")
            if (automation.nextRunOn != nextRun.toString()) {
                fail("Data non ISO per l'automazione ${automation.uuid}.")
            }
            if (automation.intervalCount !in 1..999) {
                fail("Intervallo non valido per l'automazione ${automation.uuid}.")
            }
            if (automation.intervalUnit !in setOf("day", "week", "month", "year")) {
                fail("Unità dell'intervallo non valida per l'automazione ${automation.uuid}.")
            }
            if (automation.anchorDay !in 1..31) {
                fail("Giorno ancora non valido per l'automazione ${automation.uuid}.")
            }
            if (automation.advanceNoticeDays !in 0..30) {
                fail("Preavviso non valido per l'automazione ${automation.uuid}.")
            }
            if (automation.status !in setOf("active", "paused", "suspended")) {
                fail("Stato non valido per l'automazione ${automation.uuid}.")
            }
            when (automation.kind) {
                "expense" -> if (automation.savingsUuid != null) {
                    fail("Una spesa ricorrente non può usare un salvadanaio.")
                }
                "transfer" -> {
                    val target = automation.savingsUuid
                        ?: fail("Il versamento automatico ${automation.uuid} non indica il salvadanaio.")
                    if (target !in savingsUuids) {
                        fail("Il versamento automatico ${automation.uuid} indica un salvadanaio inesistente.")
                    }
                }
            }
            automation.sourceAccountUuid?.let {
                if (it !in accountUuids) {
                    fail("L'automazione ${automation.uuid} indica un conto inesistente.")
                }
            }
            automation.savingsUuid?.let {
                if (it !in savingsUuids) {
                    fail("L'automazione ${automation.uuid} indica un salvadanaio inesistente.")
                }
            }
        }

        // Saldi storici: nessun conto o salvadanaio può andare sotto zero.
        val accountPoints = mutableMapOf<String, MutableMap<LocalDate, Long>>()
        val savingsPoints = mutableMapOf<String, MutableMap<LocalDate, Long>>()
        fun addPoint(target: MutableMap<String, MutableMap<LocalDate, Long>>, uuid: String?, day: LocalDate, delta: Long) {
            if (uuid == null || delta == 0L) return
            val byDay = target.getOrPut(uuid) { mutableMapOf() }
            byDay[day] = (byDay[day] ?: 0L) + delta
        }
        data.transactions.forEach { transaction ->
            val day = LocalDate.parse(transaction.date)
            when (transaction.kind) {
                "income" -> {
                    addPoint(accountPoints, transaction.accountUuid, day, transaction.amountCents)
                    addPoint(savingsPoints, transaction.savingsUuid, day, transaction.amountCents)
                }
                "expense" -> {
                    addPoint(accountPoints, transaction.accountUuid, day, -transaction.amountCents)
                    addPoint(savingsPoints, transaction.savingsUuid, day, -transaction.amountCents)
                }
                "transfer" -> {
                    addPoint(accountPoints, transaction.fromAccountUuid, day, -transaction.amountCents)
                    addPoint(accountPoints, transaction.toAccountUuid, day, transaction.amountCents)
                    addPoint(savingsPoints, transaction.fromSavingsUuid, day, -transaction.amountCents)
                    addPoint(savingsPoints, transaction.toSavingsUuid, day, transaction.amountCents)
                }
            }
        }
        data.accounts.forEach { account ->
            var running = account.initialBalanceCents
            if (running < 0) {
                fail("L'archivio renderebbe negativo il saldo del conto «${account.name}».")
            }
            accountPoints[account.uuid].orEmpty().toSortedMap().forEach { (day, delta) ->
                running += delta
                if (running < 0) {
                    fail(
                        "L'archivio renderebbe negativo il saldo del conto " +
                            "«${account.name}» al $day (${"%.2f".format(java.util.Locale.US, running / 100.0)}).",
                    )
                }
            }
        }
        data.savings.forEach { container ->
            var running = 0L
            savingsPoints[container.uuid].orEmpty().toSortedMap().forEach { (day, delta) ->
                running += delta
                if (running < 0) {
                    fail(
                        "L'archivio renderebbe negativo il saldo del salvadanaio " +
                            "«${container.name}» al $day (${"%.2f".format(java.util.Locale.US, running / 100.0)}).",
                    )
                }
            }
        }
    }



    fun describe(data: LocalArchiveData): kotlinx.serialization.json.JsonObject =
        kotlinx.serialization.json.buildJsonObject {
            put("schema", kotlinx.serialization.json.JsonPrimitive(data.schema))
            put("tipo", kotlinx.serialization.json.JsonPrimitive(data.tipo))
            put("generato_il", kotlinx.serialization.json.JsonPrimitive(data.generatoIl))
            put(
                "conteggi",
                kotlinx.serialization.json.buildJsonObject {
                    put("conti", kotlinx.serialization.json.JsonPrimitive(data.accounts.size))
                    put("categorie", kotlinx.serialization.json.JsonPrimitive(data.categories.size))
                    put("tag", kotlinx.serialization.json.JsonPrimitive(data.tags.size))
                    put("salvadanai", kotlinx.serialization.json.JsonPrimitive(data.savings.size))
                    put("movimenti", kotlinx.serialization.json.JsonPrimitive(data.transactions.size))
                    put("posizioni", kotlinx.serialization.json.JsonPrimitive(data.positions.size))
                    put(
                        "operazioni_investimenti",
                        kotlinx.serialization.json.JsonPrimitive(data.operations.size),
                    )
                    put("automazioni", kotlinx.serialization.json.JsonPrimitive(data.automations.size))
                },
            )
        }

    private fun sha256(bytes: ByteArray): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
}
