package com.loreexe.spendy.ui.groups

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.loreexe.spendy.data.FinanceRepository
import com.loreexe.spendy.data.GroupRepository
import com.loreexe.spendy.data.model.AccountData
import com.loreexe.spendy.data.model.GroupCashRequestCreateRequest
import com.loreexe.spendy.data.model.GroupCashRequestDto
import com.loreexe.spendy.data.model.GroupDetailDto
import com.loreexe.spendy.data.model.GroupExpenseCreateRequest
import com.loreexe.spendy.data.model.GroupExpenseDto
import com.loreexe.spendy.data.model.GroupInvitationDto
import com.loreexe.spendy.data.model.GroupMemberDto
import com.loreexe.spendy.data.model.GroupSettlementCreateRequest
import com.loreexe.spendy.data.model.GroupSettlementDto
import com.loreexe.spendy.data.model.GroupShareSpecRequest
import com.loreexe.spendy.data.model.UserDto
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class GroupDetailUiState(
    val loading: Boolean = true,
    val group: GroupDetailDto? = null,
    val expenses: List<GroupExpenseDto> = emptyList(),
    val settlements: List<GroupSettlementDto> = emptyList(),
    val cashRequests: List<GroupCashRequestDto> = emptyList(),
    val invitations: List<GroupInvitationDto> = emptyList(),
    val personalAccounts: List<AccountData> = emptyList(),
    val me: UserDto? = null,
    val error: String? = null,
    val message: String? = null,
    val saving: Boolean = false,
    val tab: Int = 0,
    val dialog: String? = null,
    val exited: Boolean = false,
)

@HiltViewModel
class GroupDetailViewModel @Inject constructor(
    private val repository: GroupRepository,
    private val financeRepository: FinanceRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private val groupId: Int = savedStateHandle.get<Int>("groupId") ?: 0

    private val _state = MutableStateFlow(GroupDetailUiState())
    val state: StateFlow<GroupDetailUiState> = _state.asStateFlow()

    init { load() }

    fun load(silent: Boolean = false) {
        if (groupId <= 0) {
            _state.update { it.copy(loading = false, error = "Gruppo non valido.") }
            return
        }
        if (!silent) _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            val group = repository.group(groupId)
            group.onFailure { error ->
                _state.update {
                    it.copy(loading = false, error = error.message ?: "Gruppo non disponibile.")
                }
                return@launch
            }
            coroutineScope {
                val expenses = async { repository.expenses(groupId).getOrDefault(emptyList()) }
                val settlements = async {
                    repository.settlements(groupId).getOrDefault(emptyList())
                }
                val cash = async { repository.cashRequests(groupId).getOrDefault(emptyList()) }
                val invitations = async {
                    repository.invitationsForGroup(groupId).getOrDefault(emptyList())
                }
                val personal = async {
                    financeRepository.accounts().getOrDefault(emptyList())
                }
                val me = async { repository.me().getOrNull() }
                _state.update {
                    it.copy(
                        loading = false,
                        group = group.getOrThrow(),
                        expenses = expenses.await(),
                        settlements = settlements.await(),
                        cashRequests = cash.await(),
                        invitations = invitations.await(),
                        personalAccounts = personal.await().filterNot { account -> account.archived },
                        me = me.await(),
                        error = null,
                    )
                }
            }
        }
    }

    fun selectTab(index: Int) = _state.update { it.copy(tab = index) }
    fun openDialog(dialog: String) = _state.update { it.copy(dialog = dialog, error = null) }
    fun closeDialog() = _state.update { it.copy(dialog = null) }
    fun clearMessage() = _state.update { it.copy(message = null) }

    private fun runAction(success: String, action: suspend () -> Result<*>) {
        viewModelScope.launch {
            _state.update { it.copy(saving = true, error = null) }
            action()
                .onSuccess {
                    _state.update {
                        it.copy(saving = false, message = success, dialog = null)
                    }
                    load(silent = true)
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(
                            saving = false,
                            dialog = null,
                            error = error.message ?: "Operazione non riuscita.",
                        )
                    }
                }
        }
    }

    private fun runExit(success: String, action: suspend () -> Result<*>) {
        viewModelScope.launch {
            _state.update { it.copy(saving = true, error = null) }
            action()
                .onSuccess {
                    _state.update {
                        it.copy(saving = false, message = success, exited = true)
                    }
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(
                            saving = false,
                            error = error.message ?: "Operazione non riuscita.",
                        )
                    }
                }
        }
    }

    fun respondShare(shareId: Int, accept: Boolean) = runAction(
        if (accept) "Quota accettata." else "Quota rifiutata.",
    ) {
        repository.respondShare(
            groupId,
            shareId,
            if (accept) "accepted" else "rejected",
        )
    }

    fun resolveShare(shareId: Int, resolution: String) = runAction(
        if (resolution == "cancel") "Quota annullata." else "Quota accettata.",
    ) {
        repository.resolveShare(groupId, shareId, resolution)
    }

    fun approveExpense(expenseId: Int) = runAction("Spesa approvata.") {
        repository.approveExpense(groupId, expenseId)
    }

    fun deleteExpense(expenseId: Int) = runAction("Spesa eliminata.") {
        repository.deleteExpense(groupId, expenseId)
    }

    fun approveCashRequest(requestId: Int) = runAction("Richiesta approvata.") {
        repository.approveCashRequest(groupId, requestId)
    }

    fun rejectCashRequest(requestId: Int) = runAction("Richiesta rifiutata.") {
        repository.rejectCashRequest(groupId, requestId)
    }

    fun cancelCashRequest(requestId: Int) = runAction("Richiesta annullata.") {
        repository.cancelCashRequest(groupId, requestId)
    }

    fun createExpense(
        amountCents: Long,
        description: String,
        source: String,
        accountId: Int?,
        participantIds: List<Int>,
    ) = runAction("Spesa registrata.") {
        val amount = money(amountCents)
        val split = equalGroupSplit(amountCents, participantIds.size)
        val shares = if (source == "personal" && split.shareCents > 0) {
            participantIds.map { memberId ->
                GroupShareSpecRequest(
                    memberId = memberId,
                    mode = "fixed",
                    value = money(split.shareCents),
                )
            }
        } else {
            emptyList()
        }
        repository.createExpense(
            groupId,
            GroupExpenseCreateRequest(
                source = source,
                amount = amount,
                date = LocalDate.now().toString(),
                description = description.trim(),
                accountId = accountId,
                shares = shares,
            ),
        )
    }

    fun createSettlement(
        fromMemberId: Int,
        toMemberId: Int,
        amountCents: Long,
        note: String,
    ) = runAction("Pareggiamento registrato.") {
        repository.createSettlement(
            groupId,
            GroupSettlementCreateRequest(
                fromMemberId = fromMemberId,
                toMemberId = toMemberId,
                amount = money(amountCents),
                date = LocalDate.now().toString(),
                note = note.trim(),
            ),
        )
    }

    fun createAccount(name: String, type: String, color: String) = runAction(
        "Conto creato.",
    ) {
        repository.createAccount(groupId, name.trim(), type, color)
    }

    fun setAccountArchived(accountId: Int, archived: Boolean) = runAction(
        if (archived) "Conto archiviato." else "Conto riattivato.",
    ) {
        repository.updateAccount(groupId, accountId, archived = archived)
    }

    fun topup(
        accountId: Int,
        personalAccountId: Int?,
        amountCents: Long,
        description: String,
    ) = runAction("Ricarica registrata.") {
        repository.topup(
            groupId,
            accountId,
            money(amountCents),
            LocalDate.now().toString(),
            description.trim(),
            personalAccountId,
        )
    }

    fun createCashRequest(
        kind: String,
        accountId: Int,
        amountCents: Long,
        description: String,
        expenseId: Int?,
    ) = runAction("Richiesta inviata.") {
        repository.createCashRequest(
            groupId,
            GroupCashRequestCreateRequest(
                kind = kind,
                accountId = accountId,
                amount = money(amountCents),
                date = LocalDate.now().toString(),
                description = description.trim(),
                expenseId = expenseId,
            ),
        )
    }

    fun inviteMember(value: String) = runAction("Invito inviato.") {
        repository.inviteMember(groupId, value.trim())
    }

    fun changeRole(memberId: Int, role: String) = runAction("Ruolo aggiornato.") {
        repository.updateMemberRole(groupId, memberId, role)
    }

    fun removeMember(memberId: Int) = runAction("Membro rimosso.") {
        repository.removeMember(groupId, memberId)
    }

    fun transferPermanentAdmin(memberId: Int) = runAction(
        "Ruolo di admin permanente trasferito.",
    ) {
        repository.transferPermanentAdmin(groupId, memberId)
    }

    fun renameGroup(name: String, defaultAccountId: Int?) = runAction(
        "Gruppo aggiornato.",
    ) {
        repository.updateGroup(groupId, name.trim(), defaultAccountId)
    }

    fun leaveGroup() = runExit("Hai lasciato il gruppo.") {
        repository.leaveGroup(groupId)
    }

    fun deleteGroup() = runExit("Gruppo eliminato.") {
        repository.deleteGroup(groupId)
    }

    private fun money(cents: Long): String = groupMoney(cents)

    companion object {
        fun ownMember(state: GroupDetailUiState): GroupMemberDto? =
            state.group?.members?.firstOrNull {
                it.isActive && it.user == state.me?.id
            }

        fun isAdmin(state: GroupDetailUiState): Boolean =
            state.group?.role == "admin" || state.group?.role == "permanent_admin"

        fun isPermanentAdmin(state: GroupDetailUiState): Boolean =
            state.group?.role == "permanent_admin"
    }
}
