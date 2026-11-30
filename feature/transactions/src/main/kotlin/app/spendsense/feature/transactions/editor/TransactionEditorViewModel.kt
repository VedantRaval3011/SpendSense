package app.spendsense.feature.transactions.editor

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.Category
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.PaymentMethod
import app.spendsense.core.domain.model.Subcategory
import app.spendsense.core.domain.model.TransactionType
import app.spendsense.core.domain.repository.AccountRepository
import app.spendsense.core.domain.repository.CategoryRepository
import app.spendsense.core.domain.repository.TransactionRepository
import app.spendsense.core.domain.repository.UserPreferencesRepository
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.usecase.DeleteTransactionUseCase
import app.spendsense.core.domain.usecase.ResolveReviewUseCase
import app.spendsense.core.domain.usecase.SaveResult
import app.spendsense.core.domain.usecase.SaveTransactionUseCase
import app.spendsense.core.domain.validation.ValidationError
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject

data class EditorUiState(
    val form: TransactionForm? = null,
    val accounts: List<Account> = emptyList(),
    val categories: List<Category> = emptyList(),
    val subcategories: Map<Long, List<Subcategory>> = emptyMap(),
    val formErrors: List<FormError> = emptyList(),
    val domainErrors: List<ValidationError> = emptyList(),
    val isSaving: Boolean = false,
    val finished: Boolean = false,
    val notFound: Boolean = false,
    val today: LocalDate = LocalDate.MIN,
)

/** Navigation arguments. */
object EditorArgs {
    const val TRANSACTION_ID = "transactionId"
    const val TYPE = "type"
    const val REFUND_OF = "refundOf"
}

@HiltViewModel
class TransactionEditorViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val saveTransaction: SaveTransactionUseCase,
    private val deleteTransaction: DeleteTransactionUseCase,
    private val resolveReview: ResolveReviewUseCase,
    private val transactions: TransactionRepository,
    private val accounts: AccountRepository,
    private val categories: CategoryRepository,
    private val preferences: UserPreferencesRepository,
    private val clock: Clock,
    private val zone: ZoneId,
) : ViewModel() {

    private val transactionId: Long = savedState.get<Long>(EditorArgs.TRANSACTION_ID) ?: 0L
    private val initialType: TransactionType =
        savedState.get<String>(EditorArgs.TYPE)?.let { name -> TransactionType.entries.firstOrNull { it.name == name } }
            ?.takeIf { it.isUserSelectable } ?: TransactionType.EXPENSE
    private val refundOf: Long = savedState.get<Long>(EditorArgs.REFUND_OF) ?: 0L

    private val form = MutableStateFlow<TransactionForm?>(null)
    private val status = MutableStateFlow(EditorUiState())

    private val categoriesForKind = form.map { it?.categoryKind }.distinctUntilChanged().flatMapLatest { kind ->
        if (kind == null) flowOf(emptyList()) else categories.observeCategories(kind)
    }

    val uiState: StateFlow<EditorUiState> = combine(
        form,
        status,
        accounts.observeAccounts(includeArchived = false),
        categoriesForKind,
        categories.observeAllSubcategories(),
    ) { currentForm, currentStatus, accountList, categoryList, subcategoryList ->
        currentStatus.copy(
            form = currentForm,
            // An archived account stays selectable on a transaction that already uses it.
            accounts = accountList,
            categories = categoryList,
            subcategories = subcategoryList.filterNot { it.isArchived }.groupBy { it.categoryId },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EditorUiState())

    init {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        val now = clock.instant().atZone(zone)
        val today = now.toLocalDate()
        val time = now.toLocalTime().truncatedTo(ChronoUnit.MINUTES)
        status.update { it.copy(today = today) }
        form.value = when {
            transactionId != 0L -> {
                val existing = transactions.get(transactionId)
                if (existing == null) {
                    status.update { it.copy(notFound = true) }
                    return
                }
                TransactionForm.from(existing, zone)
            }
            refundOf != 0L -> transactions.get(refundOf)?.let { TransactionForm.refundOf(it, today, time) }
                ?: TransactionForm.new(TransactionType.REFUND, today, time, defaultAccount())
            else -> TransactionForm.new(initialType, today, time, defaultAccount())
        }
    }

    /** The last account the user saved with, if it still exists, otherwise the first one. */
    private suspend fun defaultAccount(): Long? {
        val active = accounts.observeAccounts(includeArchived = false).first()
        val prefs = preferences.preferences.first()
        val preferred = prefs.pinnedAccountId ?: prefs.defaultAccountId
        return active.firstOrNull { it.id == preferred }?.id ?: active.firstOrNull()?.id
    }

    private fun edit(transform: TransactionForm.() -> TransactionForm) {
        form.update { it?.transform() }
        // Errors are recalculated on the next save attempt; clear stale domain errors now.
        status.update { s -> s.copy(formErrors = if (s.formErrors.isEmpty()) s.formErrors else form.value?.validate().orEmpty(), domainErrors = emptyList()) }
    }

    fun onTypeChange(type: TransactionType) = edit { withType(type) }
    fun onDirectionChange(direction: Direction) = edit { withDirection(direction) }
    fun onAmountChange(text: String) = edit { copy(amountText = text.filter { it.isDigit() || it == '.' || it == ',' }.take(MAX_AMOUNT_CHARS)) }
    fun onAccountChange(id: Long) = edit { copy(accountId = id) }
    fun onCounterAccountChange(id: Long?) = edit { copy(counterAccountId = id) }
    fun onMerchantChange(text: String) = edit { copy(merchant = text.take(MAX_TEXT)) }
    fun onCategoryChange(id: Long?) = edit { withCategory(id) }
    fun onSubcategoryChange(id: Long?) = edit { copy(subcategoryId = id) }
    fun onDateChange(date: LocalDate) = edit { copy(date = date) }
    fun onPaymentMethodChange(method: PaymentMethod?) = edit { copy(paymentMethod = method) }
    fun onDescriptionChange(text: String) = edit { copy(description = text.take(MAX_TEXT)) }
    fun onNoteChange(text: String) = edit { copy(note = text.take(MAX_NOTE)) }
    fun onStartSplit() = edit { startSplit() }
    fun onStopSplit() = edit { stopSplit() }
    fun onAddSplitPart() = edit { copy(splits = splits + SplitDraft()) }
    fun onRemoveSplitPart(index: Int) = edit { if (splits.size <= 2) stopSplit() else copy(splits = splits.filterIndexed { i, _ -> i != index }) }
    fun onSplitChange(index: Int, draft: SplitDraft) = edit {
        copy(splits = splits.mapIndexed { i, old -> if (i == index) draft.copy(amountText = draft.amountText.filter { it.isDigit() || it == '.' || it == ',' }) else old })
    }

    fun save() {
        val current = form.value ?: return
        if (status.value.isSaving) return
        val errors = current.validate()
        if (errors.isNotEmpty()) {
            status.update { it.copy(formErrors = errors) }
            return
        }
        status.update { it.copy(isSaving = true, formErrors = emptyList(), domainErrors = emptyList()) }
        viewModelScope.launch {
            when (val result = saveTransaction(current.toTransaction(zone))) {
                is SaveResult.Saved -> {
                    // Saving a detected transaction from the editor is the user's review of it.
                    if (current.original?.status == TransactionStatus.PENDING_REVIEW) resolveReview.confirmAfterEdit(result.id)
                    current.accountId?.let { preferences.setDefaultAccount(it) }
                    status.update { it.copy(isSaving = false, finished = true) }
                }
                is SaveResult.Invalid -> status.update { it.copy(isSaving = false, domainErrors = result.errors) }
            }
        }
    }

    fun delete() {
        val id = form.value?.original?.id ?: return
        viewModelScope.launch {
            deleteTransaction(id)
            status.update { it.copy(finished = true) }
        }
    }

    private companion object {
        const val MAX_AMOUNT_CHARS = 16
        const val MAX_TEXT = 80
        const val MAX_NOTE = 500
    }
}
