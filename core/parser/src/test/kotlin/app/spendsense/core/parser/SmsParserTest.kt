package app.spendsense.core.parser

import app.spendsense.core.domain.automation.Detection
import app.spendsense.core.domain.automation.DetectionKind
import app.spendsense.core.domain.automation.MerchantNormalizer
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.PaymentMethod
import app.spendsense.core.domain.model.SourceType
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Sample alerts in each bank's format. The account endings, references, UPI IDs, balances and
 * phone numbers are made up; only the wording and layout follow the real messages.
 */
class SmsParserTest {

    private val zone = ZoneId.of("Asia/Kolkata")
    private val parser = SmsParser(zone)

    private fun at(text: String) = LocalDateTime.parse(text).atZone(zone).toInstant()

    private fun parse(sender: String, body: String, received: String = "2026-11-20T18:06:00"): Detection {
        val result = parser.parse(SmsMessage(sender, body, at(received)))
        assertIs<ParseResult.Parsed>(result, "Expected a transaction from: $body")
        return result.detection
    }

    private fun ignored(sender: String, body: String): IgnoreReason {
        val result = parser.parse(SmsMessage(sender, body, at("2026-11-20T10:00:00")))
        assertIs<ParseResult.Ignored>(result, "Expected nothing from: $body")
        return result.reason
    }

    // ICICI card/online debit with a payment-gateway descriptor (format from the user's phone).
    @Test
    fun iciciDebitWithGatewayDescriptor() {
        val d = parse(
            "VM-ICICIT-S",
            "Rs. 249.00 debited from ICICI Bank Acc XX512 on 14-Nov-26 MSI*SPOTIFYIN. Bal Rs. 1,234.56. If not you call 1800000000 or SMS BLOCK 512 to 9000000000",
            received = "2026-11-14T21:40:00",
        )
        assertEquals(SourceType.SMS, d.source)
        assertEquals(24_900, d.amount.minorUnits)
        assertEquals(Direction.DEBIT, d.direction)
        assertEquals(DetectionKind.PURCHASE, d.kind)
        assertEquals("512", d.accountSuffix)
        assertEquals("ICICI Bank", d.institution)
        assertEquals("MSI*SPOTIFYIN", d.counterparty)
        assertEquals("Spotify", MerchantNormalizer.displayName(d.counterparty!!))
        assertEquals(at("2026-11-14T21:40:00"), d.occurredAt, "Same day as arrival → arrival time")
        assertTrue(d.confidence.value >= 85, "Clear purchase is auto-accepted")
    }

    // Bank of Baroda UPI debit to an ID that could be a shop or a person (format from the user's phone).
    @Test
    fun bobUpiDebitToAmbiguousId() {
        val d = parse(
            "AD-BOBTXN",
            "Rs.120.00 Dr. from A/C XXXXXX4821 and Cr. to 98123456@axl. Ref:612345678901. AvlBal:Rs52000.50(2026:11:20 18:05:10). Not you? Call 18000000/5000-BOB",
        )
        assertEquals(12_000, d.amount.minorUnits)
        assertEquals(Direction.DEBIT, d.direction)
        assertEquals(DetectionKind.TRANSFER_OUT, d.kind)
        assertEquals("4821", d.accountSuffix)
        assertEquals("Bank of Baroda", d.institution)
        assertEquals("98123456@axl", d.counterparty)
        assertEquals("612345678901", d.referenceNumber)
        assertEquals(PaymentMethod.UPI, d.paymentMethod)
        assertEquals(at("2026-11-20T18:05:10"), d.occurredAt)
        assertFalse(d.dateOnly)
        assertTrue(d.confidence.value < 85, "Shop or person is unclear → review queue")
    }

    @Test
    fun maskedExcerptHidesNumbersButKeepsAmount() {
        val d = parse(
            "AD-BOBTXN",
            "Rs.120.00 Dr. from A/C XXXXXX4821 and Cr. to 98123456@axl. Ref:612345678901. AvlBal:Rs52000.50(2026:11:20 18:05:10). Not you? Call 18000000/5000-BOB",
        )
        val excerpt = d.maskedExcerpt!!
        assertTrue("Rs.120.00" in excerpt, excerpt)
        listOf("4821", "98123456", "612345678901", "52000").forEach { assertFalse(it in excerpt, "$it leaked: $excerpt") }
        assertTrue(excerpt.length <= 160)
    }

    @Test
    fun hdfcUpiTransferToPerson() {
        val d = parse(
            "AX-HDFCBK",
            "Sent Rs.500.00 From HDFC Bank A/C *1234 To RAMESH KUMAR On 20/11/26 Ref 612398765432 Not You? Call 18000000000/SMS BLOCK UPI to 9000000000",
        )
        assertEquals(50_000, d.amount.minorUnits)
        assertEquals(DetectionKind.TRANSFER_OUT, d.kind)
        assertEquals("1234", d.accountSuffix)
        assertEquals("RAMESH KUMAR", d.counterparty)
        assertEquals("612398765432", d.referenceNumber)
        assertEquals("HDFC Bank", d.institution)
    }

    @Test
    fun sbiUpiToKnownMerchantWithoutCurrencySymbol() {
        val d = parse(
            "BZ-SBIUPI",
            "Dear UPI user A/C X5678 debited by 75.0 on date 22Nov26 trf to SWIGGY Refno 612300011122. If not u? call 1800000000. -SBI",
            received = "2026-11-22T13:00:00",
        )
        assertEquals(7_500, d.amount.minorUnits)
        assertEquals(DetectionKind.PURCHASE, d.kind)
        assertEquals("SWIGGY", d.counterparty)
        assertEquals("5678", d.accountSuffix)
        assertEquals("612300011122", d.referenceNumber)
    }

    @Test
    fun axisCreditCardSpend() {
        val d = parse(
            "VK-AXISBK",
            "INR 1,299.00 spent on Axis Bank Credit Card XX9012 at AMAZON on 19-11-26. Avl Limit: INR 45,000.00. Not you? Call 1800000000",
        )
        assertEquals(129_900, d.amount.minorUnits)
        assertEquals(DetectionKind.PURCHASE, d.kind)
        assertEquals("9012", d.accountSuffix)
        assertEquals("AMAZON", d.counterparty)
        assertEquals(PaymentMethod.CREDIT_CARD, d.paymentMethod)
        assertTrue(d.dateOnly, "A different day with no time → midday, date only")
        assertEquals(LocalDateTime.parse("2026-11-19T12:00:00"), ZonedDateTime.ofInstant(d.occurredAt, zone).toLocalDateTime())
    }

    @Test
    fun kotakIncomingTransfer() {
        val d = parse(
            "JD-KOTAKB",
            "Received Rs.2500.00 in your Kotak Bank A/c XX3456 from ANITA SHARMA on 20-11-26. UPI Ref:612311122233.",
        )
        assertEquals(Direction.CREDIT, d.direction)
        assertEquals(DetectionKind.TRANSFER_IN, d.kind)
        assertEquals("ANITA SHARMA", d.counterparty)
        assertEquals("612311122233", d.referenceNumber)
        assertTrue(d.confidence.value < 85, "Gift, repayment or income? The user decides")
    }

    @Test
    fun salaryCredit() {
        val d = parse(
            "AD-BOBSMS",
            "INR 85,000.00 credited to your A/c XX4821 on 30/11/26 by NEFT SALARY ACME TECH. Avl Bal: INR 1,02,345.00",
            received = "2026-11-30T09:15:00",
        )
        assertEquals(8_500_000, d.amount.minorUnits)
        assertEquals(DetectionKind.SALARY, d.kind)
        assertEquals(Direction.CREDIT, d.direction)
    }

    @Test
    fun refundIsNeverIncome() {
        val d = parse("AX-HDFCBK", "Refund of Rs.349.00 from FLIPKART credited to your HDFC Bank A/c XX1234 on 20-11-26.")
        assertEquals(DetectionKind.REFUND, d.kind)
        assertEquals(34_900, d.amount.minorUnits)
    }

    @Test
    fun atmWithdrawal() {
        val d = parse("AD-ATMSBI", "Rs.2000.00 withdrawn at ATM S1AW0123 from A/c XX5678 on 20Nov26. Avl Bal Rs.10,000.00 -SBI")
        assertEquals(DetectionKind.ATM_WITHDRAWAL, d.kind)
        assertEquals(PaymentMethod.ATM, d.paymentMethod)
        assertEquals("5678", d.accountSuffix)
    }

    @Test
    fun creditCardBillPaymentFromBank() {
        val d = parse("AX-HDFCBK", "Rs.15,000.00 debited from A/c XX1234 towards your credit card ending 9012 payment on 20-11-26.")
        assertEquals(DetectionKind.CARD_BILL_PAYMENT, d.kind)
        assertEquals("1234", d.accountSuffix)
        assertEquals("9012", d.counterpartySuffix)
    }

    @Test
    fun creditCardPaymentReceived() {
        val d = parse("AD-ICICIT", "Payment of Rs 15,000.00 has been received on your ICICI Bank Credit Card Account XX9012 on 20-Nov-26. Thank you.")
        assertEquals(DetectionKind.CARD_PAYMENT_RECEIVED, d.kind)
        assertEquals(Direction.CREDIT, d.direction)
        assertEquals("9012", d.accountSuffix)
    }

    @Test
    fun balanceIsNotTakenAsTheAmount() {
        val d = parse("VM-ICICIT", "Avl Bal Rs 9,999.00. Rs 50.00 debited from Acc XX512 at CHAI POINT on 20-Nov-26.")
        assertEquals(5_000, d.amount.minorUnits)
        assertEquals("CHAI POINT", d.counterparty)
    }

    @Test
    fun noAccountEndingLowersConfidence() {
        val d = parse("AX-HDFCBK", "Rs.300.00 spent at ZOMATO on 20-11-26 using HDFC Bank card.")
        assertNull(d.accountSuffix)
        assertTrue(d.confidence.value < 85)
    }

    @Test
    fun sameMessageGivesSameFingerprintWhateverTheOperatorPrefix() {
        val body = "Rs.45.00 spent at ZOMATO on 20-11-26 on HDFC Bank Card XX1234."
        val a = parse("AX-HDFCBK", body)
        val b = parse("VM-HDFCBK-S", "$body ")
        assertEquals(a.fingerprint, b.fingerprint)
        assertFalse(body in a.fingerprint)
        assertEquals(64, a.fingerprint.length)
    }

    @Test
    fun ignoresOtps() {
        assertEquals(IgnoreReason.ONE_TIME_PASSWORD, ignored("AX-HDFCBK", "123456 is your OTP for txn of Rs 500.00 at AMAZON on card XX1234. Do not share."))
    }

    @Test
    fun ignoresDeclinedTransactions() {
        assertEquals(IgnoreReason.DECLINED_OR_FAILED, ignored("AX-HDFCBK", "Txn of Rs.500.00 on card XX1234 at AMAZON was declined due to insufficient balance."))
    }

    @Test
    fun ignoresReminders() {
        assertEquals(IgnoreReason.REMINDER_OR_STATEMENT, ignored("AD-ICICIT", "Your ICICI Bank Credit Card XX9012 bill of Rs 15,000.00 is due on 05-Dec-26."))
        assertEquals(IgnoreReason.REMINDER_OR_STATEMENT, ignored("AX-HDFCBK", "Rs 499.00 will be debited from A/c XX1234 on 01-Dec-26 for NETFLIX autopay."))
    }

    @Test
    fun ignoresPromotions() {
        assertEquals(IgnoreReason.PROMOTION, ignored("AX-HDFCBK", "Congratulations! You are eligible for a pre-approved loan of Rs 5,00,000. Apply now."))
    }

    @Test
    fun ignoresCollectRequests() {
        assertEquals(IgnoreReason.PAYMENT_REQUEST, ignored("BZ-SBIUPI", "RAMESH has requested money Rs 200.00 from your A/c XX5678 via UPI."))
    }

    @Test
    fun pastedMessageWithoutSenderIsStillRead() {
        val d = parse("", "Rs.120.00 Dr. from A/C XXXXXX4821 and Cr. to 98123456@axl. Ref:612345678901.")
        assertEquals("4821", d.accountSuffix)
        assertNull(d.institution)
    }

    @Test
    fun ignoresPersonalNumbers() {
        assertEquals(IgnoreReason.NOT_FROM_A_KNOWN_SOURCE, ignored("+919812345678", "Rs 500 debited from your A/c XX1234"))
    }

    @Test
    fun alertFooterMentioningOtpDoesNotHideTheTransaction() {
        val d = parse("AX-HDFCBK", "Rs.80.00 spent at UBER on HDFC Bank Card XX1234 on 20-11-26. Not you? Call 1800000000. Never share OTP.")
        assertEquals(DetectionKind.PURCHASE, d.kind)
    }

    @Test
    fun smsSayingSomeoneSentMoneyToYouIsACredit() {
        val d = parse("AX-HDFCBK", "RAVI KUMAR has sent Rs.1.00 to you. Credited to HDFC Bank A/c XX1234 on 30-11-26. UPI Ref 612300000001")
        assertEquals(Direction.CREDIT, d.direction)
        assertEquals("RAVI KUMAR", d.counterparty)
        assertEquals("1234", d.accountSuffix)
    }

    @Test
    fun youIsNeverAPayee() {
        val d = parse("JD-KOTAKB", "Rs.1.00 transferred to you from A/c XX9999 of RAVI KUMAR. Credited to Kotak Bank A/c XX3456 on 30-11-26.")
        assertEquals(Direction.CREDIT, d.direction)
        assertTrue(d.counterparty == null || !d.counterparty!!.equals("you", ignoreCase = true), d.counterparty.toString())
    }
}
