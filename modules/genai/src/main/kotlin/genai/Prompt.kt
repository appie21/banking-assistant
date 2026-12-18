package genai

object PromptBuilder {
    const val MAX_CHARS = 1200
    fun approxTokens(s: String) = (s.length + 3) / 4

    fun build(sms: String, errors: List<String>? = null): String = buildString {
        appendLine("Extract one transaction from the bank message. Reply with ONLY one JSON object with keys: " +
            "merchant (string), amount (number in rupees), kind (debit|credit|other), " +
            "category (${Schema.categories.sorted().joinToString("|")}), suspicious (true|false).")
        appendLine("Use only information present in the message. Do not guess.")
        if (errors != null) appendLine("PREVIOUS OUTPUT INVALID: ${errors.joinToString("; ")}. Fix it and reply with only the JSON object.")
        appendLine("<<<")
        appendLine(sms.take(MAX_CHARS))
        appendLine(">>>")
    }
}

/** Removes personal data before text may leave the device. */
object PiiScrubber {
    private val rules = listOf(
        Regex("\\b\\d(?:[ -]?\\d){12,18}\\b") to "[CARD]",
        Regex("(?i)\\bOTP\\s*(?:is\\s*)?\\d{4,8}\\b") to "OTP [CODE]",
        Regex("(?<!\\d)[6-9]\\d{9}(?!\\d)") to "[PHONE]",
        Regex("[\\w.+-]+@[\\w-]+\\.[\\w.]+") to "[EMAIL]",
    )
    fun scrub(s: String): String = rules.fold(s) { acc, (r, t) -> r.replace(acc, t) }
}
