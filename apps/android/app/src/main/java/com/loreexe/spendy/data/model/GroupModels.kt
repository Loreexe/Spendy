package com.loreexe.spendy.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Gruppi (beta): DTO allineati alle API `/api/finance/groups/`.
 * Il client Android usa i gruppi solo in modalità server.
 */

@Serializable
data class GroupDefaultAccountDto(
    val id: Int,
    val name: String = "",
)

@Serializable
data class GroupSummaryDto(
    val id: Int,
    val uuid: String = "",
    val name: String = "",
    @SerialName("created_by") val createdBy: Int? = null,
    @SerialName("created_by_name") val createdByName: String = "",
    @SerialName("default_account") val defaultAccount: GroupDefaultAccountDto? = null,
    val role: String? = null,
    @SerialName("member_count") val memberCount: Int = 0,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class GroupMemberDto(
    val id: Int,
    val user: Int,
    val username: String = "",
    @SerialName("display_name") val displayName: String = "",
    val role: String = "user",
    @SerialName("role_label") val roleLabel: String = "Utente",
    @SerialName("personal_account") val personalAccount: Int? = null,
    @SerialName("personal_account_name") val personalAccountName: String? = null,
    @SerialName("joined_at") val joinedAt: String = "",
    @SerialName("left_at") val leftAt: String? = null,
    @SerialName("is_active") val isActive: Boolean = true,
)

@Serializable
data class GroupInvitationDto(
    val id: Int,
    val group: Int,
    @SerialName("group_name") val groupName: String = "",
    @SerialName("invited_user") val invitedUser: Int = 0,
    @SerialName("invited_user_name") val invitedUserName: String = "",
    @SerialName("invited_by") val invitedBy: Int? = null,
    @SerialName("invited_by_name") val invitedByName: String = "",
    val status: String = "pending",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("expires_at") val expiresAt: String = "",
    @SerialName("responded_at") val respondedAt: String? = null,
)

@Serializable
data class GroupAccountDto(
    val id: Int,
    val uuid: String = "",
    val name: String = "",
    val type: String = "other",
    @SerialName("type_label") val typeLabel: String = "Altro",
    val color: String = "",
    val archived: Boolean = false,
    val balance: String = "0.00",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class GroupShareDto(
    val id: Int,
    val expense: Int,
    @SerialName("debtor_member_id") val debtorMemberId: Int? = null,
    @SerialName("debtor_name") val debtorName: String = "",
    val amount: String = "0.00",
    @SerialName("settled_amount") val settledAmount: String = "0.00",
    val remaining: String = "0.00",
    val status: String = "pending",
    @SerialName("status_label") val statusLabel: String = "In attesa",
    @SerialName("response_note") val responseNote: String = "",
    val resolution: String = "",
    @SerialName("resolved_at") val resolvedAt: String? = null,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("responded_at") val respondedAt: String? = null,
)

@Serializable
data class GroupExpenseDto(
    val id: Int,
    val source: String = "personal",
    @SerialName("source_label") val sourceLabel: String = "Conto personale",
    val status: String = "approved",
    @SerialName("status_label") val statusLabel: String = "Approvata",
    val amount: String = "0.00",
    val date: String = "",
    val description: String = "",
    @SerialName("payer_member_id") val payerMemberId: Int? = null,
    @SerialName("payer_name") val payerName: String = "",
    @SerialName("account_id") val accountId: Int? = null,
    @SerialName("account_name") val accountName: String = "",
    @SerialName("is_locked") val isLocked: Boolean = false,
    @SerialName("locked_at") val lockedAt: String? = null,
    @SerialName("created_by") val createdBy: Int? = null,
    @SerialName("created_by_name") val createdByName: String = "",
    @SerialName("approved_at") val approvedAt: String? = null,
    val shares: List<GroupShareDto> = emptyList(),
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class GroupSettlementDto(
    val id: Int,
    @SerialName("from_member_id") val fromMemberId: Int? = null,
    @SerialName("from_name") val fromName: String = "",
    @SerialName("to_member_id") val toMemberId: Int? = null,
    @SerialName("to_name") val toName: String = "",
    val amount: String = "0.00",
    @SerialName("credit_amount") val creditAmount: String = "0.00",
    val date: String = "",
    val note: String = "",
    @SerialName("created_at") val createdAt: String = "",
)

@Serializable
data class GroupCashRequestDto(
    val id: Int,
    val kind: String = "withdrawal",
    @SerialName("kind_label") val kindLabel: String = "Prelievo libero",
    val status: String = "pending",
    @SerialName("status_label") val statusLabel: String = "In attesa",
    @SerialName("account_id") val accountId: Int? = null,
    @SerialName("member_id") val memberId: Int? = null,
    @SerialName("expense_id") val expenseId: Int? = null,
    val amount: String = "0.00",
    @SerialName("paid_amount") val paidAmount: String = "0.00",
    val date: String = "",
    val description: String = "",
    @SerialName("created_by") val createdBy: Int? = null,
    @SerialName("approved_at") val approvedAt: String? = null,
    @SerialName("created_at") val createdAt: String = "",
)

@Serializable
data class GroupNotificationDto(
    val id: Int,
    val group: Int = 0,
    @SerialName("group_name") val groupName: String = "",
    val kind: String = "",
    val message: String = "",
    @SerialName("read_at") val readAt: String? = null,
    @SerialName("is_read") val isRead: Boolean = false,
    @SerialName("created_at") val createdAt: String = "",
)

@Serializable
data class GroupBalanceMemberDto(
    @SerialName("member_id") val memberId: Int,
    @SerialName("display_name") val displayName: String = "",
    @SerialName("user_id") val userId: Int = 0,
    @SerialName("owed_to_me") val owedToMe: String = "0.00",
    @SerialName("i_owe") val iOwe: String = "0.00",
    val net: String = "0.00",
    val credit: String = "0.00",
)

@Serializable
data class GroupPairwiseDto(
    @SerialName("debtor_member_id") val debtorMemberId: Int,
    @SerialName("payer_member_id") val payerMemberId: Int,
    val amount: String = "0.00",
)

@Serializable
data class GroupBalanceAccountDto(
    val id: Int,
    val name: String = "",
    val archived: Boolean = false,
    val balance: String = "0.00",
)

@Serializable
data class GroupBalancesDto(
    val members: List<GroupBalanceMemberDto> = emptyList(),
    val pairwise: List<GroupPairwiseDto> = emptyList(),
    val accounts: List<GroupBalanceAccountDto> = emptyList(),
    val total: String = "0.00",
)

@Serializable
data class GroupDetailDto(
    val id: Int,
    val uuid: String = "",
    val name: String = "",
    @SerialName("created_by") val createdBy: Int? = null,
    @SerialName("created_by_name") val createdByName: String = "",
    @SerialName("default_account") val defaultAccount: GroupDefaultAccountDto? = null,
    val role: String? = null,
    @SerialName("member_count") val memberCount: Int = 0,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    val members: List<GroupMemberDto> = emptyList(),
    val accounts: List<GroupAccountDto> = emptyList(),
    val balances: GroupBalancesDto = GroupBalancesDto(),
)

@Serializable
data class GroupsResponse(
    val groups: List<GroupSummaryDto> = emptyList(),
)

@Serializable
data class GroupMembersResponse(
    val members: List<GroupMemberDto> = emptyList(),
)

@Serializable
data class GroupInvitationsResponse(
    val invitations: List<GroupInvitationDto> = emptyList(),
)

@Serializable
data class GroupAccountsResponse(
    val accounts: List<GroupAccountDto> = emptyList(),
)

@Serializable
data class GroupExpensesResponse(
    val expenses: List<GroupExpenseDto> = emptyList(),
)

@Serializable
data class GroupSettlementsResponse(
    val settlements: List<GroupSettlementDto> = emptyList(),
)

@Serializable
data class GroupCashRequestsResponse(
    val requests: List<GroupCashRequestDto> = emptyList(),
)

@Serializable
data class GroupMovementsResponse(
    val movements: List<TransactionDto> = emptyList(),
)

@Serializable
data class GroupNotificationsResponse(
    val notifications: List<GroupNotificationDto> = emptyList(),
)

@Serializable
data class GroupCreateRequest(
    val name: String,
)

@Serializable
data class GroupUpdateRequest(
    val name: String? = null,
    @SerialName("default_account_id") val defaultAccountId: Int? = null,
)

@Serializable
data class GroupInviteRequest(
    @SerialName("user_id") val userId: Int? = null,
    val username: String? = null,
    val email: String? = null,
)

@Serializable
data class GroupMemberUpdateRequest(
    val role: String? = null,
    @SerialName("personal_account_id") val personalAccountId: Int? = null,
)

@Serializable
data class GroupAccountCreateRequest(
    val name: String,
    val type: String = "other",
    val color: String = "",
)

@Serializable
data class GroupAccountUpdateRequest(
    val name: String? = null,
    val type: String? = null,
    val color: String? = null,
    val archived: Boolean? = null,
)

@Serializable
data class GroupTopupRequest(
    val amount: String,
    val date: String,
    val description: String = "",
    @SerialName("personal_account_id") val personalAccountId: Int? = null,
)

@Serializable
data class GroupTransferRequest(
    @SerialName("from_account_id") val fromAccountId: Int,
    @SerialName("to_account_id") val toAccountId: Int,
    val amount: String,
    val date: String,
    val description: String = "",
)

@Serializable
data class GroupShareSpecRequest(
    @SerialName("member_id") val memberId: Int,
    val mode: String = "fixed",
    val value: String? = null,
)

@Serializable
data class GroupExpenseCreateRequest(
    val source: String,
    val amount: String,
    val date: String,
    val description: String = "",
    @SerialName("account_id") val accountId: Int? = null,
    val shares: List<GroupShareSpecRequest> = emptyList(),
)

@Serializable
data class GroupSettlementCreateRequest(
    @SerialName("from_member_id") val fromMemberId: Int,
    @SerialName("to_member_id") val toMemberId: Int,
    val amount: String,
    val date: String,
    val note: String = "",
)

@Serializable
data class GroupCashRequestCreateRequest(
    val kind: String,
    @SerialName("account_id") val accountId: Int,
    val amount: String,
    val date: String,
    val description: String = "",
    @SerialName("expense_id") val expenseId: Int? = null,
)

@Serializable
data class GroupShareResponseRequest(
    val status: String,
    val note: String = "",
)

@Serializable
data class GroupShareResolveRequest(
    val resolution: String,
    val amount: String? = null,
    val note: String = "",
)
