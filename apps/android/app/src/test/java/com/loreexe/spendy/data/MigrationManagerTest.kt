package com.loreexe.spendy.data

import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import com.loreexe.spendy.data.local.LocalAccountEntity
import com.loreexe.spendy.data.local.LocalInvestmentOperationEntity
import com.loreexe.spendy.data.local.LocalInvestmentPositionEntity
import com.loreexe.spendy.data.model.InvestmentOperationRequest
import com.loreexe.spendy.data.model.NewInvestmentOperation
import com.loreexe.spendy.data.remote.SpendyApi
import com.loreexe.spendy.data.remote.SpendyJson
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit

class MigrationManagerTest {
    private fun json(body: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "application/json")
        .setBody(body)

    private fun apiFor(server: MockWebServer): SpendyApi = Retrofit.Builder()
        .baseUrl(server.url("/api/v1/"))
        .addConverterFactory(SpendyJson.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(SpendyApi::class.java)

    @Test
    fun investmentOperationRequestSendsTwoOfThreeOrOnlyDividendAmount() {
        val buy = investmentOperationRequest(
            NewInvestmentOperation(
                kind = "buy",
                date = "2026-11-01",
                quantity = "2",
                unitPrice = "12.50",
                totalCents = 2_500,
                commissionCents = 100,
                amountCents = null,
                description = "Acquisto",
            ),
        )
        assertEquals("2", buy.quantity)
        assertEquals("12.50", buy.unitPrice)
        assertNull(buy.totalAmount)
        assertNull(buy.amount)
        assertEquals(2, listOf(buy.quantity, buy.unitPrice, buy.totalAmount).count { it != null })

        val byTotal = investmentOperationRequest(
            NewInvestmentOperation(
                kind = "sell",
                date = "2026-11-02",
                quantity = "3",
                unitPrice = null,
                totalCents = 3_000,
                commissionCents = 0,
                amountCents = null,
                description = "",
            ),
        )
        assertEquals("3", byTotal.quantity)
        assertNull(byTotal.unitPrice)
        assertEquals("30.00", byTotal.totalAmount)
        assertEquals(2, listOf(byTotal.quantity, byTotal.unitPrice, byTotal.totalAmount).count { it != null })

        val dividend = investmentOperationRequest(
            NewInvestmentOperation(
                kind = "dividend",
                date = "2026-11-03",
                quantity = "1",
                unitPrice = "2",
                totalCents = 1_000,
                commissionCents = 0,
                amountCents = 1_240,
                description = "Dividendo",
            ),
        )
        assertNull(dividend.quantity)
        assertNull(dividend.unitPrice)
        assertNull(dividend.totalAmount)
        assertNull(dividend.commission)
        assertEquals("12.40", dividend.amount)
    }

    @Test
    fun localToServerPreflightRejectsInvalidOperationWithoutTouchingServer() = runBlocking {
        val dao = InMemorySpendyDao(
            positions = listOf(
                LocalInvestmentPositionEntity("p", "ETF", "etf", "ETF1", null),
            ),
            operations = listOf(
                LocalInvestmentOperationEntity(
                    "op", "p", "buy", "2026-11-01",
                    "0.00000000", "0.00000000", null, 0, 0, "Rotta",
                ),
            ),
        )
        val local = LocalFinanceRepository(dao, dao.transactionalRunner)
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setResponseCode(500)
        }
        server.start()
        try {
            val remote = RemoteFinanceRepository(apiFor(server))
            val result = MigrationManager(remote, local).localToServer()
            assertTrue(result.isFailure)
            assertEquals(0, server.requestCount)
            assertEquals(1, dao.operationList.size)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun localToServerPostsTwoOfThreeAndDividendOnlyAmount() = runBlocking {
        val dao = InMemorySpendyDao(
            positions = listOf(
                LocalInvestmentPositionEntity("p", "ETF", "etf", "ETF1", null),
            ),
            operations = listOf(
                LocalInvestmentOperationEntity(
                    "op-buy", "p", "buy", "2026-11-02",
                    "2.00000000", "10.00000000", 2_000, 0, -2_000, "Acquisto",
                ),
                LocalInvestmentOperationEntity(
                    "op-div", "p", "dividend", "2026-11-03",
                    "0.00000000", "0.00000000", null, 0, 1_240, "Dividendo",
                ),
            ),
        )
        val local = LocalFinanceRepository(dao, dao.transactionalRunner)
        val operationBodies = mutableListOf<Pair<String, JsonObject>>()
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                val method = request.method
                return when {
                    method == "GET" && path.startsWith("/api/v1/finance/accounts/") ->
                        json("""{"accounts":[]}""")
                    method == "GET" && path.startsWith("/api/v1/finance/transactions/") ->
                        json("""{"count":0,"transactions":[]}""")
                    method == "GET" && path.startsWith("/api/v1/finance/savings/") ->
                        json("""{"savings":[]}""")
                    method == "GET" && path.startsWith("/api/v1/finance/categories/") ->
                        json("""[]""")
                    method == "GET" && path.startsWith("/api/v1/finance/tags/") ->
                        json("""[]""")
                    method == "GET" && path.startsWith("/api/v1/finance/investments/") ->
                        json("""{"positions":[],"summary":{}}""")
                    method == "GET" && path.startsWith("/api/v1/finance/automations/") ->
                        json("""{"automations":[]}""")
                    method == "POST" && path == "/api/v1/finance/investments/" ->
                        json("""{"id":7,"uuid":"srv-pos","name":"ETF"}""")
                    method == "POST" && path.startsWith("/api/v1/finance/investments/7/operations/") -> {
                        val body = Json.parseToJsonElement(request.body.readUtf8()) as JsonObject
                        operationBodies += path to body
                        json(
                            """{"id":1,"uuid":"srv-op","position":7,"kind":"buy","date":"2026-11-02","quantity":"2.00000000","unit_price":"10.00000000","commission":"0.00","cash_amount":"20.00"}""",
                        )
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val remote = RemoteFinanceRepository(apiFor(server))
            val result = MigrationManager(remote, local).localToServer().getOrThrow()
            assertTrue(result.contains("2 operazioni"))
            assertEquals(2, operationBodies.size)
            val buy = operationBodies[0].second
            assertEquals("2.00000000", buy["quantity"]?.jsonPrimitive?.content)
            assertEquals("10.00000000", buy["unit_price"]?.jsonPrimitive?.content)
            assertNull(buy["total_amount"])
            assertNull(buy["amount"])
            val dividend = operationBodies[1].second
            assertEquals("12.40", dividend["amount"]?.jsonPrimitive?.content)
            assertNull(dividend["quantity"])
            assertNull(dividend["unit_price"])
            assertNull(dividend["total_amount"])
        } finally {
            server.shutdown()
        }
    }

    private fun serverToLocalDispatcher(
        failDetail: Boolean,
        detailCalls: MutableList<String>? = null,
    ): Dispatcher = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.path.orEmpty()
            return when {
                path.startsWith("/api/v1/finance/accounts/") -> json(
                    """
                    {"accounts":[
                      {"id":1,"uuid":"acc-1","name":"Conto","type":"checking","color":"forest",
                       "balance":"100.00","archived":true}
                    ]}
                    """.trimIndent(),
                )
                path.startsWith("/api/v1/finance/categories/") -> json(
                    """[{"id":2,"uuid":"cat-1","name":"Cibo","is_preset":false,"is_default":false,"icon":"shopping-cart"}]""",
                )
                path.startsWith("/api/v1/finance/tags/") -> json(
                    """[{"id":4,"uuid":"tag-1","name":"casa"}]""",
                )
                path.startsWith("/api/v1/finance/savings/") -> json(
                    """{"savings":[{"id":3,"uuid":"sav-1","name":"Fondo","backing_account":1,"balance":"20.00"}]}""",
                )
                path.startsWith("/api/v1/finance/transactions/") -> json(
                    """
                    {"count":3,"transactions":[
                      {"id":1,"uuid":"tx-1","kind":"income","date":"2026-12-01","time":"09:00",
                       "description":"Entrata","amount":"150.00",
                       "category":{"id":2,"uuid":"cat-1","name":"Cibo","icon":"shopping-cart"},
                       "lines":[{"account":1,"amount":"150.00","role":"principal"}]},
                      {"id":2,"uuid":"tx-2","kind":"expense","date":"2026-12-02","time":"12:00",
                       "description":"Spesa","amount":"70.00",
                       "category":{"id":2,"uuid":"cat-1","name":"Cibo","icon":"shopping-cart"},
                       "lines":[{"account":1,"amount":"-70.00","role":"principal"}]},
                      {"id":3,"uuid":"tx-3","kind":"transfer","date":"2026-12-03","time":"12:00",
                       "description":"Versamento","amount":"20.00",
                       "lines":[
                         {"account":1,"amount":"-20.00","role":"transfer_out"},
                         {"savings":3,"amount":"20.00","role":"transfer_in"}
                       ]}
                    ]}
                    """.trimIndent(),
                )
                path.startsWith("/api/v1/finance/investments/7/") -> {
                    detailCalls?.add(path)
                    if (failDetail) {
                        MockResponse().setResponseCode(500)
                    } else {
                        json(
                            """
                            {
                              "position":{"id":7,"uuid":"pos-1","name":"ETF","category":"etf","identifier":"ETF1",
                                "current_price":"105.20","archived":true,"has_price":true},
                              "summary":{},
                              "operations":[
                                {"id":1,"uuid":"op-1","position":7,"kind":"opening","date":"2026-11-01",
                                 "quantity":"10.00000000","unit_price":"100.00000000","gross_amount":"1000.00",
                                 "commission":"0.00","cash_amount":"0.00","description":"Apertura"},
                                {"id":2,"uuid":"op-2","position":7,"kind":"buy","date":"2026-11-02",
                                 "quantity":"2.00000000","unit_price":"102.50000000","gross_amount":"205.00",
                                 "commission":"1.50","cash_amount":"206.50","description":"Acquisto"},
                                {"id":3,"uuid":"op-3","position":7,"kind":"dividend","date":"2026-11-03",
                                 "quantity":"0.00000000","unit_price":"0.00000000","gross_amount":null,
                                 "commission":"0.00","cash_amount":"12.40","description":"Dividendo"}
                              ]
                            }
                            """.trimIndent(),
                        )
                    }
                }
                path.startsWith("/api/v1/finance/investments/") -> json(
                    """
                    {"investment_account":null,"investment_savings":null,"summary":{},
                     "positions":[{"id":7,"uuid":"pos-1","name":"ETF","category":"etf","identifier":"ETF1",
                       "current_price":"105.20","archived":true,"has_price":true}]}
                    """.trimIndent(),
                )
                path.startsWith("/api/v1/finance/automations/") -> json(
                    """
                    {"automations":[{"id":9,"uuid":"aut-1","kind":"expense","savings":null,
                      "source_account":1,"source_account_name":"Conto","amount":"10.00",
                      "description":"Spese fisse","interval_count":1,"interval_unit":"month",
                      "anchor_day":15,"advance_notice_days":3,"next_run_on":"2027-01-15",
                      "status":"active"}]}
                    """.trimIndent(),
                )
                else -> MockResponse().setResponseCode(404)
            }
        }
    }

    @Test
    fun serverToLocalDownloadsEverythingAndMapsByUuidPreservingArchived() = runBlocking {
        val dao = InMemorySpendyDao(
            accounts = listOf(LocalAccountEntity("old", "Vecchio", "cash", 100)),
        )
        val local = LocalFinanceRepository(dao, dao.transactionalRunner)
        val server = MockWebServer()
        val detailCalls = mutableListOf<String>()
        server.dispatcher = serverToLocalDispatcher(failDetail = false, detailCalls = detailCalls)
        server.start()
        try {
            val remote = RemoteFinanceRepository(apiFor(server))
            val result = MigrationManager(remote, local).serverToLocal().getOrThrow()
            assertTrue(result.contains("3 movimenti"))
            assertEquals(1, detailCalls.size)

            val account = local.accounts().getOrThrow().single()
            assertEquals("acc-1", account.uuid)
            assertTrue(account.archived)
            assertEquals(10_000L, account.balanceCents)
            val savings = local.savings().getOrThrow().single()
            assertEquals("sav-1", savings.uuid)
            assertEquals("acc-1", savings.backingAccountUuid)
            assertEquals(2_000L, savings.balanceCents)
            val transactions = local.transactions().getOrThrow()
            assertEquals(3, transactions.size)
            assertTrue(
                transactions.filter { it.kind != "transfer" }.all { it.categoryUuid == "cat-1" },
            )
            val transfer = transactions.first { it.kind == "transfer" }
            assertEquals("acc-1", transfer.fromAccountUuid)
            assertEquals("sav-1", transfer.toSavingsUuid)

            val position = local.investments().getOrThrow().positions.single()
            assertEquals("pos-1", position.uuid)
            assertTrue(position.archived)
            val detail = local.investmentDetail(position).getOrThrow()
            assertEquals(3, detail.operations.size)
            val dividend = detail.operations.first { it.kind == "dividend" }
            assertEquals(1_240L, dividend.cashCents)
            val buy = detail.operations.first { it.kind == "buy" }
            assertEquals(20_500L, buy.grossCents)

            val automation = local.automations().getOrThrow().single()
            assertEquals("aut-1", automation.uuid)
            assertEquals("acc-1", automation.sourceAccountUuid)
            assertEquals(15, automation.anchorDay)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun serverToLocalDoesNotWipeWhenInvestmentDetailFails() = runBlocking {
        val dao = InMemorySpendyDao(
            accounts = listOf(LocalAccountEntity("old", "Vecchio", "cash", 100)),
        )
        val local = LocalFinanceRepository(dao, dao.transactionalRunner)
        val server = MockWebServer()
        server.dispatcher = serverToLocalDispatcher(failDetail = true)
        server.start()
        try {
            val remote = RemoteFinanceRepository(apiFor(server))
            val result = MigrationManager(remote, local).serverToLocal()
            assertTrue(result.isFailure)
            assertEquals(listOf("old"), dao.accountList.map { it.uuid })
            assertEquals("Vecchio", dao.accountList.first().name)
        } finally {
            server.shutdown()
        }
    }
}
