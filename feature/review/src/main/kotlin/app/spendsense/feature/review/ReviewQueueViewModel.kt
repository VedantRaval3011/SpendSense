package app.spendsense.feature.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.ReviewReason
import app.spendsense.core.domain.model.TransactionType
import app.spendsense.core.domain.repository.AccountRepository
import app.spendsense.core.domain.repository.CategoryRepository
import app.spendsense.core.domain.usecase.ObserveAutoApprovedUseCase
import app.spendsense.core.domain.usecase.ObserveReviewQueueUseCase
import app.spendsense.core.domain.usecase.ResolveReviewUseCase
import app.spendsense.core.domain.usecase.ReviewActionResult
import app.spendsense.core.domain.usecase.ReviewBlock
import app.spendsense.core.domain.usecase.ReviewItem
import app.spendsense.core.ui.transactions.typeLabel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

/** One card in the queue, ready to draw. */
data class ReviewCard(
    val reviewId: Long,
    val transactionId: Long,
    val amountMinor: Long,
    val isMoneyOut: Boolean,
    val title: String,
    val typeText: String,
    /** Null when no account matched: the card says so. */
    val accountName: String?,
    val categoryName: String?,
    val whenText: String,
    val reasons: List<String>,
    val excerpt: String?,
    val confidence: Int,
    val quickChoices: List<QuickChoice>,
    val canConfirmAsIs: Boolean,
    val possibleDuplicate: Boolean,
)

data class QuickChoice(val type: TransactionType, val label: String)

data class ReviewQueueUiState(
    val loading: Boolean = true,
    val cards: List<ReviewCard> = emptyList(),
    /** Approved by the app in the last 7 days, newest first. */
    val autoApproved: List<ReviewCard> = emptyList(),
    /** One-line feedback after an action ("Confirmed", "Choose the account first"). */
    val message: String? = null,
    /** Set when an action needs the full editor; the screen opens it and calls [ReviewQueueViewModel.editorOpened]. */
    val openEditorFor: Long? = null,
    val busy: Set<Long> = emptySet(),
)

@HiltViewModel
class ReviewQueueViewModel @Inject constructor(
    queue: ObserveReviewQueueUseCase,
    autoApproved: ObserveAutoApprovedUseCase,
    accounts: AccountRepository,
    categories: CategoryRepository,
    private val resolve: ResolveReviewUseCase,
    private val zone: ZoneId,
) : ViewModel() {

    private val local = MutableStateFlow(ReviewQueueUiState())

    val uiState: StateFlow<ReviewQueueUiState> = combine(
        queue(),
        autoApproved(),
        accounts.observeAccounts(includeArchived = true),
        categories.observeAllCategories(),
        local,
    ) { items, approved, accountList, categoryList, state ->
        val accountById = accountList.associateBy(Account::id)
        val names = categoryList.associate { it.id to it.name }
        state.copy(
            loading = false,
            cards = items.map { card(it, accountById, names) },
            autoApproved = approved.map { card(it, accountById, names) },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReviewQueueUiState())

    fun confirm(card: ReviewCard) = act(card, "Confirmed") { resolve.confirm(card.reviewId) }

    fun confirmAs(card: ReviewCard, type: TransactionType) =
        act(card, "Saved as ${choiceLabel(type, if (card.isMoneyOut) Direction.DEBIT else Direction.CREDIT).lowercase()}") {
            resolve.confirmAs(card.reviewId, type)
        }

    fun reject(card: ReviewCard) = act(card, "Removed. That message won't be added again") { resolve.reject(card.reviewId) }

    fun markDuplicate(card: ReviewCard) = act(card, "Marked as already recorded") { resolve.markDuplicate(card.reviewId) }

    fun rejectApproved(card: ReviewCard) = act(card, "Removed. That message won't be added again") { resolve.rejectApproved(card.transactionId) }

    fun messageShown() = local.update { it.copy(message = null) }

    fun editorOpened() = local.update { it.copy(openEditorFor = null) }

    private fun act(card: ReviewCard, done: String, action: suspend () -> ReviewActionResult) {
        if (card.reviewId in local.value.busy) return
        local.update { it.copy(busy = it.busy + card.reviewId) }
        viewModelScope.launch {
            val result = action()
            local.update { state ->
                val withoutBusy = state.copy(busy = state.busy - card.reviewId)
                when (result) {
                    ReviewActionResult.Done -> withoutBusy.copy(message = done)
                    is ReviewActionResult.Blocked -> when (result.reason) {
                        ReviewBlock.CHOOSE_ACCOUNT -> withoutBusy.copy(message = "Choose which account this was", openEditorFor = card.transactionId)
                        ReviewBlock.CHOOSE_TYPE -> withoutBusy.copy(message = "Choose what kind of transaction this is", openEditorFor = card.transactionId)
                        ReviewBlock.INVALID -> withoutBusy.copy(message = "That doesn't fit this transaction. Use Edit", openEditorFor = card.transactionId)
                        ReviewBlock.NOT_FOUND -> withoutBusy.copy(message = "Already handled")
                    }
                }
            }
        }
    }

    private fun card(item: ReviewItem, accounts: Map<Long, Account>, categoryNames: Map<Long, String>): ReviewCard {
        val txn = item.transaction
        val reasons = item.review.reasons
        return ReviewCard(
            reviewId = item.review.id,
            transactionId = txn.id,
            amountMinor = txn.amount.minorUnits,
            isMoneyOut = txn.direction == Direction.DEBIT,
            title = txn.merchantName ?: if (txn.direction == Direction.DEBIT) "Money out" else "Money in",
            typeText = typeLabel(txn.type, txn.direction),
            accountName = txn.accountId?.let { accounts[it]?.name },
            categoryName = txn.categoryId?.let(categoryNames::get),
            whenText = WHEN.format(txn.occurredAt.atZone(zone)),
            reasons = reasons.sortedBy { it.ordinal }.map(::reasonText),
            excerpt = item.review.maskedExcerpt,
            confidence = item.review.confidence.value,
            quickChoices = ResolveReviewUseCase.quickChoices(txn.direction).map { QuickChoice(it, choiceLabel(it, txn.direction)) },
            canConfirmAsIs = txn.type != TransactionType.UNKNOWN && txn.accountId != null,
            possibleDuplicate = ReviewReason.POSSIBLE_DUPLICATE in reasons || ReviewReason.CONFLICTING_SOURCES in reasons,
        )
    }

    companion object {
        private val WHEN: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.ENGLISH)

        fun choiceLabel(type: TransactionType, direction: Direction): String = when (type) {
            TransactionType.EXPENSE -> "Spent"
            TransactionType.INCOME -> "Income"
            TransactionType.REFUND -> "Refund"
            TransactionType.PERSON_TRANSFER -> if (direction == Direction.DEBIT) "Sent to a person" else "From a person"
            else -> typeLabel(type, direction)
        }

        fun reasonText(reason: ReviewReason): String = when (reason) {
            ReviewReason.LOW_CONFIDENCE -> "Message was unclear"
            ReviewReason.UNKNOWN_TYPE -> "Shop or person?"
            ReviewReason.POSSIBLE_DUPLICATE -> "May already be recorded"
            ReviewReason.UNKNOWN_MERCHANT -> "Merchant not recognised"
            ReviewReason.UNKNOWN_ACCOUNT -> "Account not recognised"
            ReviewReason.UNCATEGORISED -> "No category yet"
            ReviewReason.CONFLICTING_SOURCES -> "Sources disagree"
        }
    }
}
