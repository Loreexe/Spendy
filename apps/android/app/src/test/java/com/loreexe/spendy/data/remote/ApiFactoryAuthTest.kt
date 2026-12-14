package com.loreexe.spendy.data.remote

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ApiFactoryAuthTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun origin(port: Int = server.port, scheme: String = "http", host: String = "localhost") =
        "$scheme://$host:$port"

    private fun execute(activeOrigin: String?, token: String? = "secret"): String? {
        val client = OkHttpClient.Builder()
            .addInterceptor(
                BearerAuthInterceptor(
                    activeOrigin = { activeOrigin },
                    token = { token },
                ),
            )
            .build()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody("{}"),
        )
        client.newCall(
            Request.Builder()
                .url(server.url("/api/v1/finance/accounts/"))
                .build(),
        ).execute().use { return it.request.header("Authorization") }
    }

    @Test
    fun addsBearerOnlyForActiveOrigin() {
        assertEquals("Bearer secret", execute(origin()))
    }

    @Test
    fun neverSendsBearerToDifferentPortHostOrScheme() {
        assertNull(execute(origin(port = server.port + 1)))
        assertNull(execute(origin(host = "spendy.example.com")))
        assertNull(execute(origin(scheme = "https")))
        assertNull(execute(null))
        assertNull(execute(origin(), token = null))
    }

    @Test
    fun removesPreexistingAuthorizationWhenOriginDoesNotMatch() {
        val client = OkHttpClient.Builder()
            .addInterceptor(
                BearerAuthInterceptor(
                    activeOrigin = { origin(port = server.port + 1) },
                    token = { "secret" },
                ),
            )
            .build()
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        var header: String? = null
        client.newCall(
            Request.Builder()
                .url(server.url("/api/v1/health/"))
                .header("Authorization", "Bearer leaked")
                .build(),
        ).execute().use { header = it.request.header("Authorization") }
        assertNull(header)
    }

    @Test
    fun sameOriginComparesSchemeHostAndPort() {
        val url = server.url("/api/v1/health/")
        assertTrue(isSameOrigin(origin(), url))
        assertTrue(!isSameOrigin(origin(port = server.port + 1), url))
        assertTrue(!isSameOrigin(origin(scheme = "https"), url))
    }
}
