package genai

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JsonAndParserTest {
    @Test fun parsesObjectsEscapesAndNesting() {
        val m = Json.parseObject("""{"a":"x\"y\n","b":[1,2.5,true,null],"c":{"d":-3e2}}""")
        assertEquals("x\"y\n", m["a"])
        assertEquals(listOf(1.0, 2.5, true, null), m["b"])
        assertEquals(-300.0, (m["c"] as Map<*, *>)["d"])
    }
    @Test fun rejectsBrokenJson() {
        assertFailsWith<JsonError> { Json.parseObject("{\"a\":1,}") }
        assertFailsWith<JsonError> { Json.parseObject("{\"a\":1} extra") }
        assertFailsWith<JsonError> { Json.parseObject("[1,2]") }
        assertFailsWith<JsonError> { Json.parseObject("{\"a\":\"unterminated}") }
    }
    @Test fun extractsFromFencesChatterAndTrailingCommas() {
        val j = """{"merchant":"A","amount":1.0,"kind":"debit","category":"food","suspicious":false}"""
        for (wrapped in listOf("```json\n$j\n```", "Sure! Here:\n$j\nBye", j.replace("}", ",}"))) {
            assertEquals(1.0, Json.parseObject(StructuredParser.extract(wrapped))["amount"])
        }
    }
    @Test fun bracesInsideStringsDoNotBreakExtraction() {
        val s = StructuredParser.extract("""noise {"merchant":"A } B","amount":2.0} tail""")
        assertEquals("A } B", Json.parseObject(s)["merchant"])
    }
}

class SchemaTest {
    private val good = mapOf<String, Any?>("merchant" to "X", "amount" to 1.0, "kind" to "debit", "category" to "food", "suspicious" to false)
    @Test fun acceptsValid() = assertTrue(Schema.validate(good).isEmpty())
    @Test fun flagsMissingTypeEnumAndExtra() {
        assertTrue(Schema.validate(good - "amount").any { it.contains("missing") })
        assertTrue(Schema.validate(good + ("amount" to "12")).any { it.contains("number") })
        assertTrue(Schema.validate(good + ("amount" to -5.0)).isNotEmpty())
        assertTrue(Schema.validate(good + ("kind" to "Debited")).any { it.contains("one of") })
        assertTrue(Schema.validate(good + ("note" to "hi")).any { it.contains("unexpected") })
    }
}

class PromptAndPrivacyTest {
    @Test fun truncatesAndAddsRetryNote() {
        val p = PromptBuilder.build("x".repeat(5000), listOf("bad kind"))
        assertTrue(p.contains("PREVIOUS OUTPUT INVALID: bad kind"))
        assertTrue(p.contains("x".repeat(PromptBuilder.MAX_CHARS)) && !p.contains("x".repeat(PromptBuilder.MAX_CHARS + 1)))
        assertTrue(PromptBuilder.approxTokens(p) < 800)
    }
    @Test fun scrubsPersonalDataButKeepsAmounts() {
        val s = PiiScrubber.scrub("Card 4111 1111 1111 1111 used for Rs 2,150.00. Call 9876543210 or a@b.com. OTP 482913.")
        assertFalse(Regex("\\d{10}").containsMatchIn(s.replace(",", "")))
        assertTrue(s.contains("[CARD]") && s.contains("[PHONE]") && s.contains("[EMAIL]") && s.contains("OTP [CODE]"))
        assertTrue(s.contains("Rs 2,150.00"))
        assertTrue(PiiScrubber.scrub("Call 1800 123 456").contains("1800 123 456"))
    }
}

class RulesTest {
    @Test fun extractsCommonFormats() {
        val a = RuleExtractor.extract("Rs 450.00 debited via UPI to SWIGGY on 04-Dec. UPI Ref 4381922.")!!
        assertEquals(Parsed("SWIGGY", 450.0, "debit", "food", false), a)
        val b = RuleExtractor.extract("ALERT: Rs 49,500.00 spent on Card XX1234 at UNKNOWN MERCHANT LTD. If unauthorised, block card now.")!!
        assertTrue(b.suspicious); assertEquals(49500.0, b.amount)
    }
    @Test fun returnsNullInsteadOfGuessing() {
        assertNull(RuleExtractor.extract("Txn of Rs 25,000.00 at CRYPTOX EXCHANGE declined, insufficient funds."))
        assertNull(RuleExtractor.extract("Welcome to our bank"))
    }
}

private class Stub(override val name: String, private val clock: FakeClock, private val ms: Long,
                   private val avail: Availability = Availability.AVAILABLE, val script: (Int, String) -> Gen) : LlmEngine {
    var calls = 0; val prompts = mutableListOf<String>()
    override fun availability() = avail
    override fun generate(prompt: String, timeoutMs: Long): Gen { prompts += prompt; val g = script(calls++, prompt); clock.advance(if (g is Gen.Timeout) timeoutMs else ms); return g }
}

class RouterTest {
    private val sms = Corpus.all[0].text
    private val truth = Corpus.all[0].truth
    private val good = json(truth)

    @Test fun retriesWithErrorsThenSucceeds() {
        val c = FakeClock()
        val e = Stub("d", c, 100) { n, _ -> Gen.Ok(if (n == 0) "no idea" else good) }
        val o = Router(Config(e), c).route(sms)
        assertEquals("device-retry", o.source); assertEquals(2, e.calls)
        assertTrue(e.prompts[1].contains("PREVIOUS OUTPUT INVALID"))
    }
    @Test fun groundingRejectsInventedAmount() {
        val c = FakeClock()
        val e = Stub("d", c, 100) { _, _ -> Gen.Ok(json(truth.copy(amount = 99999.0))) }
        val o = Router(Config(e, rules = false), c).route(sms)
        assertNull(o.parsed); assertTrue(o.attempts.first().outcome.contains("does not appear"))
        val naive = Router(Config(e, lenient = false, grounding = false, retry = false, rules = false), c).route(sms)
        assertEquals(99999.0, naive.parsed!!.amount)   // why grounding exists
    }
    @Test fun timeoutFallsBackToRules() {
        val c = FakeClock()
        val e = Stub("d", c, 100) { _, _ -> Gen.Timeout }
        val o = Router(Config(e, timeoutMs = 1500), c).route(sms)
        assertEquals("rules", o.source); assertTrue(o.latencyMs >= 1500)
    }
    @Test fun neverCallsCloudWithoutConsent() {
        val c = FakeClock()
        val dev = Stub("d", c, 100, Availability.UNAVAILABLE) { _, _ -> Gen.Timeout }
        val cloud = Stub("c", c, 100) { _, _ -> Gen.Ok(good) }
        val o = Router(Config(dev, cloud, cloudConsent = false), c).route(sms)
        assertEquals(0, cloud.calls); assertEquals("rules", o.source)
        assertTrue(o.attempts.any { it.outcome.contains("no consent") })
    }
    @Test fun cloudPromptsAreScrubbed() {
        val c = FakeClock(); val cloud = SimCloud(c)
        val router = Router(Config(SimDevice(c, Availability.UNAVAILABLE), cloud, cloudConsent = true), c)
        Corpus.all.forEach { router.route(it.text) }
        assertEquals(Corpus.all.size, cloud.seenPrompts.size)
        cloud.seenPrompts.forEach {
            assertFalse(it.contains("4111"), "card leaked"); assertFalse(it.contains("9876543210"), "phone leaked"); assertFalse(it.contains("482913"), "otp leaked")
        }
    }
    @Test fun cacheAvoidsSecondModelCall() {
        val c = FakeClock(); val e = Stub("d", c, 100) { _, _ -> Gen.Ok(good) }
        val r = Router(Config(e), c)
        r.route(sms); val second = r.route(sms)
        assertEquals(1, e.calls); assertEquals("cache", second.source); assertNotNull(second.parsed)
    }
}

class EvalGateTest {
    private val rows = Eval.table().associateBy { it.name.take(1) }
    @Test fun layersImproveOnNaiveBaseline() {
        val a = rows.getValue("A"); val e = rows.getValue("E"); val f = rows.getValue("F")
        assertTrue(a.exact < 12, "naive baseline should be weak: ${a.exact}")
        assertTrue(e.exact > a.exact)
        assertTrue(f.exact >= e.exact)
    }
    @Test fun groundingStopsAcceptedWrongAnswers() {
        assertTrue(rows.getValue("B").acceptedWrong >= 1)
        assertEquals(0, rows.getValue("C").acceptedWrong + rows.getValue("F").acceptedWrong)
    }
    @Test fun consentAndAvailabilityAreRespected() {
        assertEquals(0, rows.getValue("H").cloudCalls)
        assertEquals(Corpus.all.size, rows.getValue("G").cloudCalls)
        assertEquals(Corpus.all.size, rows.getValue("F").valid)
    }
}
