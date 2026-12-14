package com.loreexe.spendy.ui.groups

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.loreexe.spendy.data.model.AccountData
import com.loreexe.spendy.data.model.GroupAccountDto
import com.loreexe.spendy.data.model.GroupExpenseDto
import com.loreexe.spendy.data.model.GroupMemberDto
import com.loreexe.spendy.ui.movements.Selector
import com.loreexe.spendy.util.formatCents
import com.loreexe.spendy.util.parseMoneyToCents

@Composable
fun ConfirmGroupDialog(
    title: String,
    text: String,
    confirmLabel: String,
    saving: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            Button(onClick = onConfirm, enabled = !saving) {
                Text(if (saving) "Attendi…" else confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annulla") }
        },
    )
}

@Composable
fun NewExpenseDialog(
    state: GroupDetailUiState,
    ownMember: GroupMemberDto?,
    saving: Boolean,
    error: String? = null,
    onDismiss: () -> Unit,
    onCreate: (Long, String, String, Int?, List<Int>) -> Unit,
) {
    val group = state.group ?: return
    val others = group.members.filter { it.isActive && it.id != ownMember?.id }
    var amount by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var source by remember { mutableStateOf("personal") }
    var accountId by remember {
        mutableStateOf(
            group.defaultAccount?.id ?: group.accounts.firstOrNull { !it.archived }?.id,
        )
    }
    var participants by remember {
        mutableStateOf(others.map { it.id }.toSet())
    }
    val amountCents = parseMoneyToCents(amount)
    val selectedCount = participants.size
    val split = equalGroupSplit(
        amountCents,
        if (source == "personal") selectedCount else 0,
    )
    val shareCents = split.shareCents
    val payerCents = split.payerCents

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nuova spesa") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it },
                    label = { Text("Importo") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Descrizione") },
                    singleLine = true,
                )
                Text("Pagato da", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = source == "personal",
                        onClick = { source = "personal" },
                        label = { Text("Conto personale") },
                    )
                    FilterChip(
                        selected = source == "group",
                        onClick = { source = "group" },
                        label = { Text("Cassa del gruppo") },
                    )
                }
                if (source == "group") {
                    val activeAccounts = group.accounts.filterNot { it.archived }
                    if (activeAccounts.isEmpty()) {
                        Text(
                            "Crea prima un conto di gruppo dalla sezione Cassa.",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    } else {
                        Selector(
                            label = "Conto di gruppo",
                            selected = activeAccounts.firstOrNull { it.id == accountId }?.name
                                ?: activeAccounts.first().name,
                            options = activeAccounts.map { it.id.toString() to it.name },
                            onSelect = { accountId = it.toIntOrNull() },
                        )
                    }
                } else {
                    Text(
                        "La spesa genera quote equalitarie tra i partecipanti selezionati; la parte non assegnata resta a tuo carico.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    others.forEach { member ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = member.id in participants,
                                onCheckedChange = { checked ->
                                    participants = if (checked) {
                                        participants + member.id
                                    } else {
                                        participants - member.id
                                    }
                                },
                            )
                            GroupAvatar(name = member.displayName, size = 30)
                            Spacer(Modifier.width(8.dp))
                            Text(member.displayName, modifier = Modifier.weight(1f))
                            Text(
                                if (member.id in participants) {
                                    formatCents(shareCents)
                                } else {
                                    "—"
                                },
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("A tuo carico", modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                        Text(formatCents(payerCents), fontWeight = FontWeight.SemiBold)
                    }
                }
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onCreate(
                        amountCents,
                        description,
                        source,
                        if (source == "group") accountId else null,
                        if (source == "personal") participants.toList() else emptyList(),
                    )
                },
                enabled = amountCents > 0 &&
                    !saving &&
                    (source == "personal" || accountId != null),
            ) { Text(if (saving) "Salvataggio…" else "Registra") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}

@Composable
fun NewSettlementDialog(
    state: GroupDetailUiState,
    ownMember: GroupMemberDto?,
    admin: Boolean,
    saving: Boolean,
    error: String? = null,
    onDismiss: () -> Unit,
    onCreate: (Int, Int, Long, String) -> Unit,
) {
    val group = state.group ?: return
    val activeMembers = group.members.filter { it.isActive }
    val others = activeMembers.filter { it.id != ownMember?.id }
    val canSettleForOthers = group.role == "admin" || group.role == "permanent_admin"
    var fromId by remember { mutableStateOf(ownMember?.id ?: activeMembers.firstOrNull()?.id) }
    var toId by remember { mutableStateOf(others.firstOrNull()?.id) }
    var amount by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    val amountCents = parseMoneyToCents(amount)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nuovo pareggiamento") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (canSettleForOthers) {
                    Selector(
                        label = "Da",
                        selected = activeMembers.firstOrNull { it.id == fromId }?.displayName
                            ?: "Scegli",
                        options = activeMembers.map { it.id.toString() to it.displayName },
                        onSelect = { value ->
                            fromId = value.toIntOrNull()
                            if (toId == fromId) {
                                toId = activeMembers.firstOrNull { it.id != fromId }?.id
                            }
                        },
                    )
                } else {
                    Text(
                        "Da: ${ownMember?.displayName ?: "tu"}",
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Selector(
                    label = "A",
                    selected = activeMembers.firstOrNull { it.id == toId && it.id != fromId }?.displayName
                        ?: "Scegli",
                    options = activeMembers
                        .filter { it.id != fromId }
                        .map { it.id.toString() to it.displayName },
                    onSelect = { toId = it.toIntOrNull() },
                )
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it },
                    label = { Text("Importo") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Nota (opzionale)") },
                    singleLine = true,
                )
                Text(
                    "Il pagamento copre prima le quote più vecchie. L’eccedenza diventa un credito.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(fromId ?: 0, toId ?: 0, amountCents, note) },
                enabled = amountCents > 0 && fromId != null && toId != null &&
                    fromId != toId && !saving,
            ) { Text(if (saving) "Salvataggio…" else "Registra") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}

@Composable
fun NewGroupAccountDialog(
    saving: Boolean,
    error: String? = null,
    onDismiss: () -> Unit,
    onCreate: (String, String, String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var type by remember { mutableStateOf("cash") }
    var color by remember { mutableStateOf("clay") }
    val types = listOf(
        "cash" to "Contanti",
        "checking" to "Conto corrente",
        "card" to "Carta",
        "other" to "Altro",
    )
    val colors = if (type == "cash") {
        listOf("clay" to "Cognac", "forest" to "Foresta")
    } else {
        listOf("green" to "Verde", "blue" to "Blu", "plum" to "Prugna")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nuovo conto di gruppo") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nome") },
                    singleLine = true,
                )
                Text("Tipo", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    types.forEach { (value, label) ->
                        FilterChip(
                            selected = type == value,
                            onClick = {
                                type = value
                                color = if (value == "cash") "clay" else "green"
                            },
                            label = { Text(label) },
                        )
                    }
                }
                Text("Colore", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    colors.forEach { (value, label) ->
                        FilterChip(
                            selected = color == value,
                            onClick = { color = value },
                            label = { Text(label) },
                        )
                    }
                }
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name, type, color) },
                enabled = name.isNotBlank() && !saving,
            ) { Text(if (saving) "Creazione…" else "Crea") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}

@Composable
fun TopupDialog(
    state: GroupDetailUiState,
    saving: Boolean,
    error: String? = null,
    onDismiss: () -> Unit,
    onConfirm: (Int, Int?, Long, String) -> Unit,
) {
    val group = state.group ?: return
    val activeAccounts = group.accounts.filterNot { it.archived }
    var accountId by remember { mutableStateOf(activeAccounts.firstOrNull()?.id) }
    var personalId by remember { mutableStateOf(state.personalAccounts.firstOrNull()?.id) }
    var amount by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    val amountCents = parseMoneyToCents(amount)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ricarica la cassa") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Selector(
                    label = "Conto di gruppo",
                    selected = activeAccounts.firstOrNull { it.id == accountId }?.name ?: "Scegli",
                    options = activeAccounts.map { it.id.toString() to it.name },
                    onSelect = { accountId = it.toIntOrNull() },
                )
                if (state.personalAccounts.isEmpty()) {
                    Text(
                        "Serve un conto personale attivo.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    Selector(
                        label = "Dal conto personale",
                        selected = state.personalAccounts.firstOrNull { it.id == personalId }?.name
                            ?: "Scegli",
                        options = state.personalAccounts.map { it.id.toString() to it.name },
                        onSelect = { personalId = it.toIntOrNull() },
                    )
                }
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it },
                    label = { Text("Importo") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Descrizione (opzionale)") },
                    singleLine = true,
                )
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(accountId ?: 0, personalId, amountCents, description) },
                enabled = amountCents > 0 &&
                    accountId != null &&
                    state.personalAccounts.isNotEmpty() &&
                    !saving,
            ) { Text(if (saving) "Ricarica…" else "Ricarica") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}

@Composable
fun NewCashRequestDialog(
    state: GroupDetailUiState,
    ownMember: GroupMemberDto?,
    saving: Boolean,
    error: String? = null,
    onDismiss: () -> Unit,
    onCreate: (String, Int, Long, String, Int?) -> Unit,
) {
    val group = state.group ?: return
    val activeAccounts = group.accounts.filterNot { it.archived }
    val refundable = remember(state.expenses, state.cashRequests, ownMember?.id) {
        refundableGroupExpenses(state.expenses, state.cashRequests, ownMember?.id)
    }
    var kind by remember { mutableStateOf("withdrawal") }
    var accountId by remember { mutableStateOf(activeAccounts.firstOrNull()?.id) }
    var expenseId by remember { mutableStateOf<Int?>(null) }
    var amount by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    val amountCents = parseMoneyToCents(amount)
    val selectedRefundable = refundable.firstOrNull { it.expense.id == expenseId }
    val exceedsRemaining = kind == "reimbursement" &&
        selectedRefundable != null &&
        amountCents > selectedRefundable.remainingCents
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Prelievo o rimborso") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 500.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = kind == "withdrawal",
                        onClick = { kind = "withdrawal" },
                        label = { Text("Prelievo libero") },
                    )
                    FilterChip(
                        selected = kind == "reimbursement",
                        onClick = { kind = "reimbursement" },
                        label = { Text("Rimborso") },
                    )
                }
                Selector(
                    label = "Conto di gruppo",
                    selected = activeAccounts.firstOrNull { it.id == accountId }?.name ?: "Scegli",
                    options = activeAccounts.map { it.id.toString() to it.name },
                    onSelect = { accountId = it.toIntOrNull() },
                )
                if (kind == "reimbursement") {
                    if (refundable.isEmpty()) {
                        Text(
                            "Non ci sono spese personali da rimborsare.",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    } else {
                        Selector(
                            label = "Spesa da rimborsare",
                            selected = selectedRefundable?.let {
                                "${it.expense.description.ifBlank { "Spesa" }} · ${formatCents(it.remainingCents)} rimanenti"
                            } ?: "Scegli",
                            options = refundable.map {
                                it.expense.id.toString() to
                                    "${it.expense.description.ifBlank { "Spesa" }} · ${formatCents(it.remainingCents)} rimanenti"
                            },
                            onSelect = { expenseId = it.toIntOrNull() },
                        )
                        selectedRefundable?.let {
                            Text(
                                "Residuo rimborsabile: ${formatCents(it.remainingCents)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it },
                    label = { Text("Importo") },
                    singleLine = true,
                    isError = exceedsRemaining,
                    supportingText = selectedRefundable?.takeIf { exceedsRemaining }?.let { item ->
                        {
                            Text(
                                "L’importo supera il residuo rimborsabile " +
                                    "(${formatCents(item.remainingCents)}).",
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Descrizione (opzionale)") },
                    singleLine = true,
                )
                Text(
                    if (GroupDetailViewModel.isAdmin(state)) {
                        "Come admin la richiesta viene approvata subito."
                    } else {
                        "La richiesta resta in attesa dell’approvazione di un admin."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onCreate(
                        kind,
                        accountId ?: 0,
                        amountCents,
                        description,
                        if (kind == "reimbursement") expenseId else null,
                    )
                },
                enabled = amountCents > 0 &&
                    accountId != null &&
                    (kind != "reimbursement" ||
                        (selectedRefundable != null &&
                            amountCents <= selectedRefundable.remainingCents)) &&
                    !saving,
            ) { Text(if (saving) "Invio…" else "Invia") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}

@Composable
fun InviteDialog(
    saving: Boolean,
    error: String? = null,
    onDismiss: () -> Unit,
    onInvite: (String) -> Unit,
) {
    var value by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Invita una persona") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text("Username o email") },
                    singleLine = true,
                )
                Text(
                    "L’invito si accetta dalla schermata Gruppi dell’altra persona.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onInvite(value) },
                enabled = value.isNotBlank() && !saving,
            ) { Text(if (saving) "Invio…" else "Invita") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}

@Composable
fun GroupSettingsDialog(
    state: GroupDetailUiState,
    saving: Boolean,
    permanentAdmin: Boolean,
    error: String? = null,
    onDismiss: () -> Unit,
    onSave: (String, Int?) -> Unit,
    onDelete: () -> Unit,
) {
    val group = state.group ?: return
    val activeAccounts = group.accounts.filterNot { it.archived }
    var name by remember { mutableStateOf(group.name) }
    var defaultId by remember { mutableStateOf(group.defaultAccount?.id) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Impostazioni gruppo") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nome") },
                    singleLine = true,
                )
                Selector(
                    label = "Conto predefinito",
                    selected = activeAccounts.firstOrNull { it.id == defaultId }?.name
                        ?: "Scegli",
                    options = activeAccounts.map { it.id.toString() to it.name },
                    onSelect = { defaultId = it.toIntOrNull() },
                )
                if (permanentAdmin) {
                    Spacer(Modifier.height(4.dp))
                    TextButton(onClick = onDelete) {
                        Text("Elimina gruppo", color = MaterialTheme.colorScheme.error)
                    }
                }
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name, defaultId) },
                enabled = name.isNotBlank() && !saving,
            ) { Text(if (saving) "Salvataggio…" else "Salva") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}
