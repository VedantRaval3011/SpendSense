package app.spendsense.feature.accounts

import app.spendsense.core.domain.model.Account
import app.spendsense.core.domain.model.AccountType
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AccountFormTest {

    @Test
    fun validatesNameDigitsAndAmount() {
        assertEquals(listOf(AccountFormError.NAME_REQUIRED), AccountForm(name = "  ").validate())
        assertEquals(listOf(AccountFormError.LAST_FOUR_INVALID), AccountForm(name = "HDFC", lastFour = "12a4").validate())
        assertEquals(listOf(AccountFormError.OPENING_BALANCE_INVALID), AccountForm(name = "HDFC", openingAmountText = "1.234").validate())
        assertEquals(listOf(AccountFormError.NAME_TOO_LONG), AccountForm(name = "x".repeat(41)).validate())
        assertEquals(emptyList(), AccountForm(name = "HDFC", lastFour = "1234", openingAmountText = "50,000").validate())
    }

    @Test
    fun cardDebtIsEnteredPositiveAndStoredNegative() {
        val card = AccountForm(name = "ICICI Card", type = AccountType.CREDIT_CARD, openingAmountText = "12,500").toAccount()
        assertEquals(-1_250_000L, card.openingBalanceMinor)
        val savings = AccountForm(name = " HDFC ", openingAmountText = "50000.5", institution = " ").toAccount()
        assertEquals(5_000_050L, savings.openingBalanceMinor)
        assertEquals("HDFC", savings.name)
        assertNull(savings.institution)
    }

    @Test
    fun editingRoundTrips() {
        val loan = Account(4, "Car loan", AccountType.LOAN, openingBalanceMinor = -20_000_000, lastFourDigits = "9876", colorArgb = 0xFF1565C0)
        val form = AccountForm.from(loan, transactionCount = 3)
        assertEquals("200000", form.openingAmountText)
        assertEquals(true, form.typeLocked)
        assertEquals(loan, form.toAccount())
        assertEquals(AccountType.LOAN, form.withType(AccountType.SAVINGS).type, "type can't change once used")
        assertEquals(AccountType.SAVINGS, AccountForm.from(loan, 0).withType(AccountType.SAVINGS).type)
    }
}
