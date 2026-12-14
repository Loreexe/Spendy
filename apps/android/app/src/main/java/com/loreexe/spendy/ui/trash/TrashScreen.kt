package com.loreexe.spendy.ui.trash

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.loreexe.spendy.R
import com.loreexe.spendy.data.FinanceRepository
import com.loreexe.spendy.data.model.TrashItemData
import com.loreexe.spendy.ui.components.EmptyState
import com.loreexe.spendy.ui.components.OverflowMenu
import com.loreexe.spendy.ui.components.SpendyListSkeleton
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class TrashUiState(
    val loading: Boolean = true,
    val items: List<TrashItemData> = emptyList(),
    val loadError: String? = null,
    val actionError: String? = null,
    val working: Boolean = false,
)

@HiltViewModel
class TrashViewModel @Inject constructor(
    private val repository: FinanceRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(TrashUiState())
    val state: StateFlow<TrashUiState> = _state.asStateFlow()

    init { load() }

    fun load() = load(silent = false)

    private fun load(silent: Boolean) {
        viewModelScope.launch {
            if (!silent) {
                _state.update { it.copy(loading = true, loadError = null) }
            }
            repository.trash()
                .onSuccess { items ->
                    _state.update {
                        it.copy(
                            loading = false,
                            items = items,
                            loadError = null,
                        )
                    }
                }
                .onFailure { error ->
                    _state.update {
                        if (it.items.isEmpty()) {
                            it.copy(
                                loading = false,
                                loadError = error.message ?: "Errore nel caricamento.",
                            )
                        } else {
                            it.copy(
                                loading = false,
                                actionError = error.message ?: "Errore nel caricamento.",
                            )
                        }
                    }
                }
        }
    }

    fun restore(item: TrashItemData) = mutate("Ripristino non riuscito.") {
        repository.restoreTrash(item)
    }

    fun purge(item: TrashItemData) = mutate("Eliminazione non riuscita.") {
        repository.purgeTrash(item)
    }

    fun empty() = mutate("Svuotamento non riuscito.") {
        repository.emptyTrash()
    }

    private fun mutate(fallback: String, action: suspend () -> Result<Unit>) {
        if (_state.value.working) return
        viewModelScope.launch {
            _state.update { it.copy(working = true, actionError = null) }
            action()
                .onFailure { error ->
                    _state.update {
                        it.copy(
                            working = false,
                            actionError = error.message ?: fallback,
                        )
                    }
                }
                .onSuccess {
                    repository.trash()
                        .onSuccess { items ->
                            _state.update {
                                it.copy(
                                    working = false,
                                    loading = false,
                                    items = items,
                                    loadError = null,
                                    actionError = null,
                                )
                            }
                        }
                        .onFailure { error ->
                            _state.update {
                                it.copy(
                                    working = false,
                                    actionError = error.message
                                        ?: "Operazione eseguita, ma impossibile aggiornare il cestino.",
                                )
                            }
                        }
                }
        }
    }
}

private fun trashKey(item: TrashItemData): String =
    "${item.type}-${item.uuid.ifBlank { item.id.toString() }}"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen(
    onBack: () -> Unit,
    viewModel: TrashViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirmEmpty by rememberSaveable { mutableStateOf(false) }
    var purgeKey by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(state.working, state.items, purgeKey) {
        if (!state.working && purgeKey != null &&
            state.items.none { trashKey(it) == purgeKey }
        ) {
            purgeKey = null
        }
    }
    LaunchedEffect(state.working, state.items, confirmEmpty) {
        if (confirmEmpty && !state.working && state.items.isEmpty()) {
            confirmEmpty = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.trash_title)) },
                navigationIcon = { TextButton(onClick = onBack) { Text("Indietro") } },
                actions = {
                    TextButton(
                        onClick = { confirmEmpty = true },
                        enabled = !state.working && !state.loading && state.items.isNotEmpty(),
                    ) { Text("Svuota") }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (state.working) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            state.actionError?.let { error ->
                Text(
                    text = error,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            when {
                state.loading -> SpendyListSkeleton(
                    modifier = Modifier.fillMaxSize(),
                    rows = 4,
                )
                state.loadError != null -> Column(Modifier.padding(24.dp)) {
                    Text(
                        state.loadError.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                    )
                    TextButton(onClick = viewModel::load) { Text(stringResource(R.string.retry)) }
                }
                state.items.isEmpty() -> EmptyState(
                    illustration = R.drawable.ill_empty_trash,
                    title = stringResource(R.string.empty_trash_title),
                    description = stringResource(R.string.empty_trash_body),
                    modifier = Modifier.fillMaxSize(),
                )
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.items, key = ::trashKey) { item ->
                        val key = trashKey(item)
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(item.label, fontWeight = FontWeight.Medium)
                                    Text(
                                        "${item.type} · ${item.deletedAt ?: ""}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(
                                    onClick = { viewModel.restore(item) },
                                    enabled = !state.working,
                                ) {
                                    Icon(
                                        painterResource(R.drawable.ic_lucide_rotate_ccw),
                                        contentDescription = "Ripristina",
                                    )
                                }
                                OverflowMenu(
                                    onDelete = if (state.working) null else {
                                        { purgeKey = key }
                                    },
                                    deleteLabel = "Elimina definitivamente",
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmEmpty) {
        val count = state.items.size
        AlertDialog(
            onDismissRequest = { if (!state.working) confirmEmpty = false },
            title = { Text("Svuotare il cestino?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Verranno eliminati definitivamente $count " +
                            (if (count == 1) "elemento" else "elementi") +
                            ". L'operazione non è reversibile.",
                    )
                    state.actionError?.let { error ->
                        Text(
                            error,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.empty() },
                    enabled = !state.working && count > 0,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text(if (state.working) "Attendi…" else "Svuota cestino")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmEmpty = false },
                    enabled = !state.working,
                ) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    val purgeItem = purgeKey?.let { key -> state.items.firstOrNull { trashKey(it) == key } }
    if (purgeItem != null) {
        AlertDialog(
            onDismissRequest = { if (!state.working) purgeKey = null },
            title = { Text("Eliminare definitivamente?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "«${purgeItem.label}» verrà eliminato definitivamente. " +
                            "L'operazione non è reversibile.",
                    )
                    state.actionError?.let { error ->
                        Text(
                            error,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.purge(purgeItem) },
                    enabled = !state.working,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text(if (state.working) "Attendi…" else "Elimina definitivamente")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { purgeKey = null },
                    enabled = !state.working,
                ) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}
