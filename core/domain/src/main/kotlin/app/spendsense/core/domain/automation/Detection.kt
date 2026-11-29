package app.spendsense.core.domain.automation

import app.spendsense.core.domain.model.Confidence
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.Money
import app.spendsense.core.domain.model.PaymentMethod
import app.spendsense.core.domain.model.SourceType
import java.time.Instant

/** What a parser believes the message describes, before it is matched to the user's accounts. */
enum class DetectionKind(val direction: Direction?) {
    PURCHASE(Direction.DEBIT),
    TRANSFER_OUT(Direction.DEBIT),
    TRANSFER_IN(Direction.CREDIT),
    INCOME(Direction.CREDIT),
    SALARY(Direction.CREDIT),
    REFUND(Direction.CREDIT),
    ATM_WITHDRAWAL(Direction.DEBIT),
    /** A debit from a bank account that pays a credit card bill. */
    CARD_BILL_PAYMENT(Direction.DEBIT),
    /** A credit on a credit card account ("payment received"). */
    CARD_PAYMENT_RECEIVED(Direction.CREDIT),
    UNKNOWN(null),
}

/**
 * One parsed sighting from any automatic source (SMS, notification, statement row). The original
 * text is not kept: only [fingerprint] (a one-way hash) and, for review, a [maskedExcerpt].
 */
data class Detection(
    val source: SourceType,
    val fingerprint: String,
    val occurredAt: Instant,
    val amount: Money,
    val direction: Direction,
    val kind: DetectionKind,
    val confidence: Confidence,
    val origin: String? = null,
    /** Statement rows often have a date but no time; matching then works by day. */
    val dateOnly: Boolean = false,
    /** Last four digits of the user's own account or card that the message is about. */
    val accountLast4: String? = null,
    val institution: String? = null,
    /** Merchant, payee or payer as written in the message. */
    val counterparty: String? = null,
    /** Last four digits of a second account mentioned (the card being paid, the account credited…). */
    val counterpartyLast4: String? = null,
    val referenceNumber: String? = null,
    val paymentMethod: PaymentMethod? = null,
    /** Statement narration or other free text useful for keyword categorisation. */
    val description: String? = null,
    val parserVersion: Int? = null,
    val maskedExcerpt: String? = null,
    val importId: Long? = null,
) {
    init {
        require(amount.minorUnits > 0) { "A detection needs a positive amount" }
        require(kind.direction == null || kind.direction == direction) { "$kind must be a ${kind.direction}" }
        require(accountLast4 == null || accountLast4.matches(Regex("""\d{4}"""))) { "Only last four digits" }
        require(counterpartyLast4 == null || counterpartyLast4.matches(Regex("""\d{4}"""))) { "Only last four digits" }
    }
}
