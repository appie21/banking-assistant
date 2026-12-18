package genai

/** Deterministic last-resort extractor. Never wrong silently: returns null when it cannot find a merchant. */
object RuleExtractor {
    private val amountRe = Regex("(?:Rs\\.?|INR)\\s?([\\d,]+(?:\\.\\d{1,2})?)", RegexOption.IGNORE_CASE)
    private val infoRe = Regex("Info:\\s*([A-Z0-9 &]+?)\\.")
    private val merchantRe = Regex("\\b(?:at|towards|to|from|for)\\s+([A-Z][A-Z0-9&.' ]*?)(?=\\s+(?:on|via|using|bill|ref|if|is)\\b|\\s+XX|[.,]|$)")

    fun extract(sms: String): Parsed? {
        val t = sms.replace("\n", " ")
        val amount = amountRe.find(t)?.groupValues?.get(1)?.replace(",", "")?.toDoubleOrNull() ?: return null
        val lower = t.lowercase()
        val kind = when {
            Regex("otp|declined|due on|reminder").containsMatchIn(lower) -> "other"
            Regex("credited|received|refund of").containsMatchIn(lower) -> "credit"
            Regex("spent|debited|paid|withdrawn|used for|transferred").containsMatchIn(lower) -> "debit"
            else -> "other"
        }
        val merchant = infoRe.find(t)?.groupValues?.get(1)?.trim()
            ?: merchantRe.find(t)?.groupValues?.get(1)?.trim()
            ?: return null
        val u = (merchant + " " + t).uppercase()
        val category = when {
            lower.contains("refund") -> "refund"
            u.contains("SALARY") -> "salary"
            Regex("EMI|FINANCE|LOAN").containsMatchIn(u) -> "emi"
            Regex("SWIGGY|ZOMATO|CHAI").containsMatchIn(u) -> "food"
            Regex("DMART|BIGBASKET").containsMatchIn(u) -> "groceries"
            Regex("UBER|PETROL").containsMatchIn(u) -> "transport"
            Regex("NETFLIX|AIRTEL|RENT|ICLOUD|BILL").containsMatchIn(u) -> "bills"
            Regex("AMAZON|FLIPKART|MYNTRA|CROMA").containsMatchIn(u) -> "shopping"
            kind == "credit" || Regex("UPI|IMPS|NEFT").containsMatchIn(u) -> "transfer"
            else -> "other"
        }
        val suspicious = Regex("unauthori[sz]ed|suspicious|fraud").containsMatchIn(lower)
        return Parsed(merchant, amount, kind, category, suspicious)
    }
}
