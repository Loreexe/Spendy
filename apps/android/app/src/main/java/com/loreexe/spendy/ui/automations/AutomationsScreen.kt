package com.loreexe.spendy.ui.automations

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.loreexe.spendy.R
import com.loreexe.spendy.data.FinanceRepository
import com.loreexe.spendy.ui.components.OverflowMenu
import com.loreexe.spendy.data.model.AccountData
import com.loreexe.spendy.data.model.AutomationData
import com.loreexe.spendy.data.model.ExecutionData
import com.loreexe.spendy.data.model.NewAutomation
import com.loreexe.spendy.data.model.NotificationData
import com.loreexe.spendy.data.model.SavingsData
import com.loreexe.spendy.ui.movements.Selector
import com.loreexe.spendy.util.formatCents
import com.loreexe.spendy.util.parseMoneyToCents
import com.loreexe.spendy.ui.components.EmptyState
import com.loreexe.spendy.ui.components.LocalBottomBarInset
import com.loreexe.spendy.ui.components.RefreshWhenActive
import com.loreexe.spendy.ui.components.SpendyListSkeleton
import com.loreexe.spendy.ui.util.FormParsers
import com.loreexe.spendy.ui.util.LatestRequestGate
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject
import androidx.compose.ui.res.painterResource

data class AutomationsUiState(
    val loading: Boolean = true,
    val automations: List<AutomationData> = emptyList(),
    val accounts: List<AccountData> = emptyList(),
    val savings: List<SavingsData> = emptyList(),
    val executions: List<ExecutionData> = emptyList(),
    val notifications: List<NotificationData> = emptyList(),
    val loadError: String? = null,
    val actionError: String? = null,
    val saving: Boolean = false,
    val dialog: String? = null,
    val editing: AutomationData? = null,
)

@HiltViewModel
class AutomationsViewModel @Inject constructor(
    private val repository: FinanceRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(AutomationsUiState())
    val state: StateFlow<AutomationsUiState> = _state.asStateFlow()

    private var loadJob: Job? = null
    private val gate = LatestRequestGate()

    /** Ricarica quando la tab/schermata torna attiva (AND-FIN-01). */
    fun onActive() {
        if (loadJob?.isActive == true) return
        loadInternal(showLoading = _state.value.automations.isEmpty() && _state.value.accounts.isEmpty())
    }

    fun load() {
        loadInternal(showLoading = true)
    }

    private fun loadInternal(showLoading: Boolean) {
        loadJob?.cancel()
        val request = gate.begin()
        loadJob = viewModelScope.launch {
            if (showLoading) {
                _state.update { it.copy(loading = true, loadError = null) }
            } else {
                _state.update { it.copy(loadError = null) }
            }
            coroutineScope {
                val automations = async { repository.automations() }
                val accounts = async { repository.accounts() }
                val savings = async { repository.savings() }
                val executions = async { repository.automationExecutions() }
                val notifications = async { repository.notifications() }
                val accountsResult = accounts.await()
                val savingsResult = savings.await()
                val executionsResult = executions.await()
                val notificationsResult = notifications.await()
                val automationsResult = automations.await()
                if (!gate.isCurrent(request)) return@coroutineScope
                val failures = mutableListOf<String>()
                accountsResult.onSuccess { list ->
                    if (gate.isCurrent(request)) _state.update { it.copy(accounts = list) }
                }.onFailure {
                    failures += it.message ?: "Errore nel caricamento dei conti."
                }
                savingsResult.onSuccess { list ->
                    if (gate.isCurrent(request)) _state.update { it.copy(savings = list) }
                }.onFailure {
                    failures += it.message ?: "Errore nel caricamento dei salvadanai."
                }
                executionsResult.onSuccess { list ->
                    if (gate.isCurrent(request)) _state.update { it.copy(executions = list) }
                }.onFailure {
                    failures += it.message ?: "Errore nel caricamento delle esecuzioni."
                }
                notificationsResult.onSuccess { list ->
                    if (gate.isCurrent(request)) _state.update { it.copy(notifications = list) }
                }.onFailure {
                    failures += it.message ?: "Errore nel caricamento delle notifiche."
                }
                automationsResult.onSuccess { list ->
                    if (!gate.isCurrent(request)) return@onSuccess
                    _state.update {
                        it.copy(
                            loading = false,
                            automations = list,
                            loadError = null,
                            actionError = failures.firstOrNull() ?: it.actionError,
                        )
                    }
                }.onFailure { error ->
                    if (!gate.isCurrent(request)) return@onFailure
                    val message = error.message ?: "Errore nel caricamento."
                    _state.update {
                        if (it.automations.isEmpty()) {
                            it.copy(loading = false, loadError = message)
                        } else {
                            it.copy(loading = false, actionError = message)
                        }
                    }
                }
                if (gate.isCurrent(request)) {
                    _state.update { it.copy(loading = false) }
                }
            }
        }
    }

    fun openCreate() = _state.update {
        it.copy(dialog = "create", editing = null, actionError = null)
    }
    fun openEdit(automation: AutomationData) = _state.update {
        it.copy(dialog = "edit", editing = automation, actionError = null)
    }
    fun close() {
        if (_state.value.saving) return
        _state.update { it.copy(dialog = null, editing = null, actionError = null) }
    }

    fun save(automation: NewAutomation) {
        if (_state.value.saving) return
        viewModelScope.launch {
            _state.update { it.copy(saving = true, actionError = null) }
            val editing = _state.value.editing
            (if (editing == null) repository.createAutomation(automation)
            else repository.updateAutomation(editing, automation))
                .onSuccess {
                    _state.update {
                        it.copy(
                            saving = false,
                            dialog = null,
                            editing = null,
                            actionError = null,
                        )
                    }
                    loadInternal(showLoading = false)
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(
                            saving = false,
                            actionError = error.message ?: "Errore nel salvataggio.",
                        )
                    }
                }
        }
    }

    fun delete(automation: AutomationData) {
        viewModelScope.launch {
            _state.update { it.copy(actionError = null) }
            repository.deleteAutomation(automation)
                .onSuccess { loadInternal(showLoading = false) }
                .onFailure { error ->
                    _state.update {
                        it.copy(actionError = error.message ?: "Errore nell'eliminazione.")
                    }
                }
        }
    }

    fun run(automation: AutomationData) {
        viewModelScope.launch {
            _state.update { it.copy(actionError = null) }
            repository.runAutomation(automation)
                .onSuccess { loadInternal(showLoading = false) }
                .onFailure { error ->
                    _state.update {
                        it.copy(actionError = error.message ?: "Esecuzione non riuscita.")
                    }
                }
        }
    }

    fun runAll() {
        viewModelScope.launch {
            _state.update { it.copy(actionError = null) }
            repository.runAllAutomations()
                .onSuccess { loadInternal(showLoading = false) }
                .onFailure { error ->
                    _state.update {
                        it.copy(actionError = error.message ?: "Esecuzione non riuscita.")
                    }
                }
        }
    }

    fun togglePause(automation: AutomationData) {
        val updated = NewAutomation(
            kind = automation.kind,
            savingsUuid = automation.savingsUuid,
            sourceAccountUuid = automation.sourceAccountUuid ?: "",
            amountCents = automation.amountCents,
            description = automation.description,
            intervalCount = automation.intervalCount,
            intervalUnit = automation.intervalUnit,
            anchorDay = automation.anchorDay,
            advanceNoticeDays = automation.advanceNoticeDays,
            nextRunOn = automation.nextRunOn,
            status = if (automation.status == "active") "paused" else "active",
        )
        viewModelScope.launch {
            _state.update { it.copy(actionError = null) }
            repository.updateAutomation(automation, updated)
                .onSuccess { loadInternal(showLoading = false) }
                .onFailure { error ->
                    _state.update {
                        it.copy(actionError = error.message ?: "Modifica non riuscita.")
                    }
                }
        }
    }

    fun readAllNotifications() {
        viewModelScope.launch {
            repository.readNotifications().onSuccess { loadInternal(showLoading = false) }
                .onFailure { error ->
                    _state.update {
                        it.copy(actionError = error.message ?: "Operazione non riuscita.")
                    }
                }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutomationsScreen(
    modifier: Modifier = Modifier,
    showTopBar: Boolean = true,
    active: Boolean = true,
    viewModel: AutomationsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    RefreshWhenActive(active = active) { viewModel.onActive() }
    val bottomInset = LocalBottomBarInset.current
    Scaffold(
        modifier = modifier,
        contentWindowInsets = if (showTopBar) {
            ScaffoldDefaults.contentWindowInsets
        } else {
            WindowInsets(0, 0, 0, 0)
        },
        topBar = {
            if (showTopBar) {
                TopAppBar(
                    title = { Text(stringResource(R.string.automations_title)) },
                    actions = {
                        TextButton(onClick = viewModel::runAll) { Text("Esegui tutte") }
                    },
                )
            }
        },
        floatingActionButton = {
            Box(modifier = Modifier.padding(bottom = bottomInset)) {
                FloatingActionButton(onClick = viewModel::openCreate) {
                    Icon(
                        painterResource(R.drawable.ic_lucide_plus),
                        contentDescription = stringResource(R.string.automations_add),
                    )
                }
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (!showTopBar) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 8.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.automations_title),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = viewModel::runAll) { Text("Esegui tutte") }
                }
            }
            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
        when {
            state.loading -> SpendyListSkeleton(
                modifier = Modifier.fillMaxSize(),
                rows = 3,
            )
            state.loadError != null && state.automations.isEmpty() -> Column(Modifier.padding(24.dp)) {
                Text(state.loadError.orEmpty(), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = viewModel::load) { Text(stringResource(R.string.retry)) }
            }
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 16.dp,
                    top = 16.dp,
                    end = 16.dp,
                    bottom = 16.dp + bottomInset,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                state.actionError?.let { error ->
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = error,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            if (state.loadError != null || state.automations.isNotEmpty()) {
                                TextButton(onClick = viewModel::load) {
                                    Text(stringResource(R.string.retry))
                                }
                            }
                        }
                    }
                }
                if (state.automations.isEmpty()) {
                    item {
                        EmptyState(
                            illustration = R.drawable.ill_empty_automations,
                            title = stringResource(R.string.empty_automations_title),
                            description = stringResource(R.string.empty_automations_body),
                            actionLabel = stringResource(R.string.automations_add),
                            onAction = viewModel::openCreate,
                        )
                    }
                }
                items(state.automations, key = { it.uuid }) { automation ->
                    AutomationCard(
                        automation = automation,
                        onEdit = { viewModel.openEdit(automation) },
                        onRun = { viewModel.run(automation) },
                        onPause = { viewModel.togglePause(automation) },
                        onDelete = { viewModel.delete(automation) },
                    )
                }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.notifications_title),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = viewModel::readAllNotifications) { Text("Segna lette") }
                    }
                }
                if (state.notifications.isEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.notifications_empty),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(state.notifications, key = { "n-${it.uuid}-${it.id}" }) { notification ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(notification.message)
                            Text(
                                notification.createdAt,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                item {
                    Text(
                        "Ultime esecuzioni",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                items(state.executions.take(12), key = { "e-${it.uuid}-${it.id}" }) { execution ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text("${execution.automationName} · ${execution.scheduledDate}")
                            Text(
                                "${execution.statusLabel}: ${execution.failureMessage}".ifBlank { execution.statusLabel },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

            }
        }

        if (state.dialog == "create" || state.dialog == "edit") {
            AutomationDialog(
                automation = state.editing,
                accounts = state.accounts,
                savings = state.savings,
                saving = state.saving,
                error = state.actionError,
                onDismiss = viewModel::close,
                onSave = viewModel::save,
            )
        }
    }
}

@Composable
private fun AutomationCard(
    automation: AutomationData,
    onEdit: () -> Unit,
    onRun: () -> Unit,
    onPause: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        onClick = onEdit,
        modifier = Modifier.fillMaxWidth(),
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
        ),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        automation.description.ifBlank {
                            if (automation.kind == "transfer") "Versamento" else "Spesa ricorrente"
                        },
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "${formatCents(automation.amountCents)} · ${automation.intervalLabel} · ${automation.status}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Prossima: ${automation.nextRunOn}" +
                            if (automation.pendingCount > 0) " · ${automation.pendingCount} in attesa" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OverflowMenu(onDelete = onDelete, onEdit = onEdit)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onRun) { Text("Esegui") }
                TextButton(onClick = onPause) {
                    Text(if (automation.status == "active") "Pausa" else "Attiva")
                }
            }
        }
    }
}

@Composable
private fun AutomationDialog(
    automation: AutomationData?,
    accounts: List<AccountData>,
    savings: List<SavingsData>,
    saving: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSave: (NewAutomation) -> Unit,
) {
    val activeAccounts = remember(accounts) { FormParsers.activeAccounts(accounts) }
    val formKey = automation?.uuid ?: "new"
    var kind by rememberSaveable(formKey) { mutableStateOf(automation?.kind ?: "expense") }
    val effectiveKind = automation?.kind ?: kind
    var source by rememberSaveable(formKey) {
        mutableStateOf(
            automation?.sourceAccountUuid
                ?.takeIf { uuid -> activeAccounts.any { it.uuid == uuid } }
                ?: activeAccounts.firstOrNull()?.uuid.orEmpty(),
        )
    }
    var savingsUuid by rememberSaveable(formKey) {
        mutableStateOf(
            automation?.savingsUuid
                ?.takeIf { uuid -> savings.any { it.uuid == uuid } }
                ?: savings.firstOrNull()?.uuid.orEmpty(),
        )
    }
    var amount by rememberSaveable(formKey) {
        mutableStateOf(
            automation?.let { FormParsers.formatMoneyInput(it.amountCents) } ?: "",
        )
    }
    var description by rememberSaveable(formKey) {
        mutableStateOf(automation?.description ?: "")
    }
    var intervalCount by rememberSaveable(formKey) {
        mutableStateOf(automation?.intervalCount?.toString() ?: "1")
    }
    var intervalUnit by rememberSaveable(formKey) {
        mutableStateOf(automation?.intervalUnit ?: "month")
    }
    var nextRunOn by rememberSaveable(formKey) {
        mutableStateOf(automation?.nextRunOn ?: LocalDate.now().toString())
    }
    var advance by rememberSaveable(formKey) {
        mutableStateOf(automation?.advanceNoticeDays?.toString() ?: "3")
    }
    LaunchedEffect(activeAccounts) {
        if (activeAccounts.none { it.uuid == source }) {
            source = activeAccounts.firstOrNull()?.uuid.orEmpty()
        }
    }
    LaunchedEffect(savings) {
        if (effectiveKind == "transfer" && savings.none { it.uuid == savingsUuid }) {
            savingsUuid = savings.firstOrNull()?.uuid.orEmpty()
        }
    }
    val input = AutomationFormPolicy.Input(
        kind = effectiveKind,
        sourceAccountUuid = source,
        activeAccountUuids = activeAccounts.map { it.uuid }.toSet(),
        savingsUuid = savingsUuid,
        savingsUuids = savings.map { it.uuid }.toSet(),
        amount = amount,
        intervalCount = intervalCount,
        intervalUnit = intervalUnit,
        nextRunOn = nextRunOn,
        advanceDays = advance,
        description = description,
        editingAnchorDay = automation?.anchorDay,
        status = automation?.status ?: "active",
    )
    val validationError = AutomationFormPolicy.validate(input)
    val showValidation = validationError != null && (
        (amount.isNotBlank() && FormParsers.parsePositiveMoneyCents(amount) == null) ||
            FormParsers.parsePositiveInt(intervalCount) == null ||
            FormParsers.parseNonNegativeInt(advance) == null ||
            !FormParsers.isValidIsoDate(nextRunOn) ||
            source.isBlank() ||
            (effectiveKind == "transfer" && savingsUuid.isBlank())
        )

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = {
            Text(
                if (automation == null) stringResource(R.string.automations_add)
                else stringResource(R.string.automations_title),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (automation == null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = {
                                kind = "expense"
                                savingsUuid = ""
                            },
                            enabled = !saving,
                        ) {
                            Text(
                                "Spesa",
                                color = if (effectiveKind == "expense") MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(
                            onClick = {
                                kind = "transfer"
                                if (savingsUuid.isBlank()) {
                                    savingsUuid = savings.firstOrNull()?.uuid.orEmpty()
                                }
                            },
                            enabled = !saving,
                        ) {
                            Text(
                                "Versamento",
                                color = if (effectiveKind == "transfer") MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    Text(
                        text = "Tipo: " + if (effectiveKind == "transfer") "Versamento" else "Spesa",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Selector(
                    "Conto di partenza",
                    activeAccounts.firstOrNull { it.uuid == source }?.name ?: "—",
                    activeAccounts.map { it.uuid to it.name },
                    onSelect = { source = it },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (effectiveKind == "transfer") {
                    Selector(
                        "Salvadanaio",
                        savings.firstOrNull { it.uuid == savingsUuid }?.name ?: "—",
                        savings.map { it.uuid to it.name },
                        onSelect = { savingsUuid = it },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (savings.isEmpty()) {
                        Text(
                            "Crea prima un salvadanaio per il versamento.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                OutlinedTextField(
                    amount,
                    { amount = it },
                    label = { Text(stringResource(R.string.movement_amount)) },
                    singleLine = true,
                    enabled = !saving,
                    isError = amount.isNotBlank() &&
                        FormParsers.parsePositiveMoneyCents(amount) == null,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    description,
                    { description = it },
                    label = { Text(stringResource(R.string.movement_description)) },
                    singleLine = true,
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        intervalCount,
                        { intervalCount = it },
                        label = { Text("Ogni") },
                        singleLine = true,
                        enabled = !saving,
                        isError = FormParsers.parsePositiveInt(intervalCount) == null,
                        modifier = Modifier.weight(1f),
                    )
                    Selector(
                        "Unità",
                        intervalUnit,
                        AutomationFormPolicy.intervalUnits.map { unit ->
                            unit to when (unit) {
                                "day" -> "giorni"
                                "week" -> "settimane"
                                "month" -> "mesi"
                                else -> "anni"
                            }
                        },
                        onSelect = { intervalUnit = it },
                        modifier = Modifier.weight(1f),
                    )
                }
                OutlinedTextField(
                    nextRunOn,
                    { nextRunOn = it },
                    label = { Text("Prossima esecuzione") },
                    singleLine = true,
                    enabled = !saving,
                    isError = !FormParsers.isValidIsoDate(nextRunOn),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    advance,
                    { advance = it },
                    label = { Text("Preavviso (giorni)") },
                    singleLine = true,
                    enabled = !saving,
                    isError = FormParsers.parseNonNegativeInt(advance) == null,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (showValidation) {
                    validationError?.let { message ->
                        Text(
                            message,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                error?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    AutomationFormPolicy.build(input)?.let(onSave)
                },
                enabled = validationError == null && !saving,
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
