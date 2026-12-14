package com.loreexe.spendy.data.remote

import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import com.loreexe.spendy.BuildConfig
import com.loreexe.spendy.data.SessionStore
import com.loreexe.spendy.util.apiBaseUrl
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import java.util.concurrent.TimeUnit

/**
 * Configurazione JSON condivisa da produzione e test: `coerceInputValues` tollera i `null`
 * espliciti inviati dal server su proprietà con default (es. `operations[].quantity`/`unit_price`)
 * invece di far fallire il parsing.
 */
val SpendyJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
}

/**
 * Confronto di origin su scheme, host e porta (AND-DATA-05): il token Bearer viene
 * inviato solo verso l'origin del profilo attivo.
 */
internal fun isSameOrigin(origin: String, url: HttpUrl): Boolean {
    val parsed = origin.toHttpUrlOrNull() ?: return false
    return parsed.scheme == url.scheme &&
        parsed.host == url.host &&
        parsed.port == url.port
}

/**
 * Intercettore autenticato: aggiunge `Authorization: Bearer` solo se la richiesta
 * è diretta all'origin del profilo attivo. Tutte le chiamate verso altri server
 * (verifica health, login, pairing, claim) non ricevono mai il token.
 */
internal class BearerAuthInterceptor(
    private val activeOrigin: () -> String?,
    private val token: () -> String?,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val builder = request.newBuilder().header("Accept", "application/json")
        val origin = activeOrigin()
        val currentToken = token()
        if (!origin.isNullOrBlank() &&
            !currentToken.isNullOrBlank() &&
            isSameOrigin(origin, request.url)
        ) {
            builder.header("Authorization", "Bearer $currentToken")
        } else {
            builder.removeHeader("Authorization")
        }
        return chain.proceed(builder.build())
    }
}

class ApiFactory(
    private val sessionStore: SessionStore,
) {
    private val json = SpendyJson

    private val authInterceptor = BearerAuthInterceptor(
        activeOrigin = { sessionStore.serverOrigin },
        token = { sessionStore.token },
    )

    private fun buildClient(interceptor: Interceptor?): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
        if (interceptor != null) {
            builder.addInterceptor(interceptor)
        } else {
            // Anche il client pubblico imposta Accept, senza mai allegare un token.
            builder.addInterceptor { chain ->
                val request = chain.request().newBuilder()
                    .header("Accept", "application/json")
                    .removeHeader("Authorization")
                    .build()
                chain.proceed(request)
            }
        }
        if (BuildConfig.DEBUG) {
            builder.addInterceptor(
                HttpLoggingInterceptor().apply {
                    level = HttpLoggingInterceptor.Level.BASIC
                },
            )
        }
        return builder.build()
    }

    private val client: OkHttpClient = buildClient(authInterceptor)
    private val publicClient: OkHttpClient = buildClient(null)

    private fun create(origin: String, httpClient: OkHttpClient): SpendyApi =
        Retrofit.Builder()
            .baseUrl(apiBaseUrl(origin))
            .client(httpClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(SpendyApi::class.java)

    /** Client autenticato: il token viene comunque limitato all'origin attivo. */
    fun create(origin: String): SpendyApi = create(origin, client)

    /** Client pubblico per health, login, pairing e claim: nessun token allegato. */
    fun createPublic(origin: String): SpendyApi = create(origin, publicClient)
}
