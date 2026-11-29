package app.spendsense.core.domain.automation

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MerchantNormalizerTest {

    @Test
    fun stripsGatewaysHandlesReferencesAndSuffixes() {
        assertEquals("swiggy bangalore", MerchantNormalizer.key("RAZORPAY*SWIGGY BANGALORE"))
        assertEquals("swiggy", MerchantNormalizer.key("swiggy@icici"))
        assertEquals("swiggy", MerchantNormalizer.key("UPI/432112345678/Swiggy"))
        assertEquals("bundl", MerchantNormalizer.key("Bundl Technologies Pvt Ltd"))
        assertEquals("amazon pay", MerchantNormalizer.key("AMAZON PAY INDIA PRIVATE LIMITED"))
        assertEquals("dmart", MerchantNormalizer.key("POS 4321XXXX1234 DMART"))
    }

    @Test
    fun cardDescriptorsFromBankSms() {
        assertEquals("spotify", MerchantNormalizer.key("MSI*SPOTIFYIN"))
        assertEquals("Spotify", MerchantNormalizer.displayName("MSI*SPOTIFYIN"))
        assertEquals("netflix", MerchantNormalizer.key("NETFLIXINDIA"))
        // Only known brands lose a trailing "in": an unknown word is left alone.
        assertEquals("cabin", MerchantNormalizer.key("CABIN"))
        assertEquals("chai point", MerchantNormalizer.key("SQ*CHAI POINT"))
        assertEquals("98123456@axl", MerchantNormalizer.displayName("98123456@AXL"))
        assertEquals("Swiggy", MerchantNormalizer.displayName("swiggy@icici"))
    }

    @Test
    fun keepsTheTextWhenEverythingIsNoise() {
        assertEquals("paytm", MerchantNormalizer.key("PAYTM"))
        assertEquals("", MerchantNormalizer.key("   "))
    }

    @Test
    fun knownBrandsGetCanonicalNames() {
        assertEquals("Swiggy Instamart", MerchantNormalizer.displayName("SWIGGY INSTAMART BLR"))
        assertEquals("Amazon", MerchantNormalizer.displayName("AMZN Mktp IN"))
        assertEquals("Sharma General Store", MerchantNormalizer.displayName("SHARMA GENERAL STORE"), "unknown: title case")
    }

    @Test
    fun phraseMatchingIsWholeWord() {
        assertTrue(MerchantNormalizer.containsPhrase("ola cabs", "ola"))
        assertFalse(MerchantNormalizer.containsPhrase("motorola store", "ola"))
        assertFalse(MerchantNormalizer.containsPhrase("anything", " "))
    }
}
