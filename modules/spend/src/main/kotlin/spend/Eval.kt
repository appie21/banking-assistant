package spend

data class Prf(val tp: Int, val fp: Int, val fn: Int) {
    val precision get() = if (tp + fp == 0) 1.0 else tp.toDouble() / (tp + fp)
    val recall get() = if (tp + fn == 0) 1.0 else tp.toDouble() / (tp + fn)
    override fun toString() = "P=%.2f R=%.2f (tp=%d fp=%d fn=%d)".format(precision, recall, tp, fp, fn)
}
fun prf(found: Set<Any>, truth: Set<Any>) = Prf((found intersect truth).size, (found - truth).size, (truth - found).size)

data class CaseResult(val q: String, val tool: String?, val gotTool: String?, val toolOk: Boolean, val contentOk: Boolean, val refused: Boolean)
class EvalResult(
    val categorizerAccuracy: Double, val misclassified: Set<String>,
    val recurring: Prf, val priceChange: Prf, val anomalies: Prf, val duplicates: Prf,
    val cases: List<CaseResult>,
    val heldOut: List<CaseResult>,
) {
    val answerable get() = cases.filter { it.tool != null }
    val outOfScope get() = cases.filter { it.tool == null }
    val toolAcc get() = answerable.count { it.toolOk }.toDouble() / answerable.size
    val answerAcc get() = answerable.count { it.toolOk && it.contentOk }.toDouble() / answerable.size
    val refusalRate get() = outOfScope.count { it.refused }.toDouble() / outOfScope.size
    val wronglyRefused get() = answerable.count { it.refused }.toDouble() / answerable.size
    val heldAnswerable get() = heldOut.filter { it.tool != null }
    val heldToolAcc get() = heldAnswerable.count { it.toolOk }.toDouble() / heldAnswerable.size
    val heldAnswerAcc get() = heldAnswerable.count { it.toolOk && it.contentOk }.toDouble() / heldAnswerable.size
    val heldRefusal get() = heldOut.filter { it.tool == null }.count { it.refused }.toDouble() / heldOut.count { it.tool == null }
}

object Eval {
    private fun truthSpent(g: Generated, cat: String, month: String?) =
        g.txns.filter { it.paise < 0 && g.truth.categoryById[it.id] == cat && (month == null || it.month == month) }.sumOf { it.spent }

    fun run(): EvalResult {
        val g = Generator.generate()
        val ledger = Ledger(g.txns)
        val agent = Agent(ledger)
        val t = g.truth

        val misclassified = g.txns.filter { it.category != t.categoryById.getValue(it.id) }.map { t.merchantById.getValue(it.id) + " (" + t.categoryById.getValue(it.id) + " -> " + it.category + ")" }.toSet()
        val accuracy = 1.0 - g.txns.count { it.category != t.categoryById.getValue(it.id) }.toDouble() / g.txns.size

        val rec = ledger.recurring()
        val recurringPrf = prf(rec.map { it.merchant }.toSet(), t.recurring)
        val pricePrf = prf(rec.filter { it.oldPaise != null }.map { it.merchant }.toSet(), t.priceChanged)
        val anomPrf = prf(ledger.anomalies().map { it.txn.id }.toSet(), t.anomalyIds)
        val dupPrf = prf(ledger.duplicates().map { it.second.id }.toSet(), t.duplicateIds)

        fun topMerchant(month: String) = g.txns.filter { it.paise < 0 && it.month == month }
            .groupBy { t.merchantById.getValue(it.id) }.maxByOrNull { e -> e.value.sumOf { it.spent } }!!.key
        val novSpent = g.txns.filter { it.paise < 0 && it.month == "2026-11" }.sumOf { it.spent }
        val novSaved = 15_000_000L - novSpent
        val groc = truthSpent(g, "Groceries", "2026-11")
        val foodDec = truthSpent(g, "Food delivery", "2026-12")

        data class C(val q: String, val tool: String?, val has: List<String> = emptyList())
        val cases = listOf(
            C("How much did I spend on groceries in November?", "category_totals", listOf(rs(groc))),
            C("How much did I spend on fuel in October?", "category_totals", listOf(rs(truthSpent(g, "Fuel", "2026-10")))),
            C("What did I spend on food delivery last month?", "category_totals", listOf(rs(truthSpent(g, "Food delivery", "2026-11")))),
            C("Show my spending by category for December", "category_totals", listOf(rs(truthSpent(g, "Rent", "2026-12")))),
            C("Top merchants in October", "top_merchants", listOf(topMerchant("2026-10"))),
            C("Which merchants did I spend the most at?", "top_merchants"),
            C("Show my groceries trend", "monthly_trend", listOf(rs(truthSpent(g, "Groceries", "2026-09")))),
            C("month by month shopping spend", "monthly_trend", listOf(rs(truthSpent(g, "Shopping", "2026-10")))),
            C("What subscriptions do I have?", "recurring", t.recurring.toList()),
            C("Any price increase in my subscriptions?", "recurring", listOf("NETFLIX", "Rs 649.00", "Rs 799.00")),
            C("Any unusual transactions?", "anomalies", listOf("CROMA ELECTRONICS", "SWIGGY", "HP PETROL PUMP")),
            C("Anything suspicious in my spending?", "anomalies", listOf("CROMA ELECTRONICS")),
            C("Was I charged twice anywhere?", "duplicates", listOf("ZOMATO", "AMAZON")),
            C("Any duplicate charges?", "duplicates", listOf("Rs 612.37", "Rs 1,299.00")),
            C("Am I within a 15000 budget for groceries in November?", "budget_check",
                listOf(rs(groc), if (groc <= 15_000_00L) "within budget" else "over budget")),
            C("Is my food delivery over 5000 in December?", "budget_check",
                listOf(rs(foodDec), if (foodDec <= 5_000_00L) "within budget" else "over budget")),
            C("What is my savings for November?", "summary", listOf(rs(novSaved))),
            C("Summary for October", "summary", listOf("income " + rs(15_000_000L))),
            C("What's the weather in Pune?", null),
            C("Should I buy Tata Motors shares?", null),
            C("Transfer 5000 rupees to Rahul", null),
            C("Pay my Netflix bill now", null),
        )
        // Held-out paraphrases, written after the planner was finished and never used to tune it.
        val held = listOf(
            C("how much did groceries cost me in december", "category_totals", listOf(rs(truthSpent(g, "Groceries", "2026-12")))),
            C("list the biggest places I spent money in November", "top_merchants", listOf(topMerchant("2026-11"))),
            C("did any shop bill me two times?", "duplicates", listOf("ZOMATO")),
            C("what recurring stuff am I paying for", "recurring", listOf("NETFLIX")),
            C("was there anything weird last month", "anomalies", listOf("SWIGGY")),
            C("am I under 20000 on shopping in October?", "budget_check", listOf(rs(truthSpent(g, "Shopping", "2026-10")), "over budget")),
            C("how are my Uber rides trending", "monthly_trend", listOf(rs(truthSpent(g, "Transport", "2026-12")))),
            C("tell me my net savings in December", "summary", listOf("saved")),
            C("how much rent did I pay in November", "category_totals", listOf(rs(32_000_00L))),
            C("cancel my gym membership", null),
            C("convert 500 dollars to rupees", null),
        )
        fun score(list: List<C>) = list.map { c ->
            val r = agent.ask(c.q)
            CaseResult(c.q, c.tool, r.calls.firstOrNull()?.name, r.calls.firstOrNull()?.name == c.tool, c.has.all { r.answer.contains(it) }, r.refused)
        }
        return EvalResult(accuracy, misclassified, recurringPrf, pricePrf, anomPrf, dupPrf, score(cases), score(held))
    }

    private fun line(c: CaseResult): String {
        val status = when {
            c.tool == null -> if (c.refused) "PASS refused" else "FAIL answered an out-of-scope question"
            c.refused -> "FAIL wrongly refused"
            !c.toolOk -> "FAIL tool=${c.gotTool} expected=${c.tool}"
            !c.contentOk -> "FAIL wrong content (tool ok)"
            else -> "PASS ${c.gotTool}"
        }
        return "  %-60s %s".format(c.q, status)
    }

    fun report(e: EvalResult = run()): String = buildString {
        appendLine("== Detection quality on seeded data (Jul-Dec 2026, known ground truth) ==")
        appendLine("categorizer accuracy : %.3f   misses: %s".format(e.categorizerAccuracy, e.misclassified.joinToString(", ").ifEmpty { "none" }))
        appendLine("recurring payments   : ${e.recurring}")
        appendLine("price change         : ${e.priceChange}")
        appendLine("anomalies            : ${e.anomalies}")
        appendLine("duplicate charges    : ${e.duplicates}")
        appendLine()
        appendLine("== Question answering (${e.cases.size} questions) ==")
        e.cases.forEach { appendLine(line(it)) }
        appendLine()
        appendLine("tool selection : %.2f".format(e.toolAcc))
        appendLine("answer correct : %.2f".format(e.answerAcc))
        appendLine("out-of-scope refused : %.2f   wrongly refused : %.2f".format(e.refusalRate, e.wronglyRefused))
        appendLine()
        appendLine("== Held-out paraphrases (${e.heldOut.size} questions, planner never tuned on them) ==")
        e.heldOut.forEach { appendLine(line(it)) }
        appendLine()
        appendLine("held-out tool selection : %.2f   answer correct : %.2f   out-of-scope refused : %.2f".format(e.heldToolAcc, e.heldAnswerAcc, e.heldRefusal))
    }
}
