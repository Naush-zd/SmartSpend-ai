package dev.nausheen.smartspend.groups

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.nausheen.smartspend.data.GroupRepository
import dev.nausheen.smartspend.data.model.AppNotification
import dev.nausheen.smartspend.data.model.GroupDetail
import dev.nausheen.smartspend.data.model.GroupExpenseIn
import dev.nausheen.smartspend.data.model.GroupIn
import dev.nausheen.smartspend.data.model.GroupSummary
import dev.nausheen.smartspend.data.model.Invitation
import dev.nausheen.smartspend.data.model.Me
import dev.nausheen.smartspend.data.model.SettlementIn
import dev.nausheen.smartspend.data.network.userMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class GroupsUiState(
    val loading: Boolean = false,
    val groups: List<GroupSummary> = emptyList(),
    val error: String? = null,
    /** Invitations addressed to me, waiting for Join / Decline. */
    val invitations: List<Invitation> = emptyList(),
    val me: Me? = null,
    val notifications: List<AppNotification> = emptyList(),
    val unread: Int = 0,
    /** Group currently open, if any. */
    val openGroupId: String? = null,
    val detail: GroupDetail? = null,
    val detailLoading: Boolean = false,
    val detailError: String? = null,
    /** A dialog action is running: dialogs disable their buttons. */
    val busy: Boolean = false,
    /** Error from the last dialog action, shown inside the dialog. */
    val formError: String? = null,
    /** One-shot confirmation (or background error) for the snackbar. */
    val message: String? = null,
)

class GroupsViewModel(
    private val repository: GroupRepository = GroupRepository(),
) : ViewModel() {

    private val _state = MutableStateFlow(GroupsUiState())
    val state: StateFlow<GroupsUiState> = _state.asStateFlow()

    /** Groups, invitations, my profile and unread count, all at once. */
    fun loadGroups(token: String?) {
        if (token == null) { _state.update { it.copy(error = "Not signed in") }; return }
        _state.update { it.copy(loading = it.groups.isEmpty(), error = null) }
        viewModelScope.launch {
            repository.list(token)
                .onSuccess { list -> _state.update { it.copy(loading = false, groups = list) } }
                .onFailure { e -> _state.update { it.copy(loading = false, error = e.userMessage("Failed to load groups")) } }
        }
        viewModelScope.launch {
            repository.invitations(token).onSuccess { inv -> _state.update { it.copy(invitations = inv) } }
        }
        viewModelScope.launch {
            repository.me(token).onSuccess { me -> _state.update { it.copy(me = me) } }
        }
        loadNotifications(token)
    }

    fun loadNotifications(token: String?) {
        if (token == null) return
        viewModelScope.launch {
            repository.notifications(token).onSuccess { page ->
                _state.update { it.copy(notifications = page.items, unread = page.unread) }
            }
        }
    }

    fun markNotificationsRead(token: String?) {
        if (token == null || _state.value.unread == 0) return
        _state.update { it.copy(unread = 0) }
        viewModelScope.launch { repository.markNotificationsRead(token) }
    }

    fun open(token: String?, groupId: String) {
        if (token == null) return
        val keep = _state.value.detail?.takeIf { it.id == groupId }
        _state.update { it.copy(openGroupId = groupId, detail = keep, detailLoading = keep == null, detailError = null) }
        viewModelScope.launch {
            repository.get(token, groupId)
                .onSuccess { d -> if (_state.value.openGroupId == groupId) _state.update { it.copy(detail = d, detailLoading = false) } }
                .onFailure { e -> _state.update { it.copy(detailLoading = false, detailError = e.userMessage("Failed to load group")) } }
        }
    }

    fun close(token: String?) {
        _state.update { it.copy(openGroupId = null, detailError = null) }
        loadGroups(token) // balances may have changed while the group was open
    }

    fun clearFormError() = _state.update { it.copy(formError = null) }
    fun clearMessage() = _state.update { it.copy(message = null) }

    // ---------- me ----------

    fun saveName(token: String?, name: String, onDone: () -> Unit) {
        if (token == null || _state.value.busy) return
        _state.update { it.copy(busy = true, formError = null) }
        viewModelScope.launch {
            repository.setName(token, name)
                .onSuccess { me ->
                    _state.update { it.copy(busy = false, me = me, message = "Name saved") }
                    onDone()
                    _state.value.openGroupId?.let { open(token, it) } // refresh names
                }
                .onFailure { e -> _state.update { it.copy(busy = false, formError = e.userMessage()) } }
        }
    }

    // ---------- invitations to me ----------

    fun acceptInvite(token: String?, invite: Invitation) {
        if (token == null || _state.value.busy) return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            repository.acceptInvite(token, invite.id)
                .onSuccess { d ->
                    _state.update {
                        it.copy(
                            busy = false,
                            invitations = it.invitations.filterNot { i -> i.id == invite.id },
                            openGroupId = d.id,
                            detail = d,
                            message = "You joined ${d.name}",
                        )
                    }
                }
                .onFailure { e -> _state.update { it.copy(busy = false, message = e.userMessage()) } }
        }
    }

    fun declineInvite(token: String?, invite: Invitation) {
        if (token == null) return
        _state.update { it.copy(invitations = it.invitations.filterNot { i -> i.id == invite.id }) }
        viewModelScope.launch {
            repository.declineInvite(token, invite.id)
                .onFailure { e -> _state.update { it.copy(message = e.userMessage()) }; loadGroups(token) }
        }
    }

    // ---------- group actions ----------

    fun createGroup(token: String?, name: String, emails: List<String>, onDone: () -> Unit) =
        mutate(token, onDone, if (emails.isEmpty()) "Group created" else "Group created, invites sent") { t ->
            repository.create(t, GroupIn(name = name, memberEmails = emails)).onSuccess { d ->
                _state.update { it.copy(openGroupId = d.id, detail = d) }
            }
        }

    fun invite(token: String?, email: String, onDone: () -> Unit) =
        mutateOpen(token, onDone, "Invite sent to $email") { t, gid -> repository.invite(t, gid, email) }

    fun cancelInvite(token: String?, inviteId: String) =
        mutateOpen(token, {}, "Invite cancelled") { t, gid -> repository.cancelInvite(t, gid, inviteId) }

    fun setSimplify(token: String?, enabled: Boolean) =
        mutateOpen(token, {}, if (enabled) "Simplify debts is on" else "Simplify debts is off") { t, gid ->
            repository.setSimplify(t, gid, enabled)
        }

    fun addExpense(token: String?, body: GroupExpenseIn, onDone: () -> Unit) =
        mutateOpen(token, onDone, "Expense added") { t, gid -> repository.addExpense(t, gid, body) }

    fun editExpense(token: String?, expenseId: String, body: GroupExpenseIn, onDone: () -> Unit) =
        mutateOpen(token, onDone, "Expense updated") { t, gid -> repository.editExpense(t, gid, expenseId, body) }

    fun deleteExpense(token: String?, expenseId: String, onDone: () -> Unit) =
        mutateOpen(token, onDone, "Expense deleted") { t, gid -> repository.deleteExpense(t, gid, expenseId) }

    fun settleUp(token: String?, fromUserId: String, toUserId: String, amount: Double, onDone: () -> Unit) =
        mutateOpen(token, onDone, "Payment recorded") { t, gid ->
            repository.settleUp(t, gid, SettlementIn(fromUserId = fromUserId, toUserId = toUserId, amount = amount))
        }

    /** Leave the group (userId == me) or remove someone. */
    fun removeMember(token: String?, userId: String, onDone: () -> Unit) {
        val group = _state.value.detail ?: return
        if (token == null || _state.value.busy) return
        val leaving = userId == group.me
        _state.update { it.copy(busy = true, formError = null) }
        viewModelScope.launch {
            repository.removeMember(token, group.id, userId, leaving)
                .onSuccess { d ->
                    if (leaving) {
                        _state.update { it.copy(busy = false, openGroupId = null, detail = null, message = "You left ${group.name}") }
                        loadGroups(token)
                    } else {
                        _state.update { it.copy(busy = false, detail = d ?: it.detail, message = "${group.nameOf(userId)} removed") }
                    }
                    onDone()
                }
                .onFailure { e -> _state.update { it.copy(busy = false, formError = e.userMessage()) } }
        }
    }

    /** Run a mutation on the open group; on success swap in the returned group. */
    private fun mutateOpen(
        token: String?,
        onDone: () -> Unit,
        successMessage: String,
        block: suspend (token: String, groupId: String) -> Result<GroupDetail>,
    ) {
        val gid = _state.value.openGroupId ?: return
        mutate(token, onDone, successMessage) { t ->
            block(t, gid).onSuccess { d ->
                if (_state.value.openGroupId == gid) _state.update { it.copy(detail = d) }
            }
        }
    }

    private fun mutate(
        token: String?,
        onDone: () -> Unit,
        successMessage: String,
        block: suspend (token: String) -> Result<GroupDetail>,
    ) {
        if (token == null || _state.value.busy) return
        _state.update { it.copy(busy = true, formError = null) }
        viewModelScope.launch {
            block(token)
                .onSuccess {
                    _state.update { it.copy(busy = false, message = successMessage) }
                    onDone()
                }
                // dialog actions show the error inline; cancel/simplify have no dialog, so use the snackbar
                .onFailure { e -> _state.update { it.copy(busy = false, formError = e.userMessage(), message = e.userMessage()) } }
        }
    }
}
