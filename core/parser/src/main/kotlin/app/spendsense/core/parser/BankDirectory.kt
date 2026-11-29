package app.spendsense.core.parser

/**
 * Indian SMS sender IDs look like "AX-HDFCBK" or "VM-ICICIT-S": a two-letter operator/region
 * prefix, the six-letter registered header, and sometimes a category suffix. Only the header
 * identifies the bank.
 */
object BankDirectory {

    private val byHeader: Map<String, String> = mapOf(
        "HDFCBK" to "HDFC Bank", "HDFCBN" to "HDFC Bank",
        "ICICIB" to "ICICI Bank", "ICICIT" to "ICICI Bank", "ICICIO" to "ICICI Bank",
        "SBIINB" to "SBI", "SBIUPI" to "SBI", "ATMSBI" to "SBI", "CBSSBI" to "SBI", "SBICRD" to "SBI Card", "SBMSMS" to "SBI",
        "AXISBK" to "Axis Bank", "AXISBN" to "Axis Bank",
        "KOTAKB" to "Kotak Mahindra Bank", "KOTAKM" to "Kotak Mahindra Bank",
        "BOBTXN" to "Bank of Baroda", "BOBSMS" to "Bank of Baroda", "BOBCRD" to "Bank of Baroda",
        "PNBSMS" to "Punjab National Bank", "PUNBNK" to "Punjab National Bank",
        "IDFCFB" to "IDFC FIRST Bank", "YESBNK" to "Yes Bank", "INDUSB" to "IndusInd Bank",
        "CANBNK" to "Canara Bank", "UNIONB" to "Union Bank of India", "UBOIND" to "Union Bank of India",
        "IDBIBK" to "IDBI Bank", "FEDBNK" to "Federal Bank", "BOIIND" to "Bank of India",
        "CENTBK" to "Central Bank of India", "INDBNK" to "Indian Bank", "IOBCHN" to "Indian Overseas Bank",
        "AUBANK" to "AU Small Finance Bank", "RBLBNK" to "RBL Bank", "SCBANK" to "Standard Chartered",
        "AMEXIN" to "American Express", "ONECRD" to "OneCard",
        "PAYTMB" to "Paytm Payments Bank", "AIRBNK" to "Airtel Payments Bank", "JIOPBS" to "Jio Payments Bank",
    )

    /** Bank names that may appear in the message body, for senders not in the table. */
    private val namesInBody = listOf(
        "HDFC Bank", "ICICI Bank", "SBI", "Axis Bank", "Kotak", "Bank of Baroda", "PNB", "IDFC FIRST",
        "Yes Bank", "IndusInd", "Canara Bank", "Union Bank", "IDBI", "Federal Bank", "Bank of India",
    )

    fun header(sender: String): String {
        val parts = sender.uppercase().split('-', '_', ' ').filter { it.isNotBlank() }
        return parts.firstOrNull { it.length == 6 && it.all(Char::isLetterOrDigit) } ?: parts.lastOrNull().orEmpty()
    }

    fun institutionFor(sender: String, body: String): String? =
        byHeader[header(sender)] ?: namesInBody.firstOrNull { body.contains(it, ignoreCase = true) }

    /** Personal numbers (+91…) are never banks, whatever the text says. */
    fun looksLikePhoneNumber(sender: String): Boolean = sender.filter(Char::isDigit).length >= 10
}
