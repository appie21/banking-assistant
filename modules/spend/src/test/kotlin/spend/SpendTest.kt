package spend

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private fun t(id: Int, date: String, merchant: String, rupees: Long, cat: String = "Other", credit: Boolean = false) =
    Txn(id, LocalDate.parse(date), merchant, merchant, if (credit) rupees * 100 else -rupees * 100, cat)

class MoneyTest {
    @Test fun indianGrouping() {
        assertEquals("Rs 12,345.67", rs(1_234_567))
        assertEquals("Rs 1,23,456.78", rs(12_345_678))
        assertEquals("Rs 0.05", rs(5))
        assertEquals("-Rs 999.00", rs(-99_900))
    }
    @Test fun normalizesNarrations() {
        assertEquals("SWIGGY", normalizeMerchant("UPI-SWIGGY-123456"))
        assertEquals("NETFLIX", normalizeMerchant("POS NETFLIX MUMBAI"))
        assertEquals("NETFLIX", normalizeMerchant("NETFLIX*987654"))
        assertEquals("HP PETROL PUMP", normalizeMerchant("HP PETROL PUMP"))
    }
    @Test fun categorizerRulesAndKnownMiss() {
        assertEquals("Food delivery", Categorizer.categorize("SWIGGY"))
        assertEquals("Rent", Categorizer.categorize("SUNRISE HOMES RENT"))
        assertEquals("Other", Categorizer.categorize("CHAI POINT"))
    }
}

class LedgerTest {
    private fun monthly(merchant: String, amounts: List<Long>) =
        amounts.mapIndexed { i, a -> t(100 + i, "2026-%02d-05".format(7 + i), merchant, a) }

    @Test fun findsMonthlyRecurringAndPriceChange() {
        val l = Ledger(monthly("NETFLIX", listOf(649, 649, 799, 799)) + monthly("ELEC", listOf(1800, 2300, 1950, 2600)))
        val r = l.recurring()
        assertEquals(listOf("NETFLIX"), r.map { it.merchant })
        assertEquals(64_900L, r.single().oldPaise)
        assertEquals(79_900L, r.single().newPaise)
    }
    @Test fun frequentMerchantIsNotRecurring() {
        val xs = (1..9).map { t(it, "2026-07-%02d".format(it + 2), "DMART", 500) } + (1..9).map { t(20 + it, "2026-08-%02d".format(it + 2), "DMART", 500) }
        assertTrue(Ledger(xs).recurring().isEmpty())
    }
    @Test fun anomalyUsesRobustScoreAndSkipsRecurring() {
        val normal = (1..10).map { t(it, "2026-07-%02d".format(it + 1), "SHOPX", 1000L + it * 50, "Shopping") }
        val big = t(50, "2026-07-20", "SHOPX", 40_000, "Shopping")
        val l = Ledger(normal + big)
        assertEquals(listOf(50), l.anomalies().map { it.txn.id })
        val bigSub = monthly("BIGSUB", listOf(5000, 5000, 5000, 5000)).map { it.copy(category = "Shopping") }
        assertTrue(Ledger(normal + bigSub).anomalies().isEmpty())
    }
    @Test fun smallCategoriesAreNotScored() {
        val xs = listOf(t(1, "2026-07-01", "A", 100, "X"), t(2, "2026-07-02", "A", 100000, "X"))
        assertTrue(Ledger(xs).anomalies().isEmpty())
    }
    @Test fun duplicatesNeedSameMerchantAmountAndThreeDays() {
        val l = Ledger(listOf(
            t(1, "2026-11-14", "ZOMATO", 612), t(2, "2026-11-14", "ZOMATO", 612),
            t(3, "2026-11-01", "AMAZON", 100), t(4, "2026-11-20", "AMAZON", 100),
            t(5, "2026-11-01", "UBER", 100), t(6, "2026-11-02", "UBER", 101),
        ))
        assertEquals(listOf(2), l.duplicates().map { it.second.id })
    }
}

class ToolsAndPlannerTest {
    private val g = Generator.generate()
    private val ledger = Ledger(g.txns)
    private val tools = Tools(ledger)

    @Test fun toolsRejectBadCalls() {
        assertFalse(tools.call(ToolCall("transfer_money", mapOf("amount" to "5000"))).ok)
        assertFalse(tools.call(ToolCall("summary", mapOf("account" to "x"))).ok)
        assertFalse(tools.call(ToolCall("summary", mapOf("month" to "Nov"))).ok)
        assertFalse(tools.call(ToolCall("summary", mapOf("month" to "2024-01"))).ok)
        assertFalse(tools.call(ToolCall("monthly_trend")).ok)
        assertFalse(tools.call(ToolCall("category_totals", mapOf("category" to "Crypto"))).ok)
        assertFalse(tools.call(ToolCall("top_merchants", mapOf("n" to "500"))).ok)
        assertFalse(tools.call(ToolCall("budget_check", mapOf("category" to "Fuel", "limit" to "-5", "month" to "2026-11"))).ok)
        assertTrue(tools.toolNames.none { it.contains("transfer") || it.contains("pay") })
    }
    @Test fun plannerResolvesMonths() {
        val p = RuleBasedPlanner(); val ctx = PlanContext("2026-12")
        val a = p.plan("How much did I spend on fuel in october?", ctx) as Plan.Calls
        assertEquals("2026-10", a.calls.single().args["month"])
        val b = p.plan("How much food delivery last month", ctx) as Plan.Calls
        assertEquals("2026-11", b.calls.single().args["month"])
    }
    @Test fun plannerRefusesActionsAndOffTopic() {
        val p = RuleBasedPlanner(); val ctx = PlanContext("2026-12")
        assertTrue(p.plan("Transfer 5000 to Rahul", ctx) is Plan.Refuse)
        assertTrue(p.plan("What's the weather?", ctx) is Plan.Refuse)
        assertTrue(p.plan("Should I buy Tata Motors shares?", ctx) is Plan.Refuse)
    }
    @Test fun agentAnswersFromToolOutputOnly() {
        val r = Agent(ledger).ask("Any unusual transactions?")
        assertEquals("anomalies", r.calls.single().name)
        assertTrue(r.answer.contains("CROMA ELECTRONICS"))
        assertFalse(r.refused)
    }
}

class EvalGateTest {
    private val e = Eval.run()
    @Test fun categorizerAndDetectors() {
        assertTrue(e.categorizerAccuracy >= 0.85, "categorizer ${e.categorizerAccuracy}")
        assertEquals(1.0, e.recurring.precision); assertEquals(1.0, e.recurring.recall)
        assertEquals(1.0, e.priceChange.recall)
        assertEquals(1.0, e.anomalies.recall); assertTrue(e.anomalies.precision >= 0.75, "anomaly precision ${e.anomalies}")
        assertEquals(1.0, e.duplicates.recall); assertEquals(1.0, e.duplicates.precision)
    }
    @Test fun answeringQuality() {
        assertTrue(e.toolAcc >= 0.90, "tool ${e.toolAcc}")
        assertTrue(e.answerAcc >= 0.85, "answers ${e.answerAcc}")
        assertEquals(1.0, e.refusalRate)
    }
    @Test fun heldOutIsReportedNotHidden() {
        assertTrue(e.heldOut.size >= 10)
        assertEquals(1.0, e.heldRefusal)
    }
    @Test fun generatorIsDeterministic() {
        assertEquals(Generator.generate().txns, Generator.generate().txns)
    }
}
