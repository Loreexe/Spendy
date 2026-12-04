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
import com.loreexe.spendy.ui.components.SpendyListSkeleton
import com.loreexe.spendy.util.formatCents
import com.loreexe.spendy.util.formatIsoDateItalian
import com.loreexe.spendy.util.parseMoneyToCents
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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

    init { load() }

    fun load() {
        if (_state.value.localMode) {
            _state.update { it.copy(loading = false) }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val me = repository.me().getOrNull()
            val groups = repository.groups()
            groups.onFailure { error ->
                _state.update { it.copy(loading = false, error = error.message) }
                return@launch
            }
            val cards = coroutineScope {
                groups.getOrThrow().map { group ->
                    async {
                        val detail = repository.group(group.id).getOrNull()
                        val expenses = repository.expenses(group.id).getOrNull().orEmpty()
                        val ownMember = detail?.members?.firstOrNull {
                            it.isActive && it.user == me?.id
                        }
                        GroupListCard(
                            summary = group,
                            detail = detail,
                            pendingShares = ownMember?.let { member ->
                                expenses.sumOf { expense ->
                                    expense.shares.count { share ->
                                        share.debtorMemberId == member.id &&
                                            share.status == "pending"
                                    }
                                }
                            } ?: 0,
                            netCents = parseMoneyToCents(
                                detail?.balances?.members
                                    ?.firstOrNull { it.userId == me?.id }
                                    ?.net,
                            ),
                            cashCents = parseMoneyToCents(detail?.balances?.total),
                        )
                    }
                }.awaitAll()
            }
            val invitations = repository.invitations().getOrDefault(emptyList())
            val notifications = repository.notifications().getOrDefault(emptyList())
            _state.update {
                it.copy(
                    loading = false,
                    cards = cards,
                    invitations = invitations,
                    notifications = notifications,
                    error = null,
                )
            }
        }
    }

    fun openCreate() = _state.update { it.copy(createOpen = true, message = null) }
    fun closeCreate() = _state.update { it.copy(createOpen = false) }

    fun createGroup(name: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            _state.update { it.copy(saving = true, error = null) }
            repository.createGroup(name.trim())
                .onSuccess {
                    _state.update {
                        it.copy(saving = false, createOpen = false, message = "Gruppo creato.")
                    }
                    load()
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(
                            saving = false,
                            createOpen = false,
                            error = error.message,
                        )
                    }
                }
        }
    }

    fun acceptInvitation(invitation: GroupInvitationDto) {
        viewModelScope.launch {
            _state.update { it.copy(saving = true, error = null) }
            repository.acceptInvitation(invitation.id)
                .onSuccess {
                    _state.update {
                        it.copy(saving = false, message = "Invito accettato.")
                    }
                    load()
                }
                .onFailure { error ->
                    _state.update { it.copy(saving = false, error = error.message) }
                }
        }
    }

    fun declineInvitation(invitation: GroupInvitationDto) {
        viewModelScope.launch {
            _state.update { it.copy(saving = true, error = null) }
            repository.declineInvitation(invitation.id)
                .onSuccess {
                    _state.update {
                        it.copy(saving = false, message = "Invito rifiutato.")
                    }
                    load()
                }
                .onFailure { error ->
                    _state.update { it.copy(saving = false, error = error.message) }
                }
        }
    }

    fun markNotificationsRead() {
        viewModelScope.launch {
            repository.markNotificationsRead().onSuccess { load() }
        }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupsScreen(
    onBack: () -> Unit,
    onOpenGroup: (Int) -> Unit,
    viewModel: GroupsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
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
            initials(name),
            color = content,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
        )
    }
}

private fun initials(name: String): String {
    val parts = name.trim().split(Regex("[\\s._@-]+")).filter { it.isNotBlank() }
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
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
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
