package com.loreexe.spendy.data

import com.loreexe.spendy.data.model.GroupAccountCreateRequest
import com.loreexe.spendy.data.model.GroupAccountDto
import com.loreexe.spendy.data.model.GroupAccountUpdateRequest
import com.loreexe.spendy.data.model.GroupBalancesDto
import com.loreexe.spendy.data.model.GroupCashRequestCreateRequest
import com.loreexe.spendy.data.model.GroupCashRequestDto
import com.loreexe.spendy.data.model.GroupCreateRequest
import com.loreexe.spendy.data.model.GroupDetailDto
import com.loreexe.spendy.data.model.GroupExpenseCreateRequest
import com.loreexe.spendy.data.model.GroupExpenseDto
import com.loreexe.spendy.data.model.GroupInvitationDto
import com.loreexe.spendy.data.model.GroupInviteRequest
import com.loreexe.spendy.data.model.GroupMemberDto
import com.loreexe.spendy.data.model.GroupMemberUpdateRequest
import com.loreexe.spendy.data.model.GroupNotificationDto
import com.loreexe.spendy.data.model.GroupSettlementCreateRequest
import com.loreexe.spendy.data.model.GroupSettlementDto
import com.loreexe.spendy.data.model.GroupShareDto
import com.loreexe.spendy.data.model.GroupShareResolveRequest
import com.loreexe.spendy.data.model.GroupShareResponseRequest
import com.loreexe.spendy.data.model.GroupSummaryDto
import com.loreexe.spendy.data.model.GroupTopupRequest
import com.loreexe.spendy.data.model.GroupTransferRequest
import com.loreexe.spendy.data.model.GroupUpdateRequest
import com.loreexe.spendy.data.model.TransactionDto
import com.loreexe.spendy.data.model.UserDto
import com.loreexe.spendy.data.remote.ApiFactory
import com.loreexe.spendy.data.remote.SpendyApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Client dei gruppi (beta). I gruppi esistono solo sul server: la schermata
 * viene mostrata solo in modalità server, mai con l'archivio locale.
 */
@Singleton
class GroupRepository @Inject constructor(
    private val apiFactory: ApiFactory,
    private val sessionStore: SessionStore,
) {
    private fun api(): SpendyApi {
        val origin = sessionStore.serverOrigin
            ?: error("Nessun server configurato.")
        return apiFactory.create(origin)
    }

    private suspend fun <T> call(block: suspend (SpendyApi) -> T): Result<T> =
        withContext(Dispatchers.IO) {
            runCatching { block(api()) }
        }

    suspend fun me(): Result<UserDto?> = call { api -> api.me().user }

    suspend fun groups(): Result<List<GroupSummaryDto>> =
        call { api -> api.groups().groups }

    suspend fun createGroup(name: String): Result<GroupSummaryDto> =
        call { api -> api.createGroup(GroupCreateRequest(name)) }

    suspend fun group(id: Int): Result<GroupDetailDto> = call { api -> api.group(id) }

    suspend fun updateGroup(
        id: Int,
        name: String? = null,
        defaultAccountId: Int? = null,
    ): Result<GroupSummaryDto> = call { api ->
        api.updateGroup(id, GroupUpdateRequest(name, defaultAccountId))
    }

    suspend fun deleteGroup(id: Int): Result<Unit> = call { api ->
        val response = api.deleteGroup(id)
        if (!response.isSuccessful) error("Eliminazione non riuscita.")
    }

    suspend fun invitations(): Result<List<GroupInvitationDto>> = call { api ->
        api.groupInvitations().invitations
    }

    suspend fun acceptInvitation(id: Int): Result<GroupMemberDto> =
        call { api -> api.acceptGroupInvitation(id) }

    suspend fun declineInvitation(id: Int): Result<GroupInvitationDto> =
        call { api -> api.declineGroupInvitation(id) }

    suspend fun members(id: Int): Result<List<GroupMemberDto>> =
        call { api -> api.groupMembers(id).members }

    suspend fun inviteMember(id: Int, value: String): Result<GroupInvitationDto> {
        val request = if (value.contains("@")) {
            GroupInviteRequest(email = value)
        } else {
            GroupInviteRequest(username = value)
        }
        return call { api -> api.inviteGroupMember(id, request) }
    }

    suspend fun updateMemberRole(
        id: Int,
        memberId: Int,
        role: String,
    ): Result<GroupMemberDto> = call { api ->
        api.updateGroupMember(id, memberId, GroupMemberUpdateRequest(role = role))
    }

    suspend fun updateMemberPersonalAccount(
        id: Int,
        memberId: Int,
        accountId: Int?,
    ): Result<GroupMemberDto> = call { api ->
        api.updateGroupMember(
            id,
            memberId,
            GroupMemberUpdateRequest(personalAccountId = accountId),
        )
    }

    suspend fun removeMember(id: Int, memberId: Int): Result<Unit> = call { api ->
        val response = api.removeGroupMember(id, memberId)
        if (!response.isSuccessful) error("Rimozione non riuscita.")
    }

    suspend fun leaveGroup(id: Int): Result<Unit> = call { api ->
        val response = api.leaveGroup(id)
        if (!response.isSuccessful) error("Uscita non riuscita.")
    }

    suspend fun transferPermanentAdmin(id: Int, memberId: Int): Result<Unit> = call { api ->
        api.transferGroupAdmin(id, mapOf("member_id" to memberId))
        Unit
    }

    suspend fun invitationsForGroup(id: Int): Result<List<GroupInvitationDto>> = call { api ->
        api.groupInvitationsForGroup(id).invitations
    }

    suspend fun revokeInvitation(id: Int, invitationId: Int): Result<Unit> = call { api ->
        val response = api.revokeGroupInvitation(id, invitationId)
        if (!response.isSuccessful) error("Revoca non riuscita.")
    }

    suspend fun accounts(id: Int): Result<List<GroupAccountDto>> =
        call { api -> api.groupAccounts(id).accounts }

    suspend fun createAccount(
        id: Int,
        name: String,
        type: String,
        color: String,
    ): Result<GroupAccountDto> = call { api ->
        api.createGroupAccount(id, GroupAccountCreateRequest(name, type, color))
    }

    suspend fun updateAccount(
        id: Int,
        accountId: Int,
        name: String? = null,
        type: String? = null,
        color: String? = null,
        archived: Boolean? = null,
    ): Result<GroupAccountDto> = call { api ->
        api.updateGroupAccount(
            id,
            accountId,
            GroupAccountUpdateRequest(name, type, color, archived),
        )
    }

    suspend fun deleteAccount(id: Int, accountId: Int): Result<Unit> = call { api ->
        val response = api.deleteGroupAccount(id, accountId)
        if (!response.isSuccessful) error("Eliminazione non riuscita.")
    }

    suspend fun topup(
        id: Int,
        accountId: Int,
        amount: String,
        date: String,
        description: String,
        personalAccountId: Int?,
    ): Result<Unit> = call { api ->
        api.topupGroupAccount(
            id,
            accountId,
            GroupTopupRequest(amount, date, description, personalAccountId),
        )
        Unit
    }

    suspend fun transfer(
        id: Int,
        fromAccountId: Int,
        toAccountId: Int,
        amount: String,
        date: String,
        description: String,
    ): Result<Unit> = call { api ->
        api.transferGroupAccounts(
            id,
            GroupTransferRequest(
                fromAccountId,
                toAccountId,
                amount,
                date,
                description,
            ),
        )
        Unit
    }

    suspend fun expenses(id: Int): Result<List<GroupExpenseDto>> =
        call { api -> api.groupExpenses(id).expenses }

    suspend fun createExpense(
        id: Int,
        request: GroupExpenseCreateRequest,
    ): Result<GroupExpenseDto> = call { api -> api.createGroupExpense(id, request) }

    suspend fun deleteExpense(id: Int, expenseId: Int): Result<Unit> = call { api ->
        val response = api.deleteGroupExpense(id, expenseId)
        if (!response.isSuccessful) error("Eliminazione non riuscita.")
    }

    suspend fun approveExpense(id: Int, expenseId: Int): Result<GroupExpenseDto> =
        call { api -> api.approveGroupExpense(id, expenseId) }

    suspend fun respondShare(
        id: Int,
        shareId: Int,
        status: String,
    ): Result<GroupShareDto> = call { api ->
        api.respondGroupShare(id, shareId, GroupShareResponseRequest(status))
    }

    suspend fun resolveShare(
        id: Int,
        shareId: Int,
        resolution: String,
        amount: String? = null,
    ): Result<GroupShareDto> = call { api ->
        api.resolveGroupShare(id, shareId, GroupShareResolveRequest(resolution, amount))
    }

    suspend fun balances(id: Int): Result<GroupBalancesDto> =
        call { api -> api.groupBalances(id) }

    suspend fun settlements(id: Int): Result<List<GroupSettlementDto>> =
        call { api -> api.groupSettlements(id).settlements }

    suspend fun createSettlement(
        id: Int,
        request: GroupSettlementCreateRequest,
    ): Result<GroupSettlementDto> = call { api -> api.createGroupSettlement(id, request) }

    suspend fun cashRequests(id: Int): Result<List<GroupCashRequestDto>> =
        call { api -> api.groupCashRequests(id).requests }

    suspend fun createCashRequest(
        id: Int,
        request: GroupCashRequestCreateRequest,
    ): Result<GroupCashRequestDto> = call { api -> api.createGroupCashRequest(id, request) }

    suspend fun approveCashRequest(id: Int, requestId: Int): Result<GroupCashRequestDto> =
        call { api -> api.approveGroupCashRequest(id, requestId) }

    suspend fun rejectCashRequest(id: Int, requestId: Int): Result<GroupCashRequestDto> =
        call { api -> api.rejectGroupCashRequest(id, requestId) }

    suspend fun cancelCashRequest(id: Int, requestId: Int): Result<GroupCashRequestDto> =
        call { api -> api.cancelGroupCashRequest(id, requestId) }

    suspend fun movements(id: Int): Result<List<TransactionDto>> =
        call { api -> api.groupMovements(id).movements }

    suspend fun notifications(): Result<List<GroupNotificationDto>> = call { api ->
        api.groupNotifications().notifications
    }

    suspend fun markNotificationsRead(): Result<Unit> = call { api ->
        api.markGroupNotificationsRead()
        Unit
    }
}
