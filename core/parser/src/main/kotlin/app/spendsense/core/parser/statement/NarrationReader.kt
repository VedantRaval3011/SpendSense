package app.spendsense.core.parser.statement

import app.spendsense.core.domain.automation.DefaultMerchants
import app.spendsense.core.domain.automation.DetectionKind
import app.spendsense.core.domain.automation.MerchantNormalizer
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.PaymentMethod

/**
 * Reads the narration banks print on statement lines, for example
 * "UPI-SWIGGY-SWIGGY@ICICI-ICIC0DC0099-612345678901-PAYMENT" (HDFC),
 * "UPI/612345678901/Payment/swiggy@icici/ICICI Bank" (ICICI) or
 * "TO TRANSFER-UPI/DR/612345678901/RAMESH KUMAR/SBIN/ramesh@oksbi/UPI" (SBI).
 * The amount, date and account come from the statement itself and are certain; only the kind
 * of transaction is a guess, which is what the confidence expresses.
 */
internal object NarrationReader {

    data class Reading(
        val kind: DetectionKind,
        val confidence: Int,
        val counterparty: String?,
        val reference: String?,
        val method: PaymentMethod?,
    )

    private const val SURE = 92
    private const val AMBIGUOUS = 80

    private val vpa = Regex("""[A-Za-z0-9.\-_]{2,}@[A-Za-z][A-Za-z0-9]+""")
    private val ifsc = Regex("""^[A-Z]{4}0[A-Z0-9]{6}$""")
    private val railWords = setOf(
        "upi", "dr", "cr", "p2a", "p2m", "p2p", "payment", "pay", "to", "by", "from", "transfer", "trf", "imps", "neft", "rtgs", "mmt",
        "pos", "ecom", "ach", "nach", "inb", "ib", "mob", "mb", "bil", "onl", "sent", "using", "collect", "request", "upiintent",
        "bank", "ltd", "na", "oth", "others", "sbin", "hdfc", "icic", "utib", "kkbk", "barb", "punb", "yesb", "idfb", "indb", "cnrb",
        "ybl", "okaxis", "oksbi", "okicici", "okhdfcbank", "paytm", "axl", "ibl", "apl", "refund", "rev",
        // Bank names printed after the UPI ID ("…/netflix@icici/ICICI Bank"): never the payee.
        "icici", "axis", "sbi", "kotak", "yes", "idfc", "first", "federal", "canara", "baroda", "union", "indusind", "pnb",
        "punjab", "national", "bandhan", "rbl", "au", "small", "finance", "airtel", "jio", "payments", "of", "india", "state",
    )

    fun read(narration: String, direction: Direction): Reading {
        val lower = narration.lowercase()
        val method = method(lower)
        val reference = Regex("""(?<!\d)\d{12}(?!\d)""").find(narration)?.value
        val id = vpa.find(narration)?.value
        val name = payeeName(narration)
        val counterparty = name ?: id

        if (direction == Direction.CREDIT) {
            val kind = when {
                Regex("""refund|reversal|reversed|\brev\b|chargeback""").containsMatchIn(lower) -> DetectionKind.REFUND to SURE
                Regex("""\bsal(ary)?\b""").containsMatchIn(lower) -> DetectionKind.SALARY to SURE
                Regex("""\binterest\b|\bint\.?\s?pd\b|\bint\.?\s?cr\b|\bdividend\b|\bcashback\b""").containsMatchIn(lower) -> DetectionKind.INCOME to SURE
                else -> DetectionKind.TRANSFER_IN to AMBIGUOUS
            }
            return Reading(kind.first, kind.second, counterparty, reference, method)
        }
        val (kind, confidence) = when {
            method == PaymentMethod.ATM -> DetectionKind.ATM_WITHDRAWAL to SURE
            Regex("""credit card|card payment|cc payment|\bcc\s?pay|billpay.*card|cred club""").containsMatchIn(lower) -> DetectionKind.CARD_BILL_PAYMENT to AMBIGUOUS
            Regex("""\bpos\b|\becom\b|purchase|\bvps\b|\bvis\b""").containsMatchIn(lower) -> DetectionKind.PURCHASE to SURE
            counterparty != null && isKnownBrand(counterparty) -> DetectionKind.PURCHASE to SURE
            id != null && (merchantId(id) || lower.contains("p2m")) -> DetectionKind.PURCHASE to SURE
            id != null && phoneId(id) -> DetectionKind.TRANSFER_OUT to AMBIGUOUS
            else -> DetectionKind.TRANSFER_OUT to AMBIGUOUS
        }
        return Reading(kind, confidence, counterparty, reference, method)
    }

    /** The first word group that isn't a payment rail, bank code, reference or UPI ID. */
    private fun payeeName(narration: String): String? {
        val parts = narration.split('/', '-', '*', ':').map { it.trim() }
        return parts.firstOrNull { part ->
            part.length >= 3 &&
                part.any(Char::isLetter) &&
                part.count(Char::isDigit) < 3 &&
                '@' !in part &&
                !ifsc.matches(part.uppercase()) &&
                part.lowercase().split(' ').filter { it.isNotBlank() }.any { it !in railWords }
        }?.let { part ->
            part.split(' ').filter { it.isNotBlank() && it.lowercase() !in railWords }.joinToString(" ").ifBlank { null }
        }
    }

    private fun method(lower: String): PaymentMethod? = when {
        Regex("""\batm\b|\bnwd\b|cash wdl|cash withdrawal|\bawb\b""").containsMatchIn(lower) -> PaymentMethod.ATM
        Regex("""\bupi\b""").containsMatchIn(lower) -> PaymentMethod.UPI
        Regex("""\bimps\b|\bmmt\b""").containsMatchIn(lower) -> PaymentMethod.IMPS
        Regex("""\bneft\b""").containsMatchIn(lower) -> PaymentMethod.NEFT
        Regex("""\brtgs\b""").containsMatchIn(lower) -> PaymentMethod.RTGS
        Regex("""\bnach\b|\bach\b|\bsi\b|mandate|autopay""").containsMatchIn(lower) -> PaymentMethod.AUTO_DEBIT
        Regex("""\bpos\b|\bvps\b|\bvis\b|\becom\b""").containsMatchIn(lower) -> PaymentMethod.DEBIT_CARD
        Regex("""\bchq\b|cheque|\bclg\b""").containsMatchIn(lower) -> PaymentMethod.CHEQUE
        else -> null
    }

    private fun isKnownBrand(text: String) = DefaultMerchants.match(MerchantNormalizer.key(text)) != null

    private fun merchantId(id: String): Boolean {
        val local = id.lowercase().substringBefore('@')
        return listOf("paytmqr", "bharatpe", "razorpay", "rzp", "payu", "cashfree", "merchant", "billdesk", "pinelabs").any { it in local } ||
            (local.startsWith("q") && local.drop(1).all(Char::isDigit) && local.length >= 8)
    }

    private fun phoneId(id: String) = id.substringBefore('@').let { it.length == 10 && it.all(Char::isDigit) }
}
