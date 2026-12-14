package com.loreexe.spendy.data

import com.loreexe.spendy.data.local.ArchiveAccount
import com.loreexe.spendy.data.local.ArchiveCategory
import com.loreexe.spendy.data.local.ArchiveProfile
import com.loreexe.spendy.data.local.ArchiveTransaction
import com.loreexe.spendy.data.local.LocalAccountEntity
import com.loreexe.spendy.data.local.LocalArchive
import com.loreexe.spendy.data.local.LocalArchiveData
import com.loreexe.spendy.data.local.LocalAutomationEntity
import com.loreexe.spendy.data.local.LocalCategoryEntity
import com.loreexe.spendy.data.local.LocalNotificationEntity
import com.loreexe.spendy.data.local.LocalProfileEntity
import com.loreexe.spendy.data.local.LocalSavingsEntity
import com.loreexe.spendy.data.local.LocalTransactionEntity
import com.loreexe.spendy.data.model.NewInvestmentOperation
import com.loreexe.spendy.data.model.NewTransaction
import com.loreexe.spendy.data.model.TransactionFilters
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LocalDataIntegrityTest {
    private fun row(
        date: String = "2026-11-01",
        description: String = "Spesa",
        category: String = "",
        account: String = "Contanti",
        amountCents: Long = -500,
        kind: String = "expense",
        time: String = "12:00",
    ) = buildJsonObject {
        put("date", date)
        put("description", description)
        put("category", category)
        put("account", account)
        put("amount_cents", amountCents)
        put("kind", kind)
        put("time", time)
    }

    private fun analysis(vararg rows: JsonObject): JsonObject = buildJsonObject {
        put("rows", buildJsonArray { rows.forEach { add(it) } })
    }

    @Test
    fun confirmCsvDoesNotDoubleInitialBalanceAndWritesNothingOnNegative() = runBlocking {
        val dao = InMemorySpendyDao(
            accounts = listOf(LocalAccountEntity("a", "Contanti", "cash", 1_000)),
        )
        val repository = LocalFinanceRepository(dao, dao.transactionalRunner)

        val rejected = repository.confirmCsv(
            analysis(row(category = "Nuova categoria", amountCents = -2_000)),
        )

        assertTrue(rejected.isFailure)
        assertEquals(0, dao.transactionList.size)
        assertTrue(dao.categoryList.none { it.name == "Nuova categoria" })
    }

    @Test
    fun confirmCsvSkipsIntraFileDuplicatesAndInvalidDates() = runBlocking {
        val dao = InMemorySpendyDao(
            accounts = listOf(LocalAccountEntity("a", "Contanti", "cash", 10_000)),
        )
        val repository = LocalFinanceRepository(dao, dao.transactionalRunner)

        val result = repository.confirmCsv(
            analysis(
                row(amountCents = -3_000, category = "Nuova"),
                row(amountCents = -3_000, category = "Nuova"),
                row(date = "2026-02-30", amountCents = -1_000),
                row(account = "Contanti", amountCents = 500, kind = "income"),
            ),
        ).getOrThrow()

        assertEquals(2L, result["imported"]!!.let { (it as JsonPrimitive).content.toLong() })
        assertEquals(2L, result["skipped"]!!.let { (it as JsonPrimitive).content.toLong() })
        assertEquals(2, dao.transactionList.size)
        assertEquals(1, dao.categoryList.count { it.name == "Nuova" })
        val balance = repository.accounts().getOrThrow().first { it.uuid == "a" }.balanceCents
        assertEquals(7_500L, balance)
    }

    @Test
    fun csvParserValidatesDatesStrictly() {
        assertNull(LocalArchive.normalizeDate("2026-02-30"))
        assertNull(LocalArchive.normalizeDate("31-02-2026"))
        assertEquals("2026-11-01", LocalArchive.normalizeDate("2026-11-01"))
        assertEquals("2026-11-01", LocalArchive.normalizeDate("01-11-2026"))

        val csv = (
            "data;descrizione;categoria;conto;importo;ora\r\n" +
                "01-11-2026;Valida;;Contanti;-12,50;18:45\r\n" +
                "31-02-2026;Impossibile;;Contanti;-9,00;10:00\r\n" +
                "2026-13-01;Mese errato;;Contanti;-4,00;10:00\r\n"
            ).toByteArray(Charsets.UTF_8)
        val rows = LocalArchive.parseCsv(csv)
        assertEquals(1, rows.size)
        assertEquals("Valida", rows.first().description)
        assertEquals("2026-11-01", rows.first().date)
    }

    private fun rezip(contents: Map<String, ByteArray>): ByteArray {
        val buffer = ByteArrayOutputStream()
        ZipOutputStream(buffer).use { zip ->
            contents.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return buffer.toByteArray()
    }

    private fun unzip(bytes: ByteArray): Map<String, ByteArray> {
        val result = mutableMapOf<String, ByteArray>()
        java.util.zip.ZipInputStream(bytes.inputStream()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                result[entry.name] = zip.readBytes()
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return result
    }

    @Test
    fun readArchiveRejectsTamperedManifest() {
        val data = LocalArchiveData(
            accounts = listOf(ArchiveAccount("a", "Contanti", initialBalanceCents = 100)),
            transactions = listOf(
                ArchiveTransaction(
                    "t1", "income", "2026-11-01", "Entrata", 100, accountUuid = "a",
                ),
            ),
        )
        val bytes = LocalArchive.buildArchive(data)
        val entries = unzip(bytes).toMutableMap()
        val payload = entries.getValue("spendy-archivio-locale.json")
        entries["spendy-archivio-locale.json"] = payload + " ".toByteArray()
        val failure = runCatching { LocalArchive.readArchive(rezip(entries)) }
        assertTrue(failure.isFailure)
    }

    @Test
    fun confirmArchiveValidatesBeforeTouchingDatabase() = runBlocking {
        val existingTransaction = LocalTransactionEntity(
            "old", "expense", "2026-11-01", "Vecchia", 100, accountUuid = "old-a",
        )
        val dao = InMemorySpendyDao(
            accounts = listOf(LocalAccountEntity("old-a", "Vecchio", "cash", 5_000)),
            transactions = listOf(existingTransaction),
        )
        val repository = LocalFinanceRepository(dao, dao.transactionalRunner)
        val invalid = LocalArchiveData(
            accounts = listOf(ArchiveAccount("a", "Contanti", initialBalanceCents = 1_000)),
            transactions = listOf(
                ArchiveTransaction(
                    "t1", "expense", "2026-11-01", "Spesa", 100, accountUuid = "missing",
                ),
            ),
        )
        val result = repository.confirmArchive(LocalArchive.buildArchive(invalid))
        assertTrue(result.isFailure)
        assertEquals(1, dao.accountList.size)
        assertEquals("old-a", dao.accountList.first().uuid)
        assertEquals(1, dao.transactionList.size)
        assertEquals("old", dao.transactionList.first().uuid)

        val negative = LocalArchiveData(
            accounts = listOf(ArchiveAccount("a", "Contanti", initialBalanceCents = 100)),
            transactions = listOf(
                ArchiveTransaction(
                    "t1", "expense", "2026-11-01", "Spesa", 200, accountUuid = "a",
                ),
            ),
        )
        assertTrue(repository.confirmArchive(LocalArchive.buildArchive(negative)).isFailure)
        assertEquals("old-a", dao.accountList.first().uuid)
    }

    @Test
    fun confirmArchivePreservesOrReplacesProfileAndArchivedFlag() = runBlocking {
        val dao = InMemorySpendyDao(
            profile = LocalProfileEntity(1, "Vecchio", "", "old@example.com", "old", 1),
        )
        val repository = LocalFinanceRepository(dao, dao.transactionalRunner)
        val withProfile = LocalArchiveData(
            profile = ArchiveProfile(firstName = "Ada", email = "ada@example.com", username = "ada"),
            accounts = listOf(
                ArchiveAccount("a", "Contanti", archived = true, initialBalanceCents = 100),
            ),
            categories = listOf(ArchiveCategory("c1", "Alimentari")),
        )
        repository.confirmArchive(LocalArchive.buildArchive(withProfile)).getOrThrow()
        assertEquals("Ada", dao.profileEntity?.firstName)
        assertTrue(dao.accountList.first().archived)

        val withoutProfile = LocalArchiveData(
            profile = ArchiveProfile(),
            accounts = listOf(ArchiveAccount("b", "Banca", initialBalanceCents = 0)),
        )
        repository.confirmArchive(LocalArchive.buildArchive(withoutProfile)).getOrThrow()
        assertEquals("Ada", dao.profileEntity?.firstName)
        assertEquals(listOf("b"), dao.accountList.map { it.uuid })
    }

    @Test
    fun localTransactionsRejectNegativeBalancesOnCreateUpdateDelete() = runBlocking {
        val dao = InMemorySpendyDao(
            accounts = listOf(LocalAccountEntity("a", "Contanti", "cash", 1_000)),
        )
        val repository = LocalFinanceRepository(dao, dao.transactionalRunner)

        assertTrue(
            repository.createTransaction(
                NewTransaction("expense", "2026-11-01", "Troppo", 1_500, accountUuid = "a"),
            ).isFailure,
        )
        assertEquals(0, dao.transactionList.size)

        val expense = NewTransaction("expense", "2026-11-01", "Spesa", 400, accountUuid = "a")
        repository.createTransaction(expense).getOrThrow()
        val saved = repository.transactions().getOrThrow().first()
        assertTrue(
            repository.updateTransaction(
                saved,
                NewTransaction("expense", "2026-11-01", "Spesa", 1_200, accountUuid = "a"),
            ).isFailure,
        )
        assertEquals(400L, dao.transactionList.first().amountCents)

        val income = NewTransaction("income", "2026-11-01", "Entrata", 600, accountUuid = "a")
        repository.createTransaction(income).getOrThrow()
        val bigExpense = NewTransaction("expense", "2026-11-02", "Spesa grande", 1_200, accountUuid = "a")
        repository.createTransaction(bigExpense).getOrThrow()
        val incomeData = repository.transactions(TransactionFilters(kind = "income")).getOrThrow().first()
        val all = repository.transactions().getOrThrow()
        val smallExpenseData = all.first { it.description == "Spesa" }
        // Eliminare l'entrata scoprirebbe la spesa grande: rifiutato.
        assertTrue(repository.deleteTransaction(incomeData).isFailure)
        assertTrue(dao.transactionList.none { it.deletedAt != null })
        // Eliminare la piccola spesa è lecito.
        repository.deleteTransaction(smallExpenseData).getOrThrow()
        assertEquals(1, dao.transactionList.count { it.deletedAt != null })
    }

    @Test
    fun localTransactionsRejectSavingsPaymentBeyondBalance() = runBlocking {
        val dao = InMemorySpendyDao(
            accounts = listOf(LocalAccountEntity("a", "Contanti", "cash", 10_000)),
            savings = listOf(LocalSavingsEntity("s", "Fondo", "a")),
            transactions = listOf(
                LocalTransactionEntity(
                    "t1",
                    "transfer",
                    "2026-11-01",
                    "Versamento",
                    500,
                    fromAccountUuid = "a",
                    toSavingsUuid = "s",
                ),
            ),
        )
        val repository = LocalFinanceRepository(dao, dao.transactionalRunner)
        assertTrue(
            repository.createTransaction(
                NewTransaction(
                    "expense",
                    "2026-11-02",
                    "Spesa salvadanaio",
                    600,
                    savingsUuid = "s",
                ),
            ).isFailure,
        )
        repository.createTransaction(
            NewTransaction(
                "expense",
                "2026-11-02",
                "Spesa salvadanaio",
                400,
                savingsUuid = "s",
            ),
        ).getOrThrow()
        assertEquals(100L, repository.savings().getOrThrow().first().balanceCents)
        assertTrue(
            repository.createTransaction(
                NewTransaction(
                    "transfer",
                    "2026-11-03",
                    "Troppo",
                    20_000,
                    fromAccountUuid = "a",
                    toSavingsUuid = "s",
                ),
            ).isFailure,
        )
    }

    @Test
    fun deleteSavingsStoresClosingReferenceAndRestoreCancelsIt() = runBlocking {
        val dao = InMemorySpendyDao(
            accounts = listOf(LocalAccountEntity("a", "Contanti", "cash", 1_000)),
            savings = listOf(LocalSavingsEntity("s", "Fondo", "a")),
            transactions = listOf(
                LocalTransactionEntity(
                    "t1",
                    "transfer",
                    "2026-11-01",
                    "Versamento",
                    400,
                    fromAccountUuid = "a",
                    toSavingsUuid = "s",
                ),
            ),
        )
        val repository = LocalFinanceRepository(dao, dao.transactionalRunner)
        val savings = repository.savings().getOrThrow().first()
        repository.deleteSavings(savings).getOrThrow()

        val deleted = dao.savingsList.first { it.uuid == "s" }
        assertNotNull(deleted.deletedAt)
        assertNotNull(deleted.closingTransactionUuid)
        val closingUuid = deleted.closingTransactionUuid!!
        assertTrue(dao.transactionList.any { it.uuid == closingUuid })
        assertEquals(1_000L, repository.accounts().getOrThrow().first().balanceCents)

        repository.restoreTrash(
            com.loreexe.spendy.data.model.TrashItemData(
                "savings", 0, "Fondo", deleted.deletedAt, null, "s",
            ),
        ).getOrThrow()

        assertNull(dao.savingsList.first { it.uuid == "s" }.deletedAt)
        assertNull(dao.savingsList.first { it.uuid == "s" }.closingTransactionUuid)
        assertFalse(dao.transactionList.any { it.uuid == closingUuid })
        assertEquals(600L, repository.accounts().getOrThrow().first().balanceCents)
        assertEquals(400L, repository.savings().getOrThrow().first().balanceCents)
    }

    @Test
    fun restoreLegacySavingsFindsClosingByDescriptionAndRejectsNegativeAccount() = runBlocking {
        val dao = InMemorySpendyDao(
            accounts = listOf(LocalAccountEntity("a", "Contanti", "cash", 1_000)),
            savings = listOf(LocalSavingsEntity("s", "Fondo", "a", deletedAt = "2026-11-02T10:00:00Z")),
            transactions = listOf(
                LocalTransactionEntity(
                    "deposit", "transfer", "2026-11-01", "Versamento", 400,
                    fromAccountUuid = "a", toSavingsUuid = "s",
                ),
                LocalTransactionEntity(
                    "legacy-closing", "transfer", "2026-11-02", "Saldo residuo salvadanaio Fondo", 400,
                    fromSavingsUuid = "s", toAccountUuid = "a",
                ),
            ),
        )
        val repository = LocalFinanceRepository(dao, dao.transactionalRunner)
        repository.restoreTrash(
            com.loreexe.spendy.data.model.TrashItemData(
                "savings", 0, "Fondo", "2026-11-02T10:00:00Z", null, "s",
            ),
        ).getOrThrow()
        assertTrue(dao.transactionList.none { it.uuid == "legacy-closing" })
        assertEquals(600L, repository.accounts().getOrThrow().first().balanceCents)
        assertEquals(400L, repository.savings().getOrThrow().first().balanceCents)

        // Nuova eliminazione con riferimento esplicito; se il conto spende il
        // residuo il ripristino deve fallire e restare coerente.
        repository.deleteSavings(repository.savings().getOrThrow().first()).getOrThrow()
        val closingId = dao.savingsList.first { it.uuid == "s" }.closingTransactionUuid!!
        repository.createTransaction(
            NewTransaction(
                "expense",
                LocalDate.now().plusDays(1).toString(),
                "Tutto",
                1_000,
                accountUuid = "a",
            ),
        ).getOrThrow()
        val restore = repository.restoreTrash(
            com.loreexe.spendy.data.model.TrashItemData(
                "savings", 0, "Fondo", dao.savingsList.first { it.uuid == "s" }.deletedAt, null, "s",
            ),
        )
        assertTrue(restore.isFailure)
        assertNotNull(dao.savingsList.first { it.uuid == "s" }.deletedAt)
        assertTrue(dao.transactionList.any { it.uuid == closingId })
    }

    @Test
    fun advanceDateHonorsAnchorDayAcrossShortMonths() {
        assertEquals("2027-02-28", advanceDate("2027-01-31", 1, "month", 31))
        assertEquals("2027-03-31", advanceDate("2027-02-28", 1, "month", 31))
        assertEquals("2027-03-31", advanceDate("2027-01-31", 2, "month", 31))
        assertEquals("2027-01-31", advanceDate("2026-01-31", 1, "year", 31))
    }

    @Test
    fun automationCreateUpdateValidatesCoherenceAndUsesUpdatedKind() = runBlocking {
        val dao = InMemorySpendyDao(
            accounts = listOf(LocalAccountEntity("a", "Contanti", "cash", 100_000)),
            savings = listOf(LocalSavingsEntity("s", "Fondo", "a")),
        )
        val repository = LocalFinanceRepository(dao, dao.transactionalRunner)
        repository.createAutomation(
            com.loreexe.spendy.data.model.NewAutomation(
                kind = "transfer",
                savingsUuid = "s",
                sourceAccountUuid = "a",
                amountCents = 1_000,
                description = "Versamento",
                intervalCount = 1,
                intervalUnit = "month",
                anchorDay = 1,
                advanceNoticeDays = 3,
                nextRunOn = "2027-01-31",
                status = "active",
            ),
        ).getOrThrow()
        val created = dao.automationList.first()
        assertEquals(31, created.anchorDay)
        val automationData = repository.automations().getOrThrow().first()

        val updated = com.loreexe.spendy.data.model.NewAutomation(
            kind = "expense",
            savingsUuid = null,
            sourceAccountUuid = "a",
            amountCents = 2_000,
            description = "Abbonamento",
            intervalCount = 1,
            intervalUnit = "month",
            anchorDay = 1,
            advanceNoticeDays = 3,
            nextRunOn = "2027-01-31",
            status = "paused",
        )
        repository.updateAutomation(automationData, updated).getOrThrow()
        val saved = dao.automationList.first()
        assertEquals("expense", saved.kind)
        assertNull(saved.savingsUuid)
        assertEquals(31, saved.anchorDay)

        val incoherent = updated.copy(kind = "transfer", savingsUuid = null)
        assertTrue(repository.updateAutomation(automationData, incoherent).isFailure)
    }

    @Test
    fun localAutomationCreatesLowBalanceAlertOncePerDayAndHonorsNoticeDays() = runBlocking {
        val target = LocalDate.now().plusDays(2).toString()
        val dao = InMemorySpendyDao(
            accounts = listOf(LocalAccountEntity("a", "Contanti", "cash", 5_000)),
            automations = listOf(
                LocalAutomationEntity(
                    uuid = "auto",
                    kind = "expense",
                    savingsUuid = null,
                    sourceAccountUuid = "a",
                    amountCents = 10_000,
                    description = "Affitto",
                    intervalCount = 1,
                    intervalUnit = "month",
                    anchorDay = LocalDate.parse(target).dayOfMonth,
                    advanceNoticeDays = 3,
                    nextRunOn = target,
                    status = "active",
                ),
            ),
        )
        val repository = LocalFinanceRepository(dao, dao.transactionalRunner)
        repository.runAllAutomations().getOrThrow()
        repository.runAllAutomations().getOrThrow()
        val alerts = dao.notificationList.filter { it.kind == "automation_low_balance" }
        assertEquals(1, alerts.size)
        assertTrue(alerts.first().message.contains("Tra 2 giorni"))
        assertEquals(target, alerts.first().occurrenceDate)

        dao.automationList.replaceAll { it.copy(advanceNoticeDays = 0) }
        dao.notificationList.clear()
        repository.runAllAutomations().getOrThrow()
        assertTrue(dao.notificationList.none { it.kind == "automation_low_balance" })
    }

    @Test
    fun readNotificationsUsesIdsWhenProvided() = runBlocking {
        val dao = InMemorySpendyDao()
        val first = LocalNotificationEntity(
            "n1", "automation", "Uno", "2026-11-01", "2026-11-01T10:00:00Z",
        )
        val second = LocalNotificationEntity(
            "n2", "automation", "Due", "2026-11-02", "2026-11-02T10:00:00Z",
        )
        dao.notificationList += listOf(first, second)
        val repository = LocalFinanceRepository(dao, dao.transactionalRunner)

        repository.readNotifications(listOf("n1".hashCode())).getOrThrow()
        assertEquals(1, dao.markNotificationsByIdsCalls)
        assertEquals(0, dao.markAllNotificationsCalls)
        assertEquals(listOf("n1"), dao.lastMarkedNotificationIds)
        assertNotNull(dao.notificationList.first { it.uuid == "n1" }.readAt)
        assertNull(dao.notificationList.first { it.uuid == "n2" }.readAt)

        repository.readNotifications(null).getOrThrow()
        assertEquals(1, dao.markAllNotificationsCalls)
        assertNotNull(dao.notificationList.first { it.uuid == "n2" }.readAt)
    }

    @Test
    fun localInvestmentOperationNormalizesDividendAndTwoOfThreeValues() = runBlocking {
        val dao = InMemorySpendyDao(
            positions = listOf(
                com.loreexe.spendy.data.local.LocalInvestmentPositionEntity(
                    uuid = "p",
                    name = "ETF",
                    category = "etf",
                    identifier = "ETF1",
                    currentPriceMicros = 1_000_000_000,
                ),
            ),
        )
        val repository = LocalFinanceRepository(dao, dao.transactionalRunner)
        val position = repository.investments().getOrThrow().positions.first()
        repository.addInvestmentOperation(
            position,
            NewInvestmentOperation(
                kind = "dividend",
                date = "2026-11-01",
                quantity = "1",
                unitPrice = "2",
                totalCents = null,
                commissionCents = 10,
                amountCents = 1_234,
                description = "Dividendo",
            ),
        ).getOrThrow()
        val dividend = dao.operationList.first { it.kind == "dividend" }
        assertEquals("0.00000000", dividend.quantity)
        assertEquals("0.00000000", dividend.unitPrice)
        assertNull(dividend.grossAmountCents)
        assertEquals(1_234L, dividend.cashAmountCents)
        assertEquals(0L, dividend.commissionCents)

        repository.addInvestmentOperation(
            position,
            NewInvestmentOperation(
                kind = "buy",
                date = "2026-11-02",
                quantity = "2",
                unitPrice = "12.50",
                totalCents = 2_500,
                commissionCents = 100,
                amountCents = null,
                description = "Acquisto",
            ),
        ).getOrThrow()
        val buy = dao.operationList.first { it.kind == "buy" }
        assertEquals("2.00000000", buy.quantity)
        assertEquals("12.50000000", buy.unitPrice)
        assertEquals(2_500L, buy.grossAmountCents)
        assertEquals(-2_600L, buy.cashAmountCents)

        val invalid = repository.addInvestmentOperation(
            position,
            NewInvestmentOperation(
                kind = "buy",
                date = "2026-11-03",
                quantity = "1",
                unitPrice = null,
                totalCents = null,
                commissionCents = 0,
                amountCents = null,
                description = "Incompleta",
            ),
        )
        assertTrue(invalid.isFailure)
    }
}
