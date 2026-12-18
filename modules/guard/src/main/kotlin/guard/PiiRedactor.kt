package guard

/** Redacts card numbers (Luhn-valid), IBANs (mod-97-valid), emails, PAN, Aadhaar-shaped numbers and Indian mobiles. */
class PiiRedactor {
    private val cardRe = Regex("\\b\\d(?:[ -]?\\d){12,18}\\b")
    private val ibanRe = Regex("\\b[A-Z]{2}\\d{2}(?: ?[A-Z0-9]{4}){2,7}(?: ?[A-Z0-9]{1,4})?\\b")
    private val emailRe = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    private val panRe = Regex("\\b[A-Z]{5}\\d{4}[A-Z]\\b")
    private val aadhaarRe = Regex("(?<!\\d)(?<!\\d )[2-9]\\d{3} ?\\d{4} ?\\d{4}(?! ?\\d)")
    private val phoneRe = Regex("(?<!\\d)(?:\\+91[ -]?)?[6-9]\\d{9}(?!\\d)")

    data class Result(val text: String, val findings: List<Finding>)

    fun redact(input: String): Result {
        val found = mutableListOf<Finding>()
        var t = input
        t = sub(t, cardRe, "CARD", found) { Checks.luhn(it.filter(Char::isDigit)) }
        t = sub(t, ibanRe, "IBAN", found) { Checks.iban(it) }
        t = sub(t, emailRe, "EMAIL", found) { true }
        t = sub(t, panRe, "PAN", found) { true }
        t = sub(t, aadhaarRe, "AADHAAR", found) { true }
        t = sub(t, phoneRe, "PHONE", found) { true }
        return Result(t, found)
    }

    private fun sub(text: String, re: Regex, tag: String, found: MutableList<Finding>, valid: (String) -> Boolean): String =
        re.replace(text) { m ->
            if (valid(m.value)) { found += Finding("pii-$tag", "redacted $tag"); "[$tag]" } else m.value
        }
}
