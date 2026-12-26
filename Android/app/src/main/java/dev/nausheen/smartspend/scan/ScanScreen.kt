package dev.nausheen.smartspend.scan

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import dev.nausheen.smartspend.data.model.ScanResult
import dev.nausheen.smartspend.groups.AddGroupExpenseDialog
import dev.nausheen.smartspend.groups.ExpensePrefill
import dev.nausheen.smartspend.ui.components.CategoryChip
import dev.nausheen.smartspend.ui.components.InfoBanner
import dev.nausheen.smartspend.ui.components.LoadingState
import dev.nausheen.smartspend.ui.components.MonogramAvatar
import dev.nausheen.smartspend.ui.components.PrimaryButton
import dev.nausheen.smartspend.ui.components.ScreenHeader
import dev.nausheen.smartspend.ui.components.SectionCard
import dev.nausheen.smartspend.ui.components.formatDate
import dev.nausheen.smartspend.ui.components.formatMoney
import dev.nausheen.smartspend.ui.components.screenInsets
import dev.nausheen.smartspend.ui.components.withoutBottom
import dev.nausheen.smartspend.ui.icons.AppIcons
import kotlin.math.abs

@Composable
fun ScanScreen(
    accessToken: String?,
    modifier: Modifier = Modifier,
    onSignOut: () -> Unit = {},
    vm: ScanViewModel = viewModel(),
) {
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    val actionMessage by vm.actionMessage.collectAsStateWithLifecycle()
    val actionInProgress by vm.actionInProgress.collectAsStateWithLifecycle()
    var imageUri by remember { mutableStateOf<Uri?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var confirmSignOut by remember { mutableStateOf(false) }
    var confirmSave by remember { mutableStateOf<SaveAction?>(null) }
    val snackbar = remember { SnackbarHostState() }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) { imageUri = uri; vm.reset() } }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success -> if (success) { imageUri = pendingCameraUri; vm.reset() } }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val uri = createCameraImageUri(context)
            pendingCameraUri = uri
            cameraLauncher.launch(uri)
        }
    }

    val openGallery = {
        galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    val openCamera = { permissionLauncher.launch(android.Manifest.permission.CAMERA) }

    LaunchedEffect(actionMessage) {
        actionMessage?.let {
            snackbar.showSnackbar(it)
            vm.clearActionMessage()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = screenInsets(),
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding.withoutBottom())
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 20.dp, bottom = 16.dp + padding.calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ScreenHeader(
                title = "Scan a receipt",
                subtitle = "AI reads the merchant, items and categories",
            ) {
                IconButton(onClick = { confirmSignOut = true }) {
                    Icon(
                        Icons.AutoMirrored.Filled.ExitToApp,
                        contentDescription = "Sign out",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            val uri = imageUri
            if (uri == null) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SourceTile(
                        icon = AppIcons.Camera,
                        title = "Camera",
                        subtitle = "Take a photo",
                        onClick = openCamera,
                        modifier = Modifier.weight(1f),
                    )
                    SourceTile(
                        icon = AppIcons.Image,
                        title = "Gallery",
                        subtitle = "Pick an image",
                        onClick = openGallery,
                        modifier = Modifier.weight(1f),
                    )
                }
                InfoBanner(
                    text = "For best results, lay the receipt flat in good light with all edges in frame.",
                    icon = Icons.Filled.Info,
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                ReceiptPreview(uri = uri, onRetake = openCamera, onChoose = openGallery)

                if (state !is ScanUiState.Success) {
                    PrimaryButton(
                        text = if (state is ScanUiState.Loading) "Reading receipt…" else "Scan receipt",
                        onClick = { vm.scan(context, uri, accessToken) },
                        loading = state is ScanUiState.Loading,
                        icon = AppIcons.Receipt,
                    )
                }
            }

            when (val s = state) {
                is ScanUiState.Error -> InfoBanner(text = s.message)
                is ScanUiState.Success -> ResultCard(
                    result = s.result,
                    actionInProgress = actionInProgress,
                    // A receipt whose items don't reconcile with its total asks
                    // for confirmation first; one that adds up saves straight away.
                    onAddToExpenses = {
                        if (s.result.checkTotals()?.mismatch == true) confirmSave = SaveAction.AddToExpenses
                        else vm.addToExpenses(s.result, accessToken)
                    },
                    onSplit = {
                        if (s.result.checkTotals()?.mismatch == true) confirmSave = SaveAction.SplitInGroup
                        else vm.startGroupSplit(accessToken)
                    },
                )
                else -> Unit
            }
        }
    }

    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text("Sign out?") },
            text = { Text("You'll need to log in again to see your expenses and splits.") },
            confirmButton = {
                TextButton(onClick = { confirmSignOut = false; onSignOut() }) { Text("Sign out") }
            },
            dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text("Cancel") } },
        )
    }

    val split by vm.groupSplit.collectAsStateWithLifecycle()
    val scanned = (state as? ScanUiState.Success)?.result

    val pending = confirmSave
    val pendingTotals = scanned?.checkTotals()
    if (pending != null && scanned != null && pendingTotals != null) {
        TotalMismatchDialog(
            totals = pendingTotals,
            action = pending,
            onConfirm = {
                confirmSave = null
                when (pending) {
                    SaveAction.AddToExpenses -> vm.addToExpenses(scanned, accessToken)
                    SaveAction.SplitInGroup -> vm.startGroupSplit(accessToken)
                }
            },
            onDismiss = { confirmSave = null },
        )
    }
    if (scanned != null && split.picking) {
        GroupPickerDialog(
            split = split,
            onPick = { vm.pickGroup(accessToken, it) },
            onDismiss = { vm.cancelGroupSplit() },
        )
    }
    val splitGroup = split.group
    if (scanned != null && splitGroup != null) {
        AddGroupExpenseDialog(
            group = splitGroup,
            busy = actionInProgress,
            error = split.error,
            onDismiss = { vm.cancelGroupSplit() },
            onConfirm = { vm.submitGroupSplit(accessToken, it) },
            prefill = ExpensePrefill(
                title = scanned.merchantName ?: "Scanned receipt",
                amount = scanned.totalAmount ?: scanned.items.sumOf { it.amount },
                category = scanned.items.mapNotNull { it.category }
                    .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: "Other",
                receiptId = scanned.receiptId,
                items = scanned.items.filter { it.amount > 0 }.map { it.name to it.amount },
            ),
        )
    }
}

@Composable
private fun GroupPickerDialog(split: GroupSplitState, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Split in which group?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                when {
                    split.loading -> LoadingState()
                    split.error != null -> InfoBanner(text = split.error)
                    split.groups.isEmpty() -> Text(
                        "You're not in any groups yet. Create one in the Groups tab first.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> split.groups.forEach { g ->
                        TextButton(onClick = { onPick(g.id) }, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                "${g.name}  ·  ${g.memberCount} people",
                                modifier = Modifier.fillMaxWidth(),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun SourceTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Spacer(Modifier.height(14.dp))
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ReceiptPreview(uri: Uri, onRetake: () -> Unit, onChoose: () -> Unit) {
    SectionCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(8.dp)) {
        AsyncImage(
            model = uri,
            contentDescription = "Selected receipt",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth()
                .height(260.dp)
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceVariant),
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            TextButton(onClick = onRetake) {
                Icon(AppIcons.Camera, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Retake")
            }
            TextButton(onClick = onChoose) {
                Icon(AppIcons.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Choose another")
            }
        }
    }
}

@Composable
private fun ResultCard(
    result: ScanResult,
    actionInProgress: Boolean,
    onAddToExpenses: () -> Unit,
    onSplit: () -> Unit,
) {
    val merchant = result.merchantName ?: "Unknown merchant"
    val total = result.totalAmount ?: result.items.sumOf { it.amount }

    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MonogramAvatar(merchant)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    merchant,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                formatDate(result.receiptDate)?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        if (result.isAnomaly && result.anomalyReason != null) {
            Spacer(Modifier.height(14.dp))
            InfoBanner(
                text = result.anomalyReason,
                icon = Icons.Filled.Warning,
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        }

        if (result.items.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            Text(
                "ITEMS · ${result.items.size}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            result.items.forEachIndexed { i, item ->
                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(item.name, style = MaterialTheme.typography.bodyLarge)
                        item.category?.let { CategoryChip(it) }
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(formatMoney(item.amount), style = MaterialTheme.typography.titleSmall)
                }
            }
        }

        Spacer(Modifier.height(4.dp))
        val totals = result.checkTotals()
        if (totals != null && totals.hasAdjustments) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(
                modifier = Modifier.padding(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BreakdownRow("Items", formatMoney(totals.itemsTotal))
                if (totals.tax > 0) BreakdownRow("Tax & charges", "+ " + formatMoney(totals.tax))
                if (totals.discount > 0) {
                    BreakdownRow("Discount", "− " + formatMoney(totals.discount), MaterialTheme.colorScheme.primary)
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.small)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Total", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(formatMoney(total), style = MaterialTheme.typography.titleLarge)
            }
        }

        if (totals?.mismatch == true) {
            Spacer(Modifier.height(12.dp))
            InfoBanner(
                text = mismatchMessage(totals),
                icon = Icons.Filled.Warning,
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        }

        Spacer(Modifier.height(16.dp))
        PrimaryButton(
            text = "Add to expenses",
            onClick = onAddToExpenses,
            loading = actionInProgress,
            icon = AppIcons.Receipt,
        )
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = onSplit,
            enabled = !actionInProgress,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
            Icon(AppIcons.Group, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Split in a group", style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** What the user tapped on a receipt whose items don't match its total. */
private enum class SaveAction { AddToExpenses, SplitInGroup }

@Composable
private fun BreakdownRow(label: String, value: String, valueColor: Color = MaterialTheme.colorScheme.onSurface) {
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(value, style = MaterialTheme.typography.bodyMedium, color = valueColor)
    }
}

private fun mismatchMessage(t: ReceiptTotals): String {
    val basis = when {
        t.tax > 0 && t.discount > 0 -> "items, tax and discount"
        t.tax > 0 -> "items and tax"
        t.discount > 0 -> "items and discount"
        else -> "items"
    }
    val gap = formatMoney(abs(t.difference))
    return if (t.difference > 0) {
        "The $basis add up to ${formatMoney(t.expected)}, but the receipt total is ${formatMoney(t.total)}. " +
            "$gap isn't accounted for — an item, tax or charge may have been missed."
    } else {
        "The $basis add up to ${formatMoney(t.expected)}, $gap more than the receipt total of ${formatMoney(t.total)}. " +
            "An item may have been read twice, or a discount missed."
    }
}

@Composable
private fun TotalMismatchDialog(
    totals: ReceiptTotals,
    action: SaveAction,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary) },
        title = { Text("Items don't match the total") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(mismatchMessage(totals))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BreakdownRow("Items", formatMoney(totals.itemsTotal))
                    if (totals.tax > 0) BreakdownRow("Tax & charges", "+ " + formatMoney(totals.tax))
                    if (totals.discount > 0) BreakdownRow("Discount", "− " + formatMoney(totals.discount))
                    BreakdownRow("Receipt total", formatMoney(totals.total))
                    BreakdownRow(
                        if (totals.difference > 0) "Not accounted for" else "Over the total",
                        formatMoney(abs(totals.difference)),
                        MaterialTheme.colorScheme.tertiary,
                    )
                }
                Text(
                    when (action) {
                        SaveAction.AddToExpenses ->
                            "The expense will be saved at the receipt total, ${formatMoney(totals.total)}."
                        SaveAction.SplitInGroup ->
                            "If you split by item, the difference is shared in proportion to what each person had, like tax."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(if (action == SaveAction.AddToExpenses) "Save anyway" else "Continue anyway")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Go back") } },
    )
}

// ---------- previews ----------

private val previewItems = listOf(
    dev.nausheen.smartspend.data.model.LineItem("Paneer tikka", 320.0, "Food & Dining"),
    dev.nausheen.smartspend.data.model.LineItem("Butter naan x2", 120.0, "Food & Dining"),
    dev.nausheen.smartspend.data.model.LineItem("Lime soda", 90.0, "Food & Dining"),
)

@androidx.compose.ui.tooling.preview.Preview(showBackground = true, heightDp = 900)
@Composable
private fun ResultCardBalancedPreview() {
    dev.nausheen.smartspend.ui.theme.SmartSpendTheme {
        // 530 items - 53 off + 23.85 GST = 500.85, printed total rounds to 501
        ResultCard(
            ScanResult(merchantName = "Spice Route", receiptDate = "2026-12-24", totalAmount = 501.0,
                items = previewItems, taxAmount = 23.85, discountAmount = 53.0),
            actionInProgress = false, onAddToExpenses = {}, onSplit = {},
        )
    }
}

@androidx.compose.ui.tooling.preview.Preview(showBackground = true, heightDp = 1000)
@Composable
private fun ResultCardMismatchPreview() {
    dev.nausheen.smartspend.ui.theme.SmartSpendTheme {
        // an item was missed: 530 + 26.50 tax = 556.50, but the bill says 676.50
        ResultCard(
            ScanResult(merchantName = "Spice Route", receiptDate = "2026-12-24", totalAmount = 676.5,
                items = previewItems, taxAmount = 26.5),
            actionInProgress = false, onAddToExpenses = {}, onSplit = {},
        )
    }
}

@androidx.compose.ui.tooling.preview.Preview(showBackground = true)
@Composable
private fun TotalMismatchDialogPreview() {
    dev.nausheen.smartspend.ui.theme.SmartSpendTheme {
        TotalMismatchDialog(
            ReceiptTotals(itemsTotal = 530.0, tax = 26.5, discount = 0.0, total = 676.5),
            SaveAction.AddToExpenses, onConfirm = {}, onDismiss = {},
        )
    }
}
