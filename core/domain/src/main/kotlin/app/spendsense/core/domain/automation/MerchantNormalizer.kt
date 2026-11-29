package app.spendsense.core.domain.automation

/**
 * Turns raw merchant text from SMS, notifications and statements into a stable key and a clean
 * display name, so "RAZORPAY*SWIGGY BANGALORE", "swiggy@icici" and "Swiggy Instamart" can be
 * matched against rules and grouped as one merchant where appropriate.
 */
object MerchantNormalizer {

    private val bareUpiId = Regex("""[A-Za-z0-9.\-_]+@[A-Za-z0-9]+""")
    private val upiHandle = Regex("""@[a-z0-9._\-]+""")
    /** Short payment-aggregator codes in card descriptors: "MSI*SPOTIFYIN", "SQ*CAFE", "PYU*ZOMATO". */
    private val shortCodePrefix = Regex("""\b[a-z]{2,4}\*(?=[a-z])""")
    private val gatewayPrefix = Regex("""\b(razorpay|rzp|payu|cashfree|ccavenue|billdesk|paytm|phonepe|gpay|googlepay|bharatpe|pinelabs)\b\s*\*?""")
    private val channelWords = setOf(
        "upi", "pos", "ecom", "imps", "neft", "rtgs", "ach", "nach", "vps", "ips", "mmt", "bbps",
        "txn", "ref", "payment", "paid", "purchase", "transfer", "to", "from", "by", "at", "via", "info", "vpa",
    )
    /** Legal suffixes: dropped from both the key and the display name. */
    private val legalWords = setOf("pvt", "private", "ltd", "limited", "llp", "inc", "co", "com", "www", "in", "india")

    /** Generic words: dropped from the matching key only, so "DMart Store" and "DMart" match. */
    private val genericWords = setOf(
        "the", "technologies", "technology", "tech", "solutions", "services", "retail", "online", "store", "stores",
    )

    private fun tokens(raw: String, dropGeneric: Boolean): List<String> = raw.lowercase()
        .replace(upiHandle, " ")
        .replace(gatewayPrefix, " ")
        .replace(shortCodePrefix, " ")
        .replace(Regex("""[^a-z0-9]+"""), " ")
        .split(' ')
        .filter { it.isNotBlank() }
        .filterNot { token -> token.count(Char::isDigit) >= 3 } // card numbers, refs, terminal ids
        .filterNot { it in channelWords || it in legalWords || (dropGeneric && it in genericWords) }
        .map(::withoutCountrySuffix)

    /** Card descriptors glue the country on: "SPOTIFYIN", "NETFLIXINDIA". Only stripped for known brands. */
    private fun withoutCountrySuffix(token: String): String {
        for (suffix in listOf("india", "in")) {
            if (token.length > suffix.length + 2 && token.endsWith(suffix)) {
                val stem = token.dropLast(suffix.length)
                if (DefaultMerchants.isBrandWord(stem)) return stem
            }
        }
        return token
    }

    /** Lower-case, punctuation-free, without payment-rail noise, digit runs or corporate suffixes. */
    fun key(raw: String): String {
        val lower = raw.lowercase()
        val key = tokens(raw, dropGeneric = true).joinToString(" ")
        // If everything was noise (e.g. the merchant really is "Paytm"), keep the plain text.
        return key.ifEmpty { lower.replace(Regex("""[^a-z0-9]+"""), " ").trim().replace(Regex("""\s+"""), " ") }
    }

    /** A readable name: a known brand's canonical name, otherwise the key in title case. */
    fun displayName(raw: String): String {
        DefaultMerchants.match(key(raw))?.let { return it.name }
        // A bare UPI ID such as "98123456@axl" says nothing readable: show the ID itself.
        val vpa = bareUpiId.matchEntire(raw.trim())
        if (vpa != null && tokens(raw, dropGeneric = false).isEmpty()) return raw.trim().lowercase()
        val words = tokens(raw, dropGeneric = false).ifEmpty { key(raw).split(' ').filter { it.isNotBlank() } }
        return words.joinToString(" ") { word ->
            if (word.length <= 3 && word.all(Char::isLetter)) word.uppercase() else word.replaceFirstChar(Char::titlecase)
        }
    }

    /** Whether [phrase] appears as whole words, in order, inside [text] (both already normalised). */
    fun containsPhrase(text: String, phrase: String): Boolean {
        if (phrase.isBlank()) return false
        return " $text ".contains(" ${phrase.trim()} ")
    }
}
