package app.spendsense.core.domain.automation

/** A built-in merchant: matching phrase (normalised), clean name and default category keys. */
data class KnownMerchant(
    val phrase: String,
    val name: String,
    val categoryKey: String,
    val subcategoryKey: String? = null,
)

/**
 * Built-in merchant mappings for India. Longer phrases win ("amazon prime" before "amazon").
 * These are the lowest-priority merchant rules: any user rule or learned preference overrides them.
 */
object DefaultMerchants {
    val all: List<KnownMerchant> = listOf(
        KnownMerchant("swiggy instamart", "Swiggy Instamart", "groceries"),
        KnownMerchant("instamart", "Swiggy Instamart", "groceries"),
        KnownMerchant("swiggy", "Swiggy", "food", "food.delivery"),
        KnownMerchant("zomato", "Zomato", "food", "food.delivery"),
        KnownMerchant("blinkit", "Blinkit", "groceries"),
        KnownMerchant("grofers", "Blinkit", "groceries"),
        KnownMerchant("zepto", "Zepto", "groceries"),
        KnownMerchant("bigbasket", "BigBasket", "groceries"),
        KnownMerchant("jiomart", "JioMart", "groceries"),
        KnownMerchant("dmart", "DMart", "groceries"),
        KnownMerchant("avenue supermarts", "DMart", "groceries"),
        KnownMerchant("amazon prime", "Amazon Prime", "subscriptions"),
        KnownMerchant("prime video", "Amazon Prime", "subscriptions"),
        KnownMerchant("amazon", "Amazon", "shopping"),
        KnownMerchant("amzn", "Amazon", "shopping"),
        KnownMerchant("flipkart", "Flipkart", "shopping"),
        KnownMerchant("myntra", "Myntra", "shopping", "shopping.clothing"),
        KnownMerchant("ajio", "AJIO", "shopping", "shopping.clothing"),
        KnownMerchant("meesho", "Meesho", "shopping"),
        KnownMerchant("croma", "Croma", "shopping", "shopping.electronics"),
        KnownMerchant("reliance digital", "Reliance Digital", "shopping", "shopping.electronics"),
        KnownMerchant("nykaa", "Nykaa", "personal_care"),
        KnownMerchant("uber", "Uber", "transport", "transport.cab"),
        KnownMerchant("olacabs", "Ola", "transport", "transport.cab"),
        KnownMerchant("ola", "Ola", "transport", "transport.cab"),
        KnownMerchant("rapido", "Rapido", "transport", "transport.cab"),
        KnownMerchant("namma yatri", "Namma Yatri", "transport", "transport.cab"),
        KnownMerchant("fastag", "FASTag", "transport", "transport.parking"),
        KnownMerchant("indian oil", "Indian Oil", "transport", "transport.fuel"),
        KnownMerchant("iocl", "Indian Oil", "transport", "transport.fuel"),
        KnownMerchant("hpcl", "HPCL", "transport", "transport.fuel"),
        KnownMerchant("hindustan petroleum", "HPCL", "transport", "transport.fuel"),
        KnownMerchant("bpcl", "BPCL", "transport", "transport.fuel"),
        KnownMerchant("bharat petroleum", "BPCL", "transport", "transport.fuel"),
        KnownMerchant("shell", "Shell", "transport", "transport.fuel"),
        KnownMerchant("irctc", "IRCTC", "travel"),
        KnownMerchant("makemytrip", "MakeMyTrip", "travel"),
        KnownMerchant("goibibo", "Goibibo", "travel"),
        KnownMerchant("redbus", "redBus", "travel"),
        KnownMerchant("indigo", "IndiGo", "travel"),
        KnownMerchant("air india", "Air India", "travel"),
        KnownMerchant("netflix", "Netflix", "subscriptions"),
        KnownMerchant("spotify", "Spotify", "subscriptions"),
        KnownMerchant("hotstar", "JioHotstar", "subscriptions"),
        KnownMerchant("youtube", "YouTube", "subscriptions"),
        KnownMerchant("google play", "Google Play", "subscriptions"),
        KnownMerchant("bookmyshow", "BookMyShow", "entertainment"),
        KnownMerchant("pvr", "PVR INOX", "entertainment"),
        KnownMerchant("starbucks", "Starbucks", "food", "food.cafes"),
        KnownMerchant("chaayos", "Chaayos", "food", "food.cafes"),
        KnownMerchant("dominos", "Domino's", "food", "food.restaurants"),
        KnownMerchant("mcdonalds", "McDonald's", "food", "food.restaurants"),
        KnownMerchant("kfc", "KFC", "food", "food.restaurants"),
        KnownMerchant("jio", "Jio", "bills", "bills.mobile"),
        KnownMerchant("airtel", "Airtel", "bills", "bills.mobile"),
        KnownMerchant("bsnl", "BSNL", "bills", "bills.mobile"),
        KnownMerchant("tata play", "Tata Play", "bills", "bills.dth"),
        KnownMerchant("bescom", "BESCOM", "bills", "bills.electricity"),
        KnownMerchant("tata power", "Tata Power", "bills", "bills.electricity"),
        KnownMerchant("adani electricity", "Adani Electricity", "bills", "bills.electricity"),
        KnownMerchant("msedcl", "MSEDCL", "bills", "bills.electricity"),
        KnownMerchant("apollo pharmacy", "Apollo Pharmacy", "health"),
        KnownMerchant("pharmeasy", "PharmEasy", "health"),
        KnownMerchant("1mg", "Tata 1mg", "health"),
        KnownMerchant("practo", "Practo", "health"),
        KnownMerchant("lic", "LIC", "insurance"),
    ).sortedByDescending { it.phrase.length }

    private val singleWordPhrases: Set<String> by lazy { all.map { it.phrase }.filter { ' ' !in it }.toSet() }

    fun isBrandWord(word: String): Boolean = word in singleWordPhrases

    fun match(merchantKey: String): KnownMerchant? = all.firstOrNull { MerchantNormalizer.containsPhrase(merchantKey, it.phrase) }
}

/** Built-in keyword → category, the lowest automatic tier. Applied to merchant and description text. */
data class KeywordMapping(val phrase: String, val categoryKey: String, val subcategoryKey: String? = null)

object DefaultKeywords {
    val all: List<KeywordMapping> = listOf(
        KeywordMapping("salary", "salary"),
        KeywordMapping("sal", "salary"),
        KeywordMapping("interest", "interest"),
        KeywordMapping("int pd", "interest"),
        KeywordMapping("dividend", "investment"),
        KeywordMapping("cashback", "other_income"),
        KeywordMapping("rent", "housing"),
        KeywordMapping("maintenance", "housing"),
        KeywordMapping("petrol", "transport", "transport.fuel"),
        KeywordMapping("fuel", "transport", "transport.fuel"),
        KeywordMapping("parking", "transport", "transport.parking"),
        KeywordMapping("toll", "transport", "transport.parking"),
        KeywordMapping("metro", "transport", "transport.public"),
        KeywordMapping("electricity", "bills", "bills.electricity"),
        KeywordMapping("recharge", "bills", "bills.mobile"),
        KeywordMapping("broadband", "bills", "bills.mobile"),
        KeywordMapping("gas", "bills", "bills.water_gas"),
        KeywordMapping("water", "bills", "bills.water_gas"),
        KeywordMapping("insurance", "insurance"),
        KeywordMapping("premium", "insurance"),
        KeywordMapping("hospital", "health"),
        KeywordMapping("pharmacy", "health"),
        KeywordMapping("medical", "health"),
        KeywordMapping("clinic", "health"),
        KeywordMapping("school", "education"),
        KeywordMapping("college", "education"),
        KeywordMapping("tuition", "education"),
        KeywordMapping("restaurant", "food", "food.restaurants"),
        KeywordMapping("cafe", "food", "food.cafes"),
        KeywordMapping("bakery", "food", "food.cafes"),
        KeywordMapping("grocery", "groceries"),
        KeywordMapping("supermarket", "groceries"),
        KeywordMapping("kirana", "groceries"),
        KeywordMapping("salon", "personal_care"),
        KeywordMapping("gym", "personal_care"),
        KeywordMapping("donation", "gifts"),
        KeywordMapping("charges", "fees"),
        KeywordMapping("gst", "fees"),
    ).sortedByDescending { it.phrase.length }
}
