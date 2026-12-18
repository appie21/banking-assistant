package genai

import kotlin.math.abs

data class Config(
    val onDevice: LlmEngine?,
    val cloud: LlmEngine? = null,
    val cloudConsent: Boolean = false,
    val lenient: Boolean = true,      // extract JSON from fences/chatter, repair trailing commas
    val grounding: Boolean = true,    // amount and merchant must appear in the message
    val retry: Boolean = true,        // one repair round trip with the validation errors
    val rules: Boolean = true,        // deterministic fallback
    val timeoutMs: Long = 1500,
)
data class Attempt(val stage: String, val outcome: String)
data class Outcome(val parsed: Parsed?, val source: String, val attempts: List<Attempt>, val latencyMs: Long)

/** On-device first, then (only with consent, PII-scrubbed) cloud, then rules. Every answer is validated and grounded. */
class Router(private val cfg: Config, private val clock: Clock) {
    private val cache = object : LinkedHashMap<String, Outcome>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Outcome>) = size > 64
    }

    private class Validation(val parsed: Parsed?, val errors: List<String>)

    private fun validate(output: String, source: String): Validation {
        val json = if (cfg.lenient) StructuredParser.extract(output) else output.trim()
        val map = try { Json.parseObject(json) } catch (e: JsonError) { return Validation(null, listOf("not valid JSON: ${e.message}")) }
        val errs = Schema.validate(map)
        if (errs.isNotEmpty()) return Validation(null, errs)
        val p = Schema.toParsed(map)
        if (cfg.grounding) {
            val g = mutableListOf<String>()
            val nums = Regex("\\d[\\d,]*(?:\\.\\d+)?").findAll(source).mapNotNull { it.value.replace(",", "").toDoubleOrNull() }.toList()
            if (nums.none { abs(it - p.amount) < 0.005 }) g += "amount ${p.amount} does not appear in the message"
            if (!source.uppercase().contains(p.merchant.uppercase())) g += "merchant '${p.merchant}' does not appear in the message"
            if (g.isNotEmpty()) return Validation(null, g)
        }
        return Validation(p, emptyList())
    }

    private fun tryEngine(e: LlmEngine, sms: String, scrub: Boolean, label: String, attempts: MutableList<Attempt>): Pair<Parsed, String>? {
        if (e.availability() != Availability.AVAILABLE) { attempts += Attempt(label, "unavailable"); return null }
        val text = if (scrub) PiiScrubber.scrub(sms) else sms
        var errors: List<String>? = null
        for (round in 0..(if (cfg.retry) 1 else 0)) {
            val stage = if (round == 1) "$label-retry" else label
            when (val g = e.generate(PromptBuilder.build(text, errors), cfg.timeoutMs)) {
                is Gen.Timeout -> { attempts += Attempt(stage, "timeout"); return null }
                is Gen.Error -> { attempts += Attempt(stage, "error: ${g.msg}"); return null }
                is Gen.Ok -> {
                    val v = validate(g.text, text.take(PromptBuilder.MAX_CHARS))
                    if (v.parsed != null) { attempts += Attempt(stage, "ok"); return v.parsed to stage }
                    attempts += Attempt(stage, "invalid: ${v.errors.first()}")
                    errors = v.errors
                }
            }
        }
        return null
    }

    fun route(sms: String): Outcome {
        cache[sms]?.let { return it.copy(source = "cache", latencyMs = 0) }
        val start = clock.now()
        val attempts = mutableListOf<Attempt>()
        fun done(p: Parsed?, src: String) = Outcome(p, src, attempts, clock.now() - start).also { if (p != null) cache[sms] = it }
        cfg.onDevice?.let { e -> tryEngine(e, sms, false, "device", attempts)?.let { return done(it.first, it.second) } }
        if (cfg.cloud != null && cfg.cloudConsent) {
            tryEngine(cfg.cloud, sms, true, "cloud", attempts)?.let { return done(it.first, it.second) }
        } else if (cfg.cloud != null) attempts += Attempt("cloud", "skipped: no consent")
        if (cfg.rules) {
            val r = RuleExtractor.extract(sms)
            attempts += Attempt("rules", if (r != null) "ok" else "no match")
            if (r != null) return done(r, "rules")
        }
        return done(null, "none")
    }
}
