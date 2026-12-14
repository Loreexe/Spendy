package com.loreexe.spendy.data.remote

import com.loreexe.spendy.data.model.AccountCreateRequest
import com.loreexe.spendy.data.model.AutomationDto
import com.loreexe.spendy.data.model.AutomationListDto
import com.loreexe.spendy.data.model.AutomationResolveRequest
import com.loreexe.spendy.data.model.AutomationWriteRequest
import com.loreexe.spendy.data.model.AccountDto
import com.loreexe.spendy.data.model.AccountUpdateRequest
import com.loreexe.spendy.data.model.AccountsResponse
import com.loreexe.spendy.data.model.CategoryDto
import com.loreexe.spendy.data.model.CategorySuggestionDto
import com.loreexe.spendy.data.model.CategoryWriteRequest
import com.loreexe.spendy.data.model.DashboardDto
import com.loreexe.spendy.data.model.DeviceListDto
import com.loreexe.spendy.data.model.DeviceRenameRequest
import com.loreexe.spendy.data.model.DeviceTokenDto
import com.loreexe.spendy.data.model.ExecutionListDto
import com.loreexe.spendy.data.model.HealthDto
import com.loreexe.spendy.data.model.InvestmentDetailDto
import com.loreexe.spendy.data.model.InvestmentListDto
import com.loreexe.spendy.data.model.InvestmentOperationDto
import com.loreexe.spendy.data.model.InvestmentOperationRequest
import com.loreexe.spendy.data.model.InvestmentPositionCreateRequest
import com.loreexe.spendy.data.model.InvestmentPositionDto
import com.loreexe.spendy.data.model.InvestmentPositionUpdateRequest
import com.loreexe.spendy.data.model.InvestmentSourceRequest
import com.loreexe.spendy.data.model.LoginRequest
import com.loreexe.spendy.data.model.LoginResponse
import com.loreexe.spendy.data.model.MeResponse
import com.loreexe.spendy.data.model.MovementDefaultsDto
import com.loreexe.spendy.data.model.NotificationListDto
import com.loreexe.spendy.data.model.NotificationReadRequest
import com.loreexe.spendy.data.model.PairingClaimDto
import com.loreexe.spendy.data.model.PairingClaimRequest
import com.loreexe.spendy.data.model.PairingCompleteDto
import com.loreexe.spendy.data.model.PairingCreateDto
import com.loreexe.spendy.data.model.PairingDto
import com.loreexe.spendy.data.model.PairingListDto
import com.loreexe.spendy.data.model.PasswordChangeRequest
import com.loreexe.spendy.data.model.PasswordChangeResponse
import com.loreexe.spendy.data.model.ProfileUpdateRequest
import com.loreexe.spendy.data.model.SavingsCreateRequest
import com.loreexe.spendy.data.model.SavingsDto
import com.loreexe.spendy.data.model.SavingsListDto
import com.loreexe.spendy.data.model.SavingsUpdateRequest
import com.loreexe.spendy.data.model.SearchResponseDto
import com.loreexe.spendy.data.model.SeriesResponseDto
import com.loreexe.spendy.data.model.TagDto
import com.loreexe.spendy.data.model.TagWriteRequest
import com.loreexe.spendy.data.model.TrashActionRequest
import com.loreexe.spendy.data.model.TrashListDto
import com.loreexe.spendy.data.model.TransactionDto
import com.loreexe.spendy.data.model.TransactionWriteRequest
import com.loreexe.spendy.data.model.TransactionsResponse
import com.loreexe.spendy.data.model.*
import kotlinx.serialization.json.JsonObject
import okhttp3.MultipartBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.PUT
import retrofit2.http.POST
import retrofit2.http.Multipart
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming

interface SpendyApi {
    @GET("health/")
    suspend fun health(): HealthDto

    @POST("auth/login/")
    suspend fun login(@Body request: LoginRequest): LoginResponse

    /** Revoca il token del dispositivo corrente sul server (AND-SYS-01). */
    @POST("auth/logout/")
    suspend fun logout(): JsonObject

    @GET("auth/me/")
    suspend fun me(): MeResponse

    /** Avatar in archivio sul server (richiede il token, come le altre API). */
    @Streaming
    @GET("auth/avatar/")
    suspend fun avatar(): ResponseBody

    @Multipart
    @POST("auth/avatar/")
    suspend fun uploadAvatar(@Part avatar: MultipartBody.Part): MeResponse

    @DELETE("auth/avatar/")
    suspend fun deleteAvatar(): MeResponse

    @GET("finance/dashboard/")
    suspend fun dashboard(
        @Query("start") start: String? = null,
        @Query("end") end: String? = null,
    ): DashboardDto

    @GET("finance/accounts/")
    suspend fun accounts(): AccountsResponse

    @GET("finance/movement-defaults/")
    suspend fun movementDefaults(): MovementDefaultsDto

    @POST("finance/accounts/")
    suspend fun createAccount(@Body request: AccountCreateRequest): AccountDto

    @PATCH("finance/accounts/{id}/")
    suspend fun updateAccount(
        @Path("id") id: Int,
        @Body request: AccountUpdateRequest,
    ): AccountDto

    @DELETE("finance/accounts/{id}/")
    suspend fun deleteAccount(@Path("id") id: Int): Response<Unit>

    @GET("finance/transactions/")
    suspend fun transactions(
        @Query("limit") limit: Int = 200,
        @Query("offset") offset: Int = 0,
        @Query("start") start: String? = null,
        @Query("end") end: String? = null,
        @Query("account") account: Int? = null,
        @Query("category") category: Int? = null,
        @Query("tag") tag: String? = null,
    ): TransactionsResponse

    @POST("finance/transactions/")
    suspend fun createTransaction(@Body request: TransactionWriteRequest): TransactionDto

    @PATCH("finance/transactions/{id}/")
    suspend fun updateTransaction(
        @Path("id") id: Int,
        @Body request: TransactionWriteRequest,
    ): TransactionDto

    @DELETE("finance/transactions/{id}/")
    suspend fun deleteTransaction(@Path("id") id: Int): Response<Unit>

    @GET("finance/categories/")
    suspend fun categories(): List<CategoryDto>

    @GET("finance/suggest-category/")
    suspend fun suggestCategory(
        @Query("description") description: String,
        @Query("account") account: Int? = null,
        @Query("amount") amount: String? = null,
        @Query("kind") kind: String? = null,
    ): CategorySuggestionDto

    @POST("finance/categories/")
    suspend fun createCategory(@Body request: CategoryWriteRequest): CategoryDto

    @PATCH("finance/categories/{id}/")
    suspend fun renameCategory(
        @Path("id") id: Int,
        @Body request: CategoryWriteRequest,
    ): CategoryDto

    @DELETE("finance/categories/{id}/")
    suspend fun deleteCategory(@Path("id") id: Int): Response<Unit>

    @GET("finance/tags/")
    suspend fun tags(): List<TagDto>

    @POST("finance/tags/")
    suspend fun createTag(@Body request: TagWriteRequest): TagDto

    @PATCH("finance/tags/{id}/")
    suspend fun renameTag(
        @Path("id") id: Int,
        @Body request: TagWriteRequest,
    ): TagDto

    @DELETE("finance/tags/{id}/")
    suspend fun deleteTag(@Path("id") id: Int): Response<Unit>

    @GET("finance/dashboard/series/")
    suspend fun series(
        @Query("start") start: String? = null,
        @Query("end") end: String? = null,
    ): SeriesResponseDto

    @GET("finance/search/")
    suspend fun search(@Query("q") query: String): SearchResponseDto

    @GET("finance/automations/")
    suspend fun automations(): AutomationListDto

    @POST("finance/automations/")
    suspend fun createAutomation(@Body request: AutomationWriteRequest): AutomationDto

    @PATCH("finance/automations/{id}/")
    suspend fun updateAutomation(
        @Path("id") id: Int,
        @Body request: AutomationWriteRequest,
    ): AutomationDto

    @DELETE("finance/automations/{id}/")
    suspend fun deleteAutomation(@Path("id") id: Int): Response<Unit>

    @POST("finance/automations/{id}/run/")
    suspend fun runAutomation(@Path("id") id: Int): Unit

    @POST("finance/automations/run/")
    suspend fun runAllAutomations(): Unit

    @POST("finance/automations/{id}/resolve/")
    suspend fun resolveAutomation(
        @Path("id") id: Int,
        @Body request: AutomationResolveRequest,
    ): Unit

    @GET("finance/automation-executions/")
    suspend fun automationExecutions(
        @Query("automation") automation: Int? = null,
        @Query("limit") limit: Int = 100,
    ): ExecutionListDto

    @GET("finance/notifications/")
    suspend fun notifications(@Query("limit") limit: Int = 100): NotificationListDto

    @POST("finance/notifications/read/")
    suspend fun readNotifications(@Body request: NotificationReadRequest): Unit

    @GET("finance/savings/")
    suspend fun savings(): SavingsListDto

    @POST("finance/savings/")
    suspend fun createSavings(@Body request: SavingsCreateRequest): SavingsDto

    @PATCH("finance/savings/{id}/")
    suspend fun renameSavings(
        @Path("id") id: Int,
        @Body request: SavingsUpdateRequest,
    ): SavingsDto

    @DELETE("finance/savings/{id}/")
    suspend fun deleteSavings(@Path("id") id: Int): Response<Unit>

    @GET("finance/investments/")
    suspend fun investments(): InvestmentListDto

    @POST("finance/investments/")
    suspend fun createInvestmentPosition(
        @Body request: InvestmentPositionCreateRequest,
    ): InvestmentPositionDto

    @GET("finance/investments/{id}/")
    suspend fun investmentDetail(@Path("id") id: Int): InvestmentDetailDto

    @PATCH("finance/investments/{id}/")
    suspend fun updateInvestmentPosition(
        @Path("id") id: Int,
        @Body request: InvestmentPositionUpdateRequest,
    ): InvestmentPositionDto

    @DELETE("finance/investments/{id}/")
    suspend fun deleteInvestmentPosition(@Path("id") id: Int): Response<Unit>

    @POST("finance/investments/{id}/operations/")
    suspend fun createInvestmentOperation(
        @Path("id") id: Int,
        @Body request: InvestmentOperationRequest,
    ): InvestmentOperationDto

    @PATCH("finance/investments/operations/{id}/")
    suspend fun updateInvestmentOperation(
        @Path("id") id: Int,
        @Body request: InvestmentOperationRequest,
    ): InvestmentOperationDto

    @DELETE("finance/investments/operations/{id}/")
    suspend fun deleteInvestmentOperation(@Path("id") id: Int): Response<Unit>

    @PUT("finance/investments/account/")
    suspend fun setInvestmentSource(@Body request: InvestmentSourceRequest): Unit

    @GET("finance/trash/")
    suspend fun trash(): TrashListDto

    @POST("finance/trash/restore/")
    suspend fun restoreTrash(@Body request: TrashActionRequest): Unit

    @POST("finance/trash/purge/")
    suspend fun purgeTrash(@Body request: TrashActionRequest): Unit

    @POST("finance/trash/empty/")
    suspend fun emptyTrash(): Unit

    @Streaming
    @GET("finance/export/")
    suspend fun exportCsv(): ResponseBody

    @Streaming
    @GET("finance/export/archive/")
    suspend fun exportArchive(): ResponseBody

    @Multipart
    @POST("finance/import/analyze/")
    suspend fun analyzeCsv(@Part file: MultipartBody.Part): JsonObject

    @POST("finance/import/confirm/")
    suspend fun confirmCsv(@Body body: JsonObject): JsonObject

    @Multipart
    @POST("finance/import/archive/analyze/")
    suspend fun analyzeArchive(@Part file: MultipartBody.Part): JsonObject

    @Multipart
    @POST("finance/import/archive/confirm/")
    suspend fun confirmArchive(@Part file: MultipartBody.Part): JsonObject

    @PATCH("auth/me/")
    suspend fun updateProfile(@Body request: ProfileUpdateRequest): MeResponse

    @POST("auth/password/")
    suspend fun changePassword(@Body request: PasswordChangeRequest): PasswordChangeResponse

    @GET("auth/devices/")
    suspend fun devices(): DeviceListDto

    @PATCH("auth/devices/{id}/")
    suspend fun renameDevice(
        @Path("id") id: Int,
        @Body request: DeviceRenameRequest,
    ): DeviceTokenDto

    @DELETE("auth/devices/{id}/")
    suspend fun revokeDevice(@Path("id") id: Int): Response<Unit>

    @GET("auth/pairings/")
    suspend fun pairings(): PairingListDto

    @POST("auth/pairings/")
    suspend fun createPairing(): PairingCreateDto

    @POST("auth/pairings/{id}/approve/")
    suspend fun approvePairing(@Path("id") id: String): PairingDto

    @POST("auth/pairings/{id}/reject/")
    suspend fun rejectPairing(@Path("id") id: String): PairingDto

    @POST("auth/pairings/claim/")
    suspend fun claimPairing(@Body request: PairingClaimRequest): PairingClaimDto

    @GET("auth/pairings/{id}/status/")
    suspend fun pairingStatus(
        @Path("id") id: String,
        @Header("X-Pairing-Claim") claim: String,
    ): PairingDto

    @POST("auth/pairings/{id}/complete/")
    suspend fun completePairing(
        @Path("id") id: String,
        @Header("X-Pairing-Claim") claim: String,
    ): PairingCompleteDto

    // Gruppi (beta) — disponibili solo in modalità server.
    @GET("finance/groups/")
    suspend fun groups(): GroupsResponse

    @POST("finance/groups/")
    suspend fun createGroup(@Body request: GroupCreateRequest): GroupSummaryDto

    @GET("finance/groups/{id}/")
    suspend fun group(@Path("id") id: Int): GroupDetailDto

    @PATCH("finance/groups/{id}/")
    suspend fun updateGroup(
        @Path("id") id: Int,
        @Body request: GroupUpdateRequest,
    ): GroupSummaryDto

    @DELETE("finance/groups/{id}/")
    suspend fun deleteGroup(@Path("id") id: Int): Response<Unit>

    @GET("finance/groups/invitations/")
    suspend fun groupInvitations(): GroupInvitationsResponse

    @POST("finance/groups/invitations/{id}/accept/")
    suspend fun acceptGroupInvitation(
        @Path("id") id: Int,
        @Body request: GroupMemberUpdateRequest = GroupMemberUpdateRequest(),
    ): GroupMemberDto

    @POST("finance/groups/invitations/{id}/decline/")
    suspend fun declineGroupInvitation(@Path("id") id: Int): GroupInvitationDto

    @GET("finance/groups/{id}/members/")
    suspend fun groupMembers(@Path("id") id: Int): GroupMembersResponse

    @POST("finance/groups/{id}/members/")
    suspend fun inviteGroupMember(
        @Path("id") id: Int,
        @Body request: GroupInviteRequest,
    ): GroupInvitationDto

    @PATCH("finance/groups/{id}/members/{memberId}/")
    suspend fun updateGroupMember(
        @Path("id") id: Int,
        @Path("memberId") memberId: Int,
        @Body request: GroupMemberUpdateRequest,
    ): GroupMemberDto

    @DELETE("finance/groups/{id}/members/{memberId}/")
    suspend fun removeGroupMember(
        @Path("id") id: Int,
        @Path("memberId") memberId: Int,
    ): Response<Unit>

    @POST("finance/groups/{id}/leave/")
    suspend fun leaveGroup(@Path("id") id: Int): Response<Unit>

    @POST("finance/groups/{id}/transfer-admin/")
    suspend fun transferGroupAdmin(
        @Path("id") id: Int,
        @Body body: Map<String, Int>,
    ): Map<String, String>

    @GET("finance/groups/{id}/invitations/")
    suspend fun groupInvitationsForGroup(@Path("id") id: Int): GroupInvitationsResponse

    @POST("finance/groups/{id}/invitations/{invitationId}/revoke/")
    suspend fun revokeGroupInvitation(
        @Path("id") id: Int,
        @Path("invitationId") invitationId: Int,
    ): Response<Unit>

    @GET("finance/groups/{id}/accounts/")
    suspend fun groupAccounts(@Path("id") id: Int): GroupAccountsResponse

    @POST("finance/groups/{id}/accounts/")
    suspend fun createGroupAccount(
        @Path("id") id: Int,
        @Body request: GroupAccountCreateRequest,
    ): GroupAccountDto

    @PATCH("finance/groups/{id}/accounts/{accountId}/")
    suspend fun updateGroupAccount(
        @Path("id") id: Int,
        @Path("accountId") accountId: Int,
        @Body request: GroupAccountUpdateRequest,
    ): GroupAccountDto

    @DELETE("finance/groups/{id}/accounts/{accountId}/")
    suspend fun deleteGroupAccount(
        @Path("id") id: Int,
        @Path("accountId") accountId: Int,
    ): Response<Unit>

    @POST("finance/groups/{id}/accounts/{accountId}/topup/")
    suspend fun topupGroupAccount(
        @Path("id") id: Int,
        @Path("accountId") accountId: Int,
        @Body request: GroupTopupRequest,
    ): JsonObject

    @POST("finance/groups/{id}/transfers/")
    suspend fun transferGroupAccounts(
        @Path("id") id: Int,
        @Body request: GroupTransferRequest,
    ): JsonObject

    @GET("finance/groups/{id}/expenses/")
    suspend fun groupExpenses(@Path("id") id: Int): GroupExpensesResponse

    @POST("finance/groups/{id}/expenses/")
    suspend fun createGroupExpense(
        @Path("id") id: Int,
        @Body request: GroupExpenseCreateRequest,
    ): GroupExpenseDto

    @PATCH("finance/groups/{id}/expenses/{expenseId}/")
    suspend fun updateGroupExpense(
        @Path("id") id: Int,
        @Path("expenseId") expenseId: Int,
        @Body request: GroupExpenseCreateRequest,
    ): GroupExpenseDto

    @DELETE("finance/groups/{id}/expenses/{expenseId}/")
    suspend fun deleteGroupExpense(
        @Path("id") id: Int,
        @Path("expenseId") expenseId: Int,
    ): Response<Unit>

    @POST("finance/groups/{id}/expenses/{expenseId}/approve/")
    suspend fun approveGroupExpense(
        @Path("id") id: Int,
        @Path("expenseId") expenseId: Int,
    ): GroupExpenseDto

    @PATCH("finance/groups/{id}/shares/{shareId}/")
    suspend fun respondGroupShare(
        @Path("id") id: Int,
        @Path("shareId") shareId: Int,
        @Body request: GroupShareResponseRequest,
    ): GroupShareDto

    @POST("finance/groups/{id}/shares/{shareId}/resolve/")
    suspend fun resolveGroupShare(
        @Path("id") id: Int,
        @Path("shareId") shareId: Int,
        @Body request: GroupShareResolveRequest,
    ): GroupShareDto

    @GET("finance/groups/{id}/balances/")
    suspend fun groupBalances(@Path("id") id: Int): GroupBalancesDto

    @GET("finance/groups/{id}/settlements/")
    suspend fun groupSettlements(@Path("id") id: Int): GroupSettlementsResponse

    @POST("finance/groups/{id}/settlements/")
    suspend fun createGroupSettlement(
        @Path("id") id: Int,
        @Body request: GroupSettlementCreateRequest,
    ): GroupSettlementDto

    @GET("finance/groups/{id}/cash-requests/")
    suspend fun groupCashRequests(@Path("id") id: Int): GroupCashRequestsResponse

    @POST("finance/groups/{id}/cash-requests/")
    suspend fun createGroupCashRequest(
        @Path("id") id: Int,
        @Body request: GroupCashRequestCreateRequest,
    ): GroupCashRequestDto

    @POST("finance/groups/{id}/cash-requests/{requestId}/approve/")
    suspend fun approveGroupCashRequest(
        @Path("id") id: Int,
        @Path("requestId") requestId: Int,
    ): GroupCashRequestDto

    @POST("finance/groups/{id}/cash-requests/{requestId}/reject/")
    suspend fun rejectGroupCashRequest(
        @Path("id") id: Int,
        @Path("requestId") requestId: Int,
        @Body body: Map<String, String> = emptyMap(),
    ): GroupCashRequestDto

    @POST("finance/groups/{id}/cash-requests/{requestId}/cancel/")
    suspend fun cancelGroupCashRequest(
        @Path("id") id: Int,
        @Path("requestId") requestId: Int,
    ): GroupCashRequestDto

    @GET("finance/groups/{id}/movements/")
    suspend fun groupMovements(@Path("id") id: Int): GroupMovementsResponse

    @GET("finance/groups/notifications/")
    suspend fun groupNotifications(): GroupNotificationsResponse

    @POST("finance/groups/notifications/")
    suspend fun markGroupNotificationsRead(
        @Body body: Map<String, List<Int>> = emptyMap(),
    ): Map<String, Boolean>
}
