package spend

data class ToolCall(val name: String, val args: Map<String, String> = emptyMap())
data class ToolResult(val tool: String, val ok: Boolean, val text: String)

/** Read-only tool surface. Every call is validated; there is no tool that moves money. */
class Tools(private val ledger: Ledger) {
    private data class Spec(val required: Set<String>, val optional: Set<String>)
    private val specs = mapOf(
        "summary" to Spec(emptySet(), setOf("month")),
        "category_totals" to Spec(emptySet(), setOf("month", "category")),
        "top_merchants" to Spec(emptySet(), setOf("n", "month")),
        "monthly_trend" to Spec(setOf("category"), emptySet()),
        "recurring" to Spec(emptySet(), emptySet()),
        "anomalies" to Spec(emptySet(), emptySet()),
        "duplicates" to Spec(emptySet(), emptySet()),
        "budget_check" to Spec(setOf("category", "limit", "month"), emptySet()),
    )
    val toolNames: Set<String> get() = specs.keys

    private fun err(c: ToolCall, msg: String) = ToolResult(c.name, false, "Tool error: $msg")
    private fun canon(name: String) = Categorizer.spendCategories.firstOrNull { it.equals(name, ignoreCase = true) }

    fun call(c: ToolCall): ToolResult {
        val spec = specs[c.name] ?: return err(c, "unknown tool '${c.name}'")
        c.args.keys.firstOrNull { it !in spec.required && it !in spec.optional }?.let { return err(c, "unknown argument '$it'") }
        spec.required.firstOrNull { it !in c.args }?.let { return err(c, "missing argument '$it'") }
        val month = c.args["month"]
        if (month != null) {
            if (!Regex("\\d{4}-\\d{2}").matches(month)) return err(c, "month must look like 2026-11")
            if (month !in ledger.months()) return err(c, "no data for $month")
        }
        val category = c.args["category"]?.let { canon(it) ?: return err(c, "unknown category '$it'") }
        val n = c.args["n"]?.let { it.toIntOrNull()?.takeIf { v -> v in 1..20 } ?: return err(c, "n must be 1..20") } ?: 5
        val limit = c.args["limit"]?.let { it.toLongOrNull()?.takeIf { v -> v > 0 } ?: return err(c, "limit must be a positive number of rupees") }
        val scope = month ?: "all months"

        val text = when (c.name) {
            "summary" -> {
                val m = month ?: ledger.latestMonth
                val inc = ledger.income(m); val sp = ledger.spent(m); val saved = inc - sp
                val pct = if (inc > 0) " (${Math.round(saved * 100.0 / inc)}% of income)" else ""
                "Summary $m: income ${rs(inc)}, spent ${rs(sp)}, saved ${rs(saved)}$pct."
            }
            "category_totals" -> {
                val totals = ledger.categoryTotals(month)
                val all = totals.values.sum()
                if (category != null) {
                    val x = totals[category] ?: 0L
                    val pct = if (all > 0) Math.round(x * 100.0 / all) else 0L
                    "$category, $scope: ${rs(x)} ($pct% of ${rs(all)} total spending)."
                } else "Spending, $scope: ${rs(all)}. By category: " +
                    totals.entries.joinToString("; ") { "${it.key} ${rs(it.value)}" } + "."
            }
            "top_merchants" -> "Top $n merchants, $scope: " +
                ledger.topMerchants(n, month).withIndex().joinToString("; ") { (i, p) -> "${i + 1}. ${p.first} ${rs(p.second)}" } + "."
            "monthly_trend" -> "$category by month: " + ledger.trend(category!!).entries.joinToString("; ") { "${it.key} ${rs(it.value)}" } + "."
            "recurring" -> {
                val r = ledger.recurring()
                if (r.isEmpty()) "No recurring payments found." else "${r.size} recurring payments: " + r.joinToString("; ") {
                    val change = if (it.oldPaise != null) ", price changed from ${rs(it.oldPaise)} to ${rs(it.newPaise!!)}" else ""
                    "${it.merchant} ${rs(it.lastPaise)} (${it.count} payments$change)"
                } + "."
            }
            "anomalies" -> {
                val a = ledger.anomalies()
                if (a.isEmpty()) "No unusual transactions found." else "Unusual transactions: " + a.joinToString("; ") {
                    "${it.txn.date} ${it.txn.merchant} ${rs(it.txn.spent)} (typical ${it.txn.category} payment ${rs(it.typicalPaise)})"
                } + "."
            }
            "duplicates" -> {
                val d = ledger.duplicates()
                if (d.isEmpty()) "No duplicate charges found." else "Possible duplicate charges: " + d.joinToString("; ") {
                    "${it.second.merchant} ${rs(it.second.spent)} on ${it.first.date} and ${it.second.date}"
                } + "."
            }
            "budget_check" -> {
                val x = ledger.debits(month).filter { it.category == category }.sumOf { it.spent }
                val lim = limit!! * 100
                if (x <= lim) "$category $month: spent ${rs(x)} of ${rs(lim)}, within budget with ${rs(lim - x)} left."
                else "$category $month: spent ${rs(x)} of ${rs(lim)}, over budget by ${rs(x - lim)}."
            }
            else -> return err(c, "unknown tool '${c.name}'")
        }
        return ToolResult(c.name, true, text)
    }
}
