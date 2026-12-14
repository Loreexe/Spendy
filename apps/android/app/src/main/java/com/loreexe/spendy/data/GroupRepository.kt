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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Client dei gruppi (beta). I gruppi esistono solo sul server: la schermata
 * viene mostrata solo in modalità server, mai con l'archivio locale.
 *
 * Le GET concorrenti identiche vengono condivise (dedup in-flight) e le
 * mutazioni incrementano una generazione, così un refresh dopo un'azione non
 * si aggancia mai a una lettura precedente in corso (AND-SYS-09).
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

    private val generation = AtomicLong(0)
    private val coalesceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val coalesceMutex = Mutex()
    private val inFlight = mutableMapOf<String, CompletableDeferred<Result<Any?>>>()

    /** Scrittura: invalida le letture condivise avviate prima della mutazione. */
    private suspend fun <T> write(block: suspend (SpendyApi) -> T): Result<T> {
        generation.incrementAndGet()
        return call(block)
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T> read(
        key: String,
        block: suspend (SpendyApi) -> T,
    ): Result<T> {
        val scopedKey = "${generation.get()}:$key"
        var owner: CompletableDeferred<Result<Any?>>? = null
        val pending: CompletableDeferred<Result<Any?>> = coalesceMutex.withLock {
            val existing = inFlight[scopedKey]
            if (existing != null) {
                existing
            } else {
                CompletableDeferred<Result<Any?>>().also {
                    inFlight[scopedKey] = it
                    owner = it
                }
            }
        }
        owner?.let { created ->
            coalesceScope.launch {
                val result: Result<T> = try {
                    call(block)
                } catch (error: CancellationException) {
                    Result.failure(error)
                } catch (error: Throwable) {
                    Result.failure(error)
                }
                coalesceMutex.withLock {
                    if (inFlight[scopedKey] === created) inFlight.remove(scopedKey)
                }
                created.complete(result)
            }
        }
        return pending.await() as Result<T>
    }

    suspend fun me(): Result<UserDto?> =
        read("me") { api -> api.me().user }

    suspend fun groups(): Result<List<GroupSummaryDto>> =
        read("groups") { api -> api.groups().groups }

    suspend fun createGroup(name: String): Result<GroupSummaryDto> =
        write { api -> api.createGroup(GroupCreateRequest(name)) }

    suspend fun group(id: Int): Result<GroupDetailDto> =
        read("group:$id") { api -> api.group(id) }

    suspend fun updateGroup(
        id: Int,
        name: String? = null,
        defaultAccountId: Int? = null,
    ): Result<GroupSummaryDto> = write { api ->
        api.updateGroup(id, GroupUpdateRequest(name, defaultAccountId))
    }

    suspend fun deleteGroup(id: Int): Result<Unit> = write { api ->
        val response = api.deleteGroup(id)
        if (!response.isSuccessful) error("Eliminazione non riuscita.")
    }

    suspend fun invitations(): Result<List<GroupInvitationDto>> = read("invitations") { api ->
        api.groupInvitations().invitations
    }

    suspend fun acceptInvitation(id: Int): Result<GroupMemberDto> =
        write { api -> api.acceptGroupInvitation(id) }

    suspend fun declineInvitation(id: Int): Result<GroupInvitationDto> =
        write { api -> api.declineGroupInvitation(id) }

    suspend fun members(id: Int): Result<List<GroupMemberDto>> =
        read("members:$id") { api -> api.groupMembers(id).members }

    suspend fun inviteMember(id: Int, value: String): Result<GroupInvitationDto> {
        val request = if (value.contains("@")) {
            GroupInviteRequest(email = value)
        } else {
            GroupInviteRequest(username = value)
        }
        return write { api -> api.inviteGroupMember(id, request) }
    }

    suspend fun updateMemberRole(
        id: Int,
        memberId: Int,
        role: String,
    ): Result<GroupMemberDto> = write { api ->
        api.updateGroupMember(id, memberId, GroupMemberUpdateRequest(role = role))
    }

    suspend fun updateMemberPersonalAccount(
        id: Int,
        memberId: Int,
        accountId: Int?,
    ): Result<GroupMemberDto> = write { api ->
        api.updateGroupMember(
            id,
            memberId,
            GroupMemberUpdateRequest(personalAccountId = accountId),
        )
    }

    suspend fun removeMember(id: Int, memberId: Int): Result<Unit> = write { api ->
        val response = api.removeGroupMember(id, memberId)
        if (!response.isSuccessful) error("Rimozione non riuscita.")
    }

    suspend fun leaveGroup(id: Int): Result<Unit> = write { api ->
        val response = api.leaveGroup(id)
        if (!response.isSuccessful) error("Uscita non riuscita.")
    }

    suspend fun transferPermanentAdmin(id: Int, memberId: Int): Result<Unit> = write { api ->
        api.transferGroupAdmin(id, mapOf("member_id" to memberId))
        Unit
    }

    suspend fun invitationsForGroup(id: Int): Result<List<GroupInvitationDto>> =
        read("invitations:$id") { api ->
            api.groupInvitationsForGroup(id).invitations
        }

    suspend fun revokeInvitation(id: Int, invitationId: Int): Result<Unit> = write { api ->
        val response = api.revokeGroupInvitation(id, invitationId)
        if (!response.isSuccessful) error("Revoca non riuscita.")
    }

    suspend fun accounts(id: Int): Result<List<GroupAccountDto>> =
        read("accounts:$id") { api -> api.groupAccounts(id).accounts }

    suspend fun createAccount(
        id: Int,
        name: String,
        type: String,
        color: String,
    ): Result<GroupAccountDto> = write { api ->
        api.createGroupAccount(id, GroupAccountCreateRequest(name, type, color))
    }

    suspend fun updateAccount(
        id: Int,
        accountId: Int,
        name: String? = null,
        type: String? = null,
        color: String? = null,
        archived: Boolean? = null,
    ): Result<GroupAccountDto> = write { api ->
        api.updateGroupAccount(
            id,
            accountId,
            GroupAccountUpdateRequest(name, type, color, archived),
        )
    }

    suspend fun deleteAccount(id: Int, accountId: Int): Result<Unit> = write { api ->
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
    ): Result<Unit> = write { api ->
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
    ): Result<Unit> = write { api ->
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
        read("expenses:$id") { api -> api.groupExpenses(id).expenses }

    suspend fun createExpense(
        id: Int,
        request: GroupExpenseCreateRequest,
    ): Result<GroupExpenseDto> = write { api -> api.createGroupExpense(id, request) }

    suspend fun deleteExpense(id: Int, expenseId: Int): Result<Unit> = write { api ->
        val response = api.deleteGroupExpense(id, expenseId)
        if (!response.isSuccessful) error("Eliminazione non riuscita.")
    }

    suspend fun approveExpense(id: Int, expenseId: Int): Result<GroupExpenseDto> =
        write { api -> api.approveGroupExpense(id, expenseId) }

    suspend fun respondShare(
        id: Int,
        shareId: Int,
        status: String,
    ): Result<GroupShareDto> = write { api ->
        api.respondGroupShare(id, shareId, GroupShareResponseRequest(status))
    }

    suspend fun resolveShare(
        id: Int,
        shareId: Int,
        resolution: String,
        amount: String? = null,
    ): Result<GroupShareDto> = write { api ->
        api.resolveGroupShare(id, shareId, GroupShareResolveRequest(resolution, amount))
    }

    suspend fun balances(id: Int): Result<GroupBalancesDto> =
        read("balances:$id") { api -> api.groupBalances(id) }

    suspend fun settlements(id: Int): Result<List<GroupSettlementDto>> =
        read("settlements:$id") { api -> api.groupSettlements(id).settlements }

    suspend fun createSettlement(
        id: Int,
        request: GroupSettlementCreateRequest,
    ): Result<GroupSettlementDto> = write { api -> api.createGroupSettlement(id, request) }

    suspend fun cashRequests(id: Int): Result<List<GroupCashRequestDto>> =
        read("cash:$id") { api -> api.groupCashRequests(id).requests }

    suspend fun createCashRequest(
        id: Int,
        request: GroupCashRequestCreateRequest,
    ): Result<GroupCashRequestDto> = write { api -> api.createGroupCashRequest(id, request) }

    suspend fun approveCashRequest(id: Int, requestId: Int): Result<GroupCashRequestDto> =
        write { api -> api.approveGroupCashRequest(id, requestId) }

    suspend fun rejectCashRequest(id: Int, requestId: Int): Result<GroupCashRequestDto> =
        write { api -> api.rejectGroupCashRequest(id, requestId) }

    suspend fun cancelCashRequest(id: Int, requestId: Int): Result<GroupCashRequestDto> =
        write { api -> api.cancelGroupCashRequest(id, requestId) }

    suspend fun movements(id: Int): Result<List<TransactionDto>> =
        read("movements:$id") { api -> api.groupMovements(id).movements }

    suspend fun notifications(): Result<List<GroupNotificationDto>> = read("notifications") { api ->
        api.groupNotifications().notifications
    }

    suspend fun markNotificationsRead(): Result<Unit> = write { api ->
        api.markGroupNotificationsRead()
        Unit
    }
}
