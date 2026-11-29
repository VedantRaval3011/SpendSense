package app.spendsense.core.domain

import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.AccountType
import app.spendsense.core.domain.model.Direction
import app.spendsense.core.domain.model.Money
import app.spendsense.core.domain.model.Transaction
import app.spendsense.core.domain.model.TransactionSplit
import app.spendsense.core.domain.model.TransactionStatus
import app.spendsense.core.domain.model.TransactionType
import java.time.Instant

/** Shared test data. Amounts are in rupees for readability and converted to paise. */
object Fixtures {
    val savings = Account(id = 1, name = "HDFC Savings", type = AccountType.SAVINGS, openingBalanceMinor = rupees(50_000))
    val cash = Account(id = 2, name = "Cash", type = AccountType.CASH)
    val card = Account(id = 3, name = "ICICI Card", type = AccountType.CREDIT_CARD)
    val loan = Account(id = 4, name = "Car loan", type = AccountType.LOAN, openingBalanceMinor = -rupees(200_000))

    const val FOOD = 10L
    const val GROCERIES = 11L
    const val HOUSEHOLD = 12L
    const val SALARY = 20L

    fun rupees(amount: Long): Long = amount * 100

    private var nextId = 1000L

    fun txn(
        type: TransactionType,
        rupees: Long,
        account: Account? = savings,
        direction: Direction = type.allowedDirections.first(),
        counter: Account? = null,
        categoryId: Long? = null,
        status: TransactionStatus = TransactionStatus.CONFIRMED,
        linkedTo: Long? = null,
        splits: List<TransactionSplit> = emptyList(),
        id: Long = nextId++,
    ) = Transaction(
        id = id,
        type = type,
        direction = direction,
        amount = Money(rupees(rupees)),
        occurredAt = Instant.parse("2026-11-15T10:00:00Z"),
        accountId = account?.id,
        counterAccountId = counter?.id,
        categoryId = categoryId,
        status = status,
        linkedTransactionId = linkedTo,
        splits = splits,
    )

    fun split(rupees: Long, categoryId: Long) = TransactionSplit(amount = Money(rupees(rupees)), categoryId = categoryId)
}
