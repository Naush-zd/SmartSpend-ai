package dev.nausheen.smartspend.groups

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.nausheen.smartspend.data.model.GroupDetail
import dev.nausheen.smartspend.data.model.GroupExpense
import dev.nausheen.smartspend.data.model.GroupMember
import dev.nausheen.smartspend.data.model.GroupSummary
import dev.nausheen.smartspend.data.model.Invitation
import dev.nausheen.smartspend.data.model.PendingInvite
import dev.nausheen.smartspend.data.model.Settlement
import dev.nausheen.smartspend.data.model.SuggestedPayment
import dev.nausheen.smartspend.ui.components.EmptyState
import dev.nausheen.smartspend.ui.components.ErrorState
import dev.nausheen.smartspend.ui.components.LoadingState
import dev.nausheen.smartspend.ui.components.MonogramAvatar
import dev.nausheen.smartspend.ui.components.ScreenHeader
import dev.nausheen.smartspend.ui.components.SectionCard
import dev.nausheen.smartspend.ui.components.formatDate
import dev.nausheen.smartspend.ui.components.formatMoney
import dev.nausheen.smartspend.ui.components.screenInsets
import dev.nausheen.smartspend.ui.components.withoutBottom
import dev.nausheen.smartspend.ui.icons.AppIcons
import kotlin.math.abs

private const val EPS = 0.005

@Composable
private fun owedColor(balance: Double): Color = when {
    balance > EPS -> MaterialTheme.colorScheme.primary
    balance < -EPS -> MaterialTheme.colorScheme.error
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

/** Two-line trailing balance: small label over the amount, so long amounts
 *  never squeeze the title next to them. */
@Composable
private fun BalanceColumn(label: String, amount: Double?, color: Color) {
    Column(horizontalAlignment = Alignment.End) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
        if (amount != null) {
            Text(formatMoney(amount), style = MaterialTheme.typography.titleSmall, color = color, maxLines = 1)
        }
    }
}

@Composable
private fun MyBalance(b: Double) = when {
    b > EPS -> BalanceColumn("you are owed", b, owedColor(b))
    b < -EPS -> BalanceColumn("you owe", -b, owedColor(b))
    else -> BalanceColumn("settled up", null, owedColor(b))
}

@Composable
private fun MemberBalance(b: Double, isMe: Boolean) = when {
    b > EPS -> BalanceColumn(if (isMe) "you get back" else "gets back", b, owedColor(b))
    b < -EPS -> BalanceColumn(if (isMe) "you owe" else "owes", -b, owedColor(b))
    else -> BalanceColumn("settled up", null, owedColor(b))
}

@Composable
fun GroupsScreen(
    accessToken: String?,
    modifier: Modifier = Modifier,
    vm: GroupsViewModel = viewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(accessToken) { vm.loadGroups(accessToken) }
    LaunchedEffect(state.message) {
        state.message?.let { snackbar.showSnackbar(it); vm.clearMessage() }
    }

    if (state.openGroupId != null) {
        BackHandler { vm.close(accessToken) }
        GroupDetailScreen(state, accessToken, vm, snackbar, modifier)
    } else {
        GroupListScreen(state, accessToken, vm, snackbar, modifier)
    }
}

// ---------- list ----------

@Composable
private fun GroupListScreen(
    state: GroupsUiState,
    token: String?,
    vm: GroupsViewModel,
    snackbar: SnackbarHostState,
    modifier: Modifier,
) {
    var showCreate by remember { mutableStateOf(false) }
    var showName by remember { mutableStateOf(false) }
    var showNotifications by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = screenInsets(),
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { vm.clearFormError(); showCreate = true },
                text = { Text("New group") },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                shape = MaterialTheme.shapes.large,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding.withoutBottom()),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 96.dp + padding.calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "header") {
                val total = state.groups.sumOf { it.myBalance }
                ScreenHeader(
                    title = "Groups",
                    subtitle = when {
                        state.groups.isEmpty() -> "Share costs with friends and settle up"
                        total > EPS -> "Overall, you are owed ${formatMoney(total)}"
                        total < -EPS -> "Overall, you owe ${formatMoney(-total)}"
                        else -> "You're all settled up"
                    },
                ) {
                    IconButton(onClick = { showNotifications = true; vm.loadNotifications(token) }) {
                        BadgedBox(badge = { if (state.unread > 0) Badge { Text(if (state.unread > 9) "9+" else "${state.unread}") } }) {
                            Icon(
                                Icons.Filled.Notifications,
                                contentDescription = if (state.unread > 0) "Notifications, ${state.unread} unread" else "Notifications",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    IconButton(onClick = { vm.clearFormError(); showName = true }) {
                        Icon(Icons.Filled.Person, contentDescription = "Your name", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (state.me != null && state.me.fullName.isNullOrBlank()) {
                item(key = "name-nudge") {
                    SectionCard(
                        onClickLabel = "Set your name",
                        onClick = { vm.clearFormError(); showName = true },
                        contentPadding = PaddingValues(start = 16.dp, top = 14.dp, bottom = 14.dp, end = 8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Filled.Person, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Add your name", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Friends see \"${state.me.email?.substringBefore('@') ?: "you"}\" right now. Set the name they'll recognise.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(
                                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            items(state.invitations, key = { "inv-" + it.id }) { inv ->
                InvitationCard(
                    inv,
                    busy = state.busy,
                    onJoin = { vm.acceptInvite(token, inv) },
                    onDecline = { vm.declineInvite(token, inv) },
                    modifier = Modifier.animateItem(),
                )
            }
            when {
                state.loading -> item(key = "loading") { LoadingState() }
                state.error != null && state.groups.isEmpty() -> item(key = "error") {
                    ErrorState(message = state.error, onRetry = { vm.loadGroups(token) })
                }
                state.groups.isEmpty() -> item(key = "empty") {
                    EmptyState(
                        icon = AppIcons.Group,
                        title = "No groups yet",
                        message = "Create a group for a trip, your flat or a dinner, and add friends by their SmartSpend email.",
                    )
                }
                else -> items(state.groups, key = { it.id }) { g ->
                    GroupCard(g, onClick = { vm.open(token, g.id) }, modifier = Modifier.animateItem())
                }
            }
        }
    }

    if (showName) {
        NameDialog(
            current = state.me?.fullName,
            busy = state.busy,
            error = state.formError,
            onDismiss = { showName = false },
            onConfirm = { vm.saveName(token, it) { showName = false } },
        )
    }
    if (showNotifications) {
        NotificationsDialog(
            items = state.notifications,
            onDismiss = { showNotifications = false; vm.markNotificationsRead(token) },
        )
    }
    if (showCreate) {
        CreateGroupDialog(
            busy = state.busy,
            error = state.formError,
            onDismiss = { showCreate = false },
            onConfirm = { name, emails -> vm.createGroup(token, name, emails) { showCreate = false } },
        )
    }
}

@Composable
private fun InvitationCard(
    inv: Invitation,
    busy: Boolean,
    onJoin: () -> Unit,
    onDecline: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SectionCard(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MonogramAvatar(inv.groupName)
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(inv.groupName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${inv.invitedByName ?: "Someone"} invited you · ${inv.memberCount} ${if (inv.memberCount == 1) "member" else "members"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = onDecline, enabled = !busy, shape = MaterialTheme.shapes.medium, modifier = Modifier.weight(1f)) {
                Text("Decline")
            }
            Button(onClick = onJoin, enabled = !busy, shape = MaterialTheme.shapes.medium, modifier = Modifier.weight(1f)) {
                Text("Join")
            }
        }
    }
}

@Composable
private fun GroupCard(g: GroupSummary, onClick: () -> Unit, modifier: Modifier = Modifier) {
    SectionCard(modifier = modifier, onClickLabel = "Open ${g.name}", onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MonogramAvatar(g.name)
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(g.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${g.memberCount} ${if (g.memberCount == 1) "member" else "members"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            MyBalance(g.myBalance)
        }
    }
}

// ---------- detail ----------

private sealed interface Activity {
    val sortKey: String
    data class Expense(val e: GroupExpense) : Activity {
        override val sortKey = (e.expenseDate ?: e.createdAt.take(10)) + e.createdAt
    }
    data class Payment(val s: Settlement) : Activity {
        override val sortKey = s.createdAt.take(10) + s.createdAt
    }
}

private data class SettleDraft(val from: String, val to: String?, val amount: Double?)

@Composable
private fun GroupDetailScreen(
    state: GroupsUiState,
    token: String?,
    vm: GroupsViewModel,
    snackbar: SnackbarHostState,
    modifier: Modifier,
) {
    val group = state.detail
    var showAddExpense by remember { mutableStateOf(false) }
    var editingExpense by remember { mutableStateOf<GroupExpense?>(null) }
    var showInvite by remember { mutableStateOf(false) }
    var settleDraft by remember { mutableStateOf<SettleDraft?>(null) }
    var deleting by remember { mutableStateOf<GroupExpense?>(null) }
    var removing by remember { mutableStateOf<GroupMember?>(null) }
    val context = LocalContext.current
    val shareInvite = { email: String ->
        val text = "I've added you to \"${group?.name}\" on SmartSpend so we can split expenses. " +
            "Sign up (or log in) with $email and you'll see the invite in the Groups tab."
        context.startActivity(
            Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share invite"),
        )
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = screenInsets(),
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (group != null) {
                ExtendedFloatingActionButton(
                    onClick = { vm.clearFormError(); showAddExpense = true },
                    text = { Text("Add expense") },
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    shape = MaterialTheme.shapes.large,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                )
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding.withoutBottom()),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 96.dp + padding.calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "header") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { vm.close(token) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to groups")
                    }
                    Spacer(Modifier.width(4.dp))
                    ScreenHeader(
                        title = group?.name ?: state.groups.firstOrNull { it.id == state.openGroupId }?.name ?: "Group",
                        modifier = Modifier.weight(1f),
                        subtitle = group?.let { "${it.members.size} ${if (it.members.size == 1) "member" else "members"}" },
                    )
                }
            }
            when {
                group == null && state.detailLoading -> item(key = "loading") { LoadingState() }
                group == null -> item(key = "error") {
                    ErrorState(
                        message = state.detailError ?: "Couldn't load this group",
                        onRetry = { state.openGroupId?.let { vm.open(token, it) } },
                    )
                }
                else -> {
                    item(key = "summary") {
                        SummaryCard(
                            group,
                            onSettleUp = {
                                vm.clearFormError()
                                val mine = group.suggestedPayments.firstOrNull { it.fromUser == group.me }
                                settleDraft = SettleDraft(group.me, mine?.toUser, mine?.amount)
                            },
                            onAddMember = { vm.clearFormError(); showInvite = true },
                            onSimplifyChange = { vm.setSimplify(token, it) },
                            busy = state.busy,
                        )
                    }
                    if (group.suggestedPayments.isNotEmpty()) {
                        item(key = "suggested") {
                            SuggestedPaymentsCard(group) { p ->
                                vm.clearFormError()
                                settleDraft = SettleDraft(p.fromUser, p.toUser, p.amount)
                            }
                        }
                    }
                    item(key = "members") {
                        MembersCard(
                            group,
                            onRemove = { vm.clearFormError(); removing = it },
                            onCancelInvite = { vm.cancelInvite(token, it.id) },
                            onShareInvite = { shareInvite(it.email) },
                        )
                    }

                    val activity = (group.expenses.map { Activity.Expense(it) } +
                        group.settlements.map { Activity.Payment(it) })
                        .sortedByDescending { it.sortKey }
                    item(key = "activity-title") {
                        Text(
                            "Activity",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    if (activity.isEmpty()) {
                        item(key = "no-activity") {
                            EmptyState(
                                icon = AppIcons.Receipt,
                                title = "No expenses yet",
                                message = "Add the first shared expense, or split a scanned receipt into this group.",
                            )
                        }
                    }
                    items(activity, key = {
                        when (it) { is Activity.Expense -> "e" + it.e.id; is Activity.Payment -> "s" + it.s.id }
                    }) { a ->
                        when (a) {
                            is Activity.Expense -> ExpenseRow(
                                group, a.e,
                                onEdit = { vm.clearFormError(); editingExpense = a.e },
                                onDelete = { vm.clearFormError(); deleting = a.e },
                            )
                            is Activity.Payment -> PaymentRow(group, a.s)
                        }
                    }
                }
            }
        }
    }

    if (group != null) {
        if (showAddExpense) {
            AddGroupExpenseDialog(
                group = group,
                busy = state.busy,
                error = state.formError,
                onDismiss = { showAddExpense = false },
                onConfirm = { body -> vm.addExpense(token, body) { showAddExpense = false } },
            )
        }
        editingExpense?.let { e ->
            AddGroupExpenseDialog(
                group = group,
                busy = state.busy,
                error = state.formError,
                editing = e,
                onDismiss = { editingExpense = null },
                onConfirm = { body -> vm.editExpense(token, e.id, body) { editingExpense = null } },
            )
        }
        if (showInvite) {
            InviteDialog(
                busy = state.busy,
                error = state.formError,
                onDismiss = { showInvite = false },
                onConfirm = { email -> vm.invite(token, email) { showInvite = false; shareInvite(email) } },
            )
        }
        removing?.let { m ->
            val leaving = m.userId == group.me
            ConfirmDialog(
                title = if (leaving) "Leave ${group.name}?" else "Remove ${m.name}?",
                body = if (leaving) "You'll stop seeing this group. Your past expenses stay in it for everyone else."
                    else "${m.name} will stop seeing this group. Their past expenses stay in it.",
                action = if (leaving) "Leave" else "Remove",
                busy = state.busy,
                error = state.formError,
                onDismiss = { removing = null },
                onConfirm = { vm.removeMember(token, m.userId) { removing = null } },
            )
        }
        settleDraft?.let { d ->
            SettleUpDialog(
                group = group,
                busy = state.busy,
                error = state.formError,
                initialFrom = d.from,
                initialTo = d.to,
                initialAmount = d.amount,
                onDismiss = { settleDraft = null },
                onConfirm = { from, to, amount -> vm.settleUp(token, from, to, amount) { settleDraft = null } },
            )
        }
        deleting?.let { e ->
            ConfirmDialog(
                title = "Delete \"${e.title}\"?",
                body = "Everyone's balances in this group will be recalculated.",
                action = "Delete",
                busy = state.busy,
                error = state.formError,
                onDismiss = { deleting = null },
                onConfirm = { vm.deleteExpense(token, e.id) { deleting = null } },
            )
        }
    }
}

@Composable
private fun SummaryCard(
    group: GroupDetail,
    onSettleUp: () -> Unit,
    onAddMember: () -> Unit,
    onSimplifyChange: (Boolean) -> Unit,
    busy: Boolean,
) {
    val b = group.myBalance
    SectionCard {
        Text(
            when {
                b > EPS -> "You are owed"
                b < -EPS -> "You owe"
                else -> "You're all settled up"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (abs(b) > EPS) {
            Text(formatMoney(abs(b)), style = MaterialTheme.typography.headlineMedium, color = owedColor(b))
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = onSettleUp, shape = MaterialTheme.shapes.medium, modifier = Modifier.weight(1f)) {
                Text("Settle up")
            }
            OutlinedButton(onClick = onAddMember, shape = MaterialTheme.shapes.medium, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.Person, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Invite")
            }
        }
        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(modifier = Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Simplify debts", style = MaterialTheme.typography.bodyLarge)
                Text(
                    if (group.simplifyDebts) "Fewest payments, even between people who didn't share a bill"
                    else "Everyone pays back the person who paid for them",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            Switch(checked = group.simplifyDebts, onCheckedChange = onSimplifyChange, enabled = !busy)
        }
    }
}

@Composable
private fun SuggestedPaymentsCard(group: GroupDetail, onRecord: (SuggestedPayment) -> Unit) {
    SectionCard {
        Text(if (group.simplifyDebts) "Simplest way to settle" else "Who owes whom", style = MaterialTheme.typography.titleMedium)
        Text(
            "${group.suggestedPayments.size} ${if (group.suggestedPayments.size == 1) "payment clears" else "payments clear"} every balance",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        group.suggestedPayments.forEachIndexed { i, p ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${group.nameOf(p.fromUser)} → ${group.nameOf(p.toUser)}",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(formatMoney(p.amount), style = MaterialTheme.typography.titleSmall)
                TextButton(onClick = { onRecord(p) }) { Text("Record") }
            }
        }
    }
}

@Composable
private fun MembersCard(
    group: GroupDetail,
    onRemove: (GroupMember) -> Unit,
    onCancelInvite: (PendingInvite) -> Unit,
    onShareInvite: (PendingInvite) -> Unit,
) {
    SectionCard {
        Text("Balances", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        group.membersMeFirst.forEachIndexed { i, m ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                MonogramAvatar(m.name, size = 36.dp)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(group.nameOf(m.userId), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    m.email?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.width(8.dp))
                MemberBalance(m.balance, m.userId == group.me)
                if (m.userId != group.me) {
                    IconButton(onClick = { onRemove(m) }) {
                        Icon(Icons.Filled.Close, contentDescription = "Remove ${m.name}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        group.invites.forEach { inv ->
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                MonogramAvatar(inv.email, size = 36.dp)
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(inv.email, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("Invited · not joined yet", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { onShareInvite(inv) }) {
                    Icon(Icons.Filled.Share, contentDescription = "Share invite with ${inv.email}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { onCancelInvite(inv) }) {
                    Icon(Icons.Filled.Close, contentDescription = "Cancel invite to ${inv.email}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        TextButton(onClick = { group.members.firstOrNull { it.userId == group.me }?.let(onRemove) }) {
            Text("Leave group", color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun ExpenseRow(group: GroupDetail, e: GroupExpense, onEdit: () -> Unit, onDelete: () -> Unit) {
    val payers = e.shares.filter { it.paid > EPS }
    val paidLine = when (payers.size) {
        0 -> formatMoney(e.amount)
        1 -> "${group.nameOf(payers[0].userId)} paid ${formatMoney(e.amount)}"
        else -> "${payers.size} people paid ${formatMoney(e.amount)}"
    } + if (e.splitType == "itemized") " · by item" else ""
    val mine = e.shares.firstOrNull { it.userId == group.me }
    val myNet = mine?.let { it.paid - it.owed } ?: 0.0
    val neutral = MaterialTheme.colorScheme.onSurfaceVariant
    val (myLabel, myAmount, myColor) = when {
        mine == null -> Triple("not involved", null, neutral)
        myNet > EPS -> Triple("you lent", myNet, MaterialTheme.colorScheme.primary)
        myNet < -EPS -> Triple("you borrowed", -myNet, MaterialTheme.colorScheme.error)
        else -> Triple("you're even", null, neutral)
    }

    SectionCard(
        onClickLabel = "Edit ${e.title}",
        onClick = if (e.editable) onEdit else null,
        contentPadding = PaddingValues(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MonogramAvatar(e.category, category = e.category, size = 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(e.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(paidLine, formatDate(e.expenseDate)).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            BalanceColumn(myLabel, myAmount, myColor)
            if (e.editable) {
                IconButton(onClick = onDelete) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete ${e.title}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                Spacer(Modifier.width(12.dp))
            }
        }
        if (!e.editable) {
            Text(
                "Involves someone who left, so it can't be changed",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun PaymentRow(group: GroupDetail, s: Settlement) {
    SectionCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MonogramAvatar("₹", size = 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    // "Carol paid you", not "Carol paid You"
                    "${group.nameOf(s.fromUser)} paid ${if (s.toUser == group.me) "you" else group.nameOf(s.toUser)}",
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                formatDate(s.createdAt)?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(formatMoney(s.amount), style = MaterialTheme.typography.titleSmall)
        }
    }
}
