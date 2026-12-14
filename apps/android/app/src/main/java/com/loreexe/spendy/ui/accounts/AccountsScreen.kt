package com.loreexe.spendy.ui.accounts

import android.animation.ValueAnimator
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.loreexe.spendy.R
import com.loreexe.spendy.data.FinanceRepository
import com.loreexe.spendy.data.model.AccountData
import com.loreexe.spendy.ui.components.EmptyState
import com.loreexe.spendy.ui.components.SkeletonBlock
import com.loreexe.spendy.ui.components.SkeletonLine
import com.loreexe.spendy.ui.theme.SpendyMotion
import com.loreexe.spendy.ui.util.AccountDeckPolicy
import com.loreexe.spendy.ui.util.FormParsers
import com.loreexe.spendy.util.formatCents
import com.loreexe.spendy.util.formatLastUsedAt
import com.loreexe.spendy.util.parseMoneyToCents
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Locale
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AccountsUiState(
    val loading: Boolean = true,
    val accounts: List<AccountData> = emptyList(),
    val error: String? = null,
    val saving: Boolean = false,
    val showDialog: Boolean = false,
    val editing: AccountData? = null,
    val dialogError: String? = null,
    val snackbarMessage: String? = null,
    val workingUuid: String? = null,
    val undoMessage: String? = null,
)

@HiltViewModel
class AccountsViewModel @Inject constructor(
    private val repository: FinanceRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(AccountsUiState())
    val state: StateFlow<AccountsUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() = load(showLoading = true)

    private fun load(showLoading: Boolean) {
        viewModelScope.launch {
            _state.update {
                it.copy(
                    loading = showLoading,
                    error = null,
                )
            }
            repository.accounts()
                .onSuccess { accounts ->
                    _state.update { it.copy(loading = false, accounts = accounts) }
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(
                            loading = false,
                            error = error.message ?: "Errore nel caricamento.",
                        )
                    }
                }
        }
    }

    fun showAdd() = _state.update {
        it.copy(showDialog = true, editing = null, dialogError = null)
    }

    fun edit(account: AccountData) = _state.update {
        it.copy(showDialog = true, editing = account, dialogError = null)
    }

    fun hideAdd() = _state.update {
        if (it.saving) it else it.copy(showDialog = false, editing = null, dialogError = null)
    }

    fun create(name: String, type: String, color: String, initialBalance: String) {
        if (name.isBlank()) return
        val initialCents = FormParsers.parseMoneyCentsOrNull(initialBalance)
        if (initialCents == null) {
            _state.update {
                it.copy(dialogError = "Importo iniziale non valido: controlla il valore.")
            }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(saving = true, dialogError = null) }
            repository.createAccount(name, type, color, initialCents)
                .onSuccess {
                    _state.update {
                        it.copy(
                            saving = false,
                            showDialog = false,
                            editing = null,
                            dialogError = null,
                        )
                    }
                    load(showLoading = false)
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

    fun update(
        account: AccountData,
        name: String,
        type: String,
        color: String,
        archived: Boolean,
    ) {
        if (name.isBlank()) return
        viewModelScope.launch {
            _state.update { it.copy(saving = true, dialogError = null) }
            repository.updateAccount(account, name, type, color, archived)
                .onSuccess {
                    _state.update {
                        it.copy(
                            saving = false,
                            showDialog = false,
                            editing = null,
                            dialogError = null,
                        )
                    }
                    load(showLoading = false)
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

    fun setArchived(account: AccountData, archived: Boolean) {
        viewModelScope.launch {
            _state.update { it.copy(workingUuid = account.uuid, error = null) }
            repository.updateAccount(account, account.name, account.type, account.color, archived)
                .onSuccess {
                    _state.update {
                        it.copy(
                            workingUuid = null,
                            snackbarMessage = if (archived) "Conto archiviato" else "Conto riattivato",
                        )
                    }
                    load(showLoading = false)
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(
                            workingUuid = null,
                            snackbarMessage = error.message ?: "Errore nell'operazione.",
                        )
                    }
                }
        }
    }

    fun delete(account: AccountData) {
        viewModelScope.launch {
            _state.update { it.copy(workingUuid = account.uuid, error = null) }
            repository.deleteAccount(account)
                .onSuccess {
                    _state.update {
                        it.copy(workingUuid = null, undoMessage = "Conto eliminato")
                    }
                    load(showLoading = false)
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(
                            workingUuid = null,
                            snackbarMessage = error.message ?: "Errore nell'eliminazione.",
                        )
                    }
                }
        }
    }

    fun undo() {
        viewModelScope.launch {
            repository.undoLastDelete().onSuccess { load(showLoading = false) }
                .onFailure { error -> _state.update { it.copy(snackbarMessage = error.message) } }
            _state.update { it.copy(undoMessage = null) }
        }
    }

    fun clearUndo() = _state.update { it.copy(undoMessage = null) }

    fun clearSnackbar() = _state.update { it.copy(snackbarMessage = null) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AccountsScreen(
    onBack: () -> Unit,
    viewModel: AccountsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val activeAccounts = remember(state.accounts) {
        state.accounts.filter { !it.archived }
    }
    val archivedAccounts = remember(state.accounts) {
        state.accounts.filter { it.archived }
    }
    var selectedUuid by rememberSaveable { mutableStateOf<String?>(null) }
    var showAllAccounts by remember { mutableStateOf(false) }
    var actionAccount by remember { mutableStateOf<AccountData?>(null) }
    var deleteAccount by remember { mutableStateOf<AccountData?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    val reducedMotion = remember { !ValueAnimator.areAnimatorsEnabled() }

    LaunchedEffect(state.loading, activeAccounts.map { it.uuid }) {
        // Durante il caricamento la lista è vuota: non azzerare la selezione
        // ripristinata da rememberSaveable (rotazione/processo).
        if (state.loading) return@LaunchedEffect
        if (activeAccounts.none { it.uuid == selectedUuid }) {
            selectedUuid = activeAccounts.firstOrNull()?.uuid
        }
    }
    val selectedIndex = activeAccounts
        .indexOfFirst { it.uuid == selectedUuid }
        .coerceAtLeast(0)

    LaunchedEffect(state.undoMessage) {
        val message = state.undoMessage ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = message,
            actionLabel = "Annulla",
            duration = SnackbarDuration.Short,
        )
        if (result == SnackbarResult.ActionPerformed) viewModel.undo() else viewModel.clearUndo()
    }
    LaunchedEffect(state.snackbarMessage) {
        val message = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message = message, duration = SnackbarDuration.Short)
        viewModel.clearSnackbar()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.accounts_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = painterResource(R.drawable.ic_lucide_arrow_left),
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_lucide_more_horizontal),
                                contentDescription = stringResource(R.string.accounts_actions),
                            )
                        }
                        DropdownMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.accounts_all)) },
                                leadingIcon = {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_lucide_layers),
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    showAllAccounts = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.accounts_new)) },
                                leadingIcon = {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_lucide_plus),
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    viewModel.showAdd()
                                },
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = viewModel::showAdd,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_lucide_plus),
                    contentDescription = stringResource(R.string.accounts_new),
                )
            }
        },
    ) { padding ->
        when {
            state.loading -> AccountsSkeleton(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            )
            state.error != null -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = state.error.orEmpty(),
                    color = MaterialTheme.colorScheme.error,
                )
                TextButton(onClick = viewModel::load) {
                    Text(stringResource(R.string.retry))
                }
            }
            state.accounts.isEmpty() -> EmptyState(
                illustration = R.drawable.ill_empty_accounts,
                title = stringResource(R.string.empty_accounts_title),
                description = stringResource(R.string.empty_accounts_body),
                actionLabel = stringResource(R.string.accounts_new),
                onAction = viewModel::showAdd,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            )
            else -> BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                // Il mazzo resta fuori dallo scroll quando c'è spazio; su
                // schermi bassi o con font grande la pagina può scorrere e il
                // foglio «Tutti i conti» resta la via accessibile.
                val fontScale = LocalDensity.current.fontScale
                val needsScroll = AccountDeckPolicy.needsPageScroll(
                    maxHeightDp = maxHeight.value,
                    fontScale = fontScale,
                )
                val scrollState = rememberScrollState()
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(
                            if (needsScroll) Modifier.verticalScroll(scrollState)
                            else Modifier,
                        )
                        .padding(bottom = 72.dp),
                ) {
                    AccountsSummary(
                        accounts = activeAccounts,
                        onAllAccounts = { showAllAccounts = true },
                    )
                    if (activeAccounts.isEmpty()) {
                        EmptyActiveAccounts(
                            onAllAccounts = { showAllAccounts = true },
                            onNew = viewModel::showAdd,
                        )
                    } else {
                        AccountMazzo(
                            accounts = activeAccounts,
                            selectedIndex = selectedIndex,
                            reducedMotion = reducedMotion,
                            gestureEnabled = AccountDeckPolicy.deckGestureEnabled(
                                accountCount = activeAccounts.size,
                                needsScroll = needsScroll,
                            ),
                            onSelectIndex = { index ->
                                activeAccounts.getOrNull(index)?.let { selectedUuid = it.uuid }
                            },
                            onEdit = viewModel::edit,
                            onActions = { actionAccount = it },
                        )
                    }
                }
            }
        }
    }

    if (showAllAccounts) {
        AllAccountsSheet(
            activeAccounts = activeAccounts,
            archivedAccounts = archivedAccounts,
            selectedUuid = selectedUuid,
            workingUuid = state.workingUuid,
            onSelect = { account ->
                selectedUuid = account.uuid
                showAllAccounts = false
            },
            onActions = { account ->
                showAllAccounts = false
                actionAccount = account
            },
            onReactivate = { account ->
                showAllAccounts = false
                viewModel.setArchived(account, false)
            },
            onDismiss = { showAllAccounts = false },
        )
    }

    actionAccount?.let { account ->
        AccountActionsSheet(
            account = account,
            working = state.workingUuid == account.uuid,
            onEdit = {
                actionAccount = null
                viewModel.edit(account)
            },
            onArchive = {
                actionAccount = null
                viewModel.setArchived(account, !account.archived)
            },
            onDelete = {
                actionAccount = null
                deleteAccount = account
            },
            onDismiss = { actionAccount = null },
        )
    }

    if (state.showDialog) {
        AccountDialog(
            account = state.editing,
            saving = state.saving,
            error = state.dialogError,
            onDismiss = viewModel::hideAdd,
            onCreate = viewModel::create,
            onUpdate = viewModel::update,
        )
    }

    deleteAccount?.let { account ->
        DeleteAccountDialog(
            account = account,
            onConfirm = {
                viewModel.delete(account)
                deleteAccount = null
            },
            onDismiss = { deleteAccount = null },
        )
    }
}

@Composable
private fun AccountsSummary(
    accounts: List<AccountData>,
    onAllAccounts: () -> Unit,
) {
    val totalCents = accounts.sumOf { it.balanceCents }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(2f)
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 20.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.dashboard_patrimony).uppercase(Locale.ITALY),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.accounts_total_available),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = formatCents(totalCents),
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = 30.sp,
                        lineHeight = 36.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-1.2).sp,
                    ),
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
            OutlinedButton(
                onClick = onAllAccounts,
                shape = CircleShape,
                border = BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.outline.copy(alpha = 0.7f),
                ),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier.heightIn(min = 44.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_lucide_layers),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = stringResource(R.string.accounts_all),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        DistributionBar(accounts)
    }
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
    )
}

@Composable
private fun DistributionBar(accounts: List<AccountData>) {
    val total = accounts.sumOf { it.balanceCents }
    val visuals = remember(accounts) { accountVisuals(accounts) }
    val description = accounts.joinToString(separator = ", ") {
        "${it.name} ${formatCents(it.balanceCents)}"
    }
    val label = stringResource(R.string.accounts_distribution, description)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
            .semantics { contentDescription = label },
    ) {
        if (total > 0L) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                accounts.forEachIndexed { index, account ->
                    if (account.balanceCents > 0L) {
                        Box(
                            modifier = Modifier
                                .weight(account.balanceCents.toFloat())
                                .fillMaxHeight()
                                .background(visuals[index].aura),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountMazzo(
    accounts: List<AccountData>,
    selectedIndex: Int,
    reducedMotion: Boolean,
    gestureEnabled: Boolean,
    onSelectIndex: (Int) -> Unit,
    onEdit: (AccountData) -> Unit,
    onActions: (AccountData) -> Unit,
) {
    val visuals = remember(accounts) { accountVisuals(accounts) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var baseIndex by remember { mutableIntStateOf(selectedIndex) }
    var progress by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var animationJob by remember { mutableStateOf<Job?>(null) }
    val currentProgress by rememberUpdatedState(progress)
    val cardCameraDistance = with(density) { 18.dp.toPx() }
    val darkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f

    LaunchedEffect(selectedIndex, accounts.size) {
        if (!dragging && progress == 0f) {
            baseIndex = selectedIndex.coerceIn(0, accounts.lastIndex.coerceAtLeast(0))
        }
    }

    val activeIndex = DeckMotion.activeIndex(baseIndex, progress, accounts.size)
    val activeAccount = accounts[activeIndex]
    val activeVisual = visuals[activeIndex]
    val aura by animateColorAsState(
        targetValue = activeVisual.aura,
        animationSpec = tween(if (reducedMotion) 0 else SpendyMotion.AuraMs),
        label = "account-aura",
    )

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val cardWidth = minOf(maxWidth - 48.dp, 300.dp)
        val maxObjectHeight = accounts.indices.maxOf { index ->
            accountObjectHeight(cardWidth, visuals[index]).value
        }.dp
        val unitFactor = cardWidth.value / DeckMotion.ReferenceWidth
        val deckHeight = maxObjectHeight + 16.dp + 90.dp * unitFactor
        val deckHeightPx = with(density) { deckHeight.toPx() }
        val description = stringResource(
            R.string.accounts_card_position,
            activeAccount.name,
            activeIndex + 1,
            accounts.size,
        )
        val previousLabel = stringResource(R.string.accounts_previous)
        val nextLabel = stringResource(R.string.accounts_next)
        val canCycle = accounts.size > 1
        val actions = buildList {
            if (canCycle) {
                add(
                    CustomAccessibilityAction(previousLabel) {
                        onSelectIndex(DeckMotion.previousIndex(activeIndex, accounts.size))
                        true
                    },
                )
                add(
                    CustomAccessibilityAction(nextLabel) {
                        onSelectIndex(DeckMotion.nextIndex(activeIndex, accounts.size))
                        true
                    },
                )
            }
        }

        Column(modifier = Modifier.fillMaxWidth().zIndex(1f)) {
            Spacer(Modifier.height(18.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(deckHeight)
                    .semantics {
                        contentDescription = description
                        customActions = actions
                    }
                    .pointerInput(gestureEnabled, accounts.size, selectedIndex, deckHeightPx) {
                        if (!gestureEnabled) return@pointerInput
                        var direction = 0
                        var accumulated = 0f
                        detectVerticalDragGestures(
                            onDragStart = {
                                animationJob?.cancel()
                                accumulated = 0f
                                direction = 0
                                dragging = true
                                baseIndex = selectedIndex
                                progress = 0f
                            },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                if (direction == 0) {
                                    direction = when {
                                        dragAmount < 0f -> 1
                                        dragAmount > 0f -> -1
                                        else -> 0
                                    }
                                    if (direction < 0 && canCycle) {
                                        baseIndex = DeckMotion.previousIndex(
                                            selectedIndex,
                                            accounts.size,
                                        )
                                        progress = 1f
                                    }
                                }
                                accumulated += dragAmount
                                when {
                                    direction > 0 && canCycle -> {
                                        progress = DeckMotion.dragProgress(
                                            accumulated = accumulated,
                                            deckHeightPx = deckHeightPx,
                                            forward = true,
                                        )
                                    }
                                    direction < 0 && canCycle -> {
                                        progress = DeckMotion.dragProgress(
                                            accumulated = accumulated,
                                            deckHeightPx = deckHeightPx,
                                            forward = false,
                                        )
                                    }
                                }
                            },
                            onDragEnd = {
                                val threshold = 0.3f
                                val current = progress
                                val goNext = direction > 0 &&
                                    canCycle &&
                                    current > threshold
                                val goPrevious = direction < 0 &&
                                    canCycle &&
                                    current < 1f - threshold
                                if (reducedMotion) {
                                    // Animazioni di sistema disattivate: nessuna
                                    // coreografia, si passa subito alla carta finale.
                                    when {
                                        goNext -> {
                                            val next = DeckMotion.nextIndex(
                                                selectedIndex,
                                                accounts.size,
                                            )
                                            baseIndex = next
                                            progress = 0f
                                            dragging = false
                                            onSelectIndex(next)
                                        }
                                        goPrevious -> {
                                            val previous = DeckMotion.previousIndex(
                                                selectedIndex,
                                                accounts.size,
                                            )
                                            baseIndex = previous
                                            progress = 0f
                                            dragging = false
                                            onSelectIndex(previous)
                                        }
                                        else -> {
                                            baseIndex = selectedIndex
                                            progress = 0f
                                            dragging = false
                                        }
                                    }
                                } else {
                                    when {
                                        goNext -> {
                                            animateProgress(
                                                scope = scope,
                                                from = current,
                                                to = 1f,
                                                setProgress = { progress = it },
                                                onRunning = { animationJob = it },
                                                onFinished = {
                                                    val next = DeckMotion.nextIndex(
                                                        selectedIndex,
                                                        accounts.size,
                                                    )
                                                    baseIndex = next
                                                    progress = 0f
                                                    dragging = false
                                                    onSelectIndex(next)
                                                },
                                            )
                                        }
                                        goPrevious -> {
                                            animateProgress(
                                                scope = scope,
                                                from = current,
                                                to = 0f,
                                                setProgress = { progress = it },
                                                onRunning = { animationJob = it },
                                                onFinished = {
                                                    val previous = DeckMotion.previousIndex(
                                                        selectedIndex,
                                                        accounts.size,
                                                    )
                                                    baseIndex = previous
                                                    progress = 0f
                                                    dragging = false
                                                    onSelectIndex(previous)
                                                },
                                            )
                                        }
                                        else -> {
                                            val target =
                                                if (direction < 0 && canCycle) 1f else 0f
                                            animateProgress(
                                                scope = scope,
                                                from = current,
                                                to = target,
                                                setProgress = { progress = it },
                                                onRunning = { animationJob = it },
                                                onFinished = {
                                                    baseIndex = selectedIndex
                                                    progress = 0f
                                                    dragging = false
                                                },
                                            )
                                        }
                                    }
                                }
                            },
                            onDragCancel = {
                                val target =
                                    if (direction < 0 && canCycle) 1f else 0f
                                animateProgress(
                                    scope = scope,
                                    from = currentProgress,
                                    to = target,
                                    reducedMotion = reducedMotion,
                                    setProgress = { progress = it },
                                    onRunning = { animationJob = it },
                                    onFinished = {
                                        baseIndex = selectedIndex
                                        progress = 0f
                                        dragging = false
                                    },
                                )
                            },
                        )
                    },
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset(y = 20.dp)
                        .width(cardWidth * 1.15f)
                        .height(cardWidth * 1.02f)
                        .drawBehind {
                            drawRect(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        aura.copy(alpha = if (darkTheme) 0.34f else 0.22f),
                                        Color.Transparent,
                                    ),
                                    center = androidx.compose.ui.geometry.Offset(
                                        size.width / 2f,
                                        size.height * 0.46f,
                                    ),
                                    radius = size.width.coerceAtLeast(size.height) * 0.56f,
                                ),
                            )
                        },
                )

                accounts.forEachIndexed { index, account ->
                    val step = deckRank(index, baseIndex, accounts.size)
                    // Il mazzo mostra la carta attiva e le tre successive:
                    // evita di disegnare l'intero elenco fuori dal proprio profilo.
                    if (step > 3) return@forEachIndexed
                    val eased = DeckMotion.easedProgress(progress)
                    val isTop = step == 0
                    val pose = if (isTop) {
                        DeckMotion.poseAt(progress)
                    } else {
                        DeckMotion.underPose((step - eased).coerceAtLeast(0f))
                    }
                    val scaled = pose.scaledBy(cardWidth.value)
                    val dim = when {
                        isTop && progress >= DeckMotion.UnderThreshold -> 0.22f
                        isTop -> 0f
                        else -> ((step - eased).coerceAtLeast(0f) * 0.04f).coerceAtMost(0.2f)
                    }
                    val cardZ = if (isTop) {
                        if (progress >= DeckMotion.UnderThreshold) 0f else 100f
                    } else {
                        90f - (step - eased).coerceAtLeast(0f) * 10f
                    }
                    val objectHeight = accountObjectHeight(cardWidth, visuals[index])
                    AccountObject(
                        account = account,
                        visual = visuals[index],
                        dim = dim,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .offset(y = 16.dp)
                            .width(cardWidth)
                            .height(objectHeight)
                            .graphicsLayer {
                                translationX = with(density) { scaled.x.dp.toPx() }
                                translationY = with(density) { scaled.y.dp.toPx() }
                                scaleX = pose.scale
                                scaleY = pose.scale
                                rotationX = pose.rotationX
                                rotationZ = pose.rotationZ
                                transformOrigin = TransformOrigin(0.5f, 0f)
                                cameraDistance = cardCameraDistance
                            }
                            .zIndex(cardZ),
                    )
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 10.dp)
                        .zIndex(200f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    repeat(accounts.size) { index ->
                        val selected = index == activeIndex
                        val dotHeight by animateDpAsState(
                            targetValue = if (selected) 17.dp else 3.dp,
                            animationSpec = tween(if (reducedMotion) 0 else 180),
                            label = "account-dot-height",
                        )
                        val dotColor by animateColorAsState(
                            targetValue = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                            },
                            animationSpec = tween(if (reducedMotion) 0 else 180),
                            label = "account-dot-color",
                        )
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(dotHeight)
                                .clip(CircleShape)
                                .background(dotColor),
                        )
                    }
                }
            }

            Crossfade(
                targetState = activeIndex,
                animationSpec = tween(if (reducedMotion) 0 else SpendyMotion.DetailMs),
                label = "account-detail",
                modifier = Modifier
                    .fillMaxWidth()
                    .zIndex(2f)
                    .background(MaterialTheme.colorScheme.background),
            ) { index ->
                val account = accounts.getOrNull(index) ?: activeAccount
                AccountDetail(
                    account = account,
                    onEdit = { onEdit(account) },
                    onActions = { onActions(account) },
                )
            }
        }
    }
}

private fun animateProgress(
    scope: kotlinx.coroutines.CoroutineScope,
    from: Float,
    to: Float,
    reducedMotion: Boolean = false,
    setProgress: (Float) -> Unit,
    onRunning: (Job?) -> Unit,
    onFinished: () -> Unit,
) {
    if (reducedMotion || abs(to - from) < 0.001f) {
        setProgress(to)
        onFinished()
        return
    }
    val duration = (SpendyMotion.SceneMs * abs(to - from))
        .roundToInt()
        .coerceAtLeast(180)
    onRunning(
        scope.launch {
            animate(
                initialValue = from,
                targetValue = to,
                animationSpec = tween(durationMillis = duration, easing = LinearEasing),
            ) { value, _ ->
                setProgress(value)
            }
            setProgress(to)
            onFinished()
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccountDetail(
    account: AccountData,
    onEdit: () -> Unit,
    onActions: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(top = 10.dp, bottom = 6.dp),
    ) {
        Text(
            text = account.name,
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = formatCents(account.balanceCents),
            style = MaterialTheme.typography.headlineLarge.copy(
                fontSize = 40.sp,
                lineHeight = 44.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-1.8).sp,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = stringResource(
                R.string.accounts_last_used,
                formatLastUsedAt(account.lastUsedAt),
            ),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            modifier = Modifier.padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            OutlinedButton(
                onClick = onEdit,
                shape = CircleShape,
                border = BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f),
                ),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
                contentPadding = PaddingValues(horizontal = 13.dp, vertical = 8.dp),
                modifier = Modifier.heightIn(min = 44.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_lucide_pencil),
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.accounts_edit),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
            }
            OutlinedButton(
                onClick = onActions,
                shape = CircleShape,
                border = BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f),
                ),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
                contentPadding = PaddingValues(horizontal = 13.dp, vertical = 8.dp),
                modifier = Modifier.heightIn(min = 44.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_lucide_more_horizontal),
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.accounts_actions),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
            }
        }
    }
}

@Composable
private fun EmptyActiveAccounts(
    onAllAccounts: () -> Unit,
    onNew: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.accounts_empty_active_title),
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            text = stringResource(R.string.accounts_empty_active_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = onNew) { Text(stringResource(R.string.accounts_new)) }
        TextButton(onClick = onAllAccounts) { Text(stringResource(R.string.accounts_all)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AllAccountsSheet(
    activeAccounts: List<AccountData>,
    archivedAccounts: List<AccountData>,
    selectedUuid: String?,
    workingUuid: String?,
    onSelect: (AccountData) -> Unit,
    onActions: (AccountData) -> Unit,
    onReactivate: (AccountData) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val allAccounts = activeAccounts + archivedAccounts
    val colors = allAccounts
        .zip(accountVisuals(allAccounts))
        .associate { (account, visual) -> account.uuid to visual.aura }
    val finish: (() -> Unit) -> Unit = { action ->
        if (!sheetState.isVisible) {
            action()
        } else {
            scope.launch { sheetState.hide() }.invokeOnCompletion { action() }
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.accounts_all_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = activeAccounts.size.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(6.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 430.dp),
            ) {
                items(activeAccounts, key = { "active-${it.uuid}" }) { account ->
                    AccountListRow(
                        account = account,
                        selected = account.uuid == selectedUuid,
                        working = account.uuid == workingUuid,
                        dotColor = colors[account.uuid] ?: accountColorPreview(account.color),
                        onClick = { finish { onSelect(account) } },
                        onActions = { finish { onActions(account) } },
                    )
                }
                if (archivedAccounts.isNotEmpty()) {
                    item {
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.accounts_archived_title,
                                    archivedAccounts.size,
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    items(archivedAccounts, key = { "archived-${it.uuid}" }) { account ->
                        AccountListRow(
                            account = account,
                            selected = false,
                            working = account.uuid == workingUuid,
                            dotColor = colors[account.uuid] ?: accountColorPreview(account.color),
                            onClick = { finish { onActions(account) } },
                            onActions = { finish { onActions(account) } },
                            onReactivate = { finish { onReactivate(account) } },
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { finish(onDismiss) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            ) {
                Text(stringResource(R.string.accounts_close))
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun AccountListRow(
    account: AccountData,
    selected: Boolean,
    working: Boolean,
    dotColor: Color,
    onClick: () -> Unit,
    onActions: () -> Unit,
    onReactivate: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                } else {
                    Color.Transparent
                },
            )
            .clickable(enabled = !working, onClick = onClick)
            .padding(start = 8.dp, top = 8.dp, bottom = 8.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = account.name,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${stringResource(accountTypeLabelRes(account.type))} · " +
                    formatLastUsedAt(account.lastUsedAt),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = if (selected) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = formatCents(account.balanceCents),
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            maxLines = 1,
        )
        if (onReactivate != null) {
            TextButton(
                onClick = onReactivate,
                enabled = !working,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
            ) {
                Text(
                    text = stringResource(R.string.accounts_unarchive),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
            }
        }
        IconButton(
            onClick = onActions,
            enabled = !working,
            modifier = Modifier.size(40.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_lucide_more_horizontal),
                contentDescription = stringResource(R.string.accounts_card_actions, account.name),
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountActionsSheet(
    account: AccountData,
    working: Boolean,
    onEdit: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val finish: (() -> Unit) -> Unit = { action ->
        if (!sheetState.isVisible) {
            action()
        } else {
            scope.launch { sheetState.hide() }.invokeOnCompletion { action() }
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(accountTypeLabelRes(account.type))
                            .uppercase(Locale.ITALY),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp,
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = account.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = formatCents(account.balanceCents),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                    ),
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
            SheetActionRow(
                label = stringResource(R.string.accounts_edit),
                icon = R.drawable.ic_lucide_pencil,
                enabled = !working,
                onClick = { finish(onEdit) },
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
            SheetActionRow(
                label = stringResource(
                    if (account.archived) R.string.accounts_unarchive else R.string.accounts_archive,
                ),
                icon = if (account.archived) {
                    R.drawable.ic_lucide_rotate_ccw
                } else {
                    R.drawable.ic_lucide_archive
                },
                enabled = !working,
                onClick = { finish(onArchive) },
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
            SheetActionRow(
                label = stringResource(R.string.delete),
                icon = R.drawable.ic_lucide_trash_2,
                enabled = !working,
                danger = true,
                onClick = { finish(onDelete) },
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { finish(onDismiss) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            ) {
                Text(stringResource(R.string.cancel))
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun SheetActionRow(
    label: String,
    icon: Int,
    enabled: Boolean,
    onClick: () -> Unit,
    danger: Boolean = false,
) {
    val color = if (danger) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = if (danger) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = color,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccountDialog(
    account: AccountData?,
    saving: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onCreate: (String, String, String, String) -> Unit,
    onUpdate: (AccountData, String, String, String, Boolean) -> Unit,
) {
    val initialType = when (account?.type) {
        "checking", "bank" -> "checking"
        "card" -> "card"
        "other" -> "other"
        else -> "cash"
    }
    val formKey = account?.uuid ?: "new"
    var name by rememberSaveable(formKey) { mutableStateOf(account?.name ?: "") }
    var type by rememberSaveable(formKey) { mutableStateOf(initialType) }
    var color by rememberSaveable(formKey) {
        mutableStateOf(
            account?.color?.ifBlank { defaultAccountColor(initialType) }
                ?: defaultAccountColor(initialType),
        )
    }
    var initial by rememberSaveable(formKey) { mutableStateOf("0.00") }
    var archived by rememberSaveable(formKey) { mutableStateOf(account?.archived ?: false) }
    val initialCents = if (account == null) FormParsers.parseMoneyCentsOrNull(initial) else 0L
    val types = listOf(
        "cash" to R.string.account_type_cash,
        "checking" to R.string.account_type_checking,
        "card" to R.string.account_type_card,
        "other" to R.string.account_type_other,
    )
    val colors = accountColorChoices(type)
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = {
            Text(
                stringResource(
                    if (account == null) R.string.accounts_create_title
                    else R.string.accounts_edit_title,
                ),
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.account_name)) },
                    singleLine = true,
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = stringResource(R.string.account_type_label).uppercase(Locale.ITALY),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    types.forEach { (key, label) ->
                        FilterChip(
                            selected = type == key,
                            onClick = {
                                type = key
                                if (accountColorChoices(key).none { it.value == color }) {
                                    color = defaultAccountColor(key)
                                }
                            },
                            enabled = !saving,
                            label = { Text(stringResource(label)) },
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.account_color_label).uppercase(Locale.ITALY),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    colors.forEach { choice ->
                        FilterChip(
                            selected = color == choice.value,
                            onClick = { color = choice.value },
                            enabled = !saving,
                            leadingIcon = {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(accountColorPreview(choice.value)),
                                )
                            },
                            label = { Text(stringResource(choice.labelRes)) },
                        )
                    }
                }
                if (account == null) {
                    OutlinedTextField(
                        value = initial,
                        onValueChange = { initial = it },
                        label = { Text(stringResource(R.string.account_initial)) },
                        singleLine = true,
                        enabled = !saving,
                        isError = initial.isNotBlank() && initialCents == null,
                        supportingText = {
                            if (initial.isNotBlank() && initialCents == null) {
                                Text("Importo non valido.")
                            }
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.accounts_archived_hint),
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = archived,
                            onCheckedChange = { archived = it },
                            enabled = !saving,
                        )
                    }
                }
                error?.let {
                    Text(
                        text = it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (account == null) onCreate(name, type, color, initial)
                    else onUpdate(account, name, type, color, archived)
                },
                enabled = name.isNotBlank() &&
                    (account != null || initialCents != null) &&
                    !saving,
            ) {
                if (saving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.accounts_saving))
                } else {
                    Text(stringResource(R.string.save))
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !saving,
            ) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
private fun DeleteAccountDialog(
    account: AccountData,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.accounts_delete_title)) },
        text = {
            Text(stringResource(R.string.accounts_delete_body, account.name))
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
            ) {
                Text(stringResource(R.string.accounts_delete_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun AccountsSkeleton(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SkeletonLine(widthFraction = 0.28f, height = 10.dp)
                SkeletonLine(widthFraction = 0.34f, height = 10.dp)
                SkeletonBlock(
                    modifier = Modifier
                        .fillMaxWidth(0.58f)
                        .height(38.dp),
                    shape = RoundedCornerShape(10.dp),
                )
            }
            SkeletonBlock(
                modifier = Modifier
                    .width(104.dp)
                    .height(44.dp),
                shape = CircleShape,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            repeat(4) {
                SkeletonBlock(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    shape = CircleShape,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(270.dp),
        ) {
            SkeletonBlock(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth(0.84f)
                    .height(180.dp)
                    .offset(y = 28.dp)
                    .graphicsLayer {
                        scaleX = 0.9f
                        scaleY = 0.9f
                    },
                shape = RoundedCornerShape(22.dp),
            )
            SkeletonBlock(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth(0.88f)
                    .height(185.dp)
                    .offset(y = 15.dp)
                    .graphicsLayer {
                        scaleX = 0.95f
                        scaleY = 0.95f
                    },
                shape = RoundedCornerShape(22.dp),
            )
            SkeletonBlock(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth(0.9f)
                    .height(190.dp),
                shape = RoundedCornerShape(22.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        SkeletonLine(widthFraction = 0.4f, height = 12.dp)
        SkeletonBlock(
            modifier = Modifier
                .fillMaxWidth(0.62f)
                .height(38.dp),
            shape = RoundedCornerShape(10.dp),
        )
        SkeletonLine(widthFraction = 0.5f, height = 10.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            SkeletonBlock(
                modifier = Modifier
                    .width(112.dp)
                    .height(44.dp),
                shape = CircleShape,
            )
            SkeletonBlock(
                modifier = Modifier
                    .width(92.dp)
                    .height(44.dp),
                shape = CircleShape,
            )
        }
    }
}
