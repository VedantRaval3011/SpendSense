package app.spendsense.core.domain.model

import java.time.Instant

/**
 * One sighting of a transaction by one source (manual entry, SMS, notification, statement row).
 * Several sightings can belong to one transaction after duplicate detection, which keeps the
 * audit trail of where it came from.
 *
 * Holds no message text. [fingerprint] is a one-way hash that lets the app recognise a message
 * it has already processed.
 */
data class TransactionSourceRecord(
    val id: Long,
    val transactionId: Long,
    val type: SourceType,
    /** SMS sender ID (e.g. "AX-HDFCBK"), app package, or import file label. */
    val origin: String?,
    val capturedAt: Instant,
    val fingerprint: String,
    val confidence: Confidence,
    val parserVersion: Int? = null,
    val importId: Long? = null,
)

/** An entry in the review queue for an uncertain automatic detection. */
data class DetectionReview(
    val id: Long,
    val transactionId: Long,
    val reasons: Set<ReviewReason>,
    val confidence: Confidence,
    /**
     * Masked excerpt of the original message (account numbers, OTP-like digits removed) so the
     * user can judge the detection. Deleted when the review is resolved.
     */
    val maskedExcerpt: String?,
    val createdAt: Instant,
    val resolution: ReviewResolution? = null,
    val resolvedAt: Instant? = null,
) {
    init {
        require(reasons.isNotEmpty()) { "A review must say why" }
        require((resolution == null) == (resolvedAt == null)) { "Resolution and time go together" }
        require(resolution == null || maskedExcerpt == null) { "Excerpts are deleted when a review is resolved" }
    }

    val isOpen: Boolean get() = resolution == null
}

/** One statement import, with outcome counts. The statement file itself is never copied. */
data class ImportHistory(
    val id: Long,
    val sourceType: SourceType,
    val label: String,
    val importedAt: Instant,
    val rowCount: Int,
    val addedCount: Int,
    val duplicateCount: Int,
    val reviewCount: Int,
    val failedCount: Int,
)
