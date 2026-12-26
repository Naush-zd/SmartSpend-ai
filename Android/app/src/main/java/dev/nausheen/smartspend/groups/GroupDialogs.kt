package dev.nausheen.smartspend.groups

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.nausheen.smartspend.data.model.AppNotification
import dev.nausheen.smartspend.data.model.GroupDetail
import dev.nausheen.smartspend.data.model.GroupExpense
import dev.nausheen.smartspend.data.model.GroupExpenseIn
import dev.nausheen.smartspend.data.model.ItemEntry
import dev.nausheen.smartspend.data.model.PayerEntry
import dev.nausheen.smartspend.data.model.SplitEntry
import dev.nausheen.smartspend.data.model.SplitType
import dev.nausheen.smartspend.ui.components.InfoBanner
import dev.nausheen.smartspend.ui.components.formatDate
import dev.nausheen.smartspend.ui.components.formatMoney
import dev.nausheen.smartspend.ui.theme.SpendingCategories
import java.util.Locale
import kotlin.math.abs

private fun String.toAmount(): Double? = toDoubleOrNull()?.takeIf { it > 0 }
private fun String.toValue(): Double = toDoubleOrNull()?.takeIf { it >= 0 } ?: 0.0
private fun String.decimalOnly() = filter { it.isDigit() || it == '.' }

/** 1250.0 -> "1250", 33.5 -> "33.50"; locale-independent so it parses back. */
private fun plain(d: Double): String = String.format(Locale.ROOT, "%.2f", d).removeSuffix(".00")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChipChoice(
    label: String,
    options: List<T>,
    selected: T,
    text: (T) -> String,
    onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { o ->
                FilterChip(
                    selected = o == selected,
                    onClick = { onSelect(o) },
                    label = { Text(text(o), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                )
            }
        }
    }
}

@Composable
private fun FormError(error: String?) {
    if (error != null) InfoBanner(text = error)
}

@Composable
private fun AmountField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value, { onChange(it.decimalOnly()) },
        modifier = modifier.fillMaxWidth(),
        label = { Text(label) },
        prefix = { Text("₹ ") },
        singleLine = true,
        isError = value.isNotEmpty() && value.toAmount() == null,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}

private const val EMAIL_HINT = "They'll see the invite in SmartSpend. If they don't have an account yet, " +
    "they'll see it after signing up with this email."

// ---------- create group ----------

@Composable
fun CreateGroupDialog(
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onConfirm: (name: String, emails: List<String>) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    val emails = remember { mutableStateListOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New group") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    name, { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Group name") },
                    placeholder = { Text("e.g. Goa trip, Flat 4B") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                )
                Text("Invite people by email (optional). $EMAIL_HINT",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                emails.forEachIndexed { i, e ->
                    OutlinedTextField(
                        value = e,
                        onValueChange = { emails[i] = it.trim() },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Email ${i + 1}") },
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        trailingIcon = if (emails.size > 1) {
                            { IconButton(onClick = { emails.removeAt(i) }) { Icon(Icons.Filled.Close, "Remove email ${i + 1}") } }
                        } else null,
                    )
                }
                TextButton(onClick = { emails.add("") }) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add another person")
                }
                FormError(error)
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && !busy,
                onClick = { onConfirm(name.trim(), emails.filter { it.isNotBlank() }) },
            ) { Text(if (busy) "Creating…" else "Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ---------- invite ----------

@Composable
fun InviteDialog(
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onConfirm: (email: String) -> Unit,
) {
    var email by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Invite someone") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    email, { email = it.trim() },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Their email") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                )
                Text(EMAIL_HINT, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FormError(error)
            }
        },
        confirmButton = {
            TextButton(enabled = email.contains('@') && !busy, onClick = { onConfirm(email) }) {
                Text(if (busy) "Inviting…" else "Invite")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ---------- your name ----------

@Composable
fun NameDialog(
    current: String?,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember { mutableStateOf(current.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Your name") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    name, { name = it.take(60) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Name") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                )
                Text("This is how you appear to people in your groups.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FormError(error)
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && !busy, onClick = { onConfirm(name.trim()) }) {
                Text(if (busy) "Saving…" else "Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ---------- add / edit expense ----------

/** Prefill for an expense created from a scanned receipt. */
data class ExpensePrefill(
    val title: String = "",
    val amount: Double? = null,
    val category: String = "Other",
    val receiptId: String? = null,
    /** Receipt lines (name, amount), which enable the "By item" split. */
    val items: List<Pair<String, Double>> = emptyList(),
)

private class ItemDraft(val name: String, val amount: Double, people: Set<String>) {
    var people by mutableStateOf(people)
}

/**
 * Add an expense, or edit [editing] when it's set. "By item" is offered when
 * there are receipt lines: from [prefill] for a new scan, or the items saved
 * with an itemized expense being edited.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddGroupExpenseDialog(
    group: GroupDetail,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onConfirm: (GroupExpenseIn) -> Unit,
    prefill: ExpensePrefill = ExpensePrefill(),
    editing: GroupExpense? = null,
) {
    val members = group.membersMeFirst
    val memberIds = members.map { it.userId }
    val input = editing?.splitInput
    val initialType = editing?.let { SplitType.fromWire(it.splitType) }
        ?: if (prefill.items.isNotEmpty()) SplitType.Itemized else SplitType.Equal

    var title by remember { mutableStateOf(editing?.title ?: prefill.title) }
    var amountText by remember { mutableStateOf((editing?.amount ?: prefill.amount)?.let { plain(it) } ?: "") }
    var category by remember {
        mutableStateOf((editing?.category ?: prefill.category).takeIf { it in SpendingCategories } ?: "Other")
    }
    var payer by remember {
        mutableStateOf(
            input?.paidBy?.maxByOrNull { it.amount }?.userId
                ?: editing?.shares?.maxByOrNull { it.paid }?.userId
                ?: group.me,
        )
    }
    var splitType by remember { mutableStateOf(initialType) }
    val included = remember {
        mutableStateMapOf<String, Boolean>().apply {
            val chosen = if (editing != null && initialType == SplitType.Equal) {
                input?.splitWith?.map { it.userId }?.toSet() ?: editing.shares.filter { it.owed > 0 }.map { it.userId }.toSet()
            } else memberIds.toSet()
            memberIds.forEach { put(it, it in chosen) }
        }
    }
    val values = remember {
        mutableStateMapOf<String, String>().apply {
            when {
                editing != null && initialType in listOf(SplitType.Exact, SplitType.Percent, SplitType.Shares) ->
                    input?.splitWith?.forEach { e -> e.value?.let { v -> put(e.userId, plain(v)) } }
                initialType == SplitType.Shares -> memberIds.forEach { put(it, "1") }
            }
        }
    }
    val items = remember {
        mutableStateListOf<ItemDraft>().apply {
            val saved = input?.items
            if (saved != null) {
                saved.forEach { add(ItemDraft(it.name, it.amount, it.userIds.filter { u -> u in memberIds }.toSet())) }
            } else {
                prefill.items.forEach { (n, a) -> add(ItemDraft(n, a, memberIds.toSet())) }
            }
        }
    }
    val splitTypes = SplitType.entries.filter { it != SplitType.Itemized || items.isNotEmpty() }

    val amount = amountText.toAmount()

    // live check, mirroring the backend's rules; the backend has the final word
    val (status, splitValid) = when (splitType) {
        SplitType.Equal -> {
            val n = memberIds.count { included[it] == true }
            when {
                n == 0 -> "Pick at least one person" to false
                amount == null -> "Split between $n" to false
                else -> "${formatMoney(amount / n)} each, between $n" to true
            }
        }
        SplitType.Exact -> {
            val left = (amount ?: 0.0) - memberIds.sumOf { values[it].orEmpty().toValue() }
            when {
                amount == null -> "Enter the total first" to false
                abs(left) < 0.005 -> "Adds up to ${formatMoney(amount)}" to true
                left > 0 -> "${formatMoney(left)} left to assign" to false
                else -> "${formatMoney(-left)} over the total" to false
            }
        }
        SplitType.Percent -> {
            val sum = memberIds.sumOf { values[it].orEmpty().toValue() }
            if (abs(sum - 100) < 0.001) "100% assigned" to (amount != null)
            else "${plain(sum)}% of 100% assigned" to false
        }
        SplitType.Shares -> {
            val sum = memberIds.sumOf { values[it].orEmpty().toValue() }
            if (sum > 0) "${plain(sum)} shares in total" to (amount != null)
            else "Give at least one person a share" to false
        }
        SplitType.Itemized -> {
            val itemsTotal = items.sumOf { it.amount }
            val extra = (amount ?: 0.0) - itemsTotal
            when {
                items.any { it.people.isEmpty() } -> "Choose who had every item" to false
                amount == null -> "Enter the total first" to false
                abs(extra) < 0.005 -> "Items add up to the total" to true
                extra > 0 -> "${formatMoney(extra)} tax, tip & extras shared in proportion" to true
                else -> "${formatMoney(-extra)} discount shared in proportion" to true
            }
        }
    }
    val valid = title.isNotBlank() && amount != null && splitValid && !busy

    fun pickSplit(t: SplitType) {
        splitType = t
        values.clear()
        if (t == SplitType.Shares) memberIds.forEach { values[it] = "1" }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (editing != null) "Edit expense" else "Add expense") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    title, { title = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("What was it for?") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                AmountField(amountText, { amountText = it }, "Amount")
                ChipChoice("Paid by", memberIds, payer, { group.nameOf(it) }) { payer = it }
                ChipChoice("Split", splitTypes, splitType, { it.label }, ::pickSplit)

                if (splitType == SplitType.Itemized) {
                    Text("Tap who had each item. Shared items are split between them.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    items.forEachIndexed { i, item ->
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(item.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(formatMoney(item.amount), style = MaterialTheme.typography.labelLarge)
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                memberIds.forEach { uid ->
                                    val on = uid in item.people
                                    FilterChip(
                                        selected = on,
                                        onClick = { item.people = if (on) item.people - uid else item.people + uid },
                                        label = { Text(group.nameOf(uid), maxLines = 1) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                } else {
                    members.forEach { m ->
                        val rowModifier = if (splitType == SplitType.Equal) {
                            // Whole row toggles, not just the 40dp checkbox.
                            Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.small)
                                .toggleable(
                                    value = included[m.userId] == true,
                                    role = Role.Checkbox,
                                    onValueChange = { included[m.userId] = it },
                                )
                        } else Modifier
                        Row(modifier = rowModifier, verticalAlignment = Alignment.CenterVertically) {
                            if (splitType == SplitType.Equal) {
                                Checkbox(
                                    checked = included[m.userId] == true,
                                    onCheckedChange = null,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }
                            Text(
                                group.nameOf(m.userId),
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (splitType != SplitType.Equal) {
                                OutlinedTextField(
                                    value = values[m.userId].orEmpty(),
                                    onValueChange = { values[m.userId] = it.decimalOnly() },
                                    modifier = Modifier.width(120.dp),
                                    singleLine = true,
                                    prefix = if (splitType == SplitType.Exact) { { Text("₹") } } else null,
                                    suffix = when (splitType) {
                                        SplitType.Percent -> { { Text("%") } }
                                        SplitType.Shares -> { { Text("×") } }
                                        else -> null
                                    },
                                    placeholder = { Text("0") },
                                    shape = MaterialTheme.shapes.small,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                )
                            }
                        }
                    }
                }
                Text(
                    status,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (splitValid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
                ChipChoice("Category", SpendingCategories, category, { it }) { category = it }
                FormError(error)
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    val total = amount ?: return@TextButton
                    val splitWith = when (splitType) {
                        SplitType.Itemized -> emptyList()
                        SplitType.Equal -> memberIds.filter { included[it] == true }.map { SplitEntry(it, null) }
                        else -> memberIds.map { SplitEntry(it, values[it].orEmpty().toValue()) }
                    }
                    val itemEntries = if (splitType == SplitType.Itemized) {
                        items.map { ItemEntry(it.name, it.amount, memberIds.filter { u -> u in it.people }) }
                    } else null
                    onConfirm(
                        GroupExpenseIn(
                            title = title.trim(),
                            amount = total,
                            category = category,
                            splitType = splitType.wire,
                            splitWith = splitWith,
                            items = itemEntries,
                            paidBy = listOf(PayerEntry(payer, total)),
                            receiptId = if (editing == null) prefill.receiptId else null,
                        ),
                    )
                },
            ) { Text(if (busy) "Saving…" else "Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ---------- settle up ----------

@Composable
fun SettleUpDialog(
    group: GroupDetail,
    busy: Boolean,
    error: String?,
    initialFrom: String,
    initialTo: String?,
    initialAmount: Double?,
    onDismiss: () -> Unit,
    onConfirm: (from: String, to: String, amount: Double) -> Unit,
) {
    val ids = group.membersMeFirst.map { it.userId }
    var from by remember { mutableStateOf(initialFrom) }
    var to by remember { mutableStateOf(initialTo ?: ids.firstOrNull { it != initialFrom } ?: initialFrom) }
    var amountText by remember { mutableStateOf(initialAmount?.let { plain(it) } ?: "") }
    val amount = amountText.toAmount()
    val valid = from != to && amount != null && !busy

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Record a payment") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ChipChoice("Who paid", ids, from, { group.nameOf(it) }) { from = it }
                ChipChoice("Paid to", ids, to, { group.nameOf(it) }) { to = it }
                AmountField(amountText, { amountText = it }, "Amount")
                if (from == to) {
                    Text("Pick two different people", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                }
                Text(
                    "This just records the payment. Send the money with UPI, cash or your bank.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FormError(error)
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onConfirm(from, to, amount ?: return@TextButton) }) {
                Text(if (busy) "Saving…" else "Record")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ---------- confirm (delete, remove, leave) ----------

@Composable
fun ConfirmDialog(
    title: String,
    body: String,
    action: String,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(body)
                FormError(error)
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = onConfirm) {
                Text(if (busy) "Working…" else action, color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ---------- notifications ----------

@Composable
fun NotificationsDialog(items: List<AppNotification>, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Notifications") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                if (items.isEmpty()) {
                    Text("Nothing yet. You'll see expenses, payments and invites from your groups here.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items.forEachIndexed { i, n ->
                    if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(modifier = Modifier.padding(vertical = 10.dp)) {
                        Text(
                            n.message,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (n.readAt == null) FontWeight.SemiBold else FontWeight.Normal,
                        )
                        formatDate(n.createdAt)?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}
