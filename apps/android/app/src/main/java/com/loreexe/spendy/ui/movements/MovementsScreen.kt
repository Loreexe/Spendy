package com.loreexe.spendy.ui.movements

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.loreexe.spendy.R
import com.loreexe.spendy.ui.components.LocalBottomBarInset
import com.loreexe.spendy.data.FinanceRepository
import com.loreexe.spendy.ui.components.OverflowMenu
import com.loreexe.spendy.data.model.AccountData
import com.loreexe.spendy.data.model.CategoryData
import com.loreexe.spendy.data.model.NewTransaction
import com.loreexe.spendy.data.model.TransactionData
import com.loreexe.spendy.data.model.SavingsData
import com.loreexe.spendy.data.model.TagData
import com.loreexe.spendy.data.model.TransactionFilters
import com.loreexe.spendy.util.currentTimeHhMm
import com.loreexe.spendy.util.formatCents
import com.loreexe.spendy.util.formatDateTimeItalian
import com.loreexe.spendy.util.isTimeValid
import com.loreexe.spendy.util.normalizeTime
import com.loreexe.spendy.util.parseMoneyToCents
import com.loreexe.spendy.ui.components.CategoryIconBadge
import com.loreexe.spendy.ui.components.RefreshWhenActive
import com.loreexe.spendy.ui.util.FormParsers
import com.loreexe.spendy.ui.util.LatestRequestGate
import com.loreexe.spendy.ui.components.EmptyState
import com.loreexe.spendy.ui.components.IconBadge
import com.loreexe.spendy.ui.components.SpendyListSkeleton
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import androidx.compose.ui.res.painterResource
import androidx.annotation.DrawableRes

data class MovementsUiState(
    val loading: Boolean = true,
    val transactions: List<TransactionData> = emptyList(),
    val accounts: List<AccountData> = emptyList(),
    val defaultExpenseAccountUuid: String? = null,
    val savings: List<SavingsData> = emptyList(),
    val categories: List<CategoryData> = emptyList(),
    val tags: List<TagData> = emptyList(),
    val filters: TransactionFilters = TransactionFilters(),
    val loadError: String? = null,
    val actionError: String? = null,
    val dialogError: String? = null,
    val saving: Boolean = false,
    val showDialog: Boolean = false,
    val editing: TransactionData? = null,
    val newKind: String? = null,
    val undoMessage: String? = null,
)

@HiltViewModel
class MovementsViewModel @Inject constructor(
    private val repository: FinanceRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(MovementsUiState())
    val state: StateFlow<MovementsUiState> = _state.asStateFlow()

    private var transactionJob: Job? = null
    private var referenceJob: Job? = null
    private var referencesLoaded = false
    private val transactionGate = LatestRequestGate()

    /** Ricarica quando la tab/schermata torna attiva (AND-FIN-01). */
    fun onActive() {
        loadReferences(force = true, showError = _state.value.transactions.isEmpty())
        loadTransactions(
            debounceMs = 0,
            showLoading = !referencesLoaded && _state.value.transactions.isEmpty(),
        )
    }

    /** Retry esplicito dopo un errore di caricamento. */
    fun load() {
        loadReferences(force = true, showError = true)
        loadTransactions(debounceMs = 0, showLoading = true)
    }

    private fun loadReferences(force: Boolean, showError: Boolean) {
        if (!force && referencesLoaded) return
        if (referenceJob?.isActive == true && !showError) return
        referenceJob?.cancel()
        referenceJob = viewModelScope.launch {
            coroutineScope {
                val accounts = async { repository.accounts() }
                val defaultAccount = async { repository.defaultExpenseAccountUuid() }
                val savings = async { repository.savings() }
                val categories = async { repository.categories() }
                val tags = async { repository.tags() }
                val accountResult = accounts.await()
                val defaultResult = defaultAccount.await()
                val savingsResult = savings.await()
                val categoryResult = categories.await()
                val tagResult = tags.await()
                var failure: String? = null
                accountResult
                    .onSuccess { list ->
                        _state.update {
                            it.copy(
                                accounts = list,
                                defaultExpenseAccountUuid = it.defaultExpenseAccountUuid
                                    ?.takeIf { uuid -> list.any { a -> a.uuid == uuid } },
                            )
                        }
                    }
                    .onFailure { failure = it.message ?: "Errore nel caricamento dei conti." }
                defaultResult.onSuccess { uuid ->
                    _state.update {
                        it.copy(
                            defaultExpenseAccountUuid = uuid
                                ?.takeIf { target -> it.accounts.any { a -> a.uuid == target } },
                        )
                    }
                }
                savingsResult.onSuccess { list -> _state.update { it.copy(savings = list) } }
                categoryResult.onSuccess { list -> _state.update { it.copy(categories = list) } }
                tagResult.onSuccess { list -> _state.update { it.copy(tags = list) } }
                referencesLoaded = failure == null
                if (failure != null && showError) {
                    _state.update {
                        it.copy(
                            loading = false,
                            loadError = failure,
                        )
                    }
                }
            }
        }
    }

    private fun loadTransactions(debounceMs: Long = 0L, showLoading: Boolean = false) {
        transactionJob?.cancel()
        val request = transactionGate.begin()
        transactionJob = viewModelScope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            if (!transactionGate.isCurrent(request)) return@launch
            if (showLoading) {
                _state.update { it.copy(loading = true, loadError = null) }
            } else {
                _state.update { it.copy(loadError = null) }
            }
            repository.transactions(_state.value.filters)
                .onSuccess { list ->
                    if (!transactionGate.isCurrent(request)) return@onSuccess
                    _state.update {
                        it.copy(
                            loading = false,
                            transactions = list,
                            loadError = null,
                        )
                    }
                }
                .onFailure { error ->
                    if (!transactionGate.isCurrent(request)) return@onFailure
                    _state.update {
                        it.copy(
                            loading = false,
                            loadError = error.message ?: "Errore nel caricamento.",
                        )
                    }
                }
        }
    }

    suspend fun suggestCategory(
        description: String,
        accountUuid: String?,
        amountCents: Long,
        kind: String,
    ) = repository.suggestCategory(description, accountUuid, amountCents, kind).getOrNull()

    fun setKind(kind: String?) {
        _state.update { it.copy(filters = it.filters.copy(kind = kind)) }
        loadTransactions()
    }

    fun setAccount(uuid: String?) {
        _state.update { it.copy(filters = it.filters.copy(accountUuid = uuid)) }
        loadTransactions()
    }

    fun setCategory(uuid: String?) {
        _state.update { it.copy(filters = it.filters.copy(categoryUuid = uuid)) }
        loadTransactions()
    }

    fun setQuery(query: String) {
        _state.update { it.copy(filters = it.filters.copy(query = query)) }
        loadTransactions(debounceMs = FILTER_DEBOUNCE_MS)
    }

    fun setTag(tag: String?) {
        _state.update { it.copy(filters = it.filters.copy(tag = tag)) }
        loadTransactions()
    }

    fun setStart(value: String) {
        _state.update { it.copy(filters = it.filters.copy(start = value.ifBlank { null })) }
        loadTransactions(debounceMs = FILTER_DEBOUNCE_MS)
    }

    fun setEnd(value: String) {
        _state.update { it.copy(filters = it.filters.copy(end = value.ifBlank { null })) }
        loadTransactions(debounceMs = FILTER_DEBOUNCE_MS)
    }

    fun setMin(value: String) {
        val cents = FormParsers.parsePositiveMoneyCents(value)
        _state.update { it.copy(filters = it.filters.copy(minCents = cents)) }
        loadTransactions(debounceMs = FILTER_DEBOUNCE_MS)
    }

    fun setMax(value: String) {
        val cents = FormParsers.parsePositiveMoneyCents(value)
        _state.update { it.copy(filters = it.filters.copy(maxCents = cents)) }
        loadTransactions(debounceMs = FILTER_DEBOUNCE_MS)
    }

    /** Apre il dialogo nuovo movimento, con il tipo già scelto se richiesto. */
    fun showAdd(kind: String? = null) = _state.update {
        it.copy(
            showDialog = true,
            editing = null,
            newKind = kind,
            dialogError = null,
            actionError = null,
        )
    }

    fun edit(transaction: TransactionData) {
        if (transaction.kind.startsWith("investment_")) {
            _state.update {
                it.copy(
                    actionError = "Le operazioni di investimento si gestiscono dalla pagina Investimenti.",
                )
            }
            return
        }
        _state.update {
            it.copy(
                showDialog = true,
                editing = transaction,
                newKind = null,
                dialogError = null,
                actionError = null,
            )
        }
    }

    fun hideAdd() {
        if (_state.value.saving) return
        _state.update {
            it.copy(
                showDialog = false,
                editing = null,
                newKind = null,
                dialogError = null,
                actionError = null,
            )
        }
    }

    fun create(transaction: NewTransaction) {
        viewModelScope.launch {
            _state.update { it.copy(saving = true, dialogError = null) }
            repository.createTransaction(transaction)
                .onSuccess {
                    _state.update {
                        it.copy(
                            saving = false,
                            showDialog = false,
                            editing = null,
                            newKind = null,
                            dialogError = null,
                        )
                    }
                    loadReferences(force = true, showError = false)
                    loadTransactions()
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(
                            saving = false,
                            dialogError = error.message ?: "Errore nel salvataggio.",
                        )
                    }
                }
        }
    }

    fun update(original: TransactionData, transaction: NewTransaction) {
        viewModelScope.launch {
            _state.update { it.copy(saving = true, dialogError = null) }
            repository.updateTransaction(original, transaction)
                .onSuccess {
                    _state.update {
                        it.copy(
                            saving = false,
                            showDialog = false,
                            editing = null,
                            newKind = null,
                            dialogError = null,
                        )
                    }
                    loadReferences(force = true, showError = false)
                    loadTransactions()
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(
                            saving = false,
                            dialogError = error.message ?: "Errore nel salvataggio.",
                        )
                    }
                }
        }
    }

    fun delete(transaction: TransactionData) {
        if (transaction.kind.startsWith("investment_")) {
            _state.update {
                it.copy(
                    actionError = "Le operazioni di investimento si gestiscono dalla pagina Investimenti.",
                )
            }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(actionError = null) }
            repository.deleteTransaction(transaction)
                .onSuccess {
                    _state.update { it.copy(undoMessage = "Movimento eliminato") }
                    loadReferences(force = true, showError = false)
                    loadTransactions()
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(actionError = error.message ?: "Errore nell'eliminazione.")
                    }
                }
        }
    }

    fun undo() {
        viewModelScope.launch {
            repository.undoLastDelete().onSuccess {
                loadReferences(force = true, showError = false)
                loadTransactions()
            }.onFailure { error -> _state.update { it.copy(actionError = error.message) } }
            _state.update { it.copy(undoMessage = null) }
        }
    }

    fun clearUndo() = _state.update { it.copy(undoMessage = null) }

    companion object {
        const val FILTER_DEBOUNCE_MS = 300L
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MovementsScreen(
    onBack: (() -> Unit)? = null,
    showTopBar: Boolean = true,
    onCategories: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    pendingKind: String? = null,
    onPendingKindConsumed: () -> Unit = {},
    active: Boolean = true,
    viewModel: MovementsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    RefreshWhenActive(active = active) { viewModel.onActive() }
    // Le azioni rapide della Home passano qui con il tipo già scelto.
    LaunchedEffect(pendingKind) {
        if (pendingKind != null) {
            viewModel.showAdd(pendingKind)
            onPendingKindConsumed()
        }
    }
    var minText by rememberSaveable { mutableStateOf("") }
    var maxText by rememberSaveable { mutableStateOf("") }
    var showFilters by rememberSaveable { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(state.undoMessage) {
        val message = state.undoMessage ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = message,
            actionLabel = "Annulla",
            duration = SnackbarDuration.Short,
        )
        if (result == SnackbarResult.ActionPerformed) viewModel.undo() else viewModel.clearUndo()
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        modifier = modifier,
        contentWindowInsets = if (showTopBar) {
            ScaffoldDefaults.contentWindowInsets
        } else {
            WindowInsets(0, 0, 0, 0)
        },
        topBar = {
            if (showTopBar) {
                TopAppBar(
                    title = { Text(stringResource(R.string.movements_title)) },
                    navigationIcon = {
                        if (onBack != null) TextButton(onClick = onBack) { Text("Indietro") }
                    },
                    actions = {
                        if (onCategories != null) {
                            IconButton(onClick = onCategories) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_lucide_tag),
                                    contentDescription = stringResource(R.string.more_categories),
                                )
                            }
                        }
                    },
                )
            }
        },
        floatingActionButton = {
            Box(modifier = Modifier.padding(bottom = LocalBottomBarInset.current)) {
                FloatingActionButton(onClick = { viewModel.showAdd() }) {
                    Icon(painterResource(R.drawable.ic_lucide_plus), contentDescription = stringResource(R.string.movement_add))
                }
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (!showTopBar) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.movements_title),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                    )
                    if (onCategories != null) {
                        IconButton(onClick = onCategories) {
                            Icon(
                                painter = painterResource(R.drawable.ic_lucide_tag),
                                contentDescription = stringResource(R.string.more_categories),
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilterChipLike(
                    label = stringResource(R.string.filter_all),
                    selected = state.filters.kind == null,
                    onClick = { viewModel.setKind(null) },
                )
                FilterChipLike(
                    label = stringResource(R.string.movement_expense),
                    selected = state.filters.kind == "expense",
                    onClick = { viewModel.setKind("expense") },
                )
                FilterChipLike(
                    label = stringResource(R.string.movement_income),
                    selected = state.filters.kind == "income",
                    onClick = { viewModel.setKind("income") },
                )
                FilterChipLike(
                    label = stringResource(R.string.movement_transfer),
                    selected = state.filters.kind == "transfer",
                    onClick = { viewModel.setKind("transfer") },
                )
            }
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                ),
            ) {
                Row(
                    modifier = Modifier.height(46.dp).padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_lucide_search),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    androidx.compose.foundation.layout.Spacer(Modifier.size(8.dp))
                    BasicTextField(
                        value = state.filters.query,
                        onValueChange = viewModel::setQuery,
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        decorationBox = { inner ->
                            if (state.filters.query.isBlank()) {
                                Text(
                                    stringResource(R.string.search_hint),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                            inner()
                        },
                    )
                    IconButton(
                        onClick = { showFilters = !showFilters },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_lucide_sliders_horizontal),
                            contentDescription = "Filtri",
                            tint = if (showFilters) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            if (showFilters) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Selector(
                                label = stringResource(R.string.filter_account),
                                selected = state.accounts.firstOrNull { it.uuid == state.filters.accountUuid }?.name
                                    ?: stringResource(R.string.filter_all),
                                options = listOf("" to stringResource(R.string.filter_all)) +
                                    state.accounts.map { it.uuid to it.name },
                                onSelect = { viewModel.setAccount(it.ifBlank { null }) },
                                modifier = Modifier.weight(1f),
                            )
                            CategorySelectorField(
                                label = stringResource(R.string.filter_category),
                                categories = state.categories,
                                selectedUuid = state.filters.categoryUuid,
                                allLabel = stringResource(R.string.filter_all),
                                onSelect = viewModel::setCategory,
                                modifier = Modifier.weight(1f),
                            )
                            Selector(
                                label = "Tag",
                                selected = state.filters.tag ?: stringResource(R.string.filter_all),
                                options = listOf("" to stringResource(R.string.filter_all)) +
                                    state.tags.map { it.name to it.name },
                                onSelect = { viewModel.setTag(it.ifBlank { null }) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            DatePickerField(
                                label = "Dal",
                                value = state.filters.start,
                                onDateChange = { viewModel.setStart(it ?: "") },
                                modifier = Modifier.weight(1f),
                            )
                            DatePickerField(
                                label = "Al",
                                value = state.filters.end,
                                onDateChange = { viewModel.setEnd(it ?: "") },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = minText,
                                onValueChange = { minText = it; viewModel.setMin(it) },
                                label = { Text("Min") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = maxText,
                                onValueChange = { maxText = it; viewModel.setMax(it) },
                                label = { Text("Max") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
            state.actionError?.let { error ->
                Text(
                    text = error,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            when {
                state.loading -> SpendyListSkeleton(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    rows = 5,
                    avatar = true,
                )
                state.loadError != null -> Column(Modifier.padding(24.dp)) {
                    Text(
                        state.loadError.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                    )
                    TextButton(onClick = viewModel::load) { Text(stringResource(R.string.retry)) }
                }
                state.transactions.isEmpty() -> EmptyState(
                    illustration = R.drawable.ill_empty_movements,
                    title = stringResource(R.string.empty_movements_title),
                    description = stringResource(R.string.empty_movements_body),
                    actionLabel = stringResource(R.string.movement_add),
                    onAction = { viewModel.showAdd() },
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
                else -> LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = 12.dp,
                        top = 12.dp,
                        end = 12.dp,
                        bottom = 96.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.transactions, key = { it.uuid }) { transaction ->
                        MovementCard(
                            transaction,
                            onEdit = { viewModel.edit(transaction) },
                            onDelete = { viewModel.delete(transaction) },
                        )
                    }
                }
            }
        }

        if (state.showDialog) {
            val suggestCategory = remember(viewModel) { viewModel::suggestCategory }
            MovementWizardDialog(
                accounts = FormParsers.activeAccounts(state.accounts),
                defaultAccountUuid = state.defaultExpenseAccountUuid,
                savings = state.savings,
                categories = state.categories,
                existingTags = state.tags,
                recentCategoryUuids = state.transactions.mapNotNull { it.categoryUuid }.distinct().take(5),
                recentTagNames = state.transactions.flatMap { it.tags }.distinct().take(6),
                onSuggestCategory = suggestCategory,
                initial = state.editing,
                initialKind = state.newKind,
                saving = state.saving,
                error = state.dialogError,
                onDismiss = viewModel::hideAdd,
                onCreate = viewModel::create,
                onUpdate = viewModel::update,
            )
        }
    }
}

@Composable
private fun MovementCard(
    transaction: TransactionData,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val isInvestment = transaction.kind.startsWith("investment_")
    val colors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurface,
    )
    val border = BorderStroke(
        1.dp,
        MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
    )
    if (isInvestment) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = colors,
            border = border,
        ) {
            MovementCardBody(transaction)
        }
    } else {
        Card(
            onClick = onEdit,
            modifier = Modifier.fillMaxWidth(),
            colors = colors,
            border = border,
        ) {
            MovementCardBody(transaction, onEdit = onEdit, onDelete = onDelete)
        }
    }
}

@Composable
private fun MovementCardBody(
    transaction: TransactionData,
    onEdit: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
) {
    val isTransfer = transaction.kind == "transfer"
    val sign = when (transaction.kind) {
        "income", "investment_sell", "investment_dividend" -> "+"
        "expense", "investment_buy" -> "−"
        else -> ""
    }
    Row(
        modifier = Modifier.padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (isTransfer) {
            IconBadge(
                iconRes = R.drawable.ic_lucide_arrow_left_right,
                size = 36.dp,
                iconSize = 18.dp,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            CategoryIconBadge(icon = transaction.categoryIcon, size = 36.dp, iconSize = 18.dp)
        }
        Column(Modifier.weight(1f)) {
            Text(
                transaction.description.ifBlank {
                    when (transaction.kind) {
                        "income" -> "Entrata"
                        "expense" -> "Spesa"
                        "investment_buy" -> "Acquisto investimento"
                        "investment_sell" -> "Vendita investimento"
                        "investment_dividend" -> "Dividendo"
                        else -> "Trasferimento"
                    }
                },
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val details = listOfNotNull(
                formatDateTimeItalian(transaction.date, transaction.time),
                transaction.investmentPositionName,
                transaction.categoryName,
                transaction.tags.joinToString(", ").ifBlank { null },
            ).joinToString(" · ")
            Text(
                details,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            "$sign${formatCents(transaction.amountCents)}",
            fontWeight = FontWeight.SemiBold,
            color = when (transaction.kind) {
                "expense", "investment_buy" -> MaterialTheme.colorScheme.error
                "income", "investment_sell", "investment_dividend" -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.onSurface
            },
        )
        if (onDelete != null && onEdit != null) {
            OverflowMenu(onDelete = onDelete, onEdit = onEdit)
        }
    }
}

@Composable
private fun FilterChipLike(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                label,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Visible,
            )
        },
    )
}

@Composable
fun Selector(
    label: String,
    selected: String,
    options: List<Pair<String, String>>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        TextButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Column(horizontalAlignment = Alignment.Start) {
                Text(label, style = MaterialTheme.typography.labelSmall)
                Text(selected, style = MaterialTheme.typography.bodyMedium)
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (value, name) ->
                DropdownMenuItem(
                    text = { Text(name) },
                    onClick = {
                        expanded = false
                        onSelect(value)
                    },
                )
            }
        }
    }
}

@Composable
private fun AddMovementDialog(
    accounts: List<AccountData>,
    categories: List<CategoryData>,
    initial: TransactionData?,
    initialKind: String? = null,
    saving: Boolean,
    onDismiss: () -> Unit,
    onCreate: (NewTransaction) -> Unit,
    onUpdate: (TransactionData, NewTransaction) -> Unit,
) {
    var kind by remember(initial, initialKind) {
        mutableStateOf(initial?.kind ?: initialKind ?: "expense")
    }
    var amount by remember(initial) {
        mutableStateOf(initial?.let { String.format(Locale.US, "%.2f", it.amountCents / 100.0) } ?: "")
    }
    var description by remember(initial) { mutableStateOf(initial?.description ?: "") }
    var date by remember(initial) { mutableStateOf(initial?.date ?: LocalDate.now().toString()) }
    // Ora del movimento (DC-116): default l'ora corrente, come nel dialogo web.
    var time by remember(initial) { mutableStateOf(initial?.time ?: currentTimeHhMm()) }
    var account by remember(initial) {
        mutableStateOf(initial?.accountUuid ?: accounts.firstOrNull()?.uuid ?: "")
    }
    var fromAccount by remember(initial) {
        mutableStateOf(initial?.fromAccountUuid ?: accounts.firstOrNull()?.uuid ?: "")
    }
    var toAccount by remember(initial) {
        mutableStateOf(initial?.toAccountUuid ?: accounts.getOrNull(1)?.uuid ?: "")
    }
    var category by remember(initial) {
        mutableStateOf(initial?.categoryUuid ?: categories.firstOrNull()?.uuid ?: "")
    }
    var tags by remember(initial) { mutableStateOf(initial?.tags?.joinToString(", ") ?: "") }

    LaunchedEffect(accounts) {
        if (account.isBlank()) account = accounts.firstOrNull()?.uuid ?: ""
        if (fromAccount.isBlank()) fromAccount = accounts.firstOrNull()?.uuid ?: ""
        if (toAccount.isBlank()) toAccount = accounts.getOrNull(1)?.uuid ?: ""
    }
    LaunchedEffect(categories) {
        if (category.isBlank()) category = categories.firstOrNull()?.uuid ?: ""
    }

    val timeValid = isTimeValid(time)
    val amountCents = FormParsers.parsePositiveMoneyCents(amount)
    val valid = amountCents != null &&
        timeValid &&
        (if (kind == "transfer") {
            fromAccount.isNotBlank() && toAccount.isNotBlank() && fromAccount != toAccount
        } else {
            account.isNotBlank()
        })

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = {
            Text(
                if (initial == null) stringResource(R.string.movement_add)
                else stringResource(R.string.movement_save),
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        "expense" to R.string.movement_expense,
                        "income" to R.string.movement_income,
                        "transfer" to R.string.movement_transfer,
                    ).forEach { (key, label) ->
                        FilterChip(
                            selected = kind == key,
                            onClick = { kind = key },
                            label = {
                                Text(
                                    stringResource(label),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Visible,
                                )
                            },
                        )
                    }
                }
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it },
                    label = { Text(stringResource(R.string.movement_amount)) },
                    singleLine = true,
                    isError = amount.isNotBlank() && amountCents == null,
                    supportingText = {
                        if (amount.isNotBlank() && amountCents == null) {
                            Text("Importo non valido: indica un valore maggiore di zero.")
                        }
                    },
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(stringResource(R.string.movement_description)) },
                    singleLine = true,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    DatePickerField(
                        label = stringResource(R.string.movement_date),
                        value = date,
                        onDateChange = { picked -> date = picked ?: date },
                        allowClear = false,
                        modifier = Modifier.weight(1.4f),
                    )
                    OutlinedTextField(
                        value = time,
                        onValueChange = { time = it },
                        label = { Text(stringResource(R.string.movement_time)) },
                        placeholder = { Text(stringResource(R.string.movement_time_hint)) },
                        singleLine = true,
                        isError = !timeValid,
                        supportingText = {
                            if (!timeValid) {
                                Text(stringResource(R.string.movement_time_invalid))
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (kind == "transfer") {
                    OutlinedSelectorField(
                        label = stringResource(R.string.movement_from),
                        selected = accounts.firstOrNull { it.uuid == fromAccount }?.name ?: "—",
                        options = accounts.map { it.uuid to it.name },
                        onSelect = { fromAccount = it },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedSelectorField(
                        label = stringResource(R.string.movement_to),
                        selected = accounts.firstOrNull { it.uuid == toAccount }?.name ?: "—",
                        options = accounts.map { it.uuid to it.name },
                        onSelect = { toAccount = it },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    OutlinedSelectorField(
                        label = stringResource(R.string.movement_account),
                        selected = accounts.firstOrNull { it.uuid == account }?.name ?: "—",
                        options = accounts.map { it.uuid to it.name },
                        onSelect = { account = it },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    CategorySelectorField(
                        label = stringResource(R.string.movement_category),
                        categories = categories,
                        selectedUuid = category,
                        onSelect = { category = it.orEmpty() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedTextField(
                    value = tags,
                    onValueChange = { tags = it },
                    label = { Text(stringResource(R.string.movement_tags)) },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val payload = NewTransaction(
                        kind = kind,
                        date = date,
                        time = normalizeTime(time),
                        description = description,
                        amountCents = amountCents ?: 0L,
                        accountUuid = if (kind == "transfer") null else account.ifBlank { null },
                        fromAccountUuid = if (kind == "transfer") fromAccount.ifBlank { null } else null,
                        toAccountUuid = if (kind == "transfer") toAccount.ifBlank { null } else null,
                        categoryUuid = if (kind == "transfer") null else category.ifBlank { null },
                        tags = tags.split(",").map(String::trim).filter(String::isNotEmpty),
                    )
                    if (initial == null) onCreate(payload) else onUpdate(initial, payload)
                },
                enabled = valid && !saving,
            ) { Text(stringResource(R.string.movement_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/**
 * Selettore di categoria con l'icona del catalogo (DC-117): usato sia nei
 * filtri («Tutti» in cima) sia nel dialogo del movimento.
 */
@Composable
private fun CategorySelectorField(
    label: String,
    categories: List<CategoryData>,
    selectedUuid: String?,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
    allLabel: String? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = categories.firstOrNull { it.uuid == selectedUuid }
    Box(modifier = modifier) {
        OutlinedPickerField(
            label = label,
            value = selected?.name ?: allLabel ?: "—",
            placeholder = allLabel ?: "—",
            onClick = { expanded = true },
            iconRes = R.drawable.ic_lucide_chevron_down,
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (allLabel != null) {
                DropdownMenuItem(
                    text = { Text(allLabel) },
                    leadingIcon = {
                        Icon(
                            painterResource(R.drawable.ic_lucide_tag),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelect(null)
                    },
                )
            }
            categories.forEach { category ->
                DropdownMenuItem(
                    text = { Text(category.name) },
                    leadingIcon = {
                        CategoryIconBadge(
                            icon = category.icon,
                            size = 24.dp,
                            iconSize = 14.dp,
                            contentDescription = null,
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelect(category.uuid)
                    },
                )
            }
        }
    }
}

private val movementDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ITALY)

private fun formatIsoDate(iso: String): String =
    runCatching { LocalDate.parse(iso).format(movementDateFormatter) }.getOrDefault(iso)

private fun isoDateToUtcMillis(iso: String): Long? =
    runCatching {
        LocalDate.parse(iso).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }.getOrNull()

private fun utcMillisToIsoDate(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate().toString()

/**
 * Campo che mostra una data (gg/MM/aaaa) e apre un calendario Material3.
 * [value] è la data in formato ISO (yyyy-MM-dd); [onDateChange] riceve null
 * quando l'utente cancella la data.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DatePickerField(
    label: String,
    value: String?,
    onDateChange: (String?) -> Unit,
    modifier: Modifier = Modifier,
    allowClear: Boolean = true,
) {
    var showPicker by remember { mutableStateOf(false) }
    OutlinedPickerField(
        label = label,
        value = value?.let(::formatIsoDate).orEmpty(),
        placeholder = if (allowClear) "Nessuna" else "—",
        onClick = { showPicker = true },
        iconRes = R.drawable.ic_lucide_calendar,
        modifier = modifier,
    )
    if (showPicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = value?.let(::isoDateToUtcMillis),
        )
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let { millis ->
                            onDateChange(utcMillisToIsoDate(millis))
                        }
                        showPicker = false
                    },
                ) { Text("OK") }
            },
            dismissButton = {
                Row {
                    if (allowClear && value != null) {
                        TextButton(
                            onClick = {
                                onDateChange(null)
                                showPicker = false
                            },
                        ) { Text("Cancella") }
                    }
                    TextButton(onClick = { showPicker = false }) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            },
        ) {
            DatePicker(state = pickerState, showModeToggle = false)
        }
    }
}

/**
 * Campo "outlined" cliccabile con label, valore e icona finale:
 * usato per aprire calendari e menu a tendina.
 */
@Composable
private fun OutlinedPickerField(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "—",
    @DrawableRes iconRes: Int = R.drawable.ic_lucide_chevron_down,
) {
    val shape = RoundedCornerShape(14.dp)
    val borderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .border(1.dp, borderColor, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    value.ifBlank { placeholder },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (value.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                painterResource(iconRes),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * Variante di [OutlinedPickerField] con menu a tendina: evidenzia che il valore
 * (es. conto o categoria) è modificabile.
 */
@Composable
private fun OutlinedSelectorField(
    label: String,
    selected: String,
    options: List<Pair<String, String>>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "—",
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        OutlinedPickerField(
            label = label,
            value = selected,
            placeholder = placeholder,
            onClick = { expanded = true },
            iconRes = R.drawable.ic_lucide_chevron_down,
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (value, name) ->
                DropdownMenuItem(
                    text = { Text(name) },
                    onClick = {
                        expanded = false
                        onSelect(value)
                    },
                )
            }
        }
    }
}
