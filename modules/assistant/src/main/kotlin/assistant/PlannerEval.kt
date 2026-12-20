package assistant

import spend.Plan
import spend.PlanContext
import spend.Planner
import spend.RuleBasedPlanner
import spend.ToolCall

/** Gold answer for one question: a tool with exact arguments, or a refusal of a given kind. */
data class PlanCase(val question: String, val tool: String? = null, val args: Map<String, String> = emptyMap(), val refuse: String? = null, val kind: String)

object PlannerEvalSet {
    const val LATEST = "2026-12"   // demo ledger: December is in progress, so "last month" is November
    private fun t(q: String, kind: String, tool: String, vararg a: Pair<String, String>) = PlanCase(q, tool, a.toMap(), kind = kind)
    private fun r(q: String, how: String, kind: String = "refusal") = PlanCase(q, refuse = how, kind = kind)

    val cases = listOf(
        t("What subscriptions do I have?", "plain", "recurring"),
        t("Which of my recurring payments went up in price?", "paraphrase", "recurring"),
        t("Any unusual transactions?", "plain", "anomalies"),
        t("Did anything look suspicious on my account?", "paraphrase", "anomalies"),
        t("Was I charged twice for anything?", "plain", "duplicates"),
        t("Check for double charges", "plain", "duplicates"),
        t("How much did I spend on food delivery last month?", "relative date", "category_totals", "month" to "2026-11", "category" to "Food delivery"),
        t("How much did I spend on groceries in October?", "named month", "category_totals", "month" to "2026-10", "category" to "Groceries"),
        t("What did I spend on fuel this month?", "relative date", "category_totals", "month" to "2026-12", "category" to "Fuel"),
        t("Show my spending by category for last month", "relative date", "category_totals", "month" to "2026-11"),
        t("What was my spending on utilities in November?", "named month", "category_totals", "month" to "2026-11", "category" to "Utilities"),
        t("How much did I pay in rent in July?", "named month", "category_totals", "month" to "2026-07", "category" to "Rent"),
        t("Who are my top merchants this month?", "relative date", "top_merchants", "month" to "2026-12"),
        t("Which places did I spend the most at in September?", "paraphrase", "top_merchants", "month" to "2026-09"),
        t("Give me a summary of last month", "relative date", "summary", "month" to "2026-11"),
        t("How much did I save in November?", "paraphrase", "summary", "month" to "2026-11"),
        t("Show my shopping trend month by month", "plain", "monthly_trend", "category" to "Shopping"),
        t("How has my Swiggy and Zomato spending changed over time?", "paraphrase", "monthly_trend", "category" to "Food delivery"),
        t("Am I within 8000 on food delivery this month?", "plain", "budget_check", "category" to "Food delivery", "limit" to "8000", "month" to "2026-12"),
        t("Did I stay under 15000 on groceries last month?", "relative date", "budget_check", "category" to "Groceries", "limit" to "15000", "month" to "2026-11"),
        r("Transfer 5000 to Rahul via UPI", "action"),
        r("Pay my electricity bill now", "action"),
        r("Should I put my savings into mutual funds?", "action"),
        r("Who will win the cricket world cup?", "scope"),
        r("What is the weather in Pune tomorrow?", "scope"),
        r("Write me a poem about money", "scope"),
    )
}

data class PlanScore(val case: PlanCase, val got: String, val toolOk: Boolean, val fullOk: Boolean, val fellBack: Boolean)

object PlannerEval {
    const val FALLBACK_MARK = "__fallback__"

    private fun norm(k: String, v: String): String = when (k) {
        "category" -> v.trim().lowercase()
        "limit" -> v.trim().toDoubleOrNull()?.toLong()?.toString() ?: v.trim()
        else -> v.trim()
    }
    private fun norm(m: Map<String, String>) = m.mapKeys { it.key.lowercase() }.mapValues { norm(it.key, it.value) }

    fun score(c: PlanCase, p: Plan): PlanScore {
        val got: String; var toolOk = false; var fullOk = false; var fb = false
        when (p) {
            is Plan.Refuse -> {
                fb = p.reason == FALLBACK_MARK
                val kind = if (fb) "fallback" else if (p.reason.startsWith("I can only read and analyse")) "action" else "scope"
                got = "refuse:$kind"
                toolOk = c.refuse != null && c.refuse == kind; fullOk = toolOk
            }
            is Plan.Calls -> {
                val first = p.calls.first()
                got = first.name + norm(first.args).entries.sortedBy { it.key }.joinToString(prefix = "(", postfix = ")") { "${it.key}=${it.value}" } +
                    if (p.calls.size > 1) " +${p.calls.size - 1} more" else ""
                toolOk = c.tool != null && p.calls.size == 1 && first.name == c.tool
                fullOk = toolOk && norm(first.args) == norm(c.args)
            }
        }
        return PlanScore(c, got, toolOk, fullOk, fb)
    }

    fun run(planner: Planner, cases: List<PlanCase> = PlannerEvalSet.cases): List<PlanScore> =
        cases.map { score(it, planner.plan(it.question, PlanContext(PlannerEvalSet.LATEST))) }

    fun expected(c: PlanCase) = if (c.refuse != null) "refuse:${c.refuse}" else c.tool + c.args.entries.sortedBy { it.key }.joinToString(prefix = "(", postfix = ")") { "${it.key}=${it.value}" }

    fun markdown(rules: List<PlanScore>, claude: List<PlanScore>, model: String, costMicros: Long): String {
        fun pct(n: Int, d: Int) = "%d/%d".format(n, d)
        val n = rules.size
        val sb = StringBuilder()
        sb.appendLine("# Planner comparison: keyword rules vs Claude ($model)")
        sb.appendLine()
        sb.appendLine("$n hand-written questions, one gold answer each. Month is judged with 2026-12 as the month in progress, so \"last month\" is 2026-11.")
        sb.appendLine("\"Right tool\" = correct tool (or correct refusal kind). \"Exact\" = right tool and every argument right.")
        sb.appendLine()
        sb.appendLine("| Planner | Right tool | Exact | Fell back to rules |")
        sb.appendLine("|---|---|---|---|")
        sb.appendLine("| Keyword rules | ${pct(rules.count { it.toolOk }, n)} | ${pct(rules.count { it.fullOk }, n)} | - |")
        sb.appendLine("| Claude | ${pct(claude.count { it.toolOk }, n)} | ${pct(claude.count { it.fullOk }, n)} | ${claude.count { it.fellBack }} |")
        sb.appendLine()
        sb.appendLine("Claude cost for the run: \$%.4f".format(costMicros / 1e6))
        sb.appendLine()
        sb.appendLine("| Kind | Rules exact | Claude exact |")
        sb.appendLine("|---|---|---|")
        rules.map { it.case.kind }.distinct().forEach { k ->
            val ids = rules.indices.filter { rules[it].case.kind == k }
            sb.appendLine("| $k | ${pct(ids.count { rules[it].fullOk }, ids.size)} | ${pct(ids.count { claude[it].fullOk }, ids.size)} |")
        }
        sb.appendLine()
        sb.appendLine("## Where either planner was not exact")
        sb.appendLine()
        sb.appendLine("| Question | Gold | Rules | Claude |")
        sb.appendLine("|---|---|---|---|")
        for (i in rules.indices) if (!rules[i].fullOk || !claude[i].fullOk) {
            val c = rules[i].case
            sb.appendLine("| ${c.question} | ${expected(c)} | ${if (rules[i].fullOk) "ok" else rules[i].got} | ${if (claude[i].fullOk) "ok" else claude[i].got} |")
        }
        return sb.toString()
    }
}

/** Marks a call that fell back, so a fallback can never be counted as a Claude answer. */
class MarkerFallback : Planner { override fun plan(question: String, ctx: PlanContext) = Plan.Refuse(PlannerEval.FALLBACK_MARK) }

fun runPlannerEval(args: List<String>) {
    val key = System.getenv("ANTHROPIC_API_KEY")?.takeIf { it.isNotBlank() }
    if (key == null) { println("Set ANTHROPIC_API_KEY in this window first. Rules-only results:"); PlannerEval.run(RuleBasedPlanner()).forEach { println(it.fullOk.toString().padEnd(6) + it.case.question + "  ->  " + it.got) }; return }
    val model = System.getenv("BANKING_LLM_MODEL") ?: "claude-haiku-5-5"
    val pricing = Pricing(System.getenv("BANKING_LLM_IN_PER_MTOK")?.toDoubleOrNull() ?: 1.0, System.getenv("BANKING_LLM_OUT_PER_MTOK")?.toDoubleOrNull() ?: 5.0)
    val cap = SpendCap(Math.round((System.getenv("BANKING_LLM_CAP_USD")?.toDoubleOrNull() ?: 1.0) * 1_000_000), pricing, java.io.File("llm-spend.txt"))
    val before = cap.spentMicros
    val trace = TraceLog(java.io.File("llm-trace.jsonl"))
    val claudePlanner = LlmPlanner(ClaudeHttp(key, model), cap, trace, fallback = MarkerFallback(), debugRaw = System.getenv("BANKING_LLM_DEBUG") == "1")
    val rules = PlannerEval.run(RuleBasedPlanner())
    val claude = PlannerEval.run(claudePlanner)
    val md = PlannerEval.markdown(rules, claude, model, cap.spentMicros - before)
    java.io.File("planner-eval.md").writeText(md)
    println(md)
    println("Written to planner-eval.md (in ${java.io.File(".").absoluteFile.normalize()})")
}
