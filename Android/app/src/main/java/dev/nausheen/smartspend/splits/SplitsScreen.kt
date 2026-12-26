package dev.nausheen.smartspend.splits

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.nausheen.smartspend.data.model.Split
import dev.nausheen.smartspend.data.model.SplitMember
import dev.nausheen.smartspend.data.model.SplitMemberIn
import dev.nausheen.smartspend.ui.components.EmptyState
import dev.nausheen.smartspend.ui.components.ErrorState
import dev.nausheen.smartspend.ui.components.LoadingState
import dev.nausheen.smartspend.ui.components.MonogramAvatar
import dev.nausheen.smartspend.ui.components.ScreenHeader
import dev.nausheen.smartspend.ui.components.SectionCard
import dev.nausheen.smartspend.ui.components.formatMoney
import dev.nausheen.smartspend.ui.icons.AppIcons

@Composable
fun SplitsScreen(
    accessToken: String?,
    modifier: Modifier = Modifier,
    vm: SplitsViewModel = viewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    var showCreate by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(accessToken) { vm.load(accessToken) }
    LaunchedEffect(state.error) {
        val err = state.error
        if (err != null && state.splits.isNotEmpty()) snackbar.showSnackbar(err)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showCreate = true },
                text = { Text("New split") },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                shape = MaterialTheme.shapes.large,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "header") {
                val outstanding = state.splits.sumOf { s -> s.members.filterNot { it.isPaid }.sumOf { it.amountOwed } }
                ScreenHeader(
                    title = "Bill splits",
                    subtitle = if (state.splits.isNotEmpty() && outstanding > 0) {
                        "${formatMoney(outstanding)} still to be settled"
                    } else {
                        "Share costs and track who has paid"
                    },
                )
            }
            when {
                state.loading -> item(key = "loading") { LoadingState() }
                state.error != null && state.splits.isEmpty() -> item(key = "error") {
                    ErrorState(message = state.error.orEmpty(), onRetry = { vm.load(accessToken) })
                }
                state.splits.isEmpty() -> item(key = "empty") {
                    EmptyState(
                        icon = AppIcons.Group,
                        title = "No splits yet",
                        message = "Create a split for a shared bill, or split a scanned receipt.",
                    )
                }
                else -> items(state.splits, key = { it.id }) { s ->
                    SplitCard(
                        s,
                        onMarkPaid = { vm.markPaid(accessToken, it) },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }

    if (showCreate) {
        CreateSplitDialog(
            onDismiss = { showCreate = false },
            onConfirm = { title, total, members ->
                vm.create(accessToken, title, total, members)
                showCreate = false
            },
        )
    }
}

@Composable
private fun SplitCard(s: Split, onMarkPaid: (memberId: String) -> Unit, modifier: Modifier = Modifier) {
    val paidCount = s.members.count { it.isPaid }
    val allPaid = s.members.isNotEmpty() && paidCount == s.members.size
    val progress = if (s.members.isEmpty()) 0f else paidCount.toFloat() / s.members.size

    SectionCard(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    s.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (allPaid) "Settled" else "$paidCount of ${s.members.size} paid",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (allPaid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(formatMoney(s.totalAmount), style = MaterialTheme.typography.titleLarge)
        }
        Spacer(Modifier.height(12.dp))
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(6.dp),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
            strokeCap = StrokeCap.Round,
            drawStopIndicator = {},
        )
        Spacer(Modifier.height(8.dp))
        s.members.forEachIndexed { i, m ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            MemberRow(m, onMarkPaid = { onMarkPaid(m.id) })
        }
    }
}

@Composable
private fun MemberRow(m: SplitMember, onMarkPaid: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MonogramAvatar(m.name, size = 36.dp)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(m.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                formatMoney(m.amountOwed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (m.isPaid) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text("Paid", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            }
        } else {
            OutlinedButton(
                onClick = onMarkPaid,
                shape = MaterialTheme.shapes.small,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            ) { Text("Mark paid") }
        }
    }
}

@Composable
private fun CreateSplitDialog(
    onDismiss: () -> Unit,
    onConfirm: (title: String, total: Double, members: List<SplitMemberIn>) -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var total by remember { mutableStateOf("") }
    val names = remember { mutableStateListOf("", "") }

    val amount = total.toDoubleOrNull()?.takeIf { it > 0 }
    val people = names.map { it.trim() }.filter { it.isNotEmpty() }
    val valid = title.isNotBlank() && amount != null && people.isNotEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New split") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    title, { title = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("What's it for?") },
                    placeholder = { Text("e.g. Dinner, Cab to airport") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                OutlinedTextField(
                    total, { total = it.filter { c -> c.isDigit() || c == '.' } },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Total amount") },
                    prefix = { Text("₹ ") },
                    singleLine = true,
                    isError = total.isNotEmpty() && amount == null,
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("People", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                    if (amount != null && people.isNotEmpty()) {
                        Text(
                            "${formatMoney(amount / people.size)} each",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                names.forEachIndexed { i, n ->
                    OutlinedTextField(
                        value = n,
                        onValueChange = { names[i] = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Person ${i + 1}") },
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                        trailingIcon = if (names.size > 1) {
                            {
                                IconButton(onClick = { names.removeAt(i) }) {
                                    Icon(Icons.Filled.Close, contentDescription = "Remove person ${i + 1}")
                                }
                            }
                        } else null,
                    )
                }
                TextButton(onClick = { names.add("") }) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add person")
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    val amt = amount ?: return@TextButton
                    // even split
                    val share = amt / people.size
                    onConfirm(title.trim(), amt, people.map { SplitMemberIn(name = it, amountOwed = share) })
                },
            ) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
