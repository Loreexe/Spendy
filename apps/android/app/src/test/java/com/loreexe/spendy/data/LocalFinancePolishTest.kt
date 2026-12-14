package com.loreexe.spendy.data

import com.loreexe.spendy.data.local.LocalAccountEntity
import com.loreexe.spendy.data.local.LocalAutomationEntity
import com.loreexe.spendy.data.local.LocalInvestmentOperationEntity
import com.loreexe.spendy.data.local.LocalInvestmentPositionEntity
import com.loreexe.spendy.data.local.LocalSavingsEntity
import com.loreexe.spendy.data.local.LocalTransactionEntity
import com.loreexe.spendy.data.model.AccountData
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalFinancePolishTest {
    @Test
    fun seriesIncludesSavingsAndInvestedCostByDate() = runBlocking {
        val dao = InMemorySpendyDao(
            accounts = listOf(LocalAccountEntity("a", "Contanti", "cash", 10_000)),
            transactions = listOf(
                LocalTransactionEntity(
                    uuid = "t1",
                    kind = "transfer",
                    date = "2026-11-10",
                    description = "Versamento",
                    amountCents = 4_000,
                    fromAccountUuid = "a",
                    toSavingsUuid = "s",
                ),
            ),
            savings = listOf(LocalSavingsEntity("s", "Risparmi", "a")),
            positions = listOf(
                LocalInvestmentPositionEntity(
                    uuid = "p",
                    name = "ETF",
                    category = "etf",
                    identifier = "ETF1",
                    currentPriceMicros = null,
                ),
            ),
            operations = listOf(
                LocalInvestmentOperationEntity(
                    uuid = "op",
                    positionUuid = "p",
                    kind = "buy",
                    date = "2026-11-05",
                    quantity = "1.00000000",
                    unitPrice = "30.00000000",
                    grossAmountCents = 3_000,
                    commissionCents = 0,
                    cashAmountCents = -3_000,
                    description = "Acquisto",
                ),
            ),
        )
        val repository = LocalFinanceRepository(dao, dao.transactionalRunner)

        val points = repository.series("2026-11-01", "2026-11-12").getOrThrow().points
        val byDate = points.associateBy { it.date }

        assertEquals(10_000L, byDate.getValue("2026-11-01").saldoCents)
        assertEquals(10_000L, byDate.getValue("2026-11-01").patrimonioCents)
        assertEquals(10_000L, byDate.getValue("2026-11-06").saldoCents)
        assertEquals(13_000L, byDate.getValue("2026-11-06").patrimonioCents)
        assertEquals(6_000L, byDate.getValue("2026-11-10").saldoCents)
        assertEquals(13_000L, byDate.getValue("2026-11-10").patrimonioCents)

        val dashboard = repository.dashboard("2026-11-01", "2026-11-12").getOrThrow()
        assertEquals(dashboard.totalPatrimonyCents, byDate.getValue("2026-11-12").patrimonioCents)
    }

    @Test
    fun deleteAccountChecksSavingsBackingAndAutomationSource() = runBlocking {
        val account = AccountData(
            id = 0,
            uuid = "a",
            name = "Contanti",
            type = "cash",
            balanceCents = 0,
            archived = false,
        )
        val backedDao = InMemorySpendyDao(
            accounts = listOf(LocalAccountEntity("a", "Contanti", "cash", 0)),
            savings = listOf(LocalSavingsEntity("s", "Risparmi", "a")),
        )
        val backedRepository = LocalFinanceRepository(backedDao, backedDao.transactionalRunner)
        val backed = backedRepository.deleteAccount(account)
        assertTrue(backed.isFailure)
        assertTrue(backed.exceptionOrNull()?.message.orEmpty().contains("salvadanaio"))
        assertNull(backedDao.accountList.first().deletedAt)

        val automationDao = InMemorySpendyDao(
            accounts = listOf(LocalAccountEntity("a", "Contanti", "cash", 0)),
            automations = listOf(
                LocalAutomationEntity(
                    uuid = "au",
                    kind = "expense",
                    savingsUuid = null,
                    sourceAccountUuid = "a",
                    amountCents = 1_000,
                    description = "Affitto",
                    intervalCount = 1,
                    intervalUnit = "month",
                    anchorDay = 1,
                    advanceNoticeDays = 0,
                    nextRunOn = "2026-12-01",
                    status = "active",
                ),
            ),
        )
        val automationRepository = LocalFinanceRepository(
            automationDao,
            automationDao.transactionalRunner,
        )
        val automation = automationRepository.deleteAccount(account)
        assertTrue(automation.isFailure)
        assertTrue(automation.exceptionOrNull()?.message.orEmpty().contains("automazione"))
        assertNull(automationDao.accountList.first().deletedAt)

        val freeDao = InMemorySpendyDao(
            accounts = listOf(LocalAccountEntity("a", "Contanti", "cash", 0)),
        )
        LocalFinanceRepository(freeDao, freeDao.transactionalRunner).deleteAccount(account).getOrThrow()
        assertNotNull(freeDao.accountList.first().deletedAt)
    }
}
