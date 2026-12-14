package com.loreexe.spendy.ui.groups

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.loreexe.spendy.R
import com.loreexe.spendy.data.model.AccountData
import com.loreexe.spendy.data.model.GroupAccountDto
import com.loreexe.spendy.data.model.GroupCashRequestDto
import com.loreexe.spendy.data.model.GroupExpenseDto
import com.loreexe.spendy.data.model.GroupInvitationDto
import com.loreexe.spendy.data.model.GroupMemberDto
import com.loreexe.spendy.data.model.GroupSettlementDto
import com.loreexe.spendy.data.model.GroupShareDto
import com.loreexe.spendy.ui.components.SpendyListSkeleton
import com.loreexe.spendy.ui.movements.Selector
import com.loreexe.spendy.util.formatCents
import com.loreexe.spendy.util.formatIsoDateItalian
import com.loreexe.spendy.util.parseMoneyToCents
import java.time.LocalDate

private val groupTabs = listOf("Bacheca", "Saldi", "Cassa", "Membri")

private const val EXPENSES_PREVIEW = 12
private const val SETTLEMENTS_PREVIEW = 10
private const val CASH_PREVIEW = 10

/** Anteprima espandibile: «Mostra tutti» mostra sempre l'elenco completo con il conteggio. */
private fun <T> previewItems(items: List<T>, expanded: Boolean, limit: Int): List<T> =
    if (expanded || items.size <= limit) items else items.subList(0, limit)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupDetailScreen(
    groupId: Int,
    onBack: () -> Unit,
    onGroupExited: (Int) -> Unit = { onBack() },
    viewModel: GroupDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val admin = GroupDetailViewModel.isAdmin(state)
    val permanentAdmin = GroupDetailViewModel.isPermanentAdmin(state)
    val ownMember = GroupDetailViewModel.ownMember(state)
    val group = state.group

    var confirmDeleteExpense by remember { mutableStateOf<GroupExpenseDto?>(null) }
    var confirmRemoveMember by remember { mutableStateOf<GroupMemberDto?>(null) }
    var confirmTransfer by remember { mutableStateOf<GroupMemberDto?>(null) }
    var confirmLeave by remember { mutableStateOf(false) }
    var confirmDeleteGroup by remember { mutableStateOf(false) }
    var showAllExpenses by rememberSaveable { mutableStateOf(false) }
    var showAllSettlements by rememberSaveable { mutableStateOf(false) }
    var showAllCash by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.exited) {
        if (state.exited) onGroupExited(groupId)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            group?.name ?: "Gruppo",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        BetaBadge()
                    }
                },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text("Indietro") }
                },
                actions = {
                    IconButton(onClick = { viewModel.load() }) {
                        Icon(
                            painterResource(R.drawable.ic_lucide_rotate_ccw),
                            contentDescription = "Aggiorna",
                        )
                    }
                    if (admin) {
                        IconButton(onClick = { viewModel.openDialog("settings") }) {
                            Icon(
                                painterResource(R.drawable.ic_lucide_settings),
                                contentDescription = "Impostazioni gruppo",
                            )
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            val action = when (state.tab) {
                0 -> "expense"
                1 -> "settlement"
                2 -> "cash"
                else -> if (admin) "invite" else null
            }
            if (action != null) {
                FloatingActionButton(onClick = { viewModel.openDialog(action) }) {
                    Icon(
                        painterResource(R.drawable.ic_lucide_plus),
                        contentDescription = "Aggiungi",
                    )
                }
            }
        },
    ) { padding ->
        when {
            state.loading -> SpendyListSkeleton(
                modifier = Modifier.fillMaxSize().padding(padding),
                rows = 5,
                withHeader = false,
            )
            state.error != null && group == null -> Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
            ) {
                Text(
                    state.error ?: "Errore",
                    color = MaterialTheme.colorScheme.error,
                )
                TextButton(onClick = { viewModel.load() }) { Text("Riprova") }
            }
            group == null -> Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Text("Gruppo non trovato.")
            }
            else -> Column(modifier = Modifier.fillMaxSize().padding(padding)) {
                GroupTabs(selected = state.tab, onSelect = viewModel::selectTab)
                state.message?.let { message ->
                    MessageCard(message, onClose = viewModel::clearMessage)
                }
                GroupLoadPolicy.summary(state.sectionErrors)?.let { warning ->
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                        ),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                warning,
                                modifier = Modifier.weight(1f),
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            TextButton(onClick = viewModel::retry) { Text("Riprova") }
                        }
                    }
                }
                state.error?.let { error ->
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                        ),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                error,
                                modifier = Modifier.weight(1f),
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            TextButton(onClick = viewModel::retry) { Text("Riprova") }
                        }
                    }
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 92.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    when (state.tab) {
                        0 -> bachecaContent(
                            state = state,
                            admin = admin,
                            ownMember = ownMember,
                            viewModel = viewModel,
                            showAllExpenses = showAllExpenses,
                            onShowAllExpenses = { showAllExpenses = true },
                            showAllSettlements = showAllSettlements,
                            onShowAllSettlements = { showAllSettlements = true },
                            showAllCash = showAllCash,
                            onShowAllCash = { showAllCash = true },
                            onDeleteExpense = { confirmDeleteExpense = it },
                        )
                        1 -> saldiContent(
                            state = state,
                            ownMember = ownMember,
                            onNewSettlement = { viewModel.openDialog("settlement") },
                        )
                        2 -> cassaContent(
                            state = state,
                            admin = admin,
                            ownMember = ownMember,
                            viewModel = viewModel,
                            showAllCash = showAllCash,
                            onShowAllCash = { showAllCash = true },
                        )
                        else -> membriContent(
                            state = state,
                            admin = admin,
                            permanentAdmin = permanentAdmin,
                            ownMember = ownMember,
                            viewModel = viewModel,
                            onRemove = { confirmRemoveMember = it },
                            onTransfer = { confirmTransfer = it },
                            onLeave = { confirmLeave = true },
                        )
                    }
                }
            }
        }
    }

    when (state.dialog) {
        "expense" -> NewExpenseDialog(
            state = state,
            ownMember = ownMember,
            saving = state.saving,
            error = state.error,
            onDismiss = viewModel::closeDialog,
            onCreate = { amount, description, source, accountId, participants ->
                viewModel.createExpense(amount, description, source, accountId, participants)
            },
        )
        "settlement" -> NewSettlementDialog(
            state = state,
            ownMember = ownMember,
            admin = admin,
            saving = state.saving,
            error = state.error,
            onDismiss = viewModel::closeDialog,
            onCreate = { from, to, amount, note ->
                viewModel.createSettlement(from, to, amount, note)
            },
        )
        "account" -> NewGroupAccountDialog(
            saving = state.saving,
            error = state.error,
            onDismiss = viewModel::closeDialog,
            onCreate = { name, type, color -> viewModel.createAccount(name, type, color) },
        )
        "topup" -> TopupDialog(
            state = state,
            saving = state.saving,
            error = state.error,
            onDismiss = viewModel::closeDialog,
            onConfirm = { accountId, personalId, amount, description ->
                viewModel.topup(accountId, personalId, amount, description)
            },
        )
        "cash" -> NewCashRequestDialog(
            state = state,
            ownMember = ownMember,
            saving = state.saving,
            error = state.error,
            onDismiss = viewModel::closeDialog,
            onCreate = { kind, accountId, amount, description, expenseId ->
                viewModel.createCashRequest(kind, accountId, amount, description, expenseId)
            },
        )
        "invite" -> InviteDialog(
            saving = state.saving,
            error = state.error,
            onDismiss = viewModel::closeDialog,
            onInvite = viewModel::inviteMember,
        )
        "settings" -> GroupSettingsDialog(
            state = state,
            saving = state.saving,
            permanentAdmin = permanentAdmin,
            error = state.error,
            onDismiss = viewModel::closeDialog,
            onSave = { name, defaultAccountId ->
                viewModel.renameGroup(name, defaultAccountId)
            },
            onDelete = {
                viewModel.closeDialog()
                confirmDeleteGroup = true
            },
        )
    }

    confirmDeleteExpense?.let { expense ->
        ConfirmGroupDialog(
            title = "Eliminare la spesa?",
            text = "«${expense.description.ifBlank { "Spesa di gruppo" }}» · ${formatCents(parseMoneyToCents(expense.amount))}",
            confirmLabel = "Elimina",
            saving = state.saving,
            onDismiss = { confirmDeleteExpense = null },
            onConfirm = {
                viewModel.deleteExpense(expense.id)
                confirmDeleteExpense = null
            },
        )
    }
    confirmRemoveMember?.let { member ->
        ConfirmGroupDialog(
            title = "Rimuovere ${member.displayName}?",
            text = "La rimozione è possibile solo con quote e pareggiamenti chiusi.",
            confirmLabel = "Rimuovi",
            saving = state.saving,
            onDismiss = { confirmRemoveMember = null },
            onConfirm = {
                viewModel.removeMember(member.id)
                confirmRemoveMember = null
            },
        )
    }
    confirmTransfer?.let { member ->
        ConfirmGroupDialog(
            title = "Rendere ${member.displayName} admin permanente?",
            text = "Tu diventerai Admin e questa persona riceverà il ruolo di admin permanente.",
            confirmLabel = "Trasferisci",
            saving = state.saving,
            onDismiss = { confirmTransfer = null },
            onConfirm = {
                viewModel.transferPermanentAdmin(member.id)
                confirmTransfer = null
            },
        )
    }
    if (confirmLeave) {
        ConfirmGroupDialog(
            title = "Lasciare il gruppo?",
            text = "Perderai l’accesso al gruppo. Puoi rientrare solo con un nuovo invito.",
            confirmLabel = "Esci",
            saving = state.saving,
            onDismiss = { confirmLeave = false },
            onConfirm = {
                viewModel.leaveGroup()
                confirmLeave = false
            },
        )
    }
    if (confirmDeleteGroup) {
        ConfirmGroupDialog(
            title = "Eliminare il gruppo?",
            text = "È possibile solo senza saldi, quote, spese o richieste aperte.",
            confirmLabel = "Elimina gruppo",
            saving = state.saving,
            onDismiss = { confirmDeleteGroup = false },
            onConfirm = {
                viewModel.deleteGroup()
                confirmDeleteGroup = false
            },
        )
    }
}

@Composable
private fun GroupTabs(selected: Int, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        groupTabs.forEachIndexed { index, label ->
            FilterChip(
                selected = selected == index,
                onClick = { onSelect(index) },
                label = { Text(label) },
            )
        }
    }
}

@Composable
private fun MessageCard(message: String, onClose: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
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
            TextButton(onClick = onClose) { Text("Chiudi") }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.bachecaContent(
    state: GroupDetailUiState,
    admin: Boolean,
    ownMember: GroupMemberDto?,
    viewModel: GroupDetailViewModel,
    showAllExpenses: Boolean,
    onShowAllExpenses: () -> Unit,
    showAllSettlements: Boolean,
    onShowAllSettlements: () -> Unit,
    showAllCash: Boolean,
    onShowAllCash: () -> Unit,
    onDeleteExpense: (GroupExpenseDto) -> Unit,
) {
    val group = state.group ?: return
    val pendingOwn = state.expenses.flatMap { expense ->
        expense.shares
            .filter { it.debtorMemberId == ownMember?.id && it.status == "pending" }
            .map { expense to it }
    }
    val pendingExpenses = state.expenses.filter {
        it.status == "pending" && it.source == "group"
    }
    val pendingCash = state.cashRequests.filter { it.status == "pending" }
    val contested = state.expenses.flatMap { expense ->
        expense.shares.filter { it.status == "contested" }.map { expense to it }
    }

    if (pendingOwn.isNotEmpty()) {
        item {
            GroupCard(title = "Quote da accettare") {
                pendingOwn.forEach { (expense, share) ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                expense.description.ifBlank { "Spesa di gruppo" },
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "La tua quota: ${formatCents(parseMoneyToCents(share.amount))}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(
                            onClick = { viewModel.respondShare(share.id, false) },
                            enabled = !state.saving,
                        ) { Text("Rifiuta") }
                        Button(
                            onClick = { viewModel.respondShare(share.id, true) },
                            enabled = !state.saving,
                        ) { Text("Accetta") }
                    }
                }
            }
        }
    }

    if (admin && (pendingExpenses.isNotEmpty() || pendingCash.isNotEmpty() || contested.isNotEmpty())) {
        item {
            GroupCard(title = "Da approvare") {
                pendingExpenses.forEach { expense ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                expense.description.ifBlank { "Spesa di gruppo" },
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                "${formatCents(parseMoneyToCents(expense.amount))} · ${expense.payerName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Button(
                            onClick = { viewModel.approveExpense(expense.id) },
                            enabled = !state.saving,
                        ) { Text("Approva") }
                    }
                }
                pendingCash.forEach { request ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "${request.kindLabel} · ${formatCents(parseMoneyToCents(request.amount))}",
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                request.description.ifBlank { "Richiesta di cassa" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(
                            onClick = { viewModel.rejectCashRequest(request.id) },
                            enabled = !state.saving,
                        ) { Text("Rifiuta") }
                        Button(
                            onClick = { viewModel.approveCashRequest(request.id) },
                            enabled = !state.saving,
                        ) { Text("Approva") }
                    }
                }
                contested.forEach { (expense, share) ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Quota contestata · ${formatCents(parseMoneyToCents(share.amount))}",
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                "${expense.description.ifBlank { "Spesa" }} · ${share.responseNote.ifBlank { "nessuna nota" }}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(
                            onClick = { viewModel.resolveShare(share.id, "cancel") },
                            enabled = !state.saving,
                        ) { Text("Annulla") }
                        Button(
                            onClick = { viewModel.resolveShare(share.id, "accept") },
                            enabled = !state.saving,
                        ) { Text("Accetta") }
                    }
                }
            }
        }
    }

    item {
        GroupCard(title = "Spese", subtitle = "${state.expenses.size} totali") {
            if (state.expenses.isEmpty()) {
                Text(
                    "Nessuna spesa ancora.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                val visible = previewItems(state.expenses, showAllExpenses, EXPENSES_PREVIEW)
                visible.forEach { expense ->
                    ExpenseRow(
                        expense = expense,
                        ownMember = ownMember,
                        admin = admin,
                        saving = state.saving,
                        onRespond = viewModel::respondShare,
                        onApprove = { viewModel.approveExpense(expense.id) },
                        onDelete = { onDeleteExpense(expense) },
                    )
                }
                if (!showAllExpenses && state.expenses.size > EXPENSES_PREVIEW) {
                    TextButton(onClick = onShowAllExpenses) {
                        Text("Mostra tutti (${state.expenses.size})")
                    }
                }
            }
        }
    }

    item {
        GroupCard(title = "Pareggiamenti", subtitle = "${state.settlements.size} totali") {
            if (state.settlements.isEmpty()) {
                Text(
                    "Nessun pareggiamento registrato.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                val visible = previewItems(
                    state.settlements,
                    showAllSettlements,
                    SETTLEMENTS_PREVIEW,
                )
                visible.forEach { settlement ->
                    SettlementRow(settlement)
                }
                if (!showAllSettlements && state.settlements.size > SETTLEMENTS_PREVIEW) {
                    TextButton(onClick = onShowAllSettlements) {
                        Text("Mostra tutti (${state.settlements.size})")
                    }
                }
            }
        }
    }

    item {
        GroupCard(title = "Richieste di cassa", subtitle = "${state.cashRequests.size} totali") {
            if (state.cashRequests.isEmpty()) {
                Text(
                    "Nessuna richiesta.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                val visible = previewItems(state.cashRequests, showAllCash, CASH_PREVIEW)
                visible.forEach { request ->
                    CashRequestRow(
                        request = request,
                        ownMember = ownMember,
                        admin = admin,
                        saving = state.saving,
                        onApprove = { viewModel.approveCashRequest(request.id) },
                        onReject = { viewModel.rejectCashRequest(request.id) },
                        onCancel = { viewModel.cancelCashRequest(request.id) },
                    )
                }
                if (!showAllCash && state.cashRequests.size > CASH_PREVIEW) {
                    TextButton(onClick = onShowAllCash) {
                        Text("Mostra tutti (${state.cashRequests.size})")
                    }
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.saldiContent(
    state: GroupDetailUiState,
    ownMember: GroupMemberDto?,
    onNewSettlement: () -> Unit,
) {
    val group = state.group ?: return
    val ownBalance = group.balances.members.firstOrNull { it.userId == state.me?.id }
    item {
        GroupCard(title = "Il tuo saldo") {
            Text(
                signedMoney(parseMoneyToCents(ownBalance?.net)),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = when {
                    parseMoneyToCents(ownBalance?.net) > 0 -> MaterialTheme.colorScheme.primary
                    parseMoneyToCents(ownBalance?.net) < 0 -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurface
                },
            )
            Text(
                "I saldi includono solo le quote accettate o risolte; quelle in attesa non sono conteggiate.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = onNewSettlement) { Text("Nuovo pareggiamento") }
        }
    }
    item {
        GroupCard(title = "Saldi tra membri") {
            if (group.balances.pairwise.isEmpty()) {
                Text(
                    "Nessun saldo aperto.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                group.balances.pairwise.forEach { pair ->
                    val debtor = memberName(group.members, pair.debtorMemberId)
                    val payer = memberName(group.members, pair.payerMemberId)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GroupAvatar(name = debtor)
                        Spacer(Modifier.size(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("$debtor deve a $payer", fontWeight = FontWeight.SemiBold)
                            Text(
                                formatCents(parseMoneyToCents(pair.amount)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
    item {
        GroupCard(title = "Saldi per membro") {
            group.balances.members.forEach { member ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GroupAvatar(name = member.displayName)
                    Spacer(Modifier.size(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(member.displayName, fontWeight = FontWeight.SemiBold)
                        Text(
                            if (member.memberId == ownMember?.id) "tu" else "membro",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        signedMoney(parseMoneyToCents(member.net)),
                        fontWeight = FontWeight.SemiBold,
                        color = when {
                            parseMoneyToCents(member.net) > 0 -> MaterialTheme.colorScheme.primary
                            parseMoneyToCents(member.net) < 0 -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.cassaContent(
    state: GroupDetailUiState,
    admin: Boolean,
    ownMember: GroupMemberDto?,
    viewModel: GroupDetailViewModel,
    showAllCash: Boolean,
    onShowAllCash: () -> Unit,
) {
    val group = state.group ?: return
    val activeAccounts = group.accounts.filterNot { it.archived }
    val pendingRequests = state.cashRequests.filter { it.status == "pending" }
    item {
        GroupCard(title = "Cassa") {
            Text(
                formatCents(parseMoneyToCents(group.balances.total)),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                "${group.accounts.size} conti · ${pendingRequests.size} richieste in attesa",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { viewModel.openDialog("topup") },
                    enabled = activeAccounts.isNotEmpty(),
                ) { Text("Ricarica") }
                OutlinedButton(
                    onClick = { viewModel.openDialog("cash") },
                    enabled = activeAccounts.isNotEmpty(),
                ) { Text("Richiesta") }
                if (admin) {
                    Button(onClick = { viewModel.openDialog("account") }) { Text("Conto") }
                }
            }
        }
    }
    item {
        GroupCard(title = "Conti del gruppo") {
            if (group.accounts.isEmpty()) {
                Text(
                    "Nessun conto di gruppo.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                group.accounts.forEach { account ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.secondaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_lucide_wallet),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Spacer(Modifier.size(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                account.name,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "${account.typeLabel}${if (account.archived) " · archiviato" else ""}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            formatCents(parseMoneyToCents(account.balance)),
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (admin) {
                            TextButton(
                                onClick = {
                                    viewModel.setAccountArchived(account.id, !account.archived)
                                },
                                enabled = !state.saving,
                            ) {
                                Text(if (account.archived) "Riattiva" else "Archivia")
                            }
                        }
                    }
                }
            }
        }
    }
    item {
        GroupCard(title = "Richieste") {
            if (state.cashRequests.isEmpty()) {
                Text(
                    "Nessuna richiesta.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                val visible = previewItems(state.cashRequests, showAllCash, CASH_PREVIEW)
                visible.forEach { request ->
                    CashRequestRow(
                        request = request,
                        ownMember = ownMember,
                        admin = admin,
                        saving = state.saving,
                        onApprove = { viewModel.approveCashRequest(request.id) },
                        onReject = { viewModel.rejectCashRequest(request.id) },
                        onCancel = { viewModel.cancelCashRequest(request.id) },
                    )
                }
                if (!showAllCash && state.cashRequests.size > CASH_PREVIEW) {
                    TextButton(onClick = onShowAllCash) {
                        Text("Mostra tutti (${state.cashRequests.size})")
                    }
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.membriContent(
    state: GroupDetailUiState,
    admin: Boolean,
    permanentAdmin: Boolean,
    ownMember: GroupMemberDto?,
    viewModel: GroupDetailViewModel,
    onRemove: (GroupMemberDto) -> Unit,
    onTransfer: (GroupMemberDto) -> Unit,
    onLeave: () -> Unit,
) {
    val group = state.group ?: return
    val activeMembers = group.members.filter { it.isActive }
    item {
        GroupCard(
            title = "Membri",
            subtitle = "${activeMembers.size} attivi",
            action = if (admin) {
                { TextButton(onClick = { viewModel.openDialog("invite") }) { Text("Invita") } }
            } else null,
        ) {
            activeMembers.forEach { member ->
                val isSelf = member.id == ownMember?.id
                val isPermanent = member.role == "permanent_admin"
                val canManage = !isPermanent && !isSelf
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GroupAvatar(name = member.displayName, size = 36)
                        Spacer(Modifier.size(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                member.displayName + if (isSelf) " · tu" else "",
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                member.roleLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (isPermanent) {
                            Text(
                                "Non rimovibile",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    if (!isPermanent &&
                        (permanentAdmin ||
                            (canManage && admin && member.role == "user"))
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (permanentAdmin) {
                                Selector(
                                    label = "Ruolo",
                                    selected = member.roleLabel,
                                    options = listOf("admin" to "Admin", "user" to "Utente"),
                                    onSelect = { role -> viewModel.changeRole(member.id, role) },
                                )
                            }
                            if (canManage &&
                                (permanentAdmin || (admin && member.role == "user"))
                            ) {
                                TextButton(
                                    onClick = { onRemove(member) },
                                    enabled = !state.saving,
                                ) { Text("Rimuovi") }
                            }
                            if (permanentAdmin && canManage) {
                                TextButton(
                                    onClick = { onTransfer(member) },
                                    enabled = !state.saving,
                                ) { Text("Permanente") }
                            }
                        }
                    }
                }
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                )
            }
        }
    }
    if (admin && state.invitations.isNotEmpty()) {
        item {
            GroupCard(title = "Inviti in attesa") {
                state.invitations.forEach { invitation ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(invitation.invitedUserName, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Scade ${formatIsoDateItalian(invitation.expiresAt.take(10))}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(
                            onClick = { viewModel.revokeInvitation(invitation.id) },
                            enabled = !state.saving,
                        ) { Text("Revoca") }
                    }
                }
            }
        }
    }
    if (!permanentAdmin) {
        item {
            GroupCard(title = "Esci dal gruppo") {
                Text(
                    "Puoi lasciare il gruppo solo con quote e pareggiamenti chiusi.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onLeave) { Text("Esci dal gruppo") }
            }
        }
    }
}

@Composable
private fun ExpenseRow(
    expense: GroupExpenseDto,
    ownMember: GroupMemberDto?,
    admin: Boolean,
    saving: Boolean,
    onRespond: (Int, Boolean) -> Unit,
    onApprove: () -> Unit,
    onDelete: () -> Unit,
) {
    val ownShare = expense.shares.firstOrNull { it.debtorMemberId == ownMember?.id }
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GroupAvatar(name = expense.payerName.ifBlank { "Spesa" }, size = 34)
            Spacer(Modifier.size(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    expense.description.ifBlank { "Spesa di gruppo" },
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${formatIsoDateItalian(expense.date)} · ${expense.payerName} · ${expense.statusLabel}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                formatCents(parseMoneyToCents(expense.amount)),
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (expense.shares.isNotEmpty()) {
            Text(
                "Quote: ${expense.shares.count { it.status == "accepted" || it.status == "resolved" }}/${expense.shares.size} accettate",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 44.dp),
            )
        }
        if (ownShare != null && ownShare.status == "pending") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 44.dp, top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "La tua quota: ${formatCents(parseMoneyToCents(ownShare.amount))}",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(
                    onClick = { onRespond(ownShare.id, false) },
                    enabled = !saving,
                ) { Text("Rifiuta") }
                Button(
                    onClick = { onRespond(ownShare.id, true) },
                    enabled = !saving,
                ) { Text("Accetta") }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 44.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (admin && expense.status == "pending" && expense.source == "group") {
                Button(onClick = onApprove, enabled = !saving) { Text("Approva") }
            }
            if (!expense.isLocked &&
                (admin || expense.payerMemberId == ownMember?.id)
            ) {
                TextButton(onClick = onDelete, enabled = !saving) { Text("Elimina") }
            }
        }
    }
}

@Composable
private fun SettlementRow(settlement: GroupSettlementDto) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GroupAvatar(name = settlement.fromName.ifBlank { "Membro" }, size = 34)
        Spacer(Modifier.size(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "${settlement.fromName} → ${settlement.toName}",
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                formatIsoDateItalian(settlement.date) +
                    if (settlement.note.isNotBlank()) " · ${settlement.note}" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                formatCents(parseMoneyToCents(settlement.amount)),
                fontWeight = FontWeight.SemiBold,
            )
            if (parseMoneyToCents(settlement.creditAmount) > 0) {
                Text(
                    "+${formatCents(parseMoneyToCents(settlement.creditAmount))} credito",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun CashRequestRow(
    request: GroupCashRequestDto,
    ownMember: GroupMemberDto?,
    admin: Boolean,
    saving: Boolean,
    onApprove: () -> Unit,
    onReject: () -> Unit,
    onCancel: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GroupAvatar(name = request.kindLabel, size = 34)
        Spacer(Modifier.size(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "${request.kindLabel} · ${formatCents(parseMoneyToCents(request.amount))}",
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "${request.statusLabel} · ${request.description.ifBlank { "Richiesta di cassa" }}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (request.status == "pending") {
            if (admin) {
                TextButton(onClick = onReject, enabled = !saving) { Text("Rifiuta") }
                Button(onClick = onApprove, enabled = !saving) { Text("Approva") }
            } else if (request.memberId == ownMember?.id) {
                TextButton(onClick = onCancel, enabled = !saving) { Text("Annulla") }
            }
        }
    }
}

private fun memberName(members: List<GroupMemberDto>, id: Int?): String =
    members.firstOrNull { it.id == id }?.displayName ?: "Membro"

private fun signedMoney(cents: Long): String = GroupsScreenFormat.signed(cents)

private object GroupsScreenFormat {
    fun signed(cents: Long): String =
        when {
            cents > 0 -> "+${formatCents(cents)}"
            cents < 0 -> formatCents(cents)
            else -> "—"
        }
}

// I dialog sono in GroupDialogs.kt per tenere leggibile questa schermata.
