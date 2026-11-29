package app.spendsense.core.data

import app.spendsense.core.data.repository.RoomTransactionRepository
import org.junit.Test
import kotlin.test.assertEquals

class LikePatternTest {
    @Test
    fun escapesLikeWildcards() {
        assertEquals("%swiggy%", RoomTransactionRepository.likePattern("  swiggy "))
        assertEquals("%50\\%%", RoomTransactionRepository.likePattern("50%"))
        assertEquals("%a\\_b%", RoomTransactionRepository.likePattern("a_b"))
        assertEquals("%c:\\\\x%", RoomTransactionRepository.likePattern("c:\\x"))
    }
}
