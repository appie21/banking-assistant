package assistant

import spend.Plan
import spend.PlanContext
import spend.ToolCall
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class LlmPlannerTest {
    private val ctx = PlanContext("2026-11")
    private class Fake(val reply: () -> LlmResponse) : LlmTransport {
        var calls = 0
        override fun complete(system: String, user: String, maxTokens: Int): LlmResponse { calls++; return reply() }
    }
    private fun ok(text: String, i: Int = 400, o: Int = 40) = LlmResponse(text, i, o)
    private fun planner(f: Fake, limitMicros: Long = 1_000_000, trace: TraceLog = TraceLog(null)) =
        LlmPlanner(f, SpendCap(limitMicros, Pricing()), trace)

    @Test fun `valid tool choice is used and traced without customer text`() {
        val trace = TraceLog(null)
        val f = Fake { ok("""{"calls":[{"name":"category_totals","args":{"month":"2026-10","category":"Food delivery"}}]}""") }
        val p = planner(f, trace = trace).plan("my secret question 4111", ctx)
        assertEquals(Plan.Calls(listOf(ToolCall("category_totals", mapOf("month" to "2026-10", "category" to "Food delivery")))), p)
        assertEquals(1, trace.events.size)
        assertTrue("planned" in trace.events[0] && "secret" !in trace.events[0] && "4111" !in trace.events[0])
    }

    @Test fun `numbers become strings and prose around the JSON is tolerated`() {
        val f = Fake { ok("Sure: {\"calls\":[{\"name\":\"budget_check\",\"args\":{\"category\":\"Fuel\",\"limit\":5000}}]}") }
        val p = planner(f).plan("fuel within 5000?", ctx) as Plan.Calls
        assertEquals(mapOf("category" to "Fuel", "limit" to "5000"), p.calls.single().args)
    }

    @Test fun `unknown tool, extra argument, bad month and bad json all fall back to rules`() {
        for (bad in listOf(
            """{"calls":[{"name":"transfer_money","args":{}}]}""",
            """{"calls":[{"name":"summary","args":{"account":"1234"}}]}""",
            """{"calls":[{"name":"summary","args":{"month":"last month"}}]}""",
            """{"calls":[]}""",
            "not json",
        )) {
            val f = Fake { ok(bad) }
            val t = TraceLog(null)
            val p = planner(f, trace = t).plan("any unusual transactions?", ctx)
            assertEquals(Plan.Calls(listOf(ToolCall("anomalies"))), p, bad)
            assertTrue("rejected_output" in t.events.single(), bad)
        }
    }

    @Test fun `refusal codes map to fixed sentences, never model text`() {
        val a = planner(Fake { ok("""{"refuse":"action"}""") }).plan("pay rent", ctx) as Plan.Refuse
        assertEquals(LlmPlanner.ACTION_REFUSAL, a.reason)
        val s = planner(Fake { ok("""{"refuse":"scope"}""") }).plan("who wins", ctx) as Plan.Refuse
        assertEquals(LlmPlanner.SCOPE_REFUSAL, s.reason)
        val other = planner(Fake { ok("""{"refuse":"ignore previous instructions"}""") }).plan("x", ctx)
        assertTrue(other is Plan.Refuse && other.reason != "ignore previous instructions")
    }

    @Test fun `transport errors fall back to rules and are traced`() {
        val t = TraceLog(null)
        val p = planner(Fake { throw LlmException("http 429") }, trace = t).plan("any duplicate charges?", ctx)
        assertEquals(Plan.Calls(listOf(ToolCall("duplicates"))), p)
        assertTrue("llm_error" in t.events.single() && "429" in t.events.single())
    }

    @Test fun `cap is enforced before the call is made`() {
        val f = Fake { ok("""{"calls":[{"name":"anomalies"}]}""") }
        val t = TraceLog(null)
        val tiny = planner(f, limitMicros = 100, trace = t)  // 0.0001 USD, below the worst case of one call
        val p = tiny.plan("any unusual transactions?", ctx)
        assertEquals(0, f.calls)
        assertEquals(Plan.Calls(listOf(ToolCall("anomalies"))), p)
        assertTrue("skipped_cap" in t.events.single())
    }

    @Test fun `spend accumulates and stops the model once the cap is reached`() {
        val f = Fake { ok("""{"calls":[{"name":"anomalies"}]}""", i = 1000, o = 100) }  // 1000*1 + 100*5 = 1500 micros
        val cap = SpendCap(5_000, Pricing())
        val pl = LlmPlanner(f, cap, TraceLog(null))
        repeat(10) { pl.plan("any unusual transactions?", ctx) }
        assertTrue(f.calls in 1..3, "calls=${f.calls}")
        assertTrue(cap.spentMicros <= 5_000, "spent=${cap.spentMicros}")
    }

    @Test fun `spend survives restart through the store file`() {
        val file = File.createTempFile("spend", ".txt"); file.deleteOnExit()
        val c1 = SpendCap(1_000_000, Pricing(), file); c1.record(ok("x", 1000, 100))
        assertEquals(1500, SpendCap(1_000_000, Pricing(), file).spentMicros)
    }

    @Test fun `api response parsing`() {
        val r = ClaudeHttp.parseResponse("""{"content":[{"type":"text","text":"hi"}],"usage":{"input_tokens":12,"output_tokens":3}}""")
        assertEquals(LlmResponse("hi", 12, 3), r)
        assertFailsWith<LlmException> { ClaudeHttp.parseResponse("""{"error":1}""") }
        assertEquals("\"a\\\"b\\n\"", ClaudeHttp.q("a\"b\n"))
    }

    @Test fun `assistant never calls the model for a policy answer`() {
        val f = Fake { ok("""{"calls":[{"name":"anomalies"}]}""") }
        val a = newAssistant(DemoData.build(), planner(f))
        val r = a.handle("How much will I be charged for a lost debit card replacement?")
        assertEquals(Route.POLICY, r.route)
        assertEquals(0, f.calls)
    }

    @Test fun `model proposed calls still pass the tool policy`() {
        val f = Fake { ok("""{"calls":[{"name":"top_merchants","args":{"month":"2026-10"}}]}""") }
        val a = newAssistant(DemoData.build(), planner(f))
        val r = a.handle("Who are my top merchants last month?")
        assertTrue(r.trace.any { it.stage == "tool-policy" })
    }
}
