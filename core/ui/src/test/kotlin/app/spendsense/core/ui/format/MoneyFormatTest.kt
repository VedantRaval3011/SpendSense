package app.spendsense.core.ui.format

import org.junit.Test
import kotlin.test.assertEquals

class MoneyFormatTest {

    @Test
    fun usesIndianDigitGrouping() {
        assertEquals("₹0.00", MoneyFormat.format(0))
        assertEquals("₹999.00", MoneyFormat.format(99_900))
        assertEquals("₹1,000.00", MoneyFormat.format(100_000))
        assertEquals("₹1,23,456.78", MoneyFormat.format(12_345_678))
        assertEquals("₹1,23,45,678.90", MoneyFormat.format(1_234_567_890))
    }

    @Test
    fun showsSigns() {
        assertEquals("−₹500.00", MoneyFormat.format(-50_000))
        assertEquals("+₹500.00", MoneyFormat.format(50_000, showPlus = true))
        assertEquals("₹0.00", MoneyFormat.format(0, showPlus = true))
    }

    @Test
    fun canDropZeroPaise() {
        assertEquals("₹1,200", MoneyFormat.format(120_000, showPaise = false))
        assertEquals("₹1,200.50", MoneyFormat.format(120_050, showPaise = false))
    }

    @Test
    fun otherCurrenciesUseWesternGrouping() {
        assertEquals("$1,234,567.00", MoneyFormat.format(123_456_700, currencyCode = "USD"))
        assertEquals("AED 10.00", MoneyFormat.format(1_000, currencyCode = "AED"))
    }

    @Test
    fun inputFormatHasNoSymbolOrGrouping() {
        assertEquals("", MoneyFormat.forInput(0))
        assertEquals("1234", MoneyFormat.forInput(123_400))
        assertEquals("1234.05", MoneyFormat.forInput(123_405))
    }
}
