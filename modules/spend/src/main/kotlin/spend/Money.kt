package spend

import java.time.LocalDate
import java.time.YearMonth

/** Debits are negative paise, credits positive. Money is never a Double. */
data class Txn(
    val id: Int,
    val date: LocalDate,
    val raw: String,
    val merchant: String,
    val paise: Long,
    val category: String,
) {
    val spent: Long get() = if (paise < 0) -paise else 0L
    val month: String get() = YearMonth.from(date).toString()
}

/** "Rs 1,23,456.78" with Indian digit grouping. */
fun rs(paise: Long): String {
    val neg = paise < 0
    val p = kotlin.math.abs(paise)
    val whole = (p / 100).toString()
    val frac = (p % 100).toString().padStart(2, '0')
    val grouped = if (whole.length <= 3) whole else {
        var rest = whole.dropLast(3)
        val parts = mutableListOf<String>()
        while (rest.length > 2) { parts.add(0, rest.takeLast(2)); rest = rest.dropLast(2) }
        if (rest.isNotEmpty()) parts.add(0, rest)
        parts.joinToString(",") + "," + whole.takeLast(3)
    }
    return (if (neg) "-" else "") + "Rs " + grouped + "." + frac
}

/** Turns bank narration like "UPI-SWIGGY-123456" or "POS NETFLIX MUMBAI" into a stable merchant key. */
fun normalizeMerchant(raw: String): String {
    var s = raw.uppercase().trim()
    s = s.replace(Regex("^(UPI-|NEFT-|IMPS-|POS )"), "")
    s = s.substringBefore('*')
    s = s.replace(Regex("-\\d{4,}$"), "")
    s = s.replace(Regex("\\s+(BANGALORE|BENGALURU|MUMBAI|PUNE|BLR|DELHI)$"), "")
    s = s.replace(Regex("\\s+\\d+$"), "")
    return s.trim()
}

object Categorizer {
    private val rules = listOf(
        "SALARY" to "Income",
        "SWIGGY" to "Food delivery", "ZOMATO" to "Food delivery",
        "BIGBASKET" to "Groceries", "DMART" to "Groceries", "RELIANCE FRESH" to "Groceries",
        "PETROL" to "Fuel",
        "AMAZON" to "Shopping", "FLIPKART" to "Shopping", "MYNTRA" to "Shopping", "CROMA" to "Shopping",
        "UBER" to "Transport",
        "NETFLIX" to "Subscriptions", "SPOTIFY" to "Subscriptions", "ICLOUD" to "Subscriptions",
        "FITZONE" to "Health", "CLINIC" to "Health",
        "BESCOM" to "Utilities", "AIRTEL" to "Utilities",
        "HOMES RENT" to "Rent",
    )
    val spendCategories = listOf(
        "Food delivery", "Groceries", "Fuel", "Shopping", "Transport",
        "Subscriptions", "Health", "Utilities", "Rent", "Other",
    )
    fun categorize(merchant: String): String =
        rules.firstOrNull { merchant.contains(it.first) }?.second ?: "Other"
}
