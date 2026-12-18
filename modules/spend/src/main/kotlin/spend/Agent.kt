package spend

import java.time.YearMonth

data class PlanContext(val latestMonth: String)
sealed class Plan {
    data class Calls(val calls: List<ToolCall>) : Plan()
    data class Refuse(val reason: String) : Plan()
}

/** The seam where an LLM planner would plug in. The tool layer below stays the same. */
interface Planner { fun plan(question: String, ctx: PlanContext): Plan }

class RuleBasedPlanner : Planner {
    private val months = mapOf(
        "january" to 1, "jan" to 1, "february" to 2, "feb" to 2, "march" to 3, "mar" to 3, "april" to 4, "apr" to 4,
        "may" to 5, "june" to 6, "jun" to 6, "july" to 7, "jul" to 7, "august" to 8, "aug" to 8,
        "september" to 9, "sep" to 9, "sept" to 9, "october" to 10, "oct" to 10, "november" to 11, "nov" to 11,
        "december" to 12, "dec" to 12,
    )
    private val categoryWords = listOf(
        "grocer" to "Groceries", "food" to "Food delivery", "swiggy" to "Food delivery", "zomato" to "Food delivery",
        "fuel" to "Fuel", "petrol" to "Fuel", "shopping" to "Shopping", "amazon" to "Shopping", "flipkart" to "Shopping",
        "transport" to "Transport", "cab" to "Transport", "uber" to "Transport", "subscription" to "Subscriptions",
        "utilit" to "Utilities", "electric" to "Utilities", "broadband" to "Utilities",
        "health" to "Health", "gym" to "Health", "rent" to "Rent",
    )

    private fun has(t: String, vararg words: String) = words.any { Regex("\\b" + Regex.escape(it)).containsMatchIn(t) }

    private fun month(t: String, ctx: PlanContext): String? {
        val latest = YearMonth.parse(ctx.latestMonth)
        if (has(t, "last month")) return latest.minusMonths(1).toString()
        if (has(t, "this month")) return latest.toString()
        val m = Regex("\\b(" + months.keys.joinToString("|") + ")\\b").find(t) ?: return null
        val n = months.getValue(m.value)
        val y = if (n > latest.monthValue) latest.year - 1 else latest.year
        return YearMonth.of(y, n).toString()
    }

    private fun category(t: String): String? =
        if (Regex("\\brent\\b").containsMatchIn(t)) "Rent"
        else categoryWords.filter { it.first != "rent" }.firstOrNull { t.contains(it.first) }?.second

    private fun number(t: String): String? =
        Regex("\\b(\\d{3,7})\\b").findAll(t).map { it.value.toInt() }.firstOrNull { it !in 2020..2030 }?.toString()

    override fun plan(question: String, ctx: PlanContext): Plan {
        val t = question.lowercase()
        if (has(t, "transfer", "send money", "pay my", "pay the", "pay now", "book a", "buy", "sell", "invest"))
            return Plan.Refuse("I can only read and analyse your transactions. I can't move money, make payments or give investment advice.")
        val m = month(t, ctx); val cat = category(t); val limit = number(t)
        fun args(vararg p: Pair<String, String?>) = p.mapNotNull { (k, v) -> v?.let { k to it } }.toMap()
        val call: ToolCall? = when {
            has(t, "duplicate", "charged twice", "twice", "double charge") -> ToolCall("duplicates")
            has(t, "unusual", "anomal", "suspicious", "unexpected", "fraud") -> ToolCall("anomalies")
            has(t, "subscription") && has(t, "what", "which", "list", "price", "increase", "hike") && !has(t, "how much") -> ToolCall("recurring")
            has(t, "price increase", "price hike", "recurring", "autopay") -> ToolCall("recurring")
            limit != null && cat != null && has(t, "budget", "over", "under", "within", "limit") ->
                ToolCall("budget_check", args("category" to cat, "limit" to limit, "month" to (m ?: ctx.latestMonth)))
            cat != null && has(t, "trend", "month by month", "over time", "each month", "monthly") -> ToolCall("monthly_trend", args("category" to cat))
            has(t, "top", "biggest", "most at", "which merchants") -> ToolCall("top_merchants", args("month" to m))
            has(t, "savings", "saved", "income", "summary", "overview") -> ToolCall("summary", args("month" to m))
            has(t, "how much", "spend", "spent", "spending", "by category", "breakdown") -> ToolCall("category_totals", args("month" to m, "category" to cat))
            else -> null
        }
        return call?.let { Plan.Calls(listOf(it)) }
            ?: Plan.Refuse("That is outside what I can answer from your transactions. I can summarise spending, trends, top merchants, subscriptions, unusual or duplicate charges and budgets.")
    }
}

class Agent(private val ledger: Ledger, private val planner: Planner = RuleBasedPlanner()) {
    private val tools = Tools(ledger)
    data class Reply(val answer: String, val calls: List<ToolCall>, val results: List<ToolResult>, val refused: Boolean)

    fun ask(question: String): Reply = when (val p = planner.plan(question, PlanContext(ledger.latestMonth))) {
        is Plan.Refuse -> Reply(p.reason, emptyList(), emptyList(), true)
        is Plan.Calls -> {
            val rs = p.calls.map { tools.call(it) }
            Reply(rs.joinToString("\n") { it.text }, p.calls, rs, false)
        }
    }
}
