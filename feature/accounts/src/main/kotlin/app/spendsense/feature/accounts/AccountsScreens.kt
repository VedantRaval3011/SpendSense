package app.spendsense.feature.accounts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.spendsense.core.domain.model.AccountType
import app.spendsense.core.domain.usecase.AccountRemoval
import app.spendsense.core.domain.usecase.AccountWithBalance
import app.spendsense.core.ui.component.ColorAvatar
import app.spendsense.core.ui.component.ColorPicker
import app.spendsense.core.ui.component.EmptyState
import app.spendsense.core.ui.component.LabelValueRow
import app.spendsense.core.ui.component.SectionCard
import app.spendsense.core.ui.format.MoneyFormat

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountsScreen(
    onBack: () -> Unit,
    onOpenAccount: (Long) -> Unit,
    onAddAccount: () -> Unit,
    viewModel: AccountsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showArchived by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Accounts") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = onAddAccount, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Add account") })
        },
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 88.dp),
        ) {
            item {
                SectionCard(title = "Net worth", modifier = Modifier.padding(horizontal = 16.dp)) {
                    LabelValueRow("Assets", MoneyFormat.format(state.assetsMinor))
                    LabelValueRow("Owed on cards and loans", MoneyFormat.format(state.liabilitiesMinor))
                    HorizontalDivider()
                    LabelValueRow("Net worth", MoneyFormat.format(state.netWorthMinor), emphasise = true)
                }
            }
            items(state.active, key = { it.account.id }) { row -> AccountRow(row, onOpenAccount) }
            if (state.archived.isNotEmpty()) {
                item {
                    TextButton(onClick = { showArchived = !showArchived }, modifier = Modifier.padding(horizontal = 8.dp)) {
                        Text(if (showArchived) "Hide archived (${state.archived.size})" else "Show archived (${state.archived.size})")
                    }
                }
                if (showArchived) items(state.archived, key = { it.account.id }) { row -> AccountRow(row, onOpenAccount) }
            }
            if (!state.isLoading && state.active.isEmpty()) {
                item { EmptyState("No active accounts", "Add your bank accounts, cards and cash wallets.") }
            }
        }
    }
}

@Composable
private fun AccountRow(row: AccountWithBalance, onOpen: (Long) -> Unit) {
    val account = row.account
    ListItem(
        modifier = Modifier.clickable { onOpen(account.id) },
        leadingContent = { ColorAvatar(account.colorArgb, account.iconKey, account.name) },
        headlineContent = { Text(account.name) },
        supportingContent = {
            Text(listOfNotNull(accountTypeLabel(account.type), account.institution, account.lastFourDigits?.let { "•••• $it" }).joinToString(" · "))
        },
        trailingContent = {
            Text(
                if (account.type.isLiability && row.balanceMinor < 0) "Owe ${MoneyFormat.format(-row.balanceMinor)}" else MoneyFormat.format(row.balanceMinor),
                fontWeight = FontWeight.SemiBold,
            )
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountEditorScreen(onDone: () -> Unit, viewModel: AccountEditorViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.finished, state.removal) {
        if (state.finished || state.removal != null) onDone()
    }
    val form = state.form
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (form?.isNew != false) "Add account" else "Edit account") },
                navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = {
                    IconButton(onClick = viewModel::save, enabled = form != null && !state.isSaving) {
                        Icon(Icons.Filled.Check, contentDescription = "Save")
                    }
                },
            )
        },
    ) { padding ->
        if (state.notFound) {
            EmptyState("Account not found", "It may have been deleted.", Modifier.padding(padding))
            return@Scaffold
        }
        if (form == null) return@Scaffold
        val errors = state.errors.toSet()
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = form.name,
                onValueChange = viewModel::onNameChange,
                label = { Text("Name") },
                placeholder = { Text("e.g. HDFC Savings") },
                singleLine = true,
                isError = AccountFormError.NAME_REQUIRED in errors || AccountFormError.NAME_TOO_LONG in errors || state.duplicateName,
                supportingText = when {
                    state.duplicateName -> { { Text("You already have an account with this name") } }
                    AccountFormError.NAME_REQUIRED in errors -> { { Text("Enter a name") } }
                    AccountFormError.NAME_TOO_LONG in errors -> { { Text("Keep it under ${AccountForm.MAX_NAME} characters") } }
                    else -> null
                },
                modifier = Modifier.fillMaxWidth(),
            )

            Text("Type", style = MaterialTheme.typography.titleSmall)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AccountType.entries.forEach { type ->
                    FilterChip(
                        selected = form.type == type,
                        onClick = { viewModel.onTypeChange(type) },
                        enabled = !form.typeLocked || form.type == type,
                        label = { Text(accountTypeLabel(type)) },
                    )
                }
            }
            if (form.typeLocked) {
                Text(
                    "The type can't change once an account has transactions.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (form.type != AccountType.CASH) {
                OutlinedTextField(
                    value = form.institution,
                    onValueChange = viewModel::onInstitutionChange,
                    label = { Text("Bank or issuer (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = form.lastFour,
                    onValueChange = viewModel::onLastFourChange,
                    label = { Text("Last 4 digits (optional)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    isError = AccountFormError.LAST_FOUR_INVALID in errors,
                    supportingText = { Text(if (AccountFormError.LAST_FOUR_INVALID in errors) "Enter exactly 4 digits" else "Only the last 4 digits are stored, never the full number") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            OutlinedTextField(
                value = form.openingAmountText,
                onValueChange = viewModel::onOpeningAmountChange,
                label = { Text(form.openingLabel) },
                prefix = { Text("₹ ") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                isError = AccountFormError.OPENING_BALANCE_INVALID in errors,
                supportingText = {
                    Text(
                        if (AccountFormError.OPENING_BALANCE_INVALID in errors) "Enter a valid amount, up to 2 decimal places"
                        else "Balances update automatically from your transactions",
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )

            Text("Colour", style = MaterialTheme.typography.titleSmall)
            ColorPicker(selected = form.colorArgb, onSelect = viewModel::onColorChange)

            if (!form.isNew) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Archived", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Hidden from pickers; its history and balance are kept",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = form.isArchived, onCheckedChange = viewModel::onArchivedChange)
                }
            }

            Button(onClick = viewModel::save, enabled = !state.isSaving, modifier = Modifier.fillMaxWidth()) { Text("Save") }
            if (!form.isNew) {
                OutlinedButton(onClick = { confirmRemove = true }, modifier = Modifier.fillMaxWidth()) { Text("Remove account") }
            }
        }
    }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove this account?") },
            text = {
                Text(
                    if (form?.typeLocked == true) {
                        "It has transactions, so it will be archived instead of deleted. Its history and balances stay correct."
                    } else {
                        "It has no transactions and will be deleted."
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemove = false
                    viewModel.remove()
                }) { Text(if (form?.typeLocked == true) "Archive" else "Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } },
        )
    }
}

/** Shown by the caller after removal, e.g. in a snackbar. */
fun removalMessage(removal: AccountRemoval): String = when (removal) {
    AccountRemoval.DELETED -> "Account deleted"
    AccountRemoval.ARCHIVED -> "Account archived (it has transactions)"
}
