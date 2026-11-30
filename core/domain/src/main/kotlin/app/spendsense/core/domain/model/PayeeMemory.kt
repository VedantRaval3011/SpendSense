package app.spendsense.core.domain.model

import java.time.Instant

/**
 * What the user decided last time for one payee in one direction (paying them, or being paid by
 * them): the kind of transaction, the category and the name to show. Learned from every confirm
 * or edit of a detected transaction; applied to the next detection from the same payee.
 */
data class PayeeMemory(
    val id: Long,
    val merchantId: Long,
    val direction: Direction,
    val type: TransactionType,
    val categoryId: Long? = null,
    val subcategoryId: Long? = null,
    /** The name the user gave this payee, e.g. "Raju tea stall" for "98123456@axl". */
    val displayName: String? = null,
    /** How many times in a row the user chose this [type]. */
    val timesConfirmed: Int = 1,
    val lastConfirmedAt: Instant,
)

/** How much the app may confirm without asking. */
enum class ApprovalMode {
    /** Everything uncertain waits in the review queue (remembered choices are still filled in). */
    OFF,

    /** Confirm detections from payees the user has decided for before. */
    REMEMBERED,

    /** Confirm everything except what could double-count or can't be placed. */
    EVERYTHING_SAFE,
}
