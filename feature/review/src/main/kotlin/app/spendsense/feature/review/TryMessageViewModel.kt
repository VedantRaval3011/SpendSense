package app.spendsense.feature.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.spendsense.core.domain.automation.Detection
import app.spendsense.core.domain.automation.DetectionKind
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.usecase.ProcessDetectionUseCase
import app.spendsense.core.domain.usecase.ProcessOutcome
import app.spendsense.core.parser.IgnoreReason
import app.spendsense.core.parser.ParseResult
import app.spendsense.core.parser.SmsMessage
import app.spendsense.core.parser.SmsParser
import app.spendsense.core.ui.format.MoneyFormat
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject

/** What the parser read from the message, shown line by line. */
data class ReadField(val label: String, val value: String)

data class TryMessageUiState(
    val sender: String = "",
    val body: String = "",
    val working: Boolean = false,
    /** Headline result: added, sent to review, ignored and why. */
    val outcome: String? = null,
    val fields: List<ReadField> = emptyList(),
    val sentToReview: Boolean = false,
)

/**
 * Lets the user paste a bank SMS and run it through the same parser and pipeline the automatic
 * capture will use. The pasted text lives only in this screen's memory and is cleared as soon as
 * it is processed; only the parser's result (fingerprint, masked excerpt) is saved.
 */
@HiltViewModel
class TryMessageViewModel @Inject constructor(
    private val process: ProcessDetectionUseCase,
    private val clock: Clock,
    zone: ZoneId,
) : ViewModel() {

    private val parser = SmsParser(zone)
    private val state = MutableStateFlow(TryMessageUiState())
    val uiState: StateFlow<TryMessageUiState> = state.asStateFlow()

    fun onSenderChange(text: String) = state.update { it.copy(sender = text.take(MAX_SENDER).trim()) }
    fun onBodyChange(text: String) = state.update { it.copy(body = text.take(MAX_BODY)) }

    fun submit() {
        val current = state.value
        if (current.body.isBlank() || current.working) return
        state.update { it.copy(working = true) }
        viewModelScope.launch {
            val message = SmsMessage(current.sender.ifBlank { "SMS" }, current.body, clock.instant())
            val next = when (val result = parser.parse(message)) {
                is ParseResult.Ignored -> TryMessageUiState(outcome = "Not added: ${ignoreText(result.reason)}")
                is ParseResult.Parsed -> {
                    val outcome = process(result.detection)
                    TryMessageUiState(
                        outcome = outcomeText(outcome),
                        fields = fields(result.detection),
                        sentToReview = outcome is ProcessOutcome.Created && outcome.status == TransactionStatus.PENDING_REVIEW,
                    )
                }
            }
            // The message text is dropped here: the new state has an empty body.
            state.value = next.copy(sender = current.sender)
        }
    }

    private fun outcomeText(outcome: ProcessOutcome): String = when (outcome) {
        ProcessOutcome.AlreadySeen -> "Already processed. The same message is never added twice"
        is ProcessOutcome.Created -> if (outcome.status == TransactionStatus.CONFIRMED) "Added and confirmed" else "Added to the review queue"
        is ProcessOutcome.Merged -> "Matched a transaction you already have; recorded as a second source"
        is ProcessOutcome.Paired -> "Completed a transfer between your own accounts"
    }

    private fun fields(d: Detection): List<ReadField> = buildList {
        add(ReadField("Amount", MoneyFormat.format(d.amount.minorUnits)))
        add(ReadField("Kind", kindText(d.kind)))
        d.institution?.let { add(ReadField("Bank", it)) }
        add(ReadField("Account ending", d.accountSuffix ?: "Not found"))
        d.counterpartySuffix?.let { add(ReadField("Other account ending", it)) }
        d.counterparty?.let { add(ReadField("Merchant / person", it)) }
        d.referenceNumber?.let { add(ReadField("Reference", it)) }
        d.paymentMethod?.let { add(ReadField("Method", it.name.replace('_', ' ').lowercase().replaceFirstChar(Char::titlecase))) }
        add(ReadField("Confidence", "${d.confidence.value}%"))
        d.maskedExcerpt?.let { add(ReadField("Kept for review", it)) }
    }

    companion object {
        private const val MAX_BODY = 1_000
        private const val MAX_SENDER = 20

        fun ignoreText(reason: IgnoreReason): String = when (reason) {
            IgnoreReason.NOT_FROM_A_KNOWN_SOURCE -> "doesn't look like a bank alert"
            IgnoreReason.ONE_TIME_PASSWORD -> "it's an OTP or verification message"
            IgnoreReason.PROMOTION -> "it's an offer or promotion"
            IgnoreReason.DECLINED_OR_FAILED -> "the payment was declined or failed"
            IgnoreReason.REMINDER_OR_STATEMENT -> "it's a reminder or statement, not a payment"
            IgnoreReason.PAYMENT_REQUEST -> "it's a payment request, not a payment"
            IgnoreReason.NO_AMOUNT -> "no amount found"
            IgnoreReason.NO_DIRECTION -> "couldn't tell whether money went out or came in"
        }

        fun kindText(kind: DetectionKind): String = when (kind) {
            DetectionKind.PURCHASE -> "Purchase"
            DetectionKind.TRANSFER_OUT -> "Money sent"
            DetectionKind.TRANSFER_IN -> "Money received"
            DetectionKind.INCOME -> "Income"
            DetectionKind.SALARY -> "Salary"
            DetectionKind.REFUND -> "Refund"
            DetectionKind.ATM_WITHDRAWAL -> "ATM withdrawal"
            DetectionKind.CARD_BILL_PAYMENT -> "Credit card bill payment"
            DetectionKind.CARD_PAYMENT_RECEIVED -> "Card payment received"
            DetectionKind.UNKNOWN -> "Unknown"
        }
    }
}
