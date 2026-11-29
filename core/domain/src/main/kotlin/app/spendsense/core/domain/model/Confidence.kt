package app.spendsense.core.domain.model

/** Parser/detector confidence from 0 (guess) to 100 (certain). */
@JvmInline
value class Confidence(val value: Int) : Comparable<Confidence> {
    init {
        require(value in 0..100) { "Confidence must be 0..100, got $value" }
    }

    override fun compareTo(other: Confidence): Int = value.compareTo(other.value)

    companion object {
        /** At or above this, a detection is accepted without review. */
        val AUTO_ACCEPT = Confidence(85)
        val CERTAIN = Confidence(100)
    }
}
