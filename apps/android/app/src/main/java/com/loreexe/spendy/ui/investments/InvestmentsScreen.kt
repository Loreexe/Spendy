package com.loreexe.spendy.ui.investments

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.loreexe.spendy.data.AppMode
import com.loreexe.spendy.data.FinanceRepository
import com.loreexe.spendy.data.SessionStore
import com.loreexe.spendy.data.model.AccountData
import com.loreexe.spendy.data.model.InvestmentOperationData
import com.loreexe.spendy.data.model.InvestmentPortfolioData
import com.loreexe.spendy.data.model.InvestmentPositionData
import com.loreexe.spendy.data.model.InvestmentPositionDetailData
import com.loreexe.spendy.data.model.NewInvestmentOperation
import com.loreexe.spendy.data.model.NewInvestmentPosition
import com.loreexe.spendy.data.model.SavingsData
import com.loreexe.spendy.ui.components.EmptyState
import com.loreexe.spendy.ui.components.LocalBottomBarInset
import com.loreexe.spendy.ui.components.OverflowMenu
import com.loreexe.spendy.ui.components.RefreshWhenActive
import com.loreexe.spendy.ui.components.SpendyListSkeleton
import com.loreexe.spendy.ui.util.FormParsers
import com.loreexe.spendy.ui.util.LatestRequestGate
import com.loreexe.spendy.util.formatCents
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class InvestmentsUiState(
    val loading: Boolean = true,
    val portfolio: InvestmentPortfolioData? = null,
    val accounts: List<AccountData> = emptyList(),
    val savings: List<SavingsData> = emptyList(),
    val detail: InvestmentPositionDetailData? = null,
    val detailLoading: Boolean = false,
    val localMode: Boolean = false,
    val loadError: String? = null,
    val actionError: String? = null,
    val retryDetail: InvestmentPositionData? = null,
    val saving: Boolean = false,
    val dialog: String? = null,
    val editingOperation: InvestmentOperationData? = null,
)

@HiltViewModel
class InvestmentsViewModel @Inject constructor(
    private val repository: FinanceRepository,
    sessionStore: SessionStore,
) : ViewModel() {
    private val _state = MutableStateFlow(
        InvestmentsUiState(localMode = sessionStore.lastMode == AppMode.LOCAL),
    )
    val state: StateFlow<InvestmentsUiState> = _state.asStateFlow()

    private var loadJob: Job? = null
    private var detailJob: Job? = null
    private val loadGate = LatestRequestGate()
    private val detailGate = LatestRequestGate()
    private val detailSession = LatestRequestGate()

    /** Ricarica quando la tab/schermata torna attiva (AND-FIN-01). */
    fun onActive() {
        if (loadJob?.isActive == true) return
        loadInternal(showLoading = _state.value.portfolio == null)
    }

    fun load() {
        loadInternal(showLoading = _state.value.portfolio == null)
    }

    private fun loadInternal(showLoading: Boolean) {
        loadJob?.cancel()
        val request = loadGate.begin()
        loadJob = viewModelScope.launch {
            if (showLoading) {
                _state.update { it.copy(loading = true, loadError = null) }
            } else {
                _state.update { it.copy(loadError = null) }
            }
            coroutineScope {
                val portfolio = async { repository.investments() }
                val accounts = async { repository.accounts() }
                val savings = async { repository.savings() }
                val accountsResult = accounts.await()
                val savingsResult = savings.await()
                val portfolioResult = portfolio.await()
                if (!loadGate.isCurrent(request)) return@coroutineScope
                accountsResult.onSuccess { list ->
                    if (!loadGate.isCurrent(request)) return@onSuccess
                    _state.update { it.copy(accounts = list) }
                }.onFailure { error ->
                    if (!loadGate.isCurrent(request)) return@onFailure
                    _state.update {
                        it.copy(actionError = error.message ?: "Errore nel caricamento dei conti.")
                    }
                }
                savingsResult.onSuccess { list ->
                    if (!loadGate.isCurrent(request)) return@onSuccess
                    _state.update { it.copy(savings = list) }
                }.onFailure { error ->
                    if (!loadGate.isCurrent(request)) return@onFailure
                    _state.update {
                        it.copy(
                            actionError = error.message ?: "Errore nel caricamento dei salvadanai.",
                        )
                    }
                }
                portfolioResult.onSuccess { data ->
                    if (!loadGate.isCurrent(request)) return@onSuccess
                    _state.update {
                        it.copy(
                            loading = false,
                            portfolio = data,
                            loadError = null,
                        )
                    }
                }.onFailure {
                    if (!loadGate.isCurrent(request)) return@onFailure
                    val message = "Impossibile caricare gli investimenti."
                    _state.update {
                        if (it.portfolio == null) {
                            it.copy(loading = false, loadError = message, retryDetail = null)
                        } else {
                            it.copy(loading = false, actionError = message)
                        }
                    }
                }
                if (loadGate.isCurrent(request)) {
                    _state.update { it.copy(loading = false) }
                }
            }
        }
    }

    /** Riprova l'operazione fallita: ricarica la lista o riapre il dettaglio della posizione. */
    fun retry() {
        val position = _state.value.retryDetail
        if (position != null) openDetail(position) else load()
    }

    fun openCreate() = _state.update {
        it.copy(dialog = "create", editingOperation = null, actionError = null)
    }
    fun openSource() = _state.update {
        it.copy(dialog = "source", editingOperation = null, actionError = null)
    }
    fun setSource(accountUuid: String?, savingsUuid: String?) {
        if (_state.value.saving) return
        viewModelScope.launch {
            _state.update { it.copy(saving = true, actionError = null) }
            repository.setInvestmentSource(accountUuid, savingsUuid)
                .onSuccess {
                    _state.update {
                        it.copy(
                            saving = false,
                            dialog = null,
                            editingOperation = null,
                            actionError = null,
                        )
                    }
                    loadInternal(showLoading = false)
                }
                .onFailure {
                    _state.update {
                        it.copy(saving = false, actionError = "Impossibile cambiare la fonte.")
                    }
                }
        }
    }

    fun openDetail(position: InvestmentPositionData) {
        detailJob?.cancel()
        detailSession.begin()
        val request = detailGate.begin()
        _state.update {
            it.copy(
                detail = null,
                detailLoading = true,
                actionError = null,
                retryDetail = null,
            )
        }
        detailJob = viewModelScope.launch {
            repository.investmentDetail(position)
                .onSuccess { detail ->
                    if (!detailGate.isCurrent(request)) return@onSuccess
                    _state.update {
                        it.copy(
                            detail = detail,
                            detailLoading = false,
                            actionError = null,
                            retryDetail = null,
                        )
                    }
                }
                .onFailure {
                    if (!detailGate.isCurrent(request)) return@onFailure
                    _state.update {
                        it.copy(
                            detailLoading = false,
                            actionError = "Impossibile caricare i dati della posizione.",
                            retryDetail = position,
                        )
                    }
                }
        }
    }

    fun openOperation(kind: String) = _state.update {
        it.copy(
            dialog = "operation-$kind",
            editingOperation = null,
            actionError = null,
        )
    }
    fun editOperation(operation: InvestmentOperationData) = _state.update {
        it.copy(
            dialog = "operation-${operation.kind}",
            editingOperation = operation,
            actionError = null,
        )
    }
    fun closeDialog() {
        if (_state.value.saving) return
        _state.update {
            it.copy(dialog = null, editingOperation = null, actionError = null)
        }
    }
    fun closeDetail() {
        if (_state.value.saving) return
        detailJob?.cancel()
        detailGate.invalidate()
        detailSession.invalidate()
        _state.update {
            it.copy(
                detail = null,
                detailLoading = false,
                dialog = null,
                editingOperation = null,
                actionError = null,
                retryDetail = null,
            )
        }
    }

    fun createPosition(position: NewInvestmentPosition) {
        if (_state.value.saving) return
        viewModelScope.launch {
            _state.update { it.copy(saving = true, actionError = null) }
            repository.createInvestmentPosition(position)
                .onSuccess {
                    _state.update {
                        it.copy(
                            saving = false,
                            dialog = null,
                            editingOperation = null,
                            actionError = null,
                        )
                    }
                    loadInternal(showLoading = false)
                }
                .onFailure {
                    _state.update {
                        it.copy(saving = false, actionError = "Impossibile creare la posizione.")
                    }
                }
        }
    }

    fun addOperation(operation: NewInvestmentOperation) {
        val detail = _state.value.detail ?: return
        if (_state.value.saving) return
        val editSession = detailSession.current()
        val editing = _state.value.editingOperation
        viewModelScope.launch {
            _state.update { it.copy(saving = true, actionError = null) }
            val result = if (editing != null) {
                repository.updateInvestmentOperation(editing, operation)
            } else {
                repository.addInvestmentOperation(detail.position, operation)
            }
            result
                .onSuccess {
                    _state.update {
                        it.copy(
                            saving = false,
                            dialog = null,
                            editingOperation = null,
                            actionError = null,
                        )
                    }
                    loadInternal(showLoading = false)
                    if (detailSession.isCurrent(editSession)) {
                        openDetail(detail.position)
                    }
                }
                .onFailure {
                    _state.update {
                        it.copy(
                            saving = false,
                            actionError = "Impossibile salvare l'operazione.",
                        )
                    }
                }
        }
    }

    fun deleteOperation(operation: InvestmentOperationData) {
        val detail = _state.value.detail ?: return
        val deleteSession = detailSession.current()
        viewModelScope.launch {
            _state.update { it.copy(actionError = null) }
            repository.deleteInvestmentOperation(operation)
                .onSuccess {
                    loadInternal(showLoading = false)
                    if (detailSession.isCurrent(deleteSession)) {
                        openDetail(detail.position)
                    }
                }
                .onFailure {
                    _state.update {
                        it.copy(actionError = "Impossibile eliminare l'operazione.")
                    }
                }
        }
    }

    fun archive(position: InvestmentPositionData, archived: Boolean) {
        viewModelScope.launch {
            _state.update { it.copy(actionError = null) }
            repository.setInvestmentArchived(position, archived)
                .onSuccess { loadInternal(showLoading = false) }
                .onFailure {
                    _state.update {
                        it.copy(actionError = "Impossibile archiviare la posizione.")
                    }
                }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InvestmentsScreen(
    showTopBar: Boolean = true,
    active: Boolean = true,
    modifier: Modifier = Modifier,
    viewModel: InvestmentsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    RefreshWhenActive(active = active) { viewModel.onActive() }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        modifier = modifier,
        contentWindowInsets = if (showTopBar) {
            ScaffoldDefaults.contentWindowInsets
        } else {
            WindowInsets(0, 0, 0, 0)
        },
        topBar = {
            if (showTopBar) {
                TopAppBar(title = { Text(stringResource(R.string.investments_title)) })
            }
        },
        floatingActionButton = {
            Box(modifier = Modifier.padding(bottom = LocalBottomBarInset.current)) {
                FloatingActionButton(onClick = viewModel::openCreate) {
                    Icon(painterResource(R.drawable.ic_lucide_plus), contentDescription = stringResource(R.string.investments_add))
                }
            }
        },
    ) { padding ->
        val portfolio = state.portfolio
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (state.detailLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            when {
                state.loading -> SpendyListSkeleton(
                    modifier = Modifier.fillMaxSize(),
                    rows = 3,
                    withHeader = !showTopBar,
                    summaryCard = true,
                )
                state.loadError != null && portfolio == null -> Column(Modifier.padding(24.dp)) {
                    Text(state.loadError.orEmpty(), color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = viewModel::retry) { Text(stringResource(R.string.retry)) }
                }
                portfolio == null || portfolio.positions.isEmpty() -> Column(
                    Modifier.padding(24.dp),
                ) {
                    state.actionError?.let { error ->
                        Text(
                            text = error,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (!showTopBar) {
                        Text(
                            stringResource(R.string.investments_title),
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        androidx.compose.foundation.layout.Spacer(Modifier.height(16.dp))
                    }
                    EmptyState(
                        illustration = R.drawable.ill_empty_investments,
                        title = stringResource(R.string.empty_investments_title),
                        description = stringResource(R.string.empty_investments_body),
                        actionLabel = stringResource(R.string.investments_add),
                        onAction = viewModel::openCreate,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 16.dp + LocalBottomBarInset.current),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (!showTopBar) {
                        item {
                            Text(
                                stringResource(R.string.investments_title),
                                style = MaterialTheme.typography.headlineSmall,
                            )
                        }
                    }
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
                                if (state.retryDetail != null) {
                                    TextButton(onClick = viewModel::retry) {
                                        Text(stringResource(R.string.retry))
                                    }
                                }
                            }
                        }
                    }
                    item { SummaryCard(portfolio, !state.localMode, viewModel::openSource) }
                    items(portfolio.positions, key = { it.uuid }) { position ->
                        PositionCard(
                            position = position,
                            onClick = { viewModel.openDetail(position) },
                            onArchive = { viewModel.archive(position, !position.archived) },
                        )
                    }
                }
            }
        }

        if (state.dialog == "create") {
            CreatePositionDialog(
                saving = state.saving,
                error = state.actionError,
                onDismiss = viewModel::closeDialog,
                onSave = viewModel::createPosition,
            )
        }

        if (state.dialog == "source") {
            val activeAccounts = remember(state.accounts) {
                FormParsers.activeAccounts(state.accounts)
            }
            val sourceName = state.portfolio?.sourceLabel
            val formKey = "source-${sourceName.orEmpty()}"
            var account by rememberSaveable(formKey) {
                mutableStateOf(
                    activeAccounts.firstOrNull { it.name == sourceName }?.uuid.orEmpty(),
                )
            }
            var savings by rememberSaveable(formKey) {
                mutableStateOf(
                    state.savings.firstOrNull { it.name == sourceName }?.uuid.orEmpty(),
                )
            }
            AlertDialog(
                onDismissRequest = { if (!state.saving) viewModel.closeDialog() },
                title = { Text("Fonte investimenti") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Conto", style = MaterialTheme.typography.labelMedium)
                        if (activeAccounts.isEmpty()) {
                            Text(
                                "Nessun conto attivo disponibile.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        activeAccounts.forEach { item ->
                            TextButton(
                                onClick = { account = item.uuid; savings = "" },
                                enabled = !state.saving,
                            ) {
                                Text(
                                    item.name,
                                    color = if (account == item.uuid) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Text("Salvadanaio", style = MaterialTheme.typography.labelMedium)
                        state.savings.forEach { item ->
                            TextButton(
                                onClick = { savings = item.uuid; account = "" },
                                enabled = !state.saving,
                            ) {
                                Text(
                                    item.name,
                                    color = if (savings == item.uuid) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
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
                        onClick = {
                            viewModel.setSource(
                                accountUuid = account.ifBlank { null },
                                savingsUuid = savings.ifBlank { null },
                            )
                        },
                        enabled = (account.isNotBlank() || savings.isNotBlank()) && !state.saving,
                    ) { Text(stringResource(R.string.save)) }
                },
                dismissButton = {
                    TextButton(
                        onClick = viewModel::closeDialog,
                        enabled = !state.saving,
                    ) { Text(stringResource(R.string.cancel)) }
                },
            )
        }

        state.detail?.let { detail ->
            PositionDetailDialog(
                detail = detail,
                saving = state.saving,
                onDismiss = viewModel::closeDetail,
                onAddOperation = viewModel::openOperation,
                onEditOperation = viewModel::editOperation,
                onDeleteOperation = viewModel::deleteOperation,
                onArchive = { viewModel.archive(detail.position, !detail.position.archived) },
            )
        }

        state.dialog?.takeIf { it.startsWith("operation-") }?.let { dialog ->
            val kind = dialog.removePrefix("operation-")
            AddOperationDialog(
                kind = kind,
                editing = state.editingOperation,
                saving = state.saving,
                error = state.actionError,
                onDismiss = viewModel::closeDialog,
                onSave = viewModel::addOperation,
            )
        }
    }
}

@Composable
private fun SummaryCard(
    portfolio: InvestmentPortfolioData,
    canChangeSource: Boolean,
    onSource: () -> Unit,
) {
    Card(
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
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Portafoglio", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Costo ${formatCents(portfolio.summary.totalCostCents)} · Valore ${formatCents(portfolio.summary.totalValueCents)}",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "Plusvalenze realizzate ${formatCents(portfolio.summary.realizedGainCents)} · Dividendi ${formatCents(portfolio.summary.dividendsCents)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Fonte: ${portfolio.sourceLabel ?: "non impostata"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (canChangeSource) {
                TextButton(onClick = onSource) { Text("Cambia fonte") }
            }
        }
    }
}

@Composable
private fun PositionCard(
    position: InvestmentPositionData,
    onClick: () -> Unit,
    onArchive: () -> Unit,
) {
    Card(
        onClick = onClick,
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
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    position.name + if (position.archived) " (archiviata)" else "",
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Q.tà ${position.quantity} · Costo ${formatCents(position.costCents)}" +
                        (position.currentValueCents?.let { " · Valore ${formatCents(it)}" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onArchive) {
                Icon(painterResource(R.drawable.ic_lucide_package), contentDescription = stringResource(R.string.investments_archive))
            }
        }
    }
}

@Composable
private fun CreatePositionDialog(
    saving: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSave: (NewInvestmentPosition) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var identifier by rememberSaveable { mutableStateOf("") }
    var currentPrice by rememberSaveable { mutableStateOf("") }
    var quantity by rememberSaveable { mutableStateOf("") }
    var unitPrice by rememberSaveable { mutableStateOf("") }
    var total by rememberSaveable { mutableStateOf("") }
    val openingDate = remember { LocalDate.now().toString() }
    val input = InvestmentFormPolicy.PositionInput(
        name = name,
        identifier = identifier,
        currentPrice = currentPrice,
        quantity = quantity,
        unitPrice = unitPrice,
        total = total,
        openingDate = openingDate,
    )
    val validationError = InvestmentFormPolicy.validatePosition(input)
    val hasInput = listOf(currentPrice, quantity, unitPrice, total).any { it.isNotBlank() }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(stringResource(R.string.investments_add)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    name,
                    { name = it },
                    label = { Text(stringResource(R.string.account_name)) },
                    singleLine = true,
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    identifier,
                    { identifier = it },
                    label = { Text(stringResource(R.string.investments_identifier)) },
                    singleLine = true,
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    currentPrice,
                    { currentPrice = it },
                    label = { Text(stringResource(R.string.investments_current_price)) },
                    singleLine = true,
                    enabled = !saving,
                    isError = currentPrice.isNotBlank() &&
                        FormParsers.parsePositiveDecimal(currentPrice) == null,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Apertura (facoltativa: due valori su tre)", style = MaterialTheme.typography.labelMedium)
                OutlinedTextField(
                    quantity,
                    { quantity = it },
                    label = { Text(stringResource(R.string.investments_quantity)) },
                    singleLine = true,
                    enabled = !saving,
                    isError = quantity.isNotBlank() &&
                        FormParsers.parsePositiveDecimal(quantity) == null,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    unitPrice,
                    { unitPrice = it },
                    label = { Text(stringResource(R.string.investments_unit_price)) },
                    singleLine = true,
                    enabled = !saving,
                    isError = unitPrice.isNotBlank() &&
                        FormParsers.parsePositiveDecimal(unitPrice) == null,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    total,
                    { total = it },
                    label = { Text(stringResource(R.string.investments_total)) },
                    singleLine = true,
                    enabled = !saving,
                    isError = total.isNotBlank() &&
                        FormParsers.parsePositiveMoneyCents(total) == null,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (hasInput && validationError != null) {
                    Text(
                        validationError,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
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
                    InvestmentFormPolicy.buildPosition(input)?.let(onSave)
                },
                enabled = validationError == null && name.isNotBlank() && !saving,
            ) {
                if (saving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Text(stringResource(R.string.save))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
private fun PositionDetailDialog(
    detail: InvestmentPositionDetailData,
    saving: Boolean,
    onDismiss: () -> Unit,
    onAddOperation: (String) -> Unit,
    onEditOperation: (InvestmentOperationData) -> Unit,
    onDeleteOperation: (InvestmentOperationData) -> Unit,
    onArchive: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(detail.position.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Q.tà ${detail.position.quantity} · Costo ${formatCents(detail.position.costCents)}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "Valore ${detail.position.currentValueCents?.let(::formatCents) ?: "—"} · Realizzato ${formatCents(detail.position.realizedCents)}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { onAddOperation("buy") }, enabled = !saving) {
                        Text(stringResource(R.string.investments_buy))
                    }
                    TextButton(onClick = { onAddOperation("sell") }, enabled = !saving) {
                        Text(stringResource(R.string.investments_sell))
                    }
                    TextButton(onClick = { onAddOperation("dividend") }, enabled = !saving) {
                        Text(stringResource(R.string.investments_dividend))
                    }
                }
                LazyColumn(Modifier.heightIn(max = 260.dp)) {
                    items(detail.operations, key = { it.uuid }) { operation ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "${operation.kind} · ${operation.date}",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    "Q.tà ${operation.quantity} · ${formatCents(operation.cashCents)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            OverflowMenu(
                                onEdit = { onEditOperation(operation) },
                                onDelete = { onDeleteOperation(operation) },
                                deleteLabel = "Elimina operazione",
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = onArchive, enabled = !saving) {
                    Text(stringResource(R.string.investments_archive))
                }
                TextButton(onClick = onDismiss, enabled = !saving) { Text("Chiudi") }
            }
        },
    )
}

@Composable
private fun AddOperationDialog(
    kind: String,
    editing: InvestmentOperationData?,
    saving: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSave: (NewInvestmentOperation) -> Unit,
) {
    val formKey = "${kind}-${editing?.uuid.orEmpty()}"
    var date by rememberSaveable(formKey) {
        mutableStateOf(editing?.date ?: LocalDate.now().toString())
    }
    var quantity by rememberSaveable(formKey) {
        mutableStateOf(
            if (kind == "dividend") "" else InvestmentFormPolicy.prefillDecimal(editing?.quantity),
        )
    }
    var unitPrice by rememberSaveable(formKey) {
        mutableStateOf(
            if (kind == "dividend") "" else InvestmentFormPolicy.prefillDecimal(editing?.unitPrice),
        )
    }
    var total by rememberSaveable(formKey) {
        mutableStateOf(InvestmentFormPolicy.prefillTotal(editing?.grossCents))
    }
    var commission by rememberSaveable(formKey) {
        mutableStateOf(
            if (kind == "dividend" || kind == "opening") "0.00"
            else FormParsers.formatMoneyInput(editing?.commissionCents ?: 0L),
        )
    }
    var amount by rememberSaveable(formKey) {
        mutableStateOf(
            if (kind == "dividend") {
                FormParsers.formatMoneyInput(editing?.cashCents ?: 0L).takeIf { editing != null }
                    .orEmpty()
            } else {
                ""
            },
        )
    }
    var description by rememberSaveable(formKey) {
        mutableStateOf(editing?.description ?: "")
    }
    val input = InvestmentFormPolicy.OperationInput(
        kind = kind,
        date = date,
        quantity = quantity,
        unitPrice = unitPrice,
        total = total,
        commission = commission,
        amount = amount,
        description = description,
    )
    val validationError = InvestmentFormPolicy.validateOperation(input)
    val hasInput = if (kind == "dividend") {
        amount.isNotBlank()
    } else {
        listOf(quantity, unitPrice, total, commission).any { it.isNotBlank() }
    }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = {
            Text(
                if (editing != null) {
                    "Modifica operazione"
                } else {
                    when (kind) {
                        "opening" -> "Apertura"
                        "buy" -> stringResource(R.string.investments_buy)
                        "sell" -> stringResource(R.string.investments_sell)
                        else -> stringResource(R.string.investments_dividend)
                    }
                },
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    date,
                    { date = it },
                    label = { Text(stringResource(R.string.movement_date)) },
                    singleLine = true,
                    enabled = !saving,
                    isError = !FormParsers.isValidIsoDate(date),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (kind == "dividend") {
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
                } else {
                    Text("Due valori su tre", style = MaterialTheme.typography.labelMedium)
                    OutlinedTextField(
                        quantity,
                        { quantity = it },
                        label = { Text(stringResource(R.string.investments_quantity)) },
                        singleLine = true,
                        enabled = !saving,
                        isError = quantity.isNotBlank() &&
                            FormParsers.parsePositiveDecimal(quantity) == null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        unitPrice,
                        { unitPrice = it },
                        label = { Text(stringResource(R.string.investments_unit_price)) },
                        singleLine = true,
                        enabled = !saving,
                        isError = unitPrice.isNotBlank() &&
                            FormParsers.parsePositiveDecimal(unitPrice) == null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        total,
                        { total = it },
                        label = { Text(stringResource(R.string.investments_total)) },
                        singleLine = true,
                        enabled = !saving,
                        isError = total.isNotBlank() &&
                            FormParsers.parsePositiveMoneyCents(total) == null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (kind != "opening") {
                        OutlinedTextField(
                            commission,
                            { commission = it },
                            label = { Text(stringResource(R.string.investments_commission)) },
                            singleLine = true,
                            enabled = !saving,
                            isError = commission.isNotBlank() &&
                                FormParsers.parseNonNegativeMoneyCents(commission) == null,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                OutlinedTextField(
                    description,
                    { description = it },
                    label = { Text(stringResource(R.string.movement_description)) },
                    singleLine = true,
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (hasInput && validationError != null) {
                    Text(
                        validationError,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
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
                    InvestmentFormPolicy.buildOperation(input)?.let(onSave)
                },
                enabled = validationError == null && !saving,
            ) {
                if (saving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Text(stringResource(R.string.save))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
