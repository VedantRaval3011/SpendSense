package app.spendsense.feature.transactions.editor

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.PaymentMethod
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.model.TransactionType
import app.spendsense.core.ui.component.DateField
import app.spendsense.core.ui.component.EmptyState
import app.spendsense.core.ui.component.PickerField
import app.spendsense.core.ui.component.PickerOption
import app.spendsense.core.ui.format.MoneyFormat

@Composable
fun TransactionEditorScreen(
    onDone: () -> Unit,
    onRecordRefund: (expenseId: Long) -> Unit,
    viewModel: TransactionEditorViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(state.finished) { if (state.finished) onDone() }
    TransactionEditorContent(
        state = state,
        actions = viewModel,
        onBack = onDone,
        onRecordRefund = onRecordRefund,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TransactionEditorContent(
    state: EditorUiState,
    actions: TransactionEditorViewModel,
    onBack: () -> Unit,
    onRecordRefund: (Long) -> Unit,
) {
    val form = state.form
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(titleFor(form?.type ?: TransactionType.EXPENSE, form?.isEditing == true)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    if (form?.isEditing == true) {
                        IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, contentDescription = "Delete") }
                    }
                    IconButton(onClick = actions::save, enabled = form != null && !state.isSaving) {
                        Icon(Icons.Filled.Check, contentDescription = "Save")
                    }
                },
            )
        },
    ) { padding ->
        when {
            state.notFound -> EmptyState("Transaction not found", "It may have been deleted.", Modifier.padding(padding))
            form == null -> Unit
            else -> EditorFields(
                form = form,
                state = state,
                actions = actions,
                onRecordRefund = onRecordRefund,
                modifier = Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            )
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this transaction?") },
            text = { Text("It will be removed from your history, balances and reports. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    actions.delete()
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun EditorFields(
    form: TransactionForm,
    state: EditorUiState,
    actions: TransactionEditorViewModel,
    onRecordRefund: (Long) -> Unit,
    modifier: Modifier,
) {
    val errors = state.formErrors.toSet()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            typeChips.forEach { (type, label) ->
                FilterChip(selected = form.type == type, onClick = { actions.onTypeChange(type) }, label = { Text(label) })
            }
        }

        if (form.type == TransactionType.PERSON_TRANSFER) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = form.direction == Direction.DEBIT, onClick = { actions.onDirectionChange(Direction.DEBIT) }, label = { Text("I sent money") })
                FilterChip(selected = form.direction == Direction.CREDIT, onClick = { actions.onDirectionChange(Direction.CREDIT) }, label = { Text("I received money") })
            }
        }

        OutlinedTextField(
            value = form.amountText,
            onValueChange = actions::onAmountChange,
            label = { Text("Amount") },
            prefix = { Text("₹ ") },
            textStyle = MaterialTheme.typography.headlineSmall,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            isError = errors.any { it in setOf(FormError.AMOUNT_REQUIRED, FormError.AMOUNT_INVALID, FormError.AMOUNT_ZERO) },
            supportingText = errors.firstOrNull { it in setOf(FormError.AMOUNT_REQUIRED, FormError.AMOUNT_INVALID, FormError.AMOUNT_ZERO) }?.let { { Text(it.message()) } },
            modifier = Modifier.fillMaxWidth(),
        )

        AccountPicker(
            label = if (form.needsDestination) "From account" else "Account",
            accounts = state.accounts,
            selectedId = form.accountId,
            onSelect = actions::onAccountChange,
            error = errors.firstOrNull { it == FormError.ACCOUNT_REQUIRED }?.message(),
        )

        if (form.needsDestination) {
            val required = form.type.counterAccountType
            val choices = state.accounts.filter { it.id != form.accountId && (required == null || it.type == required) }
            AccountPicker(
                label = when (form.type) {
                    TransactionType.CREDIT_CARD_PAYMENT -> "Card being paid"
                    TransactionType.LOAN_REPAYMENT -> "Loan account (optional)"
                    else -> "To account"
                },
                accounts = choices,
                selectedId = form.counterAccountId,
                onSelect = actions::onCounterAccountChange,
                error = errors.firstOrNull { it == FormError.DESTINATION_REQUIRED || it == FormError.SAME_ACCOUNT }?.message(),
                emptyHint = when (form.type) {
                    TransactionType.CREDIT_CARD_PAYMENT -> "Add a credit card account first in Settings → Accounts"
                    TransactionType.LOAN_REPAYMENT -> "No loan accounts yet. You can save without one."
                    else -> "Add another account first in Settings → Accounts"
                },
            )
        }

        if (form.categoryKind != null || form.type == TransactionType.PERSON_TRANSFER || !form.needsDestination) {
            OutlinedTextField(
                value = form.merchant,
                onValueChange = actions::onMerchantChange,
                label = { Text(merchantLabel(form.type)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (form.categoryKind != null) {
            if (form.isSplit) {
                SplitEditor(form, state, actions, errors)
            } else {
                CategoryPickers(
                    state = state,
                    categoryId = form.categoryId,
                    subcategoryId = form.subcategoryId,
                    onCategory = actions::onCategoryChange,
                    onSubcategory = actions::onSubcategoryChange,
                )
                TextButton(onClick = actions::onStartSplit) { Text("Split across categories") }
            }
        }

        DateField(label = "Date", date = form.date, onDateChange = actions::onDateChange)

        PickerField(
            label = "Payment method",
            selectedLabel = form.paymentMethod?.let(::paymentMethodLabel),
            options = listOf(PickerOption<PaymentMethod?>(null, "Not specified")) +
                PaymentMethod.entries.map { PickerOption<PaymentMethod?>(it, paymentMethodLabel(it)) },
            onSelect = actions::onPaymentMethodChange,
            placeholder = "Optional",
        )

        OutlinedTextField(
            value = form.description,
            onValueChange = actions::onDescriptionChange,
            label = { Text("Description") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = form.note,
            onValueChange = actions::onNoteChange,
            label = { Text("Notes") },
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )

        state.domainErrors.forEach { error ->
            Text(error.message(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }

        Button(onClick = actions::save, enabled = !state.isSaving, modifier = Modifier.fillMaxWidth()) {
            Text(
                when {
                    form.original?.status == TransactionStatus.PENDING_REVIEW -> "Save and confirm"
                    form.isEditing -> "Save changes"
                    else -> "Save"
                },
            )
        }

        val original = form.original
        if (original != null && original.type == TransactionType.EXPENSE) {
            OutlinedButton(onClick = { onRecordRefund(original.id) }, modifier = Modifier.fillMaxWidth()) {
                Text("Record a refund for this expense")
            }
        }
    }
}

@Composable
private fun AccountPicker(
    label: String,
    accounts: List<Account>,
    selectedId: Long?,
    onSelect: (Long) -> Unit,
    error: String?,
    emptyHint: String? = null,
) {
    PickerField(
        label = label,
        selectedLabel = accounts.firstOrNull { it.id == selectedId }?.name,
        options = accounts.map { PickerOption(it.id, "${it.name} · ${accountTypeLabel(it.type)}") },
        onSelect = onSelect,
        isError = error != null,
        supportingText = error ?: emptyHint?.takeIf { accounts.isEmpty() },
    )
}

@Composable
private fun CategoryPickers(
    state: EditorUiState,
    categoryId: Long?,
    subcategoryId: Long?,
    onCategory: (Long?) -> Unit,
    onSubcategory: (Long?) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PickerField(
            label = "Category",
            selectedLabel = state.categories.firstOrNull { it.id == categoryId }?.name,
            options = listOf(PickerOption<Long?>(null, "Uncategorised")) + state.categories.map { PickerOption<Long?>(it.id, it.name) },
            onSelect = onCategory,
            placeholder = "Uncategorised",
        )
        val subs = categoryId?.let { state.subcategories[it] }.orEmpty()
        if (subs.isNotEmpty()) {
            PickerField(
                label = "Subcategory",
                selectedLabel = subs.firstOrNull { it.id == subcategoryId }?.name,
                options = listOf(PickerOption<Long?>(null, "None")) + subs.map { PickerOption<Long?>(it.id, it.name) },
                onSelect = onSubcategory,
                placeholder = "Optional",
            )
        }
    }
}

@Composable
private fun SplitEditor(form: TransactionForm, state: EditorUiState, actions: TransactionEditorViewModel, errors: Set<FormError>) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Split", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = actions::onStopSplit) { Text("Undo split") }
        }
        form.splits.forEachIndexed { index, part ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = part.amountText,
                        onValueChange = { actions.onSplitChange(index, part.copy(amountText = it)) },
                        label = { Text("Part ${index + 1}") },
                        prefix = { Text("₹ ") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { actions.onRemoveSplitPart(index) }) {
                        Icon(Icons.Filled.Close, contentDescription = "Remove part ${index + 1}")
                    }
                }
                CategoryPickers(
                    state = state,
                    categoryId = part.categoryId,
                    subcategoryId = part.subcategoryId,
                    onCategory = { actions.onSplitChange(index, part.copy(categoryId = it, subcategoryId = null)) },
                    onSubcategory = { actions.onSplitChange(index, part.copy(subcategoryId = it)) },
                )
            }
        }
        TextButton(onClick = actions::onAddSplitPart) { Text("Add another part") }
        form.unallocatedMinor?.let { left ->
            val text = when {
                left == 0L -> "Fully allocated"
                left > 0 -> "${MoneyFormat.format(left)} left to allocate"
                else -> "${MoneyFormat.format(-left)} over the total"
            }
            Text(
                text,
                fontWeight = FontWeight.SemiBold,
                color = if (left == 0L) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
        }
        errors.filter { it in setOf(FormError.SPLIT_AMOUNT_INVALID, FormError.SPLITS_DO_NOT_ADD_UP, FormError.SPLIT_NEEDS_TWO_PARTS) }.forEach {
            Text(it.message(), color = MaterialTheme.colorScheme.error)
        }
    }
}
