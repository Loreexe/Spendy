package com.loreexe.spendy.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

enum class AppMode {
    SERVER,
    LOCAL,
}

/** Account server salvato sul dispositivo: più profili possono convivere. */
@Serializable
data class ServerProfile(
    val id: String,
    val origin: String,
    val serverName: String = "",
    val displayName: String = "",
    val addedAt: Long = 0L,
    /** Id dell'utente sul server (AND-DATA-07): identifica il profilo con origin + id. */
    val remoteUserId: Int? = null,
)

/** Evento di fine sessione da mostrare una sola volta (scadenza, revoca, logout forzato). */
data class SessionNotice(
    val id: Long,
    val message: String,
)

/** Errore esplicito di sessione non più valida (token revocato/scaduto o `user: null`). */
class SessionExpiredException(message: String) : Exception(message)

/**
 * Trova il profilo corrispondente a `origin + user.id`. Per i profili legacy
 * salvati prima di `remoteUserId` usa come fallback origin + displayName.
 */
internal fun findServerProfileIndex(
    profiles: List<ServerProfile>,
    origin: String,
    remoteUserId: Int?,
    displayName: String,
): Int {
    val validId = remoteUserId?.takeIf { it > 0 }
    if (validId != null) {
        val exact = profiles.indexOfFirst {
            it.origin == origin && it.remoteUserId == validId
        }
        if (exact >= 0) return exact
        // Migrazione trasparente del profilo legacy con lo stesso nome.
        return profiles.indexOfFirst {
            it.origin == origin && it.remoteUserId == null && it.displayName == displayName
        }
    }
    return profiles.indexOfFirst {
        it.origin == origin && it.remoteUserId == null && it.displayName == displayName
    }
}

class SessionStore(context: Context) {
    private val appContext = context.applicationContext
    private val plain = appContext.getSharedPreferences("spendy_settings", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    private val _sessionNotice = MutableStateFlow<SessionNotice?>(null)
    val sessionNotice: StateFlow<SessionNotice?> = _sessionNotice.asStateFlow()

    private val noticeSequence = AtomicLong(0)

    private val secure by lazy {
        val masterKey = MasterKey.Builder(appContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            appContext,
            "spendy_secure",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    init {
        migrateLegacySession()
    }

    /** Token del profilo attivo (un token per account, salvato in modo cifrato). */
    var token: String?
        get() = activeProfileId?.let { secure.getString(tokenKey(it), null) }
        set(value) {
            val id = activeProfileId ?: return
            secure.edit().apply {
                if (value == null) remove(tokenKey(id)) else putString(tokenKey(id), value)
            }.apply()
        }

    /** Profili server disponibili, nell'ordine di aggiunta. */
    fun profiles(): List<ServerProfile> = readProfiles()

    val activeProfile: ServerProfile?
        get() = activeProfileId?.let { id -> readProfiles().firstOrNull { it.id == id } }

    var activeProfileId: String?
        get() = plain.getString(KEY_ACTIVE_PROFILE, null)
        private set(value) = plain.edit().putString(KEY_ACTIVE_PROFILE, value).apply()

    var serverOrigin: String?
        get() = activeProfile?.origin
        set(value) {
            updateActiveProfile { profile -> if (value == null) profile else profile.copy(origin = value) }
        }

    var serverName: String?
        get() = activeProfile?.serverName
        set(value) {
            updateActiveProfile { profile -> if (value == null) profile else profile.copy(serverName = value) }
        }

    var userName: String?
        get() = activeProfile?.displayName
        set(value) {
            updateActiveProfile { profile -> if (value == null) profile else profile.copy(displayName = value) }
        }

    /** Ultimo server usato: serve a precompilare l'accesso dopo un'uscita. */
    var lastServerOrigin: String?
        get() = plain.getString(KEY_LAST_ORIGIN, null) ?: serverOrigin
        set(value) = plain.edit().putString(KEY_LAST_ORIGIN, value).apply()

    var localProfileCreated: Boolean
        get() = plain.getBoolean(KEY_LOCAL_PROFILE, false)
        set(value) = plain.edit().putBoolean(KEY_LOCAL_PROFILE, value).apply()

    var lastMode: AppMode?
        get() = plain.getString(KEY_LAST_MODE, null)?.let {
            runCatching { AppMode.valueOf(it) }.getOrNull()
        }
        set(value) = plain.edit().putString(KEY_LAST_MODE, value?.name).apply()

    /**
     * Salva (o aggiorna) l'account appena autenticato e lo rende attivo.
     * Lo stesso account è identificato da origin + user.id (AND-DATA-07), non dal
     * nome visualizzato: due utenti con lo stesso nome restano profili distinti.
     */
    fun saveServerSession(
        origin: String,
        name: String,
        displayName: String,
        token: String,
        remoteUserId: Int? = null,
    ) {
        val list = readProfiles().toMutableList()
        val validRemoteId = remoteUserId?.takeIf { it > 0 }
        val index = findServerProfileIndex(list, origin, validRemoteId, displayName)
        val profileId: String = if (index >= 0) {
            val existing = list[index]
            val updated = existing.copy(
                origin = origin,
                serverName = name,
                displayName = displayName,
                remoteUserId = validRemoteId ?: existing.remoteUserId,
            )
            list[index] = updated
            updated.id
        } else {
            val created = ServerProfile(
                id = UUID.randomUUID().toString(),
                origin = origin,
                serverName = name,
                displayName = displayName,
                addedAt = System.currentTimeMillis(),
                remoteUserId = validRemoteId,
            )
            list.add(created)
            created.id
        }
        writeProfiles(list)
        activeProfileId = profileId
        secure.edit().putString(tokenKey(profileId), token).apply()
        lastServerOrigin = origin
        lastMode = AppMode.SERVER
    }

    /**
     * Aggiorna identità del profilo attivo dopo `auth/me/` o la modifica profilo:
     * completa `remoteUserId` anche per i profili legacy e allinea il nome.
     */
    fun updateActiveIdentity(remoteUserId: Int? = null, displayName: String? = null) {
        val validRemoteId = remoteUserId?.takeIf { it > 0 }
        val cleanName = displayName?.takeIf { it.isNotBlank() }
        if (validRemoteId == null && cleanName == null) return
        updateActiveProfile { profile ->
            profile.copy(
                remoteUserId = validRemoteId ?: profile.remoteUserId,
                displayName = cleanName ?: profile.displayName,
            )
        }
    }

    /** Rende attivo un altro profilo già autenticato. */
    fun activateProfile(profileId: String): Boolean {
        val profile = readProfiles().firstOrNull { it.id == profileId } ?: return false
        activeProfileId = profile.id
        lastMode = AppMode.SERVER
        return true
    }

    /** Esce dal profilo attivo; restituisce true se resta almeno un altro account. */
    fun removeActiveProfile(): Boolean {
        val id = activeProfileId
        if (id == null) {
            clearServerSession()
            return readProfiles().isNotEmpty()
        }
        val remaining = readProfiles().filterNot { it.id == id }
        secure.edit().remove(tokenKey(id)).apply()
        writeProfiles(remaining)
        activeProfileId = remaining.firstOrNull()?.id
        lastMode = when {
            activeProfileId != null -> AppMode.SERVER
            localProfileCreated -> AppMode.LOCAL
            else -> null
        }
        return remaining.isNotEmpty()
    }

    /**
     * Chiude il profilo attivo (token non valido, dispositivo revocato o logout
     * forzato) e pubblica un avviso per la navigazione (AND-SYS-04).
     */
    fun endActiveProfileWithNotice(message: String): Boolean {
        val remaining = removeActiveProfile()
        _sessionNotice.value = SessionNotice(
            id = noticeSequence.incrementAndGet(),
            message = message,
        )
        return remaining
    }

    fun consumeSessionNotice() {
        _sessionNotice.value = null
    }

    fun clearServerSession() {
        activeProfileId?.let { secure.edit().remove(tokenKey(it)).apply() }
        activeProfileId = null
        if (lastMode == AppMode.SERVER) lastMode = null
    }

    var themeMode: String
        get() = plain.getString(KEY_THEME_MODE, "SYSTEM") ?: "SYSTEM"
        set(value) = plain.edit().putString(KEY_THEME_MODE, value).apply()

    var blockScreenshots: Boolean
        get() = plain.getBoolean(KEY_BLOCK_SCREENSHOTS, false)
        set(value) = plain.edit().putBoolean(KEY_BLOCK_SCREENSHOTS, value).apply()

    /** Versione di aggiornamento che l'utente ha scelto di ignorare. */
    var ignoredUpdateVersion: String?
        get() = plain.getString(KEY_IGNORED_UPDATE, null)
        set(value) = plain.edit().putString(KEY_IGNORED_UPDATE, value).apply()

    fun markLocalProfileCreated() {
        localProfileCreated = true
        lastMode = AppMode.LOCAL
    }

    private fun updateActiveProfile(transform: (ServerProfile) -> ServerProfile) {
        val id = activeProfileId ?: return
        val list = readProfiles().toMutableList()
        val index = list.indexOfFirst { it.id == id }
        if (index < 0) return
        list[index] = transform(list[index])
        writeProfiles(list)
    }

    private fun readProfiles(): List<ServerProfile> {
        val raw = plain.getString(KEY_PROFILES, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<ServerProfile>>(raw) }
            .getOrDefault(emptyList())
    }

    private fun writeProfiles(profiles: List<ServerProfile>) {
        plain.edit().putString(KEY_PROFILES, json.encodeToString(profiles)).apply()
    }

    /** Migra la sessione singola delle versioni precedenti a un profilo. */
    private fun migrateLegacySession() {
        if (plain.getString(KEY_PROFILES, null) != null) return
        val legacyToken = secure.getString(KEY_TOKEN, null)
        val legacyOrigin = plain.getString(KEY_ORIGIN, null)
        if (legacyToken == null || legacyOrigin.isNullOrBlank()) {
            plain.edit().putString(KEY_PROFILES, "[]").apply()
            return
        }
        val id = UUID.randomUUID().toString()
        val profile = ServerProfile(
            id = id,
            origin = legacyOrigin,
            serverName = plain.getString(KEY_SERVER_NAME, "") ?: "",
            displayName = plain.getString(KEY_USER_NAME, "") ?: "",
            addedAt = System.currentTimeMillis(),
        )
        writeProfiles(listOf(profile))
        secure.edit().putString(tokenKey(id), legacyToken).remove(KEY_TOKEN).apply()
        plain.edit()
            .putString(KEY_ACTIVE_PROFILE, id)
            .remove(KEY_ORIGIN)
            .remove(KEY_SERVER_NAME)
            .remove(KEY_USER_NAME)
            .apply()
        lastMode = AppMode.SERVER
    }

    companion object {
        private const val KEY_TOKEN = "token"
        private const val KEY_ORIGIN = "server_origin"
        private const val KEY_SERVER_NAME = "server_name"
        private const val KEY_USER_NAME = "user_name"
        private const val KEY_LOCAL_PROFILE = "local_profile_created"
        private const val KEY_LAST_MODE = "last_mode"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_BLOCK_SCREENSHOTS = "block_screenshots"
        private const val KEY_IGNORED_UPDATE = "ignored_update_version"
        private const val KEY_PROFILES = "server_profiles"
        private const val KEY_ACTIVE_PROFILE = "active_server_profile"
        private const val KEY_LAST_ORIGIN = "last_server_origin"

        private fun tokenKey(profileId: String) = "token_$profileId"
    }
}
