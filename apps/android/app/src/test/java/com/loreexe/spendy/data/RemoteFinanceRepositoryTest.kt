package com.loreexe.spendy.data

import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import com.loreexe.spendy.data.model.TransactionFilters
import com.loreexe.spendy.data.remote.SpendyApi
import com.loreexe.spendy.data.remote.SpendyJson
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit

class RemoteFinanceRepositoryTest {
    private fun json(body: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "application/json")
        .setBody(body)

    private fun apiFor(server: MockWebServer): SpendyApi = Retrofit.Builder()
        .baseUrl(server.url("/api/v1/"))
        .addConverterFactory(SpendyJson.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(SpendyApi::class.java)

    private fun queryParam(path: String, name: String): String? =
        Regex("[?&]$name=([^&]*)").find(path)?.groupValues?.get(1)

    @Test
    fun transactionsPaginatesAllPagesAndAppliesFilters() = runBlocking {
        val total = 250
        val requests = mutableListOf<String>()
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                requests += path
                return when {
                    path.startsWith("/api/v1/finance/accounts/") -> json(
                        """{"accounts":[{"id":1,"uuid":"a1","name":"Contanti","type":"cash","balance":"10.00"}]}""",
                    )
                    path.startsWith("/api/v1/finance/savings/") -> json(
                        """{"savings":[{"id":3,"uuid":"s1","name":"Fondo","backing_account":1}]}""",
                    )
                    path.startsWith("/api/v1/finance/transactions/") -> {
                        val offset = queryParam(path, "offset")?.toIntOrNull() ?: 0
                        val limit = queryParam(path, "limit")?.toIntOrNull() ?: 100
                        val items = (offset until minOf(offset + limit, total)).map { index ->
                            val id = index + 1
                            val kind = if (id == 210) "income" else "expense"
                            val description = if (id == 230) "Speciale cena" else "Mov $id"
                            val amount = if (id == 245) "99.00" else "10.00"
                            val category = if (id == 240) {
                                """{"id":9,"uuid":"c2","name":"Viaggi","icon":"plane"}"""
                            } else {
                                """{"id":8,"uuid":"c1","name":"Alimentari","icon":"shopping-cart"}"""
                            }
                            """
                            {"id":$id,"uuid":"t-$id","kind":"$kind","date":"2026-11-01",
                             "time":"12:00","description":"$description","amount":"$amount",
                             "category":$category,
                             "lines":[{"account":1,"amount":"-10.00","role":"principal"}]}
                            """.trimIndent()
                        }.joinToString(",")
                        json("""{"count":$total,"transactions":[$items]}""")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val repository = RemoteFinanceRepository(apiFor(server))

            val byQuery = repository.transactions(TransactionFilters(query = "speciale")).getOrThrow()
            assertEquals(1, byQuery.size)
            assertEquals("Speciale cena", byQuery.first().description)

            val byKind = repository.transactions(TransactionFilters(kind = "income")).getOrThrow()
            assertEquals(1, byKind.size)
            assertEquals("t-210", byKind.first().uuid)

            val byCategory = repository.transactions(TransactionFilters(categoryUuid = "c2")).getOrThrow()
            assertEquals(1, byCategory.size)
            assertEquals("t-240", byCategory.first().uuid)

            val byAmount = repository.transactions(TransactionFilters(minCents = 5_000)).getOrThrow()
            assertEquals(1, byAmount.size)
            assertEquals("t-245", byAmount.first().uuid)

            val transactionRequests = requests.filter { it.startsWith("/api/v1/finance/transactions/") }
            assertTrue(transactionRequests.any { it.contains("offset=0") && it.contains("limit=200") })
            assertTrue(transactionRequests.any { it.contains("offset=200") && it.contains("limit=200") })
            assertTrue(transactionRequests.none { it.contains("offset=400") })
            val savingsRequests = requests.count { it.startsWith("/api/v1/finance/savings/") }
            assertEquals(4, savingsRequests)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun unresolvedAccountFilterReturnsEmptyWithoutFetchingAllTransactions() = runBlocking {
        val requests = mutableListOf<String>()
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                requests += path
                return when {
                    path.startsWith("/api/v1/finance/accounts/") -> json(
                        """{"accounts":[{"id":1,"uuid":"a1","name":"Contanti","type":"cash","balance":"10.00"}]}""",
                    )
                    else -> MockResponse().setResponseCode(500)
                }
            }
        }
        server.start()
        try {
            val repository = RemoteFinanceRepository(apiFor(server))
            val result = repository.transactions(
                TransactionFilters(accountUuid = "uuid-inesistente"),
            ).getOrThrow()
            assertTrue(result.isEmpty())
            assertTrue(requests.none { it.startsWith("/api/v1/finance/transactions/") })
            assertTrue(requests.none { it.startsWith("/api/v1/finance/savings/") })
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun searchFetchesSavingsOnceBeforeMappingTransactions() = runBlocking {
        val requests = mutableListOf<String>()
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                requests += path
                return when {
                    path.startsWith("/api/v1/finance/accounts/") -> json(
                        """{"accounts":[{"id":1,"uuid":"a1","name":"Contanti","type":"cash","balance":"10.00"}]}""",
                    )
                    path.startsWith("/api/v1/finance/search/") -> json(
                        """
                        {
                          "query":"cena",
                          "transactions":[
                            {"id":1,"uuid":"t1","kind":"expense","date":"2026-11-01","time":"12:00",
                             "description":"Cena 1","amount":"10.00",
                             "lines":[{"savings":3,"amount":"-10.00","role":"principal"}]},
                            {"id":2,"uuid":"t2","kind":"expense","date":"2026-11-02","time":"12:00",
                             "description":"Cena 2","amount":"20.00",
                             "lines":[{"savings":3,"amount":"-20.00","role":"principal"}]}
                          ],
                          "accounts":[],"categories":[],"tags":[]
                        }
                        """.trimIndent(),
                    )
                    path.startsWith("/api/v1/finance/savings/") -> json(
                        """{"savings":[{"id":3,"uuid":"s1","name":"Fondo","backing_account":1}]}""",
                    )
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val repository = RemoteFinanceRepository(apiFor(server))
            val results = repository.search("cena").getOrThrow()
            assertEquals(2, results.transactions.size)
            assertEquals("s1", results.transactions.first().savingsUuid)
            assertEquals(1, requests.count { it.startsWith("/api/v1/finance/savings/") })
        } finally {
            server.shutdown()
        }
    }
}
