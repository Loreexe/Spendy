package com.loreexe.spendy.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.GET
import retrofit2.http.Header

/** Ultima release pubblica di Spendy su GitHub (solo lettura, nessun token). */
@Serializable
data class GithubReleaseDto(
    @SerialName("tag_name") val tagName: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    val body: String? = null,
    @SerialName("published_at") val publishedAt: String? = null,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
)

interface GithubApi {
    @GET("repos/Loreexe/Spendy/releases/latest")
    suspend fun latestRelease(
        @Header("User-Agent") userAgent: String,
    ): GithubReleaseDto
}
