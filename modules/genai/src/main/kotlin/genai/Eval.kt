package genai

import kotlin.math.abs
import kotlin.math.ceil

fun matches(p: Parsed, t: Parsed) =
    p.merchant.equals(t.merchant, true) && abs(p.amount - t.amount) < 0.005 && p.kind == t.kind &&
        p.category == t.category && p.suspicious == t.suspicious

data class Row(
    val name: String, val n: Int, val valid: Int, val exact: Int, val acceptedWrong: Int,
    val cloudCalls: Int, val p50: Long, val p95: Long, val sources: Map<String, Int>, val wrongDetails: List<String>,
)

object Eval {
    private fun pct(xs: List<Long>, q: Double): Long {
        val s = xs.sorted()
        return s[(ceil(q * s.size).toInt() - 1).coerceIn(0, s.size - 1)]
    }

    fun run(name: String, build: (FakeClock, SimCloud) -> Config): Row {
        val clock = FakeClock(); val cloud = SimCloud(clock)
        val router = Router(build(clock, cloud), clock)
        var valid = 0; var exact = 0; var wrong = 0
        val lat = mutableListOf<Long>(); val src = linkedMapOf<String, Int>(); val details = mutableListOf<String>()
        for (m in Corpus.all) {
            val o = router.route(m.text)
            lat += o.latencyMs; src.merge(o.source, 1, Int::plus)
            if (o.parsed != null) {
                valid++
                if (matches(o.parsed, m.truth)) exact++
                else { wrong++; details += "${m.truth.merchant}: got ${o.parsed.merchant}/${o.parsed.amount}/${o.parsed.kind}/${o.parsed.category}/${o.parsed.suspicious} via ${o.source}" }
            }
        }
        return Row(name, Corpus.all.size, valid, exact, wrong, cloud.seenPrompts.size, pct(lat, 0.5), pct(lat, 0.95), src, details)
    }

    fun table(): List<Row> {
        fun dev(c: FakeClock, a: Availability = Availability.AVAILABLE) = SimDevice(c, a)
        return listOf(
            run("A  device only, strict parse, no checks") { c, _ -> Config(dev(c), lenient = false, grounding = false, retry = false, rules = false) },
            run("B  + lenient JSON extraction + schema") { c, _ -> Config(dev(c), lenient = true, grounding = false, retry = false, rules = false) },
            run("C  + grounding (amount, merchant in text)") { c, _ -> Config(dev(c), grounding = true, retry = false, rules = false) },
            run("D  + one repair retry") { c, _ -> Config(dev(c), retry = true, rules = false) },
            run("E  + rules fallback") { c, _ -> Config(dev(c)) },
            run("F  + cloud fallback (consent, scrubbed)") { c, cl -> Config(dev(c), cl, cloudConsent = true) },
            run("G  F, but device unavailable (old phone)") { c, cl -> Config(dev(c, Availability.UNAVAILABLE), cl, cloudConsent = true) },
            run("H  device unavailable, no consent (rules only)") { c, cl -> Config(dev(c, Availability.UNAVAILABLE), cl, cloudConsent = false) },
        )
    }

    fun report(rows: List<Row> = table()): String = buildString {
        appendLine("Simulated model failure mix over ${Corpus.all.size} synthetic bank messages (measures the reliability layer, not a real model)")
        appendLine("%-48s %5s %6s %7s %6s %5s %5s".format("config", "valid", "exact", "wrongOK", "cloud", "p50", "p95"))
        rows.forEach {
            appendLine("%-48s %2d/%2d %3d/%2d %7d %6d %4dms %4dms".format(it.name, it.valid, it.n, it.exact, it.n, it.acceptedWrong, it.cloudCalls, it.p50, it.p95))
        }
        appendLine()
        appendLine("columns: valid = returned a result; exact = every field matches truth; wrongOK = accepted but wrong")
        rows.forEach { r ->
            appendLine(); appendLine("${r.name.take(2).trim()} sources: ${r.sources}")
            r.wrongDetails.forEach { appendLine("   accepted wrong -> $it") }
        }
    }

    private fun q(x: String) = "\"" + x.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""
    private fun pj(p: Parsed?) = if (p == null) "null" else
        "{\"merchant\":${q(p.merchant)},\"amount\":${p.amount},\"kind\":${q(p.kind)},\"category\":${q(p.category)},\"suspicious\":${p.suspicious}}"

    /** Per-message, per-config outcomes from the same router and configs as [table], as JSON for the docs pages. */
    fun dump(): String {
        fun dev(c: FakeClock, a: Availability = Availability.AVAILABLE) = SimDevice(c, a)
        val cfgs = listOf<Pair<String, (FakeClock, SimCloud) -> Config>>(
            "A" to { c, _ -> Config(dev(c), lenient = false, grounding = false, retry = false, rules = false) },
            "B" to { c, _ -> Config(dev(c), lenient = true, grounding = false, retry = false, rules = false) },
            "C" to { c, _ -> Config(dev(c), grounding = true, retry = false, rules = false) },
            "D" to { c, _ -> Config(dev(c), retry = true, rules = false) },
            "E" to { c, _ -> Config(dev(c)) },
            "F" to { c, cl -> Config(dev(c), cl, cloudConsent = true) },
            "G" to { c, cl -> Config(dev(c, Availability.UNAVAILABLE), cl, cloudConsent = true) },
            "H" to { c, cl -> Config(dev(c, Availability.UNAVAILABLE), cl, cloudConsent = false) },
        )
        val sb = StringBuilder("{\"messages\":[")
        Corpus.all.forEachIndexed { i, m -> if (i > 0) sb.append(','); sb.append("{\"text\":${q(m.text)},\"truth\":${pj(m.truth)}}") }
        sb.append("],\"configs\":{")
        cfgs.forEachIndexed { ci, (name, build) ->
            val clock = FakeClock(); val cloud = SimCloud(clock); val router = Router(build(clock, cloud), clock)
            if (ci > 0) sb.append(',')
            sb.append("${q(name)}:[")
            Corpus.all.forEachIndexed { i, m ->
                val o = router.route(m.text)
                if (i > 0) sb.append(',')
                sb.append("{\"parsed\":${pj(o.parsed)},\"source\":${q(o.source)},\"ms\":${o.latencyMs},\"ok\":${o.parsed != null && matches(o.parsed, m.truth)},")
                sb.append("\"attempts\":[${o.attempts.joinToString(",") { "{\"stage\":${q(it.stage)},\"outcome\":${q(it.outcome)}}" }}]}")
            }
            sb.append(']')
        }
        return sb.append("}}").toString()
    }
}
