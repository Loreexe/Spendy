package com.loreexe.spendy.ui.update

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.loreexe.spendy.BuildConfig
import com.loreexe.spendy.data.SessionStore
import com.loreexe.spendy.data.update.AppRelease
import com.loreexe.spendy.data.update.UpdateChecker
import com.loreexe.spendy.data.update.UpdatePolicy
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class UpdateViewModel @Inject constructor(
    private val checker: UpdateChecker,
    private val sessionStore: SessionStore,
) : ViewModel() {
    private val _release = MutableStateFlow<AppRelease?>(null)
    val release: StateFlow<AppRelease?> = _release.asStateFlow()

    private var checked = false

    init {
        check()
    }

    /**
     * Controllo una volta per processo: l'avviso non deve bloccare l'avvio e
     * un errore di rete resta silenzioso.
     */
    fun check() {
        if (checked) return
        val hasProfile = sessionStore.token != null || sessionStore.localProfileCreated
        // Senza profilo non si marca il controllo: verrà ripetuto al primo
        // accesso (la schermata principale richiama check()).
        if (!hasProfile) return
        checked = true
        viewModelScope.launch {
            val latest = checker.latest().getOrNull() ?: return@launch
            if (
                UpdatePolicy.shouldPrompt(
                    currentVersion = BuildConfig.VERSION_NAME,
                    latestVersion = latest.version,
                    ignoredVersion = sessionStore.ignoredUpdateVersion,
                    hasProfile = hasProfile,
                )
            ) {
                _release.value = latest
            }
        }
    }

    /** «Ignora»: la stessa versione non viene riproposta ai prossimi avvii. */
    fun ignore() {
        _release.value?.let { sessionStore.ignoredUpdateVersion = it.version }
        _release.value = null
    }

    /** «Scarica»: chiude l'avviso per questa sessione, senza ignorarlo. */
    fun dismissForSession() {
        _release.value = null
    }
}
