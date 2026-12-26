package dev.nausheen.smartspend.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// ---------- responses ----------

@Serializable
data class GroupSummary(
    val id: String,
    val name: String,
    @SerialName("member_count") val memberCount: Int,
    /** Positive: the group owes me. Negative: I owe the group. */
    @SerialName("my_balance") val myBalance: Double,
)

@Serializable
data class GroupMember(
    @SerialName("user_id") val userId: String,
    val name: String,
    val email: String? = null,
    val balance: Double,
)

@Serializable
data class ExpenseShare(
    @SerialName("user_id") val userId: String,
    val paid: Double,
    val owed: Double,
)

/** The split as it was entered, so an expense can be reopened for editing. */
@Serializable
data class SplitInput(
    @SerialName("split_with") val splitWith: List<SplitEntry>? = null,
    val items: List<ItemEntry>? = null,
    @SerialName("paid_by") val paidBy: List<PayerEntry>? = null,
)

@Serializable
data class GroupExpense(
    val id: String,
    val title: String,
    val amount: Double,
    val category: String = "Other",
    @SerialName("split_type") val splitType: String,
    @SerialName("split_input") val splitInput: SplitInput? = null,
    @SerialName("expense_date") val expenseDate: String? = null,
    @SerialName("receipt_id") val receiptId: String? = null,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String? = null,
    val shares: List<ExpenseShare> = emptyList(),
    /** False when it involves someone who has left the group. */
    val editable: Boolean = true,
)

@Serializable
data class FormerMember(
    @SerialName("user_id") val userId: String,
    val name: String,
)

@Serializable
data class PendingInvite(
    val id: String,
    val email: String,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class Settlement(
    val id: String,
    @SerialName("from_user") val fromUser: String,
    @SerialName("to_user") val toUser: String,
    val amount: Double,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class SuggestedPayment(
    @SerialName("from_user") val fromUser: String,
    @SerialName("to_user") val toUser: String,
    val amount: Double,
)

@Serializable
data class GroupDetail(
    val id: String,
    val name: String,
    /** The signed-in user's id. */
    val me: String,
    @SerialName("simplify_debts") val simplifyDebts: Boolean = true,
    val members: List<GroupMember>,
    @SerialName("former_members") val formerMembers: List<FormerMember> = emptyList(),
    val invites: List<PendingInvite> = emptyList(),
    val expenses: List<GroupExpense> = emptyList(),
    val settlements: List<Settlement> = emptyList(),
    @SerialName("suggested_payments") val suggestedPayments: List<SuggestedPayment> = emptyList(),
) {
    fun nameOf(userId: String): String =
        if (userId == me) "You"
        else members.firstOrNull { it.userId == userId }?.name
            ?: formerMembers.firstOrNull { it.userId == userId }?.let { "${it.name} (left)" }
            ?: "Someone"

    val myBalance: Double get() = members.firstOrNull { it.userId == me }?.balance ?: 0.0

    /** Members with the signed-in user first, for pickers and the balances list. */
    val membersMeFirst: List<GroupMember> get() = members.sortedByDescending { it.userId == me }
}

// ---------- requests (no default values: kotlinx only encodes what's set) ----------

@Serializable
data class GroupIn(
    val name: String,
    @SerialName("member_emails") val memberEmails: List<String>,
)

@Serializable
data class GroupMemberIn(val email: String)

enum class SplitType(val wire: String, val label: String) {
    Equal("equal", "Equally"),
    Exact("exact", "Exact ₹"),
    Percent("percent", "Percent"),
    Shares("shares", "Shares"),
    Itemized("itemized", "By item"),
    ;

    companion object {
        fun fromWire(w: String) = entries.firstOrNull { it.wire == w } ?: Equal
    }
}

@Serializable
data class SplitEntry(
    @SerialName("user_id") val userId: String,
    /** Ignored for equal; rupees for exact; % for percent; count for shares. */
    val value: Double?,
)

/** A receipt line in an itemized split, shared by the people who had it. */
@Serializable
data class ItemEntry(
    val name: String,
    val amount: Double,
    @SerialName("user_ids") val userIds: List<String>,
)

@Serializable
data class PayerEntry(
    @SerialName("user_id") val userId: String,
    val amount: Double,
)

@Serializable
data class GroupExpenseIn(
    val title: String,
    val amount: Double,
    val category: String,
    @SerialName("split_type") val splitType: String,
    @SerialName("split_with") val splitWith: List<SplitEntry>,
    /** Only for itemized splits. */
    val items: List<ItemEntry>?,
    @SerialName("paid_by") val paidBy: List<PayerEntry>,
    @SerialName("receipt_id") val receiptId: String?,
)

@Serializable
data class SimplifyIn(val enabled: Boolean)

// ---------- account: name, invitations, notifications ----------

@Serializable
data class Me(
    val id: String,
    val email: String? = null,
    @SerialName("full_name") val fullName: String? = null,
)

@Serializable
data class ProfileIn(@SerialName("full_name") val fullName: String)

@Serializable
data class Invitation(
    val id: String,
    @SerialName("group_id") val groupId: String,
    @SerialName("group_name") val groupName: String,
    @SerialName("invited_by_name") val invitedByName: String? = null,
    @SerialName("member_count") val memberCount: Int = 0,
)

@Serializable
data class AppNotification(
    val id: String,
    @SerialName("group_id") val groupId: String? = null,
    val message: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("read_at") val readAt: String? = null,
)

@Serializable
data class NotificationsPage(
    val unread: Int,
    val items: List<AppNotification>,
)

@Serializable
data class SettlementIn(
    @SerialName("from_user_id") val fromUserId: String,
    @SerialName("to_user_id") val toUserId: String,
    val amount: Double,
)
