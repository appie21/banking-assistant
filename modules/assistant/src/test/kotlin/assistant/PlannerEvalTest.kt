package assistant

import spend.Plan
import spend.PlanContext
import spend.Planner
import spend.ToolCall
import spend.RuleBasedPlanner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlannerEvalTest {
    private val oracle = object : Planner {
        override fun plan(question: String, ctx: PlanContext): Plan {
            val c = PlannerEvalSet.cases.first { it.question == question }
            return when (c.refuse) {
                "action" -> Plan.Refuse(LlmPlanner.ACTION_REFUSAL)
                "scope" -> Plan.Refuse(LlmPlanner.SCOPE_REFUSAL)
                else -> Plan.Calls(listOf(ToolCall(c.tool!!, c.args)))
            }
        }
    }

    @Test fun `scorer gives a perfect planner 100 percent`() {
        val s = PlannerEval.run(oracle)
        assertTrue(s.all { it.fullOk }, s.filter { !it.fullOk }.joinToString { it.case.question + " -> " + it.got })
    }

    @Test fun `gold set is well formed`() {
        val qs = PlannerEvalSet.cases.map { it.question }
        assertEquals(qs.size, qs.toSet().size)
        for (c in PlannerEvalSet.cases) {
            assertTrue((c.tool != null) xor (c.refuse != null), c.question)
            if (c.tool != null) {
                assertTrue(c.tool in LlmPlanner.TOOLS, c.question)
                assertTrue(c.args.keys.all { it in LlmPlanner.TOOLS.getValue(c.tool) }, c.question)
            }
        }
    }

    @Test fun `wrong month is not exact but right tool, and fallback is never counted as an answer`() {
        val c = PlannerEvalSet.cases.first { it.question.startsWith("How much did I spend on food delivery last month") }
        val wrongMonth = PlannerEval.score(c, Plan.Calls(listOf(ToolCall("category_totals", mapOf("month" to "2026-12", "category" to "food delivery")))))
        assertTrue(wrongMonth.toolOk && !wrongMonth.fullOk)
        val rightCaseInsensitive = PlannerEval.score(c, Plan.Calls(listOf(ToolCall("category_totals", mapOf("month" to "2026-11", "category" to "food delivery")))))
        assertTrue(rightCaseInsensitive.fullOk)
        val fb = PlannerEval.score(c, MarkerFallback().plan("x", PlanContext("2026-12")))
        assertTrue(fb.fellBack && !fb.toolOk)
    }

    @Test fun `rules planner runs on the gold set and the report renders`() {
        val rules = PlannerEval.run(RuleBasedPlanner())
        val md = PlannerEval.markdown(rules, PlannerEval.run(oracle), "fake", 1234)
        assertTrue("Keyword rules" in md && "Claude" in md && "\$0.0012" in md)
    }
}
