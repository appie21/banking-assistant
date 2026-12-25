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

    @Test fun `prompt spells out this month and last month so relative dates are not guessed`() {
        var seen = ""
        val f = object : LlmTransport {
            override fun complete(system: String, user: String, maxTokens: Int): LlmResponse { seen = user; return ok("""{"refuse":"scope"}""") }
        }
        planner(Fake { ok("") }) // unused
        LlmPlanner(f, SpendCap(1_000_000, Pricing()), TraceLog(null)).plan("food delivery last month?", PlanContext("2026-12"))
        assertTrue("This month (in progress): 2026-12" in seen && "Last month: 2026-11" in seen, seen)
        LlmPlanner(f, SpendCap(1_000_000, Pricing()), TraceLog(null)).plan("x", PlanContext("2027-01"))
        assertTrue("Last month: 2026-12" in seen, seen)
    }

    @Test fun `numbers become strings and prose around the JSON is tolerated`() {
        val f = Fake { ok("Sure: {\"calls\":[{\"name\":\"budget_check\",\"args\":{\"category\":\"Fuel\",\"limit\":5000}}]}") }
        val p = planner(f).plan("fuel within 5000?", ctx) as Plan.Calls
        assertEquals(mapOf("category" to "Fuel", "limit" to "5000", "month" to "2026-11"), p.calls.single().args)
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

    @Test fun `budget check without a month uses this month and is answered, not blocked`() {
        val f = Fake { ok("""{"calls":[{"name":"budget_check","args":{"category":"food delivery","limit":5000}}]}""") }
        val r = newAssistant(DemoData.build(), planner(f)).handle("Is my spending on food within 5000?")
        assertEquals(Route.SPENDING, r.route)
        assertTrue(r.text.startsWith("Food delivery 2026-12: spent"), r.text)
        assertEquals(1, f.calls)
    }

    @Test fun `missing required argument or unknown category falls back to rules, not a blocked reply`() {
        for (bad in listOf(
            """{"calls":[{"name":"monthly_trend","args":{}}]}""",
            """{"calls":[{"name":"budget_check","args":{"category":"Fuel"}}]}""",
            """{"calls":[{"name":"category_totals","args":{"category":"Holidays"}}]}""",
        )) {
            val t = TraceLog(null)
            val r = newAssistant(DemoData.build(), planner(Fake { ok(bad) }, trace = t)).handle("Show my spending month by month")
            assertEquals(Route.SPENDING, r.route, bad)
            assertTrue("rejected_output" in t.events.single(), bad)
        }
    }

    @Test fun `truncated output is rejected and the stop reason is traced, raw text only in debug`() {
        val cut = LlmResponse("Let me think about this. The user wants {\"calls\":[{\"na", 400, 400, "max_tokens")
        val t1 = TraceLog(null)
        planner(Fake { cut }, trace = t1).plan("any unusual transactions?", ctx)
        assertTrue("stop=max_tokens" in t1.events.single() && "Let me think" !in t1.events.single())
        val t2 = TraceLog(null)
        LlmPlanner(Fake { cut }, SpendCap(1_000_000, Pricing()), t2, debugRaw = true).plan("any unusual transactions?", ctx)
        assertTrue("Let me think" in t2.events.single())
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

    @Test fun `unwritable spend and trace files never break a request`() {
        val bad = File("/nonexistent-dir-for-test/spend.txt")
        val cap = SpendCap(1_000_000, Pricing(), bad)
        cap.record(ok("x", 1000, 100))
        assertEquals(1500, cap.spentMicros)
        val t = TraceLog(File("/nonexistent-dir-for-test/trace.jsonl"))
        t.log("planned")
        assertEquals(1, t.events.size)
    }

    @Test fun `api response parsing`() {
        val r = ClaudeHttp.parseResponse("""{"content":[{"type":"text","text":"hi"}],"usage":{"input_tokens":12,"output_tokens":3}}""")
        assertEquals(LlmResponse("hi", 12, 3, null), r)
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
