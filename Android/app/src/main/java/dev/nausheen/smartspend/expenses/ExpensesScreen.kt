package dev.nausheen.smartspend.expenses

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.nausheen.smartspend.data.model.Expense
import dev.nausheen.smartspend.ui.components.CategoryChip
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

@Composable
fun ExpensesScreen(
    accessToken: String?,
    modifier: Modifier = Modifier,
    vm: ExpensesViewModel = viewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    var showAdd by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(accessToken) { vm.load(accessToken) }
    // Errors on top of an existing list (failed add) surface as a snackbar
    // instead of replacing the list.
    LaunchedEffect(state.error) {
        val err = state.error
        if (err != null && state.expenses.isNotEmpty()) snackbar.showSnackbar(err)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = screenInsets(),
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAdd = true },
                text = { Text("Add expense") },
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
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "header") {
                ScreenHeader(title = "Expenses", subtitle = "Swipe left on an expense to delete it")
            }
            when {
                state.loading -> item(key = "loading") { LoadingState() }
                state.error != null && state.expenses.isEmpty() -> item(key = "error") {
                    ErrorState(message = state.error.orEmpty(), onRetry = { vm.load(accessToken) })
                }
                state.expenses.isEmpty() -> item(key = "empty") {
                    EmptyState(
                        icon = AppIcons.Receipt,
                        title = "No expenses yet",
                        message = "Add one manually, or scan a receipt and add it in one tap.",
                    )
                }
                else -> {
                    item(key = "summary") {
                        SummaryCard(state.expenses, modifier = Modifier.padding(top = 6.dp, bottom = 8.dp))
                    }
                    items(state.expenses, key = { it.id }) { e ->
                        SwipeableExpenseRow(
                            e,
                            onDelete = { vm.delete(accessToken, e.id) },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }
        }
    }

    if (showAdd) {
        AddExpenseDialog(
            onDismiss = { showAdd = false },
            onConfirm = { title, amount, category, note ->
                vm.add(accessToken, title, amount, category, note)
                showAdd = false
            },
        )
    }
}

@Composable
private fun SummaryCard(expenses: List<Expense>, modifier: Modifier = Modifier) {
    val total = expenses.sumOf { it.amount }
    val top = expenses.groupBy { it.category }
        .maxByOrNull { (_, list) -> list.sumOf { it.amount } }?.key
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.extraLarge)
            .background(Brush.linearGradient(listOf(colors.primary, colors.secondary)))
            .padding(22.dp),
    ) {
        Text("Total spent", style = MaterialTheme.typography.labelLarge, color = colors.onPrimary.copy(alpha = 0.85f))
        Spacer(Modifier.height(4.dp))
        Text(formatMoney(total), style = MaterialTheme.typography.displaySmall, color = colors.onPrimary)
        Spacer(Modifier.height(10.dp))
        Text(
            buildString {
                append("${expenses.size} ${if (expenses.size == 1) "expense" else "expenses"}")
                if (top != null) append("  ·  Most on $top")
            },
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onPrimary.copy(alpha = 0.85f),
        )
    }
}

@Composable
private fun SwipeableExpenseRow(e: Expense, onDelete: () -> Unit, modifier: Modifier = Modifier) {
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) { onDelete(); true } else false
        },
    )
    SwipeToDismissBox(
        state = dismissState,
        modifier = modifier,
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(MaterialTheme.shapes.large)
                    .background(MaterialTheme.colorScheme.error)
                    .padding(horizontal = 24.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.onError)
                Spacer(Modifier.width(8.dp))
                Text("Delete", color = MaterialTheme.colorScheme.onError, style = MaterialTheme.typography.labelLarge)
            }
        },
    ) {
        ExpenseCard(e)
    }
}

@Composable
private fun ExpenseCard(e: Expense) {
    SectionCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MonogramAvatar(label = e.category, category = e.category)
            Spacer(Modifier.width(14.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    e.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CategoryChip(e.category)
                    formatDate(e.expenseDate)?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Text(formatMoney(e.amount), style = MaterialTheme.typography.titleMedium)
        }
    }
}

private val CATEGORIES = listOf(
    "Food & Dining", "Groceries", "Transport", "Shopping",
    "Utilities", "Health", "Entertainment", "Travel", "Other",
)

@Composable
private fun AddExpenseDialog(
    onDismiss: () -> Unit,
    onConfirm: (title: String, amount: Double, category: String, note: String?) -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(CATEGORIES.first()) }
    var note by remember { mutableStateOf("") }
    val parsedAmount = amount.toDoubleOrNull()?.takeIf { it > 0 }
    val amountError = amount.isNotEmpty() && parsedAmount == null
    val valid = title.isNotBlank() && parsedAmount != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add expense") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    title, { title = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Title") },
                    placeholder = { Text("e.g. Lunch at Café") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                OutlinedTextField(
                    amount, { amount = it.filter { c -> c.isDigit() || c == '.' } },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Amount") },
                    prefix = { Text("₹ ") },
                    singleLine = true,
                    isError = amountError,
                    supportingText = if (amountError) { { Text("Enter an amount greater than 0") } } else null,
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                CategoryPicker(category) { category = it }
                OutlinedTextField(
                    note, { note = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Note (optional)") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = { onConfirm(title.trim(), parsedAmount ?: return@TextButton, category, note.ifBlank { null }) },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun CategoryPicker(selected: String, onSelect: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Category", style = MaterialTheme.typography.labelLarge)
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CATEGORIES.forEach { c ->
                FilterChip(
                    selected = c == selected,
                    onClick = { onSelect(c) },
                    label = { Text(c) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                )
            }
        }
    }
}
