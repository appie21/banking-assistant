package assistant

import guard.ArgRule
import guard.ToolPolicy
import guard.ToolSpec
import spend.Categorizer

/**
 * Deny-by-default contract for every tool the assistant may run: the four fintech-mcp tools used here plus the
 * eight read-only spending tools. There is no tool that moves money, so none can be allowed.
 */
object AssistantPolicy {
    private val month = ArgRule.Str(Regex("\\d{4}-(0[1-9]|1[0-2])"), 7)
    private val category = ArgRule.OneOf(Categorizer.spendCategories.toSet())

    fun build() = ToolPolicy(listOf(
        ToolSpec("calculate_emi", mapOf(
            "principal" to ArgRule.Num(1.0, 1e9),
            "annualRatePercent" to ArgRule.Num(0.0, 100.0),
            "tenureMonths" to ArgRule.Num(1.0, 480.0, integer = true),
        )),
        ToolSpec("summary", mapOf("month" to month), required = emptySet()),
        ToolSpec("category_totals", mapOf("month" to month, "category" to category), required = emptySet()),
        ToolSpec("top_merchants", mapOf("n" to ArgRule.Num(1.0, 20.0, integer = true), "month" to month), required = emptySet()),
        ToolSpec("monthly_trend", mapOf("category" to category)),
        ToolSpec("recurring", emptyMap()),
        ToolSpec("anomalies", emptyMap()),
        ToolSpec("duplicates", emptyMap()),
        ToolSpec("budget_check", mapOf("category" to category, "limit" to ArgRule.Num(1.0, 1e8), "month" to month)),
    ))
}
