package app.spendsense.core.parser

import app.spendsense.core.domain.automation.DefaultMerchants
import app.spendsense.core.domain.automation.Detection
import app.spendsense.core.domain.automation.DetectionKind
import app.spendsense.core.domain.automation.MerchantNormalizer
import app.spendsense.core.domain.model.Confidence
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.Money
import app.spendsense.core.domain.model.PaymentMethod
import app.spendsense.core.domain.model.SourceType
import java.time.ZoneId

/**
 * Reads transaction alerts from Indian banks. Rules, not a model: every decision is visible in
 * the code and covered by a sample message in the tests. Anything it is unsure about gets a
 * lower confidence, which sends it to the review queue instead of being confirmed.
 */
class SmsParser(private val zone: ZoneId = ZoneId.systemDefault()) {

    fun parse(message: SmsMessage): ParseResult {
        val body = message.body.replace(Regex("""\s+"""), " ").trim()
        if (BankDirectory.looksLikePhoneNumber(message.sender)) return ignored(IgnoreReason.NOT_FROM_A_KNOWN_SOURCE)
        Filters.reasonToIgnore(body)?.let { return ignored(it) }

        val institution = BankDirectory.institutionFor(message.sender, body)
        val amount = AmountExtractor.find(body) ?: return ignored(IgnoreReason.NO_AMOUNT)
        val side = DirectionDetector.detect(body) ?: return ignored(IgnoreReason.NO_DIRECTION)
        if (institution == null && !looksTransactional(body)) return ignored(IgnoreReason.NOT_FROM_A_KNOWN_SOURCE)

        val accounts = AccountExtractor.findAll(body)
        val own = accounts.firstOrNull()
        val other = accounts.drop(1).firstOrNull()
        val counterparty = if (ToYou.matches(body)) {
            ToYou.payer(body)?.let { CounterpartyExtractor.Found(it, CounterpartyExtractor.Style.PAYER) }
        } else {
            CounterpartyExtractor.find(body)
        }
        val method = paymentMethod(body, own?.isCard == true)
        val (kind, kindConfidence) = Kinds.classify(body, side, counterparty, method, own?.isCard == true)
        val date = DateExtractor.find(body, message.receivedAt, zone)

        var confidence = 95
        if (own == null) confidence -= 20
        if (institution == null) confidence -= 10
        confidence = minOf(confidence, kindConfidence)

        return ParseResult.Parsed(
            Detection(
                source = SourceType.SMS,
                fingerprint = Privacy.fingerprint("sms", BankDirectory.header(message.sender), body),
                occurredAt = date.instant,
                dateOnly = date.dateOnly,
                amount = Money(amount.minorUnits),
                direction = if (side == Side.DEBIT) Direction.DEBIT else Direction.CREDIT,
                kind = kind,
                confidence = Confidence(confidence.coerceIn(0, 100)),
                origin = BankDirectory.header(message.sender),
                accountSuffix = own?.suffix,
                institution = institution,
                counterparty = counterparty?.text,
                counterpartySuffix = other?.suffix,
                referenceNumber = ReferenceExtractor.find(body),
                paymentMethod = method,
                parserVersion = VERSION,
                maskedExcerpt = Privacy.maskedExcerpt(body, amount.text),
            ),
        )
    }

    private fun looksTransactional(body: String) =
        Regex("""(?i)\b(a/?c|acct|account|card)\b""").containsMatchIn(body) && Regex("""(?i)\b(debited|credited|dr|cr|spent|withdrawn)\b""").containsMatchIn(body)

    private fun paymentMethod(body: String, isCard: Boolean): PaymentMethod? {
        val lower = body.lowercase()
        return when {
            Regex("""\batm\b""").containsMatchIn(lower) || "cash withdrawal" in lower -> PaymentMethod.ATM
            Regex("""\bupi\b|@[a-z]{2,}""").containsMatchIn(lower) -> PaymentMethod.UPI
            Regex("""\bimps\b""").containsMatchIn(lower) -> PaymentMethod.IMPS
            Regex("""\bneft\b""").containsMatchIn(lower) -> PaymentMethod.NEFT
            Regex("""\brtgs\b""").containsMatchIn(lower) -> PaymentMethod.RTGS
            Regex("""\b(nach|ach|e-?mandate|autopay|auto debit|si\b)""").containsMatchIn(lower) -> PaymentMethod.AUTO_DEBIT
            "credit card" in lower -> PaymentMethod.CREDIT_CARD
            "debit card" in lower -> PaymentMethod.DEBIT_CARD
            isCard -> PaymentMethod.CREDIT_CARD.takeIf { "credit" in lower } ?: PaymentMethod.DEBIT_CARD
            "net banking" in lower || "netbanking" in lower -> PaymentMethod.NET_BANKING
            else -> null
        }
    }

    private fun ignored(reason: IgnoreReason) = ParseResult.Ignored(reason)

    companion object {
        /** Bump when the rules change, so detections can be traced to the parser that made them. */
        const val VERSION = 1
    }
}

/** Messages that mention money but are not a completed transaction. */
internal object Filters {
    private val rules: List<Pair<Regex, IgnoreReason>> = listOf(
        Regex("""(?i)\b(otp|one[- ]time password|verification code|security code|do not share)\b""") to IgnoreReason.ONE_TIME_PASSWORD,
        Regex("""(?i)\b(declined|failed|unsuccessful|could not be processed|insufficient (funds|balance)|not been processed)\b""") to IgnoreReason.DECLINED_OR_FAILED,
        Regex("""(?i)\b(has requested|requested money|collect request|payment request|requesting rs)\b""") to IgnoreReason.PAYMENT_REQUEST,
        Regex("""(?i)\b(is due|due date|due on|due by|will be debited|scheduled|statement (for|is)|min(imum)? amount due|total amount due|bill generated|e-?mandate (registered|created)|mandate (is )?(registered|created|set up))\b""") to IgnoreReason.REMINDER_OR_STATEMENT,
        Regex("""(?i)\b(pre-?approved|offer|apply now|congratulations|eligible for|win |cashback up to|click here|t&c|loan of up to|limit enhance)""") to IgnoreReason.PROMOTION,
    )

    private val footer = Regex("""(?i)\b(?:if )?not (?:you|u|done by you)\b""")

    fun reasonToIgnore(body: String): IgnoreReason? {
        // A real alert that happens to say "Not you? ... do not share OTP" is still a transaction.
        val core = body.split(footer, limit = 2).first()
        return rules.firstOrNull { (regex, _) -> regex.containsMatchIn(core) }?.second
    }
}

/** What kind of transaction the message describes, and how sure that is. */
internal object Kinds {
    private const val AMBIGUOUS = 80

    fun classify(
        body: String,
        side: Side,
        counterparty: CounterpartyExtractor.Found?,
        method: PaymentMethod?,
        isCard: Boolean,
    ): Pair<DetectionKind, Int> {
        val lower = body.lowercase()
        return if (side == Side.DEBIT) debit(lower, counterparty, method, isCard) else credit(lower, isCard)
    }

    private fun debit(lower: String, cp: CounterpartyExtractor.Found?, method: PaymentMethod?, isCard: Boolean): Pair<DetectionKind, Int> {
        if (method == PaymentMethod.ATM) return DetectionKind.ATM_WITHDRAWAL to 100
        if (Regex("""credit card (bill|payment|dues)|card ?(bill|dues) payment|towards (your )?credit card|cc payment""").containsMatchIn(lower)) {
            return DetectionKind.CARD_BILL_PAYMENT to 90
        }
        if (isCard || "spent" in lower || Regex("""\bpos\b|purchase""").containsMatchIn(lower)) return DetectionKind.PURCHASE to 100
        if (cp == null) return DetectionKind.TRANSFER_OUT to AMBIGUOUS
        if (Regex("""[a-z0-9]{2,4}\*""").containsMatchIn(cp.text.lowercase())) return DetectionKind.PURCHASE to 100
        return when (cp.style) {
            CounterpartyExtractor.Style.MERCHANT -> DetectionKind.PURCHASE to 95
            CounterpartyExtractor.Style.VPA -> when {
                CounterpartyExtractor.isMerchantVpa(cp.text) || isKnownBrand(cp.text) -> DetectionKind.PURCHASE to 95
                CounterpartyExtractor.isPhoneVpa(cp.text) -> DetectionKind.TRANSFER_OUT to 90
                // "73153252@axl": could be a shop or a person, so the user decides.
                else -> DetectionKind.TRANSFER_OUT to AMBIGUOUS
            }
            CounterpartyExtractor.Style.PAYEE, CounterpartyExtractor.Style.PAYER ->
                if (isKnownBrand(cp.text)) DetectionKind.PURCHASE to 95 else DetectionKind.TRANSFER_OUT to 90
        }
    }

    private fun credit(lower: String, isCard: Boolean): Pair<DetectionKind, Int> = when {
        Regex("""refund|reversal|reversed|chargeback""").containsMatchIn(lower) -> DetectionKind.REFUND to 95
        (isCard || "credit card" in lower) && Regex("""payment (of .{0,20})?(has been )?received|payment received|thank you for (your )?payment""").containsMatchIn(lower) ->
            DetectionKind.CARD_PAYMENT_RECEIVED to 95
        Regex("""\bsal(ary)?\b""").containsMatchIn(lower) -> DetectionKind.SALARY to 90
        Regex("""\binterest\b|\bint\.? ?pd\b|\bdividend\b|\bcashback\b""").containsMatchIn(lower) -> DetectionKind.INCOME to 90
        else -> DetectionKind.TRANSFER_IN to AMBIGUOUS
    }

    private fun isKnownBrand(text: String) = DefaultMerchants.match(MerchantNormalizer.key(text)) != null
}
