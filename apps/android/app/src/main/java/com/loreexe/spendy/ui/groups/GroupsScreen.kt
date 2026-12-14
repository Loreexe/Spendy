package com.loreexe.spendy.ui.groups

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.loreexe.spendy.R
import com.loreexe.spendy.data.AppMode
import com.loreexe.spendy.data.GroupRepository
import com.loreexe.spendy.data.SessionStore
import com.loreexe.spendy.data.model.GroupDetailDto
import com.loreexe.spendy.data.model.GroupInvitationDto
import com.loreexe.spendy.data.model.GroupNotificationDto
import com.loreexe.spendy.data.model.GroupSummaryDto
import com.loreexe.spendy.ui.components.EmptyState
import com.loreexe.spendy.ui.components.RefreshWhenActive
import com.loreexe.spendy.ui.components.SpendyListSkeleton
import com.loreexe.spendy.ui.util.LatestRequestGate
import com.loreexe.spendy.util.formatCents
import com.loreexe.spendy.util.formatIsoDateItalian
import com.loreexe.spendy.util.parseMoneyToCents
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class GroupListCard(
    val summary: GroupSummaryDto,
    val detail: GroupDetailDto?,
    val pendingShares: Int,
    val netCents: Long,
    val cashCents: Long,
)

data class GroupsUiState(
    val loading: Boolean = true,
    val cards: List<GroupListCard> = emptyList(),
    val invitations: List<GroupInvitationDto> = emptyList(),
    val notifications: List<GroupNotificationDto> = emptyList(),
    val localMode: Boolean = false,
    val error: String? = null,
    val sectionErrors: Map<String, String> = emptyMap(),
    val actionError: String? = null,
    val message: String? = null,
    val saving: Boolean = false,
    val createOpen: Boolean = false,
)

@HiltViewModel
class GroupsViewModel @Inject constructor(
    private val repository: GroupRepository,
    private val sessionStore: SessionStore,
) : ViewModel() {
    private val _state = MutableStateFlow(
        GroupsUiState(localMode = sessionStore.lastMode == AppMode.LOCAL),
    )
    val state: StateFlow<GroupsUiState> = _state.asStateFlow()

    private var loadJob: Job? = null
    private val gate = LatestRequestGate()
    private var lastMeId: Int? = null
    private var loadedOnce = false

    init { load() }

    /** Ricarica al ritorno dal dettaglio o al resume, senza skeleton inutile. */
    fun onActive() {
        if (_state.value.localMode) return
        if (loadJob?.isActive == true) return
        loadInternal(showLoading = !loadedOnce)
    }

    fun load() {
        if (_state.value.localMode) {
            loadedOnce = true
            _state.update { it.copy(loading = false) }
            return
        }
        loadInternal(showLoading = !loadedOnce)
    }

    fun retry() = load()

    private fun loadInternal(showLoading: Boolean) {
        loadJob?.cancel()
        val request = gate.begin()
        loadJob = viewModelScope.launch {
            if (showLoading) {
                _state.update { it.copy(loading = true, error = null) }
            } else {
                _state.update { it.copy(error = null) }
            }
            val previous = _state.value
            // Profilo e elenco gruppi partono insieme, così si risparmia un
            // giro di rete rispetto alla sequenza precedente.
            val meAsync = async { repository.me() }
            val groupsAsync = async { repository.groups() }
            val meResult = meAsync.await()
            meResult.onSuccess { user -> lastMeId = user?.id ?: lastMeId }
            val meId = meResult.getOrNull()?.id ?: lastMeId
            val groupsResult = groupsAsync.await()
            if (!gate.isCurrent(request)) return@launch
            if (groupsResult.isFailure) {
                val message = groupsResult.exceptionOrNull()?.message
                    ?: "Errore nel caricamento dei gruppi."
                val hasData = previous.cards.isNotEmpty() ||
                    previous.invitations.isNotEmpty() ||
                    previous.notifications.isNotEmpty()
                loadedOnce = true
                _state.update {
                    if (hasData) {
                        it.copy(
                            loading = false,
                            error = null,
                            sectionErrors = it.sectionErrors + ("Gruppi" to message),
                        )
                    } else {
                        it.copy(
                            loading = false,
                            error = message,
                            sectionErrors = emptyMap(),
                        )
                    }
                }
                return@launch
            }
            val summaries = groupsResult.getOrThrow()
            val previousById = previous.cards.associateBy { it.summary.id }
            val newErrors = mutableMapOf<String, String>()
            meResult.onFailure {
                newErrors["Profilo"] = it.message ?: "Profilo non aggiornato."
            }
            coroutineScope {
                // Concorrenza limitata: al massimo 4 richieste gruppi in volo
                // invece di 2N+2 tutte insieme; dettaglio e spese di ogni
                // gruppo viaggiano in parallelo tra loro.
                val limit = Semaphore(4)
                val invitationsAsync = async {
                    limit.withPermit { repository.invitations() }
                }
                val notificationsAsync = async {
                    limit.withPermit { repository.notifications() }
                }
                val cardsAsync = summaries.map { group ->
                    async {
                        val localErrors = mutableMapOf<String, String>()
                        val prev = previousById[group.id]
                        val detailAsync = async {
                            limit.withPermit { repository.group(group.id) }
                        }
                        val expensesAsync = async {
                            limit.withPermit { repository.expenses(group.id) }
                        }
                        val detailResult = detailAsync.await()
                        val expensesResult = expensesAsync.await()
                        val detail = GroupLoadPolicy.merge(
                            previous = prev?.detail,
                            result = detailResult,
                            errors = localErrors,
                            section = "Dettaglio ${group.name}",
                            fallbackMessage = "Dettaglio non aggiornato.",
                        )
                        val ownMember = detail?.members?.firstOrNull {
                            it.isActive && it.user == meId
                        }
                        var computedPending: Int? = null
                        expensesResult.onSuccess { expenses ->
                            computedPending = ownMember?.let { member ->
                                expenses.sumOf { expense ->
                                    expense.shares.count { share ->
                                        share.debtorMemberId == member.id &&
                                            share.status == "pending"
                                    }
                                }
                            } ?: 0
                        }.onFailure { error ->
                            localErrors["Spese ${group.name}"] =
                                error.message ?: "Spese non aggiornate."
                        }
                        val netCents = if (detailResult.isSuccess) {
                            parseMoneyToCents(
                                detail?.balances?.members
                                    ?.firstOrNull { it.userId == meId }
                                    ?.net,
                            )
                        } else {
                            prev?.netCents ?: 0L
                        }
                        val cashCents = if (detailResult.isSuccess) {
                            parseMoneyToCents(detail?.balances?.total)
                        } else {
                            prev?.cashCents ?: 0L
                        }
                        val pendingShares = computedPending ?: prev?.pendingShares ?: 0
                        GroupListCard(
                            summary = group,
                            detail = detail,
                            pendingShares = pendingShares,
                            netCents = netCents,
                            cashCents = cashCents,
                        ) to localErrors
                    }
                }
                val invitationsResult = invitationsAsync.await()
                val notificationsResult = notificationsAsync.await()
                if (!gate.isCurrent(request)) return@coroutineScope
                val cardsWithErrors = cardsAsync.awaitAll()
                cardsWithErrors.forEach { (_, errors) -> newErrors.putAll(errors) }
                val invitations = GroupLoadPolicy.merge(
                    previous = previous.invitations,
                    result = invitationsResult,
                    errors = newErrors,
                    section = "Inviti",
                    fallbackMessage = "Inviti non aggiornati.",
                )
                val notifications = GroupLoadPolicy.merge(
                    previous = previous.notifications,
                    result = notificationsResult,
                    errors = newErrors,
                    section = "Notifiche",
                    fallbackMessage = "Notifiche non aggiornate.",
                )
                loadedOnce = true
                _state.update {
                    it.copy(
                        loading = false,
                        cards = cardsWithErrors.map { pair -> pair.first },
                        invitations = invitations,
                        notifications = notifications,
                        error = null,
                        sectionErrors = newErrors,
                    )
                }
            }
        }
    }

    fun openCreate() = _state.update {
        it.copy(createOpen = true, message = null, actionError = null)
    }
    fun closeCreate() {
        if (_state.value.saving) return
        _state.update { it.copy(createOpen = false, actionError = null) }
    }

    fun createGroup(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            _state.update { it.copy(saving = true, actionError = null) }
            repository.createGroup(name.trim())
                .onSuccess {
                    _state.update {
                        it.copy(saving = false, createOpen = false, message = "Gruppo creato.")
                    }
                    loadInternal(showLoading = false)
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(
                            saving = false,
                            actionError = error.message ?: "Creazione non riuscita.",
                        )
                    }
                }
        }
    }

    fun acceptInvitation(invitation: GroupInvitationDto) {
        viewModelScope.launch {
            _state.update { it.copy(saving = true, actionError = null) }
            repository.acceptInvitation(invitation.id)
                .onSuccess {
                    _state.update {
                        it.copy(
                            saving = false,
                            message = "Invito accettato.",
                            invitations = it.invitations.filterNot { inv -> inv.id == invitation.id },
                        )
                    }
                    loadInternal(showLoading = false)
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(
                            saving = false,
                            actionError = error.message ?: "Operazione non riuscita.",
                        )
                    }
                }
        }
    }

    fun declineInvitation(invitation: GroupInvitationDto) {
        viewModelScope.launch {
            _state.update { it.copy(saving = true, actionError = null) }
            repository.declineInvitation(invitation.id)
                .onSuccess {
                    _state.update {
                        it.copy(
                            saving = false,
                            message = "Invito rifiutato.",
                            invitations = it.invitations.filterNot { inv -> inv.id == invitation.id },
                        )
                    }
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(
                            saving = false,
                            actionError = error.message ?: "Operazione non riuscita.",
                        )
                    }
                }
        }
    }

    fun markNotificationsRead() {
        viewModelScope.launch {
            repository.markNotificationsRead()
                .onSuccess {
                    // Aggiornamento locale: niente reload completo della lista.
                    _state.update { current ->
                        current.copy(
                            notifications = current.notifications.map { notification ->
                                if (notification.isRead) {
                                    notification
                                } else {
                                    notification.copy(isRead = true)
                                }
                            },
                        )
                    }
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(actionError = error.message ?: "Operazione non riuscita.")
                    }
                }
        }
    }

    fun removeLocal(groupId: Int) {
        _state.update { state ->
            state.copy(cards = state.cards.filterNot { it.summary.id == groupId })
        }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }
    fun clearActionError() = _state.update { it.copy(actionError = null) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupsScreen(
    onBack: () -> Unit,
    onOpenGroup: (Int) -> Unit,
    removedGroupId: Int? = null,
    onRemovedConsumed: () -> Unit = {},
    viewModel: GroupsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    RefreshWhenActive { viewModel.onActive() }
    LaunchedEffect(removedGroupId) {
        if (removedGroupId != null) {
            viewModel.removeLocal(removedGroupId)
            onRemovedConsumed()
        }
    }
    val unread = state.notifications.count { !it.isRead }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Gruppi")
                        Spacer(Modifier.size(8.dp))
                        BetaBadge()
                    }
                },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text("Indietro") }
                },
                actions = {
                    IconButton(onClick = viewModel::load) {
                        Icon(
                            painterResource(R.drawable.ic_lucide_rotate_ccw),
                            contentDescription = "Aggiorna",
                        )
                    }
                },
            )
        },
        floatingActionButton = {
            if (!state.localMode) {
                FloatingActionButton(onClick = viewModel::openCreate) {
                    Icon(
                        painterResource(R.drawable.ic_lucide_plus),
                        contentDescription = "Nuovo gruppo",
                    )
                }
            }
        },
    ) { padding ->
        when {
            state.localMode -> Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
            ) {
                Text(
                    "Gruppi non disponibili in archivio locale",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Le spese condivise richiedono un account sul server. Passa alla modalità server per usare i gruppi.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            state.loading -> SpendyListSkeleton(
                modifier = Modifier.fillMaxSize().padding(padding),
                rows = 4,
                withHeader = false,
            )

            state.error != null -> Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
            ) {
                Text(
                    state.error ?: "Errore",
                    color = MaterialTheme.colorScheme.error,
                )
                TextButton(onClick = viewModel::load) { Text("Riprova") }
            }

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item { BetaNotice() }
                GroupLoadPolicy.summary(state.sectionErrors)?.let { warning ->
                    item {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                            ),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    warning,
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                                TextButton(onClick = viewModel::retry) { Text("Riprova") }
                            }
                        }
                    }
                }
                state.actionError?.let { error ->
                    item {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                            ),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    error,
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                                TextButton(onClick = viewModel::clearActionError) {
                                    Text("Chiudi")
                                }
                            }
                        }
                    }
                }
                state.message?.let { message ->
                    item {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            ),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    message,
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                TextButton(onClick = viewModel::clearMessage) {
                                    Text("Chiudi")
                                }
                            }
                        }
                    }
                }
                if (state.invitations.isNotEmpty()) {
                    item {
                        GroupCard(title = "Inviti ricevuti") {
                            state.invitations.forEach { invitation ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    GroupAvatar(name = invitation.groupName)
                                    Spacer(Modifier.size(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            invitation.groupName,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            "Invito di ${invitation.invitedByName.ifBlank { "un membro" }} · scade ${formatIsoDateItalian(invitation.expiresAt.take(10))}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    TextButton(
                                        onClick = { viewModel.declineInvitation(invitation) },
                                        enabled = !state.saving,
                                    ) { Text("Rifiuta") }
                                    Button(
                                        onClick = { viewModel.acceptInvitation(invitation) },
                                        enabled = !state.saving,
                                    ) { Text("Accetta") }
                                }
                            }
                        }
                    }
                }
                if (unread > 0 || state.notifications.isNotEmpty()) {
                    item {
                        GroupCard(
                            title = "Notifiche",
                            action = if (unread > 0) {
                                {
                                    TextButton(onClick = viewModel::markNotificationsRead) {
                                        Text("Segna lette")
                                    }
                                }
                            } else null,
                        ) {
                            if (state.notifications.isEmpty()) {
                                Text(
                                    "Nessuna notifica.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            } else {
                                state.notifications.take(5).forEach { notification ->
                                    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                                        Text(
                                            notification.groupName,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            notification.message,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (state.cards.isEmpty() && state.invitations.isEmpty()) {
                    item {
                        EmptyState(
                            illustration = R.drawable.ic_lucide_users,
                            title = "Nessun gruppo ancora",
                            description = "Crea un gruppo per dividere spese, tenere una cassa comune e pareggiare i conti.",
                            actionLabel = "Crea il primo gruppo",
                            onAction = viewModel::openCreate,
                        )
                    }
                } else {
                    items(state.cards, key = { it.summary.id }) { card ->
                        GroupSummaryCard(card = card, onClick = { onOpenGroup(card.summary.id) })
                    }
                }
            }
        }
    }

    if (state.createOpen) {
        CreateGroupDialog(
            saving = state.saving,
            error = state.actionError,
            onDismiss = viewModel::closeCreate,
            onCreate = { name -> viewModel.createGroup(name) },
        )
    }
}

@Composable
private fun GroupSummaryCard(card: GroupListCard, onClick: () -> Unit) {
    Card(onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GroupAvatar(name = card.summary.name)
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        card.summary.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (card.summary.role == "permanent_admin" || card.summary.role == "admin") {
                        Text(
                            "Admin",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                }
                Text(
                    "${card.summary.memberCount} membri · cassa ${formatCents(card.cashCents)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (card.pendingShares > 0) {
                    Text(
                        "${card.pendingShares} quote da accettare",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }
            Text(
                text = formatSignedCents(card.netCents),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = when {
                    card.netCents > 0 -> MaterialTheme.colorScheme.primary
                    card.netCents < 0 -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}

@Composable
fun BetaBadge() {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.tertiaryContainer)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            "BETA",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
        )
    }
}

@Composable
fun BetaNotice() {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
        ),
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Text(
                "Gruppi in beta",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                "Funzionalità disponibile solo in modalità server. I flussi principali ci sono, ma l’esperienza può cambiare nelle prossime versioni.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private val AvatarSeparators = Regex("[\\s._@-]+")

@Composable
fun GroupAvatar(name: String, size: Int = 42) {
    val index = Math.floorMod(name.hashCode(), 3)
    val container = when (index) {
        0 -> MaterialTheme.colorScheme.primaryContainer
        1 -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val content = when (index) {
        0 -> MaterialTheme.colorScheme.onPrimaryContainer
        1 -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(container),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            remember(name) { initials(name) },
            color = content,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
        )
    }
}

private fun initials(name: String): String {
    val parts = name.trim().split(AvatarSeparators).filter { it.isNotBlank() }
    return parts.take(2).mapNotNull { it.firstOrNull()?.uppercaseChar() }
        .joinToString("")
        .ifBlank { "?" }
}

fun formatSignedCents(cents: Long): String =
    when {
        cents > 0 -> "+${formatCents(cents)}"
        cents < 0 -> formatCents(cents)
        else -> "—"
    }

@Composable
fun GroupCard(
    title: String,
    subtitle: String? = null,
    action: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    subtitle?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                action?.invoke()
            }
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun CreateGroupDialog(
    saving: Boolean,
    error: String? = null,
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("Nuovo gruppo") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Dai un nome al gruppo. Potrai invitare le persone dalla sezione Membri.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nome del gruppo") },
                    singleLine = true,
                )
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name) },
                enabled = !saving && name.isNotBlank(),
            ) { Text(if (saving) "Creazione…" else "Crea") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annulla") }
        },
    )
}
