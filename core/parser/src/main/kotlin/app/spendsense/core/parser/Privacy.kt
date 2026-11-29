package app.spendsense.core.parser

import java.security.MessageDigest

internal object Privacy {
    /**
     * A one-way hash that identifies a message without keeping it, so the same SMS seen twice
     * (re-delivery, a rescan) is recognised. The operator prefix is dropped because the same bank
     * message can arrive as "AX-HDFCBK" or "VM-HDFCBK".
     */
    fun fingerprint(kind: String, from: String, text: String): String {
        val normalised = "$kind|${from.uppercase()}|${text.trim().replace(Regex("""\s+"""), " ")}"
        val digest = MessageDigest.getInstance("SHA-256").digest(normalised.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private val balance = Regex("""(?i)((?:avl\.?\s*|available\s*|avbl\.?\s*|clr\.?\s*)?bal(?:ance)?\.?\s*(?:is\s*)?[:\-]?\s*(?:rs\.?|inr|₹)?\s*)[\d,]+(?:\.\d+)?""")
    private val digits = Regex("""\d{3,}""")
    private val vpa = Regex("""\b([A-Za-z0-9.\-_])[A-Za-z0-9.\-_]*@([A-Za-z]+)""")
    private const val MAX = 160

    /**
     * What the review screen shows: enough to recognise the message, with balances, account and
     * reference numbers, UPI IDs and phone numbers hidden. The amount stays so the user can check it.
     */
    fun maskedExcerpt(text: String, amountText: String?): String {
        val amountRange = amountText?.let { text.indexOf(it) }?.takeIf { it >= 0 }?.let { it until it + amountText.length }
        val out = StringBuilder()
        var last = 0
        val masks = (digits.findAll(text).map { it.range to "•".repeat(minOf(4, it.value.length)) } +
            vpa.findAll(text).map { it.range to "${it.groupValues[1]}•••@${it.groupValues[2]}" } +
            balance.findAll(text).map { m -> m.range to (m.groupValues[1] + "•••") })
            .filterNot { (range, _) -> amountRange != null && range.first >= amountRange.first && range.last <= amountRange.last }
            .sortedWith(compareBy({ it.first.first }, { -it.first.last }))
        for ((range, replacement) in masks) {
            if (range.first < last) continue
            out.append(text, last, range.first).append(replacement)
            last = range.last + 1
        }
        out.append(text.substring(last))
        val compact = out.toString().replace(Regex("""\s+"""), " ").trim()
        return if (compact.length <= MAX) compact else compact.take(MAX - 1).trimEnd() + "…"
    }
}
