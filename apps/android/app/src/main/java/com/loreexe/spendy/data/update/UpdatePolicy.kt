package com.loreexe.spendy.data.update

import com.loreexe.spendy.util.Versions

/** Regola pura che decide se mostrare l'avviso di aggiornamento. */
object UpdatePolicy {
    fun shouldPrompt(
        currentVersion: String,
        latestVersion: String,
        ignoredVersion: String?,
        hasProfile: Boolean,
    ): Boolean {
        if (!hasProfile) return false
        if (ignoredVersion == latestVersion) return false
        return Versions.isNewer(currentVersion, latestVersion)
    }
}
