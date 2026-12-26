package dev.nausheen.smartspend.data

import dev.nausheen.smartspend.data.model.GroupDetail
import dev.nausheen.smartspend.data.model.GroupExpenseIn
import dev.nausheen.smartspend.data.model.GroupIn
import dev.nausheen.smartspend.data.model.GroupMemberIn
import dev.nausheen.smartspend.data.model.GroupSummary
import dev.nausheen.smartspend.data.model.Invitation
import dev.nausheen.smartspend.data.model.Me
import dev.nausheen.smartspend.data.model.NotificationsPage
import dev.nausheen.smartspend.data.model.ProfileIn
import dev.nausheen.smartspend.data.model.SettlementIn
import dev.nausheen.smartspend.data.model.SimplifyIn
import dev.nausheen.smartspend.data.network.NetworkModule
import dev.nausheen.smartspend.data.network.SmartSpendApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Every mutation returns the refreshed group, so the UI never has to refetch. */
class GroupRepository(
    private val api: SmartSpendApi = NetworkModule.api,
) {
    private suspend fun <T> call(block: suspend () -> T): Result<T> =
        withContext(Dispatchers.IO) { runCatching { block() } }

    suspend fun list(token: String): Result<List<GroupSummary>> =
        call { api.listGroups(bearer(token)) }

    suspend fun get(token: String, groupId: String): Result<GroupDetail> =
        call { api.getGroup(bearer(token), groupId) }

    suspend fun create(token: String, body: GroupIn): Result<GroupDetail> =
        call { api.createGroup(bearer(token), body) }

    suspend fun invite(token: String, groupId: String, email: String): Result<GroupDetail> =
        call { api.inviteToGroup(bearer(token), groupId, GroupMemberIn(email)) }

    suspend fun cancelInvite(token: String, groupId: String, inviteId: String): Result<GroupDetail> =
        call { api.cancelInvite(bearer(token), groupId, inviteId) }

    /** Returns the refreshed group, or null when you removed yourself (left). */
    suspend fun removeMember(token: String, groupId: String, userId: String, leaving: Boolean): Result<GroupDetail?> =
        call {
            api.removeMember(bearer(token), groupId, userId).close()
            if (leaving) null else api.getGroup(bearer(token), groupId)
        }

    suspend fun setSimplify(token: String, groupId: String, enabled: Boolean): Result<GroupDetail> =
        call { api.setSimplify(bearer(token), groupId, SimplifyIn(enabled)) }

    suspend fun editExpense(token: String, groupId: String, expenseId: String, body: GroupExpenseIn): Result<GroupDetail> =
        call { api.editGroupExpense(bearer(token), groupId, expenseId, body) }

    suspend fun me(token: String): Result<Me> = call { api.getMe(bearer(token)) }

    suspend fun setName(token: String, name: String): Result<Me> = call { api.updateMe(bearer(token), ProfileIn(name)) }

    suspend fun invitations(token: String): Result<List<Invitation>> = call { api.myInvites(bearer(token)) }

    suspend fun acceptInvite(token: String, inviteId: String): Result<GroupDetail> =
        call { api.acceptInvite(bearer(token), inviteId) }

    suspend fun declineInvite(token: String, inviteId: String): Result<Unit> =
        call { api.declineInvite(bearer(token), inviteId) }

    suspend fun notifications(token: String): Result<NotificationsPage> = call { api.notifications(bearer(token)) }

    suspend fun markNotificationsRead(token: String): Result<Unit> = call { api.markNotificationsRead(bearer(token)) }

    suspend fun addExpense(token: String, groupId: String, body: GroupExpenseIn): Result<GroupDetail> =
        call { api.addGroupExpense(bearer(token), groupId, body) }

    suspend fun deleteExpense(token: String, groupId: String, expenseId: String): Result<GroupDetail> =
        call { api.deleteGroupExpense(bearer(token), groupId, expenseId) }

    suspend fun settleUp(token: String, groupId: String, body: SettlementIn): Result<GroupDetail> =
        call { api.settleUp(bearer(token), groupId, body) }

    private fun bearer(token: String) = "Bearer $token"
}
