package app.spendsense.core.database

import app.spendsense.core.domain.model.ReviewReason
import org.junit.Test
import kotlin.test.assertEquals

class ConvertersTest {
    private val converters = Converters()

    @Test
    fun reviewReasonsRoundTrip() {
        val reasons = setOf(ReviewReason.POSSIBLE_DUPLICATE, ReviewReason.LOW_CONFIDENCE)
        val stored = converters.reviewReasonsToString(reasons)
        assertEquals("LOW_CONFIDENCE,POSSIBLE_DUPLICATE", stored)
        assertEquals(reasons, converters.stringToReviewReasons(stored))
    }

    @Test
    fun emptyAndUnknownValuesAreSafe() {
        assertEquals(emptySet(), converters.stringToReviewReasons(""))
        assertEquals(
            setOf(ReviewReason.UNKNOWN_TYPE),
            converters.stringToReviewReasons("UNKNOWN_TYPE,SOMETHING_FROM_A_NEWER_VERSION"),
        )
    }
}
