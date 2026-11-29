package app.spendsense.core.domain.automation

import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.AccountType
import app.spendsense.core.domain.model.Confidence
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.Money
import app.spendsense.core.domain.model.SourceType
import app.spendsense.core.domain.model.Transaction
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.model.TransactionType
import java.time.Instant

object AutomationFixtures {
    val bank = Account(1, "HDFC Savings", AccountType.SAVINGS, institution = "HDFC Bank", lastFourDigits = "1234")
    val card = Account(2, "ICICI Card", AccountType.CREDIT_CARD, institution = "ICICI Bank", lastFourDigits = "9876")
    val cash = Account(3, "Cash", AccountType.CASH)
    val sbi = Account(4, "SBI Savings", AccountType.SAVINGS, institution = "SBI", lastFourDigits = "5555")
    val loan = Account(5, "Home loan", AccountType.LOAN, lastFourDigits = "7777")
    val accounts = listOf(bank, card, cash, sbi, loan)

    val T0: Instant = Instant.parse("2026-11-20T06:00:00Z") // 11:30 IST

    fun detection(
        kind: DetectionKind,
        rupees: Long = 250,
        source: SourceType = SourceType.SMS,
        at: Instant = T0,
        last4: String? = "1234",
        counterparty: String? = null,
        counterLast4: String? = null,
        ref: String? = null,
        confidence: Int = 95,
        dateOnly: Boolean = false,
        direction: Direction = kind.direction ?: Direction.DEBIT,
        fingerprint: String = "fp-${kind}-$rupees-$at-$source",
    ) = Detection(
        source = source,
        fingerprint = fingerprint,
        occurredAt = at,
        amount = Money(rupees * 100),
        direction = direction,
        kind = kind,
        confidence = Confidence(confidence),
        accountSuffix = last4,
        counterparty = counterparty,
        counterpartySuffix = counterLast4,
        referenceNumber = ref,
        dateOnly = dateOnly,
    )

    fun existing(
        id: Long,
        type: TransactionType,
        rupees: Long = 250,
        account: Account? = bank,
        at: Instant = T0,
        direction: Direction = type.allowedDirections.first(),
        merchant: String? = null,
        ref: String? = null,
        counter: Account? = null,
        status: TransactionStatus = TransactionStatus.CONFIRMED,
        userEdited: Boolean = false,
    ) = Transaction(
        id = id, type = type, direction = direction, amount = Money(rupees * 100), occurredAt = at,
        accountId = account?.id, counterAccountId = counter?.id, merchantName = merchant, referenceNumber = ref,
        status = status, isUserEdited = userEdited,
    )
}
