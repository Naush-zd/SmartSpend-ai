package dev.nausheen.smartspend.data.network

import dev.nausheen.smartspend.data.model.Expense
import dev.nausheen.smartspend.data.model.ExpenseIn
import dev.nausheen.smartspend.data.model.GroupDetail
import dev.nausheen.smartspend.data.model.GroupExpenseIn
import dev.nausheen.smartspend.data.model.GroupIn
import dev.nausheen.smartspend.data.model.GroupMemberIn
import dev.nausheen.smartspend.data.model.GroupSummary
import dev.nausheen.smartspend.data.model.Invitation
import dev.nausheen.smartspend.data.model.Me
import dev.nausheen.smartspend.data.model.NotificationsPage
import dev.nausheen.smartspend.data.model.ProfileIn
import dev.nausheen.smartspend.data.model.ScanResult
import dev.nausheen.smartspend.data.model.SettlementIn
import dev.nausheen.smartspend.data.model.SimplifyIn
import dev.nausheen.smartspend.data.model.Split
import dev.nausheen.smartspend.data.model.SplitIn
import dev.nausheen.smartspend.data.model.SplitMember
import okhttp3.MultipartBody
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Multipart
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path

interface SmartSpendApi {
    @Multipart
    @POST("scan")
    suspend fun scan(
        @Header("Authorization") bearer: String,
        @Part file: MultipartBody.Part,
    ): ScanResult

    // expenses
    @GET("expenses")
    suspend fun listExpenses(@Header("Authorization") bearer: String): List<Expense>

    @POST("expenses")
    suspend fun createExpense(
        @Header("Authorization") bearer: String,
        @Body body: ExpenseIn,
    ): Expense

    @DELETE("expenses/{id}")
    suspend fun deleteExpense(
        @Header("Authorization") bearer: String,
        @Path("id") id: String,
    )

    // legacy single-user splits (no longer in the navigation; kept so the old
    // screen still compiles and the backend /splits data stays reachable)
    @GET("splits")
    suspend fun listSplits(@Header("Authorization") bearer: String): List<Split>

    @POST("splits")
    suspend fun createSplit(
        @Header("Authorization") bearer: String,
        @Body body: SplitIn,
    ): Split

    @PATCH("splits/members/{id}/paid")
    suspend fun markMemberPaid(
        @Header("Authorization") bearer: String,
        @Path("id") memberId: String,
    ): SplitMember

    // groups (Splitwise-style); every mutation returns the refreshed group
    @GET("groups")
    suspend fun listGroups(@Header("Authorization") bearer: String): List<GroupSummary>

    @POST("groups")
    suspend fun createGroup(
        @Header("Authorization") bearer: String,
        @Body body: GroupIn,
    ): GroupDetail

    @GET("groups/{id}")
    suspend fun getGroup(
        @Header("Authorization") bearer: String,
        @Path("id") groupId: String,
    ): GroupDetail

    @PATCH("groups/{id}/simplify")
    suspend fun setSimplify(
        @Header("Authorization") bearer: String,
        @Path("id") groupId: String,
        @Body body: SimplifyIn,
    ): GroupDetail

    /** Always a pending invite, whether or not the email has an account. */
    @POST("groups/{id}/invites")
    suspend fun inviteToGroup(
        @Header("Authorization") bearer: String,
        @Path("id") groupId: String,
        @Body body: GroupMemberIn,
    ): GroupDetail

    @DELETE("groups/{id}/invites/{inviteId}")
    suspend fun cancelInvite(
        @Header("Authorization") bearer: String,
        @Path("id") groupId: String,
        @Path("inviteId") inviteId: String,
    ): GroupDetail

    /** Leave (your own id) or remove someone. The body is JSON null after
     *  leaving, so it's read raw rather than parsed as a GroupDetail. */
    @DELETE("groups/{id}/members/{userId}")
    suspend fun removeMember(
        @Header("Authorization") bearer: String,
        @Path("id") groupId: String,
        @Path("userId") userId: String,
    ): okhttp3.ResponseBody

    @POST("groups/{id}/expenses")
    suspend fun addGroupExpense(
        @Header("Authorization") bearer: String,
        @Path("id") groupId: String,
        @Body body: GroupExpenseIn,
    ): GroupDetail

    @PUT("groups/{id}/expenses/{expenseId}")
    suspend fun editGroupExpense(
        @Header("Authorization") bearer: String,
        @Path("id") groupId: String,
        @Path("expenseId") expenseId: String,
        @Body body: GroupExpenseIn,
    ): GroupDetail

    @DELETE("groups/{id}/expenses/{expenseId}")
    suspend fun deleteGroupExpense(
        @Header("Authorization") bearer: String,
        @Path("id") groupId: String,
        @Path("expenseId") expenseId: String,
    ): GroupDetail

    @POST("groups/{id}/settlements")
    suspend fun settleUp(
        @Header("Authorization") bearer: String,
        @Path("id") groupId: String,
        @Body body: SettlementIn,
    ): GroupDetail

    // account
    @GET("me")
    suspend fun getMe(@Header("Authorization") bearer: String): Me

    @PATCH("me")
    suspend fun updateMe(@Header("Authorization") bearer: String, @Body body: ProfileIn): Me

    @GET("invites")
    suspend fun myInvites(@Header("Authorization") bearer: String): List<Invitation>

    @POST("invites/{id}/accept")
    suspend fun acceptInvite(@Header("Authorization") bearer: String, @Path("id") inviteId: String): GroupDetail

    @POST("invites/{id}/decline")
    suspend fun declineInvite(@Header("Authorization") bearer: String, @Path("id") inviteId: String)

    @GET("notifications")
    suspend fun notifications(@Header("Authorization") bearer: String): NotificationsPage

    @POST("notifications/read")
    suspend fun markNotificationsRead(@Header("Authorization") bearer: String)
}
