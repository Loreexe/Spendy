package com.loreexe.spendy.data

import com.loreexe.spendy.data.model.DeviceData
import com.loreexe.spendy.data.model.DeviceRenameRequest
import com.loreexe.spendy.data.model.PairingClaimDto
import com.loreexe.spendy.data.model.PairingClaimRequest
import com.loreexe.spendy.data.model.PairingCompleteDto
import com.loreexe.spendy.data.model.PairingCreateDto
import com.loreexe.spendy.data.model.PairingDto
import com.loreexe.spendy.data.model.PasswordChangeRequest
import com.loreexe.spendy.data.model.PasswordChangeResponse
import com.loreexe.spendy.data.model.ProfileUpdateRequest
import com.loreexe.spendy.data.model.UserDto
import com.loreexe.spendy.data.remote.ApiFactory
import com.loreexe.spendy.data.remote.SpendyApi
import com.loreexe.spendy.util.normalizeOrigin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import java.net.URI

internal const val SESSION_EXPIRED_MESSAGE =
    "La sessione è scaduta o il dispositivo è stato revocato. Accedi di nuovo."

private fun userDisplayName(user: UserDto, fallback: String): String =
    user.displayName.ifBlank { user.email ?: user.username ?: fallback }

class AccountRepository(
    private val apiFactory: ApiFactory,
    private val sessionStore: SessionStore,
) {
    private fun api(): SpendyApi {
        val origin = sessionStore.serverOrigin ?: error("Nessun server configurato.")
        return apiFactory.create(origin)
    }

    /** true se nel frattempo non è stato cambiato account o rifatto login. */
    private fun isStillActiveSession(profileId: String?, token: String?): Boolean =
        profileId != null &&
            sessionStore.activeProfileId == profileId &&
            sessionStore.token == token

    private fun expireSession(profileId: String?): Result<UserDto?> {
        if (sessionStore.activeProfileId == profileId && profileId != null) {
            sessionStore.endActiveProfileWithNotice(SESSION_EXPIRED_MESSAGE)
        }
        return Result.failure(SessionExpiredException(SESSION_EXPIRED_MESSAGE))
    }

    suspend fun me(): Result<UserDto?> = withContext(Dispatchers.IO) {
        val profileIdAtRequest = sessionStore.activeProfileId
        val tokenAtRequest = sessionStore.token
        val user = try {
            api().me().user
        } catch (error: HttpException) {
            if (error.code() == 401) {
                return@withContext if (isStillActiveSession(profileIdAtRequest, tokenAtRequest)) {
                    expireSession(profileIdAtRequest)
                } else {
                    Result.failure(SessionExpiredException(SESSION_EXPIRED_MESSAGE))
                }
            }
            return@withContext Result.failure(error)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            return@withContext Result.failure(error)
        }
        if (user == null) {
            return@withContext if (isStillActiveSession(profileIdAtRequest, tokenAtRequest)) {
                expireSession(profileIdAtRequest)
            } else {
                Result.failure(SessionExpiredException(SESSION_EXPIRED_MESSAGE))
            }
        }
        if (isStillActiveSession(profileIdAtRequest, tokenAtRequest)) {
            sessionStore.updateActiveIdentity(
                remoteUserId = user.id.takeIf { it > 0 },
                displayName = userDisplayName(user, sessionStore.userName.orEmpty()),
            )
        }
        Result.success(user)
    }

    suspend fun updateProfile(
        firstName: String,
        lastName: String,
        username: String,
        email: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val response = api().updateProfile(
                ProfileUpdateRequest(
                    email = email,
                    username = username,
                    firstName = firstName,
                    lastName = lastName,
                ),
            )
            response.user?.let { user ->
                sessionStore.updateActiveIdentity(
                    remoteUserId = user.id.takeIf { it > 0 },
                    displayName = userDisplayName(
                        user,
                        sessionStore.userName.orEmpty(),
                    ),
                )
            }
            Unit
        }
    }

    suspend fun changePassword(
        currentPassword: String,
        newPassword: String,
        revokeOtherDevices: Boolean,
    ): Result<PasswordChangeResponse> = withContext(Dispatchers.IO) {
        runCatching {
            api().changePassword(
                PasswordChangeRequest(currentPassword, newPassword, revokeOtherDevices),
            )
        }
    }

    suspend fun devices(): Result<List<DeviceData>> = withContext(Dispatchers.IO) {
        runCatching {
            api().devices().devices.map {
                DeviceData(
                    id = it.id,
                    name = it.name.ifBlank { "Dispositivo" },
                    platform = it.platform,
                    prefix = it.prefix,
                    createdAt = it.createdAt,
                    lastUsedAt = it.lastUsedAt,
                    isCurrent = it.isCurrent,
                )
            }
        }
    }

    suspend fun renameDevice(device: DeviceData, name: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                api().renameDevice(device.id, DeviceRenameRequest(name.trim()))
                Unit
            }
        }

    suspend fun revokeDevice(device: DeviceData): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching { api().revokeDevice(device.id); Unit }
    }

    suspend fun pairings(): Result<List<PairingDto>> = withContext(Dispatchers.IO) {
        runCatching { api().pairings().pairings }
    }

    suspend fun createPairing(): Result<PairingCreateDto> = withContext(Dispatchers.IO) {
        runCatching { api().createPairing() }
    }

    suspend fun approvePairing(pairing: PairingDto): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching { api().approvePairing(pairing.id); Unit }
    }

    suspend fun rejectPairing(pairing: PairingDto): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching { api().rejectPairing(pairing.id); Unit }
    }

    suspend fun claimPairing(
        serverUrl: String,
        code: String,
        deviceName: String,
    ): Result<PairingClaimDto> = withContext(Dispatchers.IO) {
        runCatching {
            val origin = normalizeOrigin(serverUrl) ?: error("Indirizzo del server non valido.")
            // Pairing pubblico: il token di un eventuale profilo attivo non va inviato.
            apiFactory.createPublic(origin).claimPairing(
                PairingClaimRequest(
                    code = code.trim(),
                    deviceName = deviceName.ifBlank { "Spendy Android" },
                ),
            )
        }
    }

    suspend fun pairingStatus(
        serverUrl: String,
        pairing: PairingDto,
        claimToken: String,
    ): Result<PairingDto> = withContext(Dispatchers.IO) {
        runCatching {
            val origin = normalizeOrigin(serverUrl) ?: error("Indirizzo del server non valido.")
            apiFactory.createPublic(origin).pairingStatus(pairing.id, claimToken)
        }
    }

    suspend fun completePairing(
        serverUrl: String,
        pairing: PairingDto,
        claimToken: String,
    ): Result<PairingCompleteDto> = withContext(Dispatchers.IO) {
        runCatching {
            val origin = normalizeOrigin(serverUrl) ?: error("Indirizzo del server non valido.")
            val response = apiFactory.createPublic(origin).completePairing(pairing.id, claimToken)
            val display = response.user?.let { userDisplayName(it, "Spendy") } ?: "Spendy"
            sessionStore.saveServerSession(
                origin = origin,
                name = URI(origin).host ?: origin,
                displayName = display,
                token = response.token,
                remoteUserId = response.user?.id?.takeIf { it > 0 },
            )
            response
        }
    }

    suspend fun healthVersion(origin: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val normalized = normalizeOrigin(origin) ?: error("Indirizzo non valido.")
            apiFactory.createPublic(normalized).health().version
        }
    }
}
