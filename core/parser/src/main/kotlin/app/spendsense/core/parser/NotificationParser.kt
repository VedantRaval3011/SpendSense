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

/**
 * Reads payment confirmations from an allowlist of UPI apps. Notifications rarely say which bank
 * account was used, so these detections usually go to review or merge with the bank's SMS.
 */
class NotificationParser {

    fun parse(message: NotificationMessage): ParseResult {
        val app = APPS[message.packageName] ?: return ParseResult.Ignored(IgnoreReason.NOT_FROM_A_KNOWN_SOURCE)
        val text = listOfNotNull(message.title, message.text).joinToString(" · ").replace(Regex("""\s+"""), " ").trim()
        Filters.reasonToIgnore(text)?.let { return ParseResult.Ignored(it) }
        val amount = AmountExtractor.find(text) ?: return ParseResult.Ignored(IgnoreReason.NO_AMOUNT)

        val paid = paidTo.find(text)?.takeUnless { SelfWords.isSelf(it.groupValues[1]) }
        val received = receivedFrom.find(text)
        val (side, name) = when {
            // "Ravi paid ₹1 to you": the user was paid. Checked first: it also looks like "paid … to".
            ToYou.matches(text) -> Side.CREDIT to (ToYou.payer(text) ?: titleAsPayer(message))
            paid != null && (received == null || paid.range.first < received.range.first) -> Side.DEBIT to paid.groupValues[1]
            received != null -> Side.CREDIT to received.groupValues[1]
            else -> (DirectionDetector.detect(text) ?: return ParseResult.Ignored(IgnoreReason.NO_DIRECTION)) to null
        }
        val counterparty = name?.trim()?.trimEnd('.', ',', '!')?.takeIf { it.isNotBlank() }
        val (kind, confidence) = when {
            side == Side.CREDIT && text.contains("refund", ignoreCase = true) -> DetectionKind.REFUND to 90
            side == Side.CREDIT -> DetectionKind.TRANSFER_IN to 80
            counterparty != null && (DefaultMerchants.match(MerchantNormalizer.key(counterparty)) != null ||
                CounterpartyExtractor.isMerchantVpa(counterparty)) -> DetectionKind.PURCHASE to 85
            else -> DetectionKind.TRANSFER_OUT to 80
        }
        return ParseResult.Parsed(
            Detection(
                source = SourceType.NOTIFICATION,
                fingerprint = Privacy.fingerprint("notification", message.packageName, text + "|" + message.postedAt.epochSecond / 60),
                occurredAt = message.postedAt,
                amount = Money(amount.minorUnits),
                direction = if (side == Side.DEBIT) Direction.DEBIT else Direction.CREDIT,
                kind = kind,
                confidence = Confidence(confidence),
                origin = app,
                accountSuffix = AccountExtractor.findAll(text).firstOrNull()?.suffix,
                counterparty = counterparty,
                referenceNumber = ReferenceExtractor.find(text),
                paymentMethod = PaymentMethod.UPI,
                parserVersion = SmsParser.VERSION,
                maskedExcerpt = Privacy.maskedExcerpt(text, amount.text),
            ),
        )
    }

    /**
     * PhonePe style: the title is the payer ("Ravi Kumar") and the text is just "sent ₹1 to you."
     * Used only when the text starts with the verb and the title looks like a name.
     */
    private fun titleAsPayer(message: NotificationMessage): String? {
        val title = message.title?.trim()?.trimEnd('.', '!', ':') ?: return null
        val text = message.text?.trim().orEmpty()
        if (!Regex("""(?i)^(?:has\s+)?(?:sent|paid|transferred|gave)\b""").containsMatchIn(text)) return null
        val looksLikeName = title.length in 2..40 && title.any(Char::isLetter) && title.none { it.isDigit() || it == '₹' } &&
            !Regex("""(?i)\b(payment|received|money|credited|successful|transaction|alert|upi|you)\b""").containsMatchIn(title)
        return title.takeIf { looksLikeName }
    }

    companion object {
        /** Package name → app name. Nothing outside this list is ever read. */
        val APPS: Map<String, String> = mapOf(
            "com.google.android.apps.nbu.paisa.user" to "Google Pay",
            "com.phonepe.app" to "PhonePe",
            "net.one97.paytm" to "Paytm",
            "in.org.npci.upiapp" to "BHIM",
            "in.amazon.mShop.android.shopping" to "Amazon Pay",
            "com.dreamplug.androidapp" to "CRED",
            "com.mobikwik_new" to "MobiKwik",
        )

        private val paidTo = Regex("""(?i)\b(?:paid|sent|payment of [^ ]+ (?:made )?)\s*(?:(?:rs\.?|inr|₹)\s*[\d,.]+\s*)?(?:successfully\s+)?to\s+([^·\n]{2,40}?)(?=\s+(?:on|via|using|from|for)\b|[.!·]|$)""")
        private val receivedFrom = Regex("""(?i)\breceived\s*(?:(?:rs\.?|inr|₹)\s*[\d,.]+\s*)?from\s+([^·\n]{2,40}?)(?=\s+(?:on|via|in|to)\b|[.!·]|$)""")
    }
}
