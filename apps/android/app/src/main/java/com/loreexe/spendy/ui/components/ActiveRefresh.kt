package com.loreexe.spendy.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Esegue [onRefresh] quando la schermata diventa attiva (composizione/ritorno
 * da un'altra destinazione con ON_RESUME) e quando [active] passa a true
 * (tab selezionata nel pager). Al primo ingresso chiama una sola volta, senza
 * doppio caricamento all'avvio (AND-FIN-01).
 */
@Composable
fun RefreshWhenActive(active: Boolean = true, onRefresh: () -> Unit) {
    val currentActive by rememberUpdatedState(active)
    val currentOnRefresh by rememberUpdatedState(onRefresh)
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        // Se la composizione nasce già RESUMED non arriverà un ON_RESUME
        // iniziale: il primo caricamento lo fa LaunchedEffect(active).
        var skipFirstResume = !lifecycleOwner.lifecycle.currentState
            .isAtLeast(Lifecycle.State.RESUMED)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (skipFirstResume) {
                    skipFirstResume = false
                } else if (currentActive) {
                    currentOnRefresh()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(active) {
        if (active) currentOnRefresh()
    }
}
