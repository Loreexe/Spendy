package com.loreexe.spendy.data.update

import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import com.loreexe.spendy.BuildConfig
import com.loreexe.spendy.data.remote.GithubApi
import com.loreexe.spendy.data.remote.SpendyJson
import com.loreexe.spendy.util.Versions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import java.util.concurrent.TimeUnit

/** Dati minimi della release usati dall'avviso in sovraimpressione. */
data class AppRelease(
    val version: String,
    val url: String,
    val notes: String,
)

/**
 * Legge l'ultima release pubblica da GitHub Releases.
 *
 * La chiamata è anonima e avviene una sola volta per avvio; gli errori
 * (offline, rate limit, tag non valido) sono silenziosi: un aggiornamento
 * mancante non deve disturbare l'uso dell'app.
 */
class UpdateChecker {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private val api: GithubApi by lazy {
        Retrofit.Builder()
            .baseUrl("https://api.github.com/")
            .client(client)
            .addConverterFactory(SpendyJson.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(GithubApi::class.java)
    }

    suspend fun latest(): Result<AppRelease> = withContext(Dispatchers.IO) {
        runCatching {
            val dto = api.latestRelease("Spendy/${BuildConfig.VERSION_NAME}")
            require(!dto.draft && !dto.prerelease) { "release non stabile" }
            val version = dto.tagName.removePrefix("v")
            require(Versions.parse(version) != null) { "tag non valido" }
            require(dto.htmlUrl.startsWith("https://github.com/")) { "url non valido" }
            AppRelease(
                version = version,
                url = dto.htmlUrl,
                notes = dto.body.orEmpty(),
            )
        }
    }
}
