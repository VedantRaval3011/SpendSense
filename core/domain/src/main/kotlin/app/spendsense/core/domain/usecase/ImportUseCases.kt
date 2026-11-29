package app.spendsense.core.domain.usecase

import app.spendsense.core.domain.automation.Detection
import app.spendsense.core.domain.model.ImportHistory
import app.spendsense.core.domain.model.SourceType
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.repository.ImportRepository
import java.time.Clock
import javax.inject.Inject

/** What an import did, shown to the user and kept in the import history. */
data class ImportSummary(
    val importId: Long,
    val rows: Int,
    /** New transactions confirmed straight away. */
    val added: Int,
    /** New transactions waiting in the review queue. */
    val needsReview: Int,
    /** Lines already known: imported before, or matching an SMS/notification/manual entry. */
    val alreadyRecorded: Int,
    /** Lines that could not be read as transactions. */
    val skipped: Int,
)

/**
 * Runs a batch of detections from one file through the normal pipeline and records the import.
 * Every line gets the same duplicate checks as an SMS, so importing the same statement twice, or
 * one that overlaps the last, adds nothing twice.
 */
class ImportDetectionsUseCase @Inject constructor(
    private val process: ProcessDetectionUseCase,
    private val imports: ImportRepository,
    private val clock: Clock,
) {
    suspend operator fun invoke(
        source: SourceType,
        label: String,
        skippedLines: Int,
        detectionsFor: (importId: Long) -> List<Detection>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): ImportSummary {
        val started = ImportHistory(0, source, label, clock.instant(), 0, 0, 0, 0, skippedLines)
        val importId = imports.create(started)
        val detections = detectionsFor(importId)
        var added = 0
        var review = 0
        var known = 0
        detections.forEachIndexed { index, detection ->
            when (val outcome = process(detection)) {
                is ProcessOutcome.Created -> if (outcome.status == TransactionStatus.CONFIRMED) added++ else review++
                ProcessOutcome.AlreadySeen, is ProcessOutcome.Merged, is ProcessOutcome.Paired -> known++
            }
            onProgress(index + 1, detections.size)
        }
        imports.update(
            started.copy(
                id = importId,
                rowCount = detections.size + skippedLines,
                addedCount = added,
                duplicateCount = known,
                reviewCount = review,
                failedCount = skippedLines,
            ),
        )
        return ImportSummary(importId, detections.size, added, review, known, skippedLines)
    }
}
