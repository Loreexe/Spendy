package com.loreexe.spendy.ui.data

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.loreexe.spendy.R
import com.loreexe.spendy.data.AppMode
import com.loreexe.spendy.data.FinanceRepository
import com.loreexe.spendy.data.MigrationManager
import com.loreexe.spendy.data.SessionStore
import com.loreexe.spendy.ui.components.SpendyInlineSkeleton
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import javax.inject.Inject

data class DataUiState(
    val loading: Boolean = false,
    val analysis: JsonObject? = null,
    val error: String? = null,
    val message: String? = null,
    val migrationMessage: String? = null,
    val migrating: Boolean = false,
    val serverMode: Boolean = false,
    /** Direzione in attesa di conferma esplicita (AND-SYS-05). */
    val pendingMigration: String? = null,
)

@HiltViewModel
class DataViewModel @Inject constructor(
    private val repository: FinanceRepository,
    private val migration: MigrationManager,
    sessionStore: SessionStore,
) : ViewModel() {
    private val _state = MutableStateFlow(
        DataUiState(serverMode = sessionStore.lastMode == AppMode.SERVER),
    )
    val state: StateFlow<DataUiState> = _state.asStateFlow()
    private var archiveBytes: ByteArray? = null
    private var csvAnalysis: JsonObject? = null

    suspend fun exportCsv(): Result<ByteArray> = repository.exportCsv()
    suspend fun exportArchive(): Result<ByteArray> = repository.exportArchive()

    fun analyzeCsv(bytes: ByteArray) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null, analysis = null) }
            withContext(Dispatchers.IO) { repository.analyzeCsv(bytes) }
                .onSuccess { obj ->
                    csvAnalysis = obj
                    archiveBytes = null
                    _state.update { it.copy(loading = false, analysis = obj) }
                }
                .onFailure { error -> _state.update { it.copy(loading = false, error = error.message) } }
        }
    }

    fun analyzeArchive(bytes: ByteArray) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null, analysis = null) }
            withContext(Dispatchers.IO) { repository.analyzeArchive(bytes) }
                .onSuccess { obj ->
                    archiveBytes = bytes
                    csvAnalysis = null
                    _state.update { it.copy(loading = false, analysis = obj) }
                }
                .onFailure { error -> _state.update { it.copy(loading = false, error = error.message) } }
        }
    }

    fun migrateToServer() {
        requestMigration(LOCAL_TO_SERVER)
    }

    fun migrateToLocal() {
        requestMigration(SERVER_TO_LOCAL)
    }

    fun requestMigration(direction: String) {
        if (direction != LOCAL_TO_SERVER && direction != SERVER_TO_LOCAL) return
        if (_state.value.migrating || _state.value.pendingMigration != null) return
        _state.update { it.copy(pendingMigration = direction, error = null) }
    }

    fun cancelMigration() {
        if (_state.value.migrating) return
        _state.update { it.copy(pendingMigration = null) }
    }

    fun confirmMigration() {
        val direction = _state.value.pendingMigration ?: return
        if (_state.value.migrating) return
        _state.update {
            it.copy(
                pendingMigration = null,
                migrating = true,
                error = null,
                migrationMessage = null,
            )
        }
        viewModelScope.launch {
            val result = if (direction == LOCAL_TO_SERVER) {
                migration.localToServer()
            } else {
                migration.serverToLocal()
            }
            result
                .onSuccess { text ->
                    _state.update { it.copy(migrating = false, migrationMessage = text) }
                }
                .onFailure { error ->
                    _state.update { it.copy(migrating = false, error = error.message) }
                }
        }
    }

    /** Mostra un errore I/O o di esportazione/importazione non silenzioso (AND-SYS-11). */
    fun reportError(message: String) {
        _state.update { it.copy(loading = false, error = message) }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    companion object {
        const val LOCAL_TO_SERVER = "local_to_server"
        const val SERVER_TO_LOCAL = "server_to_local"
    }

    fun confirm() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val result = withContext(Dispatchers.IO) {
                if (archiveBytes != null) {
                    repository.confirmArchive(archiveBytes!!)
                } else {
                    csvAnalysis?.let { repository.confirmCsv(it) }
                        ?: Result.failure(IllegalStateException("Nessuna analisi da confermare."))
                }
            }
            result
                .onSuccess { obj ->
                    _state.update {
                        it.copy(
                            loading = false,
                            analysis = null,
                            message = Json { prettyPrint = true }.encodeToString(
                                JsonObject.serializer(),
                                obj,
                            ),
                        )
                    }
                    archiveBytes = null
                    csvAnalysis = null
                }
                .onFailure { error -> _state.update { it.copy(loading = false, error = error.message) } }
        }
    }
}

@Composable
fun DataScreen(
    onBack: () -> Unit,
    viewModel: DataViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val createCsv = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri: Uri? ->
        if (uri != null) scope.launch {
            viewModel.clearError()
            val result = withContext(Dispatchers.IO) {
                try {
                    val bytes = viewModel.exportCsv().getOrThrow()
                    val stream = context.contentResolver.openOutputStream(uri)
                        ?: error("Impossibile aprire il file di destinazione.")
                    stream.use { it.write(bytes) }
                    Result.success(Unit)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Result.failure<Unit>(error)
                }
            }
            result.onFailure { error ->
                viewModel.reportError(
                    "Esportazione CSV non riuscita: ${error.message ?: "errore di scrittura."}",
                )
            }
        }
    }
    val createZip = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri: Uri? ->
        if (uri != null) scope.launch {
            viewModel.clearError()
            val result = withContext(Dispatchers.IO) {
                try {
                    val bytes = viewModel.exportArchive().getOrThrow()
                    val stream = context.contentResolver.openOutputStream(uri)
                        ?: error("Impossibile aprire il file di destinazione.")
                    stream.use { it.write(bytes) }
                    Result.success(Unit)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Result.failure<Unit>(error)
                }
            }
            result.onFailure { error ->
                viewModel.reportError(
                    "Esportazione archivio non riuscita: ${error.message ?: "errore di scrittura."}",
                )
            }
        }
    }
    val openCsv = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) scope.launch {
            viewModel.clearError()
            val read = withContext(Dispatchers.IO) {
                try {
                    val stream = context.contentResolver.openInputStream(uri)
                        ?: error("Impossibile aprire il file selezionato.")
                    val bytes = stream.use { it.readBytes() }
                    Result.success(bytes)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Result.failure<ByteArray>(error)
                }
            }
            read.onSuccess { bytes -> viewModel.analyzeCsv(bytes) }
                .onFailure { error ->
                    viewModel.reportError(
                        "Lettura CSV non riuscita: ${error.message ?: "errore di lettura."}",
                    )
                }
        }
    }
    val openZip = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) scope.launch {
            viewModel.clearError()
            val read = withContext(Dispatchers.IO) {
                try {
                    val stream = context.contentResolver.openInputStream(uri)
                        ?: error("Impossibile aprire il file selezionato.")
                    val bytes = stream.use { it.readBytes() }
                    Result.success(bytes)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Result.failure<ByteArray>(error)
                }
            }
            read.onSuccess { bytes -> viewModel.analyzeArchive(bytes) }
                .onFailure { error ->
                    viewModel.reportError(
                        "Lettura archivio non riuscita: ${error.message ?: "errore di lettura."}",
                    )
                }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        TextButton(onClick = onBack) { Text("Indietro") }
        Text(stringResource(R.string.data_title), style = MaterialTheme.typography.headlineMedium)
        Button(
            onClick = { createCsv.launch("spendy-movimenti.csv") },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.export_csv)) }
        Button(
            onClick = { createZip.launch("spendy-archivio.zip") },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.export_archive)) }
        Button(
            onClick = { openCsv.launch(arrayOf("text/*", "text/csv", "application/csv")) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.import_csv)) }
        Button(
            onClick = { openZip.launch(arrayOf("application/zip", "application/octet-stream")) },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.import_archive)) }

        if (state.loading) SpendyInlineSkeleton(rows = 2)
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        state.analysis?.let {
            Text("Anteprima", style = MaterialTheme.typography.titleMedium)
            Text(
                Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), it),
                style = MaterialTheme.typography.bodySmall,
            )
            Button(onClick = viewModel::confirm) { Text("Conferma import") }
        }
        state.message?.let {
            Text("Import completato", style = MaterialTheme.typography.titleMedium)
            Text(it, style = MaterialTheme.typography.bodySmall)
        }
        Text(
            "Import/export, cestino e archivio funzionano sia in modalità server sia " +
                "nell'archivio locale. L'archivio locale usa un formato proprio; il " +
                "formato ZIP del server resta valido per il server.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.serverMode) {
            Text("Migrazione", style = MaterialTheme.typography.titleMedium)
            Text(
                "La copia sostituisce la destinazione e richiede un destinazione vuota " +
                    "quando si copia verso il server.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = viewModel::migrateToServer,
                enabled = !state.migrating && state.pendingMigration == null,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Copia archivio locale → server") }
            Button(
                onClick = viewModel::migrateToLocal,
                enabled = !state.migrating && state.pendingMigration == null,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Copia server → archivio locale") }
        } else {
            Text(
                "Per migrare i dati accedi prima a un server: la copia è disponibile " +
                    "in modalità server.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.migrating) SpendyInlineSkeleton(rows = 1)
        state.migrationMessage?.let { text ->
            Text("Migrazione", style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodySmall)
        }
    }

    state.pendingMigration?.let { direction ->
        val localToServer = direction == DataViewModel.LOCAL_TO_SERVER
        AlertDialog(
            onDismissRequest = { if (!state.migrating) viewModel.cancelMigration() },
            title = {
                Text(
                    if (localToServer) {
                        "Copia archivio locale → server"
                    } else {
                        "Copia server → archivio locale"
                    },
                )
            },
            text = {
                Text(
                    if (localToServer) {
                        "Origine: Archivio locale\n" +
                            "Destinazione: Server\n\n" +
                            "La copia ricrea conti, categorie, tag, salvadanai, movimenti, " +
                            "investimenti e automazioni sul server. Il server deve essere vuoto; " +
                            "in caso contrario la copia viene rifiutata. Perdita dati: nessuna " +
                            "sull'archivio locale, che non viene cancellato né modificato."
                    } else {
                        "Origine: Server\n" +
                            "Destinazione: Archivio locale\n\n" +
                            "Perdita dati: i dati attuali dell'archivio locale (conti, categorie, " +
                            "tag, salvadanai, movimenti, investimenti e automazioni) verranno " +
                            "cancellati e sostituiti definitivamente con i dati del server. " +
                            "L'operazione non è reversibile senza un backup."
                    },
                )
            },
            confirmButton = {
                Button(
                    onClick = viewModel::confirmMigration,
                    enabled = !state.migrating && state.pendingMigration != null,
                ) {
                    Text(if (state.migrating) "Copia in corso…" else "Conferma copia")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = viewModel::cancelMigration,
                    enabled = !state.migrating,
                ) { Text("Annulla") }
            },
        )
    }
}
