package app.spendsense.core.parser

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** The transaction amount, ignoring balances, limits and amounts due. */
internal object AmountExtractor {
    private val withCurrency = Regex("""(?i)(?:rs\.?|inr|₹)\s*([\d,]+(?:\.\d{1,2})?)""")
    private val withoutCurrency = Regex("""(?i)\b(?:debited|credited)\s+(?:by|with|for)\s+([\d,]+(?:\.\d{1,2})?)""")
    private val notTheAmount = Regex("""(?i)(bal|balance|avl|available|limit|outstanding|due|min\.?\s*amt)[^a-z]{0,6}$""")

    data class Found(val text: String, val minorUnits: Long)

    fun find(body: String): Found? {
        val candidates = withCurrency.findAll(body).filter { m ->
            val before = body.substring(maxOf(0, m.range.first - 18), m.range.first)
            !notTheAmount.containsMatchIn(before)
        }.toList()
        val match = candidates.firstOrNull() ?: withoutCurrency.find(body) ?: return null
        val minor = app.spendsense.core.domain.model.Money.parseMajor(match.groupValues[1])?.minorUnits ?: return null
        if (minor <= 0) return null
        return Found(match.value, minor)
    }
}

internal enum class Side { DEBIT, CREDIT }

/**
 * Phrases where the user is the one being paid: "Ravi paid ₹1 to you", "Ravi sent you Rs 1",
 * "₹1 transferred to you". Checked before the debit words, which they contain.
 */
internal object ToYou {
    private const val AMOUNT = """(?:(?:rs\.?|inr|₹)\s*[\d,]+(?:\.\d{1,2})?\s*)?"""
    val pattern = Regex("""(?i)\b(?:paid|sent|transferred|credited|gave|has\s+sent|has\s+paid)\s+$AMOUNT(?:successfully\s+)?(?:to\s+)?(?:you|u)\b(?!r)""")

    /** "Ravi Kumar paid you ₹1" → "Ravi Kumar"; null when no name comes before the verb. */
    private val payerBefore = Regex("""(?i)^\s*(?:[^:]{0,20}:\s*)?([A-Za-z][A-Za-z .&'\-]{1,40}?)\s+(?:has\s+)?(?:paid|sent|transferred|gave)\b""")
    private val payerFrom = Regex("""(?i)\b(?:from|by)\s+(?!your\b|a/?c\b|acc)([A-Za-z][A-Za-z0-9 .&'@\-]{1,40}?)(?=\s+(?:on|via|in|to|ref|upi)\b|[.,!·]|$)""")

    fun matches(text: String) = pattern.containsMatchIn(text)

    /** Title and text arrive joined with "·"; each part is checked on its own. */
    fun payer(text: String): String? {
        val parts = text.split('·', '\n').map { it.trim() }.filter { it.isNotEmpty() }
        val found = parts.firstNotNullOfOrNull { payerFrom.find(it)?.groupValues?.get(1) }
            ?: parts.firstNotNullOfOrNull { payerBefore.find(it)?.groupValues?.get(1) }
        return found?.trim()?.takeUnless { SelfWords.isSelf(it) || it.lowercase().startsWith("you ") }
    }
}

/** Words that mean the user themself, never a merchant or another person. */
internal object SelfWords {
    private val words = setOf("you", "u", "your", "yourself", "self", "me", "myself", "own account", "your account")
    fun isSelf(text: String) = text.trim().lowercase().trimEnd('.', '!', ',') in words
}

/** Which way money moved for the user's account: the first debit or credit word wins. */
internal object DirectionDetector {
    private val debit = Regex("""(?i)\b(debited|dr\b\.?|spent|paid|sent|withdrawn|withdrawal|purchase[ds]?|debit of|deducted)""")
    private val credit = Regex("""(?i)\b(credited|cr\b\.?|received|deposited|refund(ed)?|reversed|reversal)""")

    fun detect(body: String): Side? {
        if (ToYou.matches(body)) return Side.CREDIT
        val d = debit.find(body)?.range?.first
        val c = credit.find(body)?.range?.first
        return when {
            d == null && c == null -> null
            c == null -> Side.DEBIT
            d == null -> Side.CREDIT
            d < c -> Side.DEBIT
            else -> Side.CREDIT
        }
    }
}

/** Account and card endings in the order they appear. */
internal object AccountExtractor {
    private val account = Regex("""(?i)\b(?:a/?c|acc(?:ount)?|acct)\.?(?:\s*no\.?)?\s*[:\-]?\s*(?:ending\s*(?:with\s*)?|[x*.•]+\s*)(\d{3,4})\b""")
    private val card = Regex("""(?i)\bcard\s*(?:no\.?\s*)?(?:ending\s*(?:with\s*)?|[x*.•]+\s*)(\d{3,4})\b""")
    private val bullets = Regex("""[x*•]{2,}\s?(\d{4})\b""", RegexOption.IGNORE_CASE)

    data class Found(val suffix: String, val isCard: Boolean, val position: Int)

    fun findAll(body: String): List<Found> {
        val found = account.findAll(body).map { Found(it.groupValues[1], false, it.range.first) } +
            card.findAll(body).map { Found(it.groupValues[1], true, it.range.first) }
        val list = found.sortedBy { it.position }.distinctBy { it.suffix }.toList()
        if (list.isNotEmpty()) return list
        return bullets.findAll(body).map { Found(it.groupValues[1], false, it.range.first) }.distinctBy { it.suffix }.toList()
    }
}

/** Who was paid or who paid, and in what style the message names them. */
internal object CounterpartyExtractor {
    enum class Style { MERCHANT, PAYEE, VPA, PAYER }

    data class Found(val text: String, val style: Style)

    private const val END = """(?=\s+(?:on|via|using|ref|refno|upi|txn|avl|bal|for|from|at)\b|[.,;(]\s|[.,;(]?$)"""
    private val vpa = Regex("""[A-Za-z0-9.\-_]{2,}@[A-Za-z][A-Za-z0-9]{1,}""")

    private val patterns: List<Pair<Regex, Style>> = listOf(
        Regex("""(?i)\b(?:cr\.?|credited)\s+to\s+(?!your\b|a/?c\b|acc)(?:vpa\s+)?(${vpa.pattern})""") to Style.VPA,
        Regex("""(?i)\bto\s+(?:vpa\s+)?(${vpa.pattern})""") to Style.VPA,
        Regex("""(?i)\b(?:from|by)\s+(?:vpa\s+)?(${vpa.pattern})""") to Style.PAYER,
        Regex("""(?i)\binfo[:\s]+(?:upi/(?:p2[am]|[a-z]+)/\d+/)?([A-Za-z0-9 .&*'_\-]{2,40}?)$END""") to Style.MERCHANT,
        Regex("""(?i)\bat\s+([A-Za-z0-9*&'._\- ]{2,40}?)$END""") to Style.MERCHANT,
        Regex("""(?i)\bon\s+\d{1,2}[-/ ][A-Za-z]{3}[-/ ]\d{2,4}\s*\.?\s+(?:at\s+)?([A-Za-z0-9*&'._\- ]{2,40}?)\.(?:\s|$)""") to Style.MERCHANT,
        Regex("""(?i)\b(?:trf|transfer(?:red)?)\s+to\s+([A-Za-z][A-Za-z .&'\-]{1,40}?)$END""") to Style.PAYEE,
        Regex("""(?i)\bto\s+(?!your\b|a/?c\b|acc)([A-Z][A-Za-z .&'\-]{1,40}?)$END""") to Style.PAYEE,
        Regex("""(?i)\b(?:by|from)\s+(?!your\b|a/?c\b|acc|vpa\b)([A-Za-z][A-Za-z0-9 .&'\-]{1,40}?)$END""") to Style.PAYER,
    )

    fun find(body: String): Found? {
        for ((regex, style) in patterns) {
            val text = regex.find(body)?.groupValues?.get(1)?.trim()?.trimEnd('.', ',', '-')
            if (!text.isNullOrBlank() && !isNoise(text)) return Found(text, style)
        }
        return null
    }

    private fun isNoise(text: String): Boolean {
        val lower = text.lowercase()
        return SelfWords.isSelf(text) || lower.startsWith("your ") || lower.matches(Regex("""(a/?c|acc|account|card|upi|neft|imps|rtgs|bank|rs|inr)\b.*""")) ||
            lower.all { it.isDigit() || it == ' ' }
    }

    /** UPI IDs used by shops and payment QR codes, as opposed to people's. */
    fun isMerchantVpa(id: String): Boolean {
        val lower = id.lowercase()
        val local = lower.substringBefore('@')
        val handle = lower.substringAfter('@', "")
        return listOf("paytmqr", "bharatpe", "razorpay", "rzp", "payu", "cashfree", "merchant", "billdesk", "pinelabs", "qr").any { it in local } ||
            handle in setOf("okbizaxis", "okbizicici", "hdfcbankjd", "yespay") ||
            (local.startsWith("q") && local.drop(1).all(Char::isDigit) && local.length >= 8) // PhonePe merchant QR "Q123456789@ybl"
    }

    /** A 10-digit mobile number as the UPI ID's local part: almost always a person. */
    fun isPhoneVpa(id: String): Boolean = id.substringBefore('@').filter(Char::isDigit).length == 10 && id.substringBefore('@').all { it.isDigit() }
}

/** Bank/UPI reference numbers (only when labelled, so helpline numbers are never mistaken for one). */
internal object ReferenceExtractor {
    private val pattern = Regex("""(?i)\b(?:upi\s*ref(?:erence)?(?:\s*no)?|ref(?:erence)?(?:\s*(?:no|number|id))?|refno|utr(?:\s*no)?|rrn|txn\s*(?:id|no))\s*[:.#\-]?\s*([A-Za-z0-9]{6,})""")
    fun find(body: String): String? = pattern.find(body)?.groupValues?.get(1)
}

/**
 * When the transaction happened. A time written in the message is used as is; a date alone
 * uses the SMS arrival time if it is the same day, otherwise midday of that date (date only).
 */
internal object DateExtractor {
    data class Found(val instant: Instant, val dateOnly: Boolean)

    private val isoDateTime = Regex("""(\d{4})[:\-/](\d{2})[:\-/](\d{2})[ T]+(\d{1,2}):(\d{2})(?::(\d{2}))?""")
    private val dayMonthName = Regex("""\b(\d{1,2})[-/ ]?([A-Za-z]{3})[-/ ,']*(\d{2,4})\b(?:[, ]+(?:at\s+)?(\d{1,2}):(\d{2})(?::(\d{2}))?)?""")
    private val dayMonthNumber = Regex("""\b(\d{1,2})[-/.](\d{1,2})[-/.](\d{2,4})\b(?:[, ]+(?:at\s+)?(\d{1,2}):(\d{2})(?::(\d{2}))?)?""")

    fun find(body: String, receivedAt: Instant, zone: ZoneId): Found {
        val received = receivedAt.atZone(zone)
        parse(body)?.let { (date, time) ->
            val sane = !date.isAfter(received.toLocalDate().plusDays(1)) && !date.isBefore(received.toLocalDate().minusDays(400))
            if (sane) {
                return when {
                    time != null -> Found(LocalDateTime.of(date, time).atZone(zone).toInstant(), false)
                    date == received.toLocalDate() -> Found(receivedAt, false)
                    else -> Found(date.atTime(12, 0).atZone(zone).toInstant(), true)
                }
            }
        }
        return Found(receivedAt, false)
    }

    private fun parse(body: String): Pair<LocalDate, LocalTime?>? {
        isoDateTime.find(body)?.let { m ->
            val (y, mo, d, h, mi) = m.destructured
            val s = m.groupValues[6].ifEmpty { "0" }
            return runCatching { LocalDate.of(y.toInt(), mo.toInt(), d.toInt()) to LocalTime.of(h.toInt(), mi.toInt(), s.toInt()) }.getOrNull()
        }
        dayMonthName.findAll(body).forEach { m ->
            val month = monthNumber(m.groupValues[2]) ?: return@forEach
            val date = runCatching { LocalDate.of(year(m.groupValues[3]), month, m.groupValues[1].toInt()) }.getOrNull() ?: return@forEach
            return date to time(m.groupValues[4], m.groupValues[5], m.groupValues[6])
        }
        dayMonthNumber.find(body)?.let { m ->
            val date = runCatching { LocalDate.of(year(m.groupValues[3]), m.groupValues[2].toInt(), m.groupValues[1].toInt()) }.getOrNull() ?: return null
            return date to time(m.groupValues[4], m.groupValues[5], m.groupValues[6])
        }
        return null
    }

    private fun year(text: String): Int = text.toInt().let { if (it < 100) 2000 + it else it }

    private fun time(h: String, m: String, s: String): LocalTime? =
        if (h.isEmpty()) null else runCatching { LocalTime.of(h.toInt(), m.toInt(), s.ifEmpty { "0" }.toInt()) }.getOrNull()

    private val months = (1..12).associateBy { java.time.Month.of(it).getDisplayName(TextStyle.SHORT, Locale.ENGLISH).lowercase() }
    private fun monthNumber(name: String): Int? = months[name.lowercase().take(3)]
}
