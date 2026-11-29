package app.spendsense.core.parser

import app.spendsense.core.domain.automation.Detection
import java.time.Instant

/** An SMS as the capture module reads it. The text is never stored. */
data class SmsMessage(val sender: String, val body: String, val receivedAt: Instant)

/** A notification posted by an allowlisted payment or banking app. */
data class NotificationMessage(val packageName: String, val title: String?, val text: String?, val postedAt: Instant)

/** Why a message was not turned into a transaction. */
enum class IgnoreReason {
    NOT_FROM_A_KNOWN_SOURCE,
    ONE_TIME_PASSWORD,
    PROMOTION,
    DECLINED_OR_FAILED,
    REMINDER_OR_STATEMENT,
    PAYMENT_REQUEST,
    NO_AMOUNT,
    NO_DIRECTION,
}

sealed interface ParseResult {
    data class Parsed(val detection: Detection) : ParseResult
    data class Ignored(val reason: IgnoreReason) : ParseResult
}
