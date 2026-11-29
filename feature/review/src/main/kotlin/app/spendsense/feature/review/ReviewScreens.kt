package app.spendsense.feature.review

import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.spendsense.core.ui.component.EmptyState
import app.spendsense.core.ui.format.MoneyFormat
import app.spendsense.core.ui.theme.FinanceColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BackScaffold(
    title: String,
    onBack: () -> Unit,
    snackbar: SnackbarHostState? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
        snackbarHost = { snackbar?.let { SnackbarHost(it) } },
        content = content,
    )
}

/** Settings → Automation. */
@Composable
fun AutomationScreen(
    onBack: () -> Unit,
    onOpenQueue: () -> Unit,
    onTryMessage: () -> Unit,
    viewModel: AutomationViewModel = hiltViewModel(),
) {
    val pendingCount by viewModel.pendingCount.collectAsStateWithLifecycle()
    BackScaffold("Automation", onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            ListItem(
                modifier = Modifier.clickable(onClick = onOpenQueue),
                leadingContent = { Icon(Icons.Filled.CheckCircle, contentDescription = null) },
                headlineContent = { Text("Review queue") },
                supportingContent = { Text(if (pendingCount == 0) "Nothing waiting" else "$pendingCount waiting for you") },
            )
            ListItem(
                modifier = Modifier.clickable(onClick = onTryMessage),
                leadingContent = { Icon(Icons.Filled.Build, contentDescription = null) },
                headlineContent = { Text("Add from a bank SMS") },
                supportingContent = { Text("Paste a message to add it, and see what SpendSense reads from it") },
            )
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            ListItem(
                leadingContent = { Icon(Icons.Filled.Info, contentDescription = null) },
                headlineContent = { Text("Automatic reading") },
                supportingContent = {
                    Text(
                        "Reading bank SMS and payment-app notifications automatically arrives in the next step. " +
                            "It will ask for permission first and works only on this phone.",
                    )
                },
            )
        }
    }
}

@Composable
fun ReviewQueueScreen(
    onBack: () -> Unit,
    onEdit: (transactionId: Long) -> Unit,
    viewModel: ReviewQueueViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        state.message?.let {
            viewModel.messageShown()
            snackbar.showSnackbar(it)
        }
    }
    LaunchedEffect(state.openEditorFor) {
        state.openEditorFor?.let {
            viewModel.editorOpened()
            onEdit(it)
        }
    }
    BackScaffold("Review", onBack, snackbar) { padding ->
        when {
            state.loading -> Column(Modifier.fillMaxSize().padding(padding), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
            }
            state.cards.isEmpty() -> Column(Modifier.fillMaxSize().padding(padding), verticalArrangement = Arrangement.Center) {
                EmptyState(
                    title = "All caught up",
                    message = "Detected transactions SpendSense isn't sure about wait here. They're not counted in your totals until you confirm them.",
                )
            }
            else -> LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Text(
                        "${state.cards.size} waiting · not counted until confirmed",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(state.cards, key = { it.reviewId }) { card ->
                    ReviewCardView(
                        card = card,
                        busy = card.reviewId in state.busy,
                        onConfirm = { viewModel.confirm(card) },
                        onChoose = { viewModel.confirmAs(card, it) },
                        onEdit = { onEdit(card.transactionId) },
                        onReject = { viewModel.reject(card) },
                        onDuplicate = { viewModel.markDuplicate(card) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewCardView(
    card: ReviewCard,
    busy: Boolean,
    onConfirm: () -> Unit,
    onChoose: (app.spendsense.core.domain.model.TransactionType) -> Unit,
    onEdit: () -> Unit,
    onReject: () -> Unit,
    onDuplicate: () -> Unit,
) {
    val dark = isSystemInDarkTheme()
    val amountColor = when {
        card.isMoneyOut -> if (dark) FinanceColors.ExpenseDark else FinanceColors.Expense
        else -> if (dark) FinanceColors.IncomeDark else FinanceColors.Income
    }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(card.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        listOfNotNull(card.typeText, card.categoryName).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    MoneyFormat.format(if (card.isMoneyOut) -card.amountMinor else card.amountMinor, showPlus = !card.isMoneyOut),
                    style = MaterialTheme.typography.titleMedium,
                    color = amountColor,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                "${card.accountName ?: "Account not recognised"} · ${card.whenText}",
                style = MaterialTheme.typography.bodySmall,
                color = if (card.accountName == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                card.reasons.forEach { reason -> AssistChip(onClick = {}, enabled = false, label = { Text(reason) }) }
            }
            card.excerpt?.let {
                Text(
                    "“$it”",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Text("What was this?", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                card.quickChoices.forEach { choice ->
                    FilledTonalButton(onClick = { onChoose(choice.type) }, enabled = !busy) { Text(choice.label) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (card.canConfirmAsIs) {
                    Button(onClick = onConfirm, enabled = !busy) { Text("Looks right") }
                }
                OutlinedButton(onClick = onEdit, enabled = !busy) {
                    Icon(Icons.Filled.Edit, contentDescription = null)
                    Spacer(Modifier.padding(start = 4.dp))
                    Text("Edit")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (card.possibleDuplicate) TextButton(onClick = onDuplicate, enabled = !busy) { Text("Already recorded") }
                TextButton(onClick = onReject, enabled = !busy) { Text("Not a transaction") }
            }
        }
    }
}

@Composable
fun TryMessageScreen(
    onBack: () -> Unit,
    onOpenQueue: () -> Unit,
    viewModel: TryMessageViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    BackScaffold("Add from a bank SMS", onBack) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Copy a transaction SMS from your messages app and paste it here. The text is read once and not saved; " +
                    "only the transaction and a masked excerpt are kept.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = state.sender,
                onValueChange = viewModel::onSenderChange,
                label = { Text("Sender (optional)") },
                placeholder = { Text("e.g. AX-HDFCBK") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state.body,
                onValueChange = viewModel::onBodyChange,
                label = { Text("Message") },
                minLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = viewModel::submit, enabled = state.body.isNotBlank() && !state.working, modifier = Modifier.fillMaxWidth()) {
                Text("Read message")
            }
            state.outcome?.let { outcome ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(outcome, style = MaterialTheme.typography.titleMedium)
                        if (state.fields.isNotEmpty()) Spacer(Modifier.height(4.dp))
                        state.fields.forEach { field ->
                            Row {
                                Text(field.label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.4f))
                                Text(field.value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(0.6f))
                            }
                        }
                        if (state.sentToReview) {
                            TextButton(onClick = onOpenQueue) { Text("Open review queue") }
                        }
                    }
                }
            }
        }
    }
}
