package app.spendsense.core.database

import androidx.room.TypeConverter
import app.spendsense.core.domain.model.ReviewReason

/** Enums are stored by name by Room itself; only sets need a converter. */
class Converters {

    @TypeConverter
    fun reviewReasonsToString(reasons: Set<ReviewReason>): String =
        reasons.map { it.name }.sorted().joinToString(SEPARATOR)

    @TypeConverter
    fun stringToReviewReasons(value: String): Set<ReviewReason> =
        if (value.isBlank()) {
            emptySet()
        } else {
            value.split(SEPARATOR)
                // Unknown names (written by a newer app version) are dropped rather than crashing.
                .mapNotNull { name -> ReviewReason.entries.firstOrNull { it.name == name } }
                .toSet()
        }

    private companion object {
        const val SEPARATOR = ","
    }
}
