package app.spendsense.core.parser.capture

import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.repository.UserPreferencesRepository
import app.spendsense.core.domain.usecase.ProcessDetectionUseCase
import app.spendsense.core.domain.usecase.ProcessOutcome
import app.spendsense.core.parser.IgnoreReason
import app.spendsense.core.parser.NotificationMessage
import app.spendsense.core.parser.NotificationParser
import app.spendsense.core.parser.ParseResult
import app.spendsense.core.parser.SmsMessage
import app.spendsense.core.parser.SmsParser
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/** Where captured SMS come from in the full build: the phone's inbox, read only when the user asks. */
interface SmsInbox {
    /** Messages received since [since], oldest first. Only sender, text and time are read. */
    suspend fun messagesSince(since: Instant): List<SmsMessage>
}

sealed interface CaptureOutcome {
    /** The user hasn't turned this source on. Nothing was read beyond the check. */
    data object Disabled : CaptureOutcome
    data class Ignored(val reason: IgnoreReason) : CaptureOutcome
    data class Processed(val outcome: ProcessOutcome) : CaptureOutcome
}

/** What a scan of past messages did. */
data class ScanSummary(
    val messages: Int,
    val added: Int,
    val needsReview: Int,
    val alreadyRecorded: Int,
    val ignored: Int,
)

/**
 * The single path from a captured SMS or notification to a transaction. Checks the user's switch
 * for that source, parses, and runs the normal pipeline. Calls are serialised so an SMS and the
 * UPI app's notification for the same payment, arriving together, can't both be added: the
 * second one always sees the first and is merged.
 *
 * The message text is handed to the parser and dropped; only what the parser returns (amounts,
 * a fingerprint, a masked excerpt) is stored.
 */
@Singleton
class CaptureProcessor @Inject constructor(
    private val preferences: UserPreferencesRepository,
    private val process: ProcessDetectionUseCase,
    zone: ZoneId,
) {
    private val smsParser = SmsParser(zone)
    private val notificationParser = NotificationParser()
    private val lock = Mutex()

    suspend fun onSms(message: SmsMessage): CaptureOutcome {
        if (!preferences.preferences.first().smsCaptureEnabled) return CaptureOutcome.Disabled
        return handle(smsParser.parse(message))
    }

    suspend fun onNotification(message: NotificationMessage): CaptureOutcome {
        // Checked before anything else, so other apps' notifications are never even parsed.
        if (message.packageName !in NotificationParser.APPS) return CaptureOutcome.Ignored(IgnoreReason.NOT_FROM_A_KNOWN_SOURCE)
        if (!preferences.preferences.first().notificationCaptureEnabled) return CaptureOutcome.Disabled
        return handle(notificationParser.parse(message))
    }

    /**
     * Reads past bank SMS the user asked to scan. The same message is never added twice, so
     * scanning again, or a message also seen live, is safe.
     */
    suspend fun scanPast(messages: List<SmsMessage>, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): ScanSummary {
        var added = 0
        var review = 0
        var known = 0
        var ignored = 0
        messages.forEachIndexed { i, message ->
            when (val outcome = handle(smsParser.parse(message))) {
                is CaptureOutcome.Processed -> when (val o = outcome.outcome) {
                    is ProcessOutcome.Created -> if (o.status == TransactionStatus.CONFIRMED) added++ else review++
                    else -> known++
                }
                else -> ignored++
            }
            onProgress(i + 1, messages.size)
        }
        return ScanSummary(messages.size, added, review, known, ignored)
    }

    private suspend fun handle(result: ParseResult): CaptureOutcome = when (result) {
        is ParseResult.Ignored -> CaptureOutcome.Ignored(result.reason)
        is ParseResult.Parsed -> lock.withLock { CaptureOutcome.Processed(process(result.detection)) }
    }
}
