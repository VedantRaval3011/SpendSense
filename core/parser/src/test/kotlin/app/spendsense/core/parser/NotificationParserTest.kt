package app.spendsense.core.parser

import app.spendsense.core.domain.automation.DetectionKind
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.SourceType
import java.time.Instant
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class NotificationParserTest {

    private val parser = NotificationParser()
    private val now = Instant.parse("2026-11-20T12:30:00Z")
    private val gpay = "com.google.android.apps.nbu.paisa.user"

    private fun parse(pkg: String, title: String?, text: String?) =
        assertIs<ParseResult.Parsed>(parser.parse(NotificationMessage(pkg, title, text, now))).detection

    @Test
    fun paymentToKnownMerchantIsAPurchase() {
        val d = parse(gpay, "Payment successful", "Paid ₹249.00 to Swiggy")
        assertEquals(SourceType.NOTIFICATION, d.source)
        assertEquals(24_900, d.amount.minorUnits)
        assertEquals(DetectionKind.PURCHASE, d.kind)
        assertEquals("Swiggy", d.counterparty)
        assertEquals("Google Pay", d.origin)
        assertEquals(now, d.occurredAt)
    }

    @Test
    fun paymentToAPersonGoesToReview() {
        val d = parse("com.phonepe.app", "Sent ₹150 to Rahul", null)
        assertEquals(DetectionKind.TRANSFER_OUT, d.kind)
        assertEquals("Rahul", d.counterparty)
        assertTrue(d.confidence.value < 85)
    }

    @Test
    fun moneyReceived() {
        val d = parse("com.phonepe.app", "Received ₹500 from Anita Sharma", "Money added to your bank account")
        assertEquals(Direction.CREDIT, d.direction)
        assertEquals(DetectionKind.TRANSFER_IN, d.kind)
        assertEquals("Anita Sharma", d.counterparty)
    }

    @Test
    fun appsOutsideTheAllowlistAreNeverRead() {
        val result = parser.parse(NotificationMessage("com.whatsapp", "Ravi", "Paid ₹500 to you", now))
        assertEquals(ParseResult.Ignored(IgnoreReason.NOT_FROM_A_KNOWN_SOURCE), result)
    }

    @Test
    fun paymentRequestsAreIgnored() {
        val result = parser.parse(NotificationMessage(gpay, "Ravi has requested ₹200", "Tap to pay", now))
        assertIs<ParseResult.Ignored>(result)
    }

    @Test
    fun sameTextAMinuteApartIsADifferentPayment() {
        val a = parser.parse(NotificationMessage(gpay, null, "Paid ₹20.00 to Chai Wala", now)) as ParseResult.Parsed
        val b = parser.parse(NotificationMessage(gpay, null, "Paid ₹20.00 to Chai Wala", now.plusSeconds(120))) as ParseResult.Parsed
        assertNotEquals(a.detection.fingerprint, b.detection.fingerprint)
    }
}
