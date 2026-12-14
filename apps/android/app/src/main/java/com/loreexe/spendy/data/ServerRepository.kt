package com.loreexe.spendy.data

import com.loreexe.spendy.data.model.HealthDto
import com.loreexe.spendy.data.model.LoginResponse
import com.loreexe.spendy.data.remote.ApiFactory
import com.loreexe.spendy.util.httpCandidate
import com.loreexe.spendy.util.httpsCandidate
import com.loreexe.spendy.util.isPrivateHost
import com.loreexe.spendy.util.normalizeOrigin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URI

data class HealthCheckResult(
    val origin: String,
    val health: HealthDto,
    val usedHttp: Boolean,
)

/**
 * Esegue la revoca remota e garantisce sempre la pulizia locale, anche se la
 * rete fallisce (AND-SYS-01). Estratta per essere testabile senza Android.
 */
internal suspend fun performLogout(
    revokeRemote: suspend () -> Unit,
    clearLocal: () -> Unit,
) {
    try {
        try {
            revokeRemote()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            // La pulizia locale avviene comunque nel finally.
        }
    } finally {
        clearLocal()
    }
}

class ServerRepository(
    private val apiFactory: ApiFactory,
    private val sessionStore: SessionStore,
) {
    suspend fun checkHealth(rawOrigin: String): Result<HealthCheckResult> = withContext(Dispatchers.IO) {
        val origin = normalizeOrigin(rawOrigin)
            ?: return@withContext Result.failure(IllegalArgumentException("Indirizzo non valido."))
        val candidates = buildList {
            if (origin.startsWith("http://")) {
                add(httpsCandidate(origin))
            }
            add(origin)
            if (origin.startsWith("https://") && isPrivateHost(origin)) {
                add(httpCandidate(origin))
            }
        }.distinct()

        var lastError: Throwable? = null
        for (candidate in candidates) {
            try {
                // Client pubblico: la verifica non deve mai inviare il token attivo.
                val health = apiFactory.createPublic(candidate).health()
                if (health.service != "spendy") {
                    lastError = IllegalStateException("Il server non è Spendy.")
                    continue
                }
                return@withContext Result.success(
                    HealthCheckResult(
                        origin = candidate,
                        health = health,
                        usedHttp = candidate.startsWith("http://"),
                    ),
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                lastError = error
            }
        }
        Result.failure(lastError ?: IllegalStateException("Server non raggiungibile."))
    }

    suspend fun login(
        origin: String,
        identifier: String,
        password: String,
        deviceName: String,
    ): Result<LoginResponse> = withContext(Dispatchers.IO) {
        try {
            val response = apiFactory.createPublic(origin).login(
                com.loreexe.spendy.data.model.LoginRequest(
                    identifier = identifier,
                    password = password,
                    deviceName = deviceName,
                ),
            )
            val display = response.user.displayName.ifBlank {
                response.user.email ?: response.user.username ?: identifier
            }
            sessionStore.saveServerSession(
                origin = origin,
                name = URI(origin).host ?: origin,
                displayName = display,
                token = response.token,
                remoteUserId = response.user.id.takeIf { it > 0 },
            )
            Result.success(response)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            Result.failure(error)
        }
    }

    suspend fun logout() {
        withContext(Dispatchers.IO) {
            performLogout(
                revokeRemote = {
                    val origin = sessionStore.serverOrigin
                    if (origin != null && sessionStore.token != null) {
                        apiFactory.create(origin).logout()
                    }
                },
                clearLocal = { sessionStore.removeActiveProfile() },
            )
        }
    }

    /** Rende attivo un altro account già salvato sul dispositivo. */
    fun switchProfile(profileId: String): Boolean = sessionStore.activateProfile(profileId)
}
