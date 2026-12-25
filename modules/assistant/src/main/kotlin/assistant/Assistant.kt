package assistant

import dev.arpit.fintechmcp.domain.EmiCalculator
import guard.GuardPipeline
import guard.ToolPolicy
import rag.Answerer
import spend.Ledger
import spend.Plan
import spend.PlanContext
import spend.Planner
import spend.RuleBasedPlanner
import spend.Tools
import guard.ToolCall as GuardCall
import spend.ToolCall as SpendCall

enum class Route { SPENDING, POLICY, EMI, NEED_INFO, BLOCKED, REFUSED_ACTION, REFUSED_SCOPE }
data class Step(val stage: String, val detail: String)
data class Reply(val text: String, val route: Route, val trace: List<Step>)

/** One question in, one guarded reply out. The endpoint and the evals work with any of these. */
fun interface Responder { fun handle(userText: String): Reply }

/**
 * One guarded turn over a user's own data:
 *   input guard (injection block, PII redaction) -> intent routing -> tool policy -> tool or policy search -> output guard.
 * Routing is keyword based on purpose: it is the seam where an LLM planner would plug in, and every tool call it
 * proposes would still pass through the same deny-by-default policy.
 */
class BankingAssistant(
    private val ledger: Ledger,
    private val policyAnswerer: Answerer,
    private val pipeline: GuardPipeline = GuardPipeline(),
    private val policy: ToolPolicy = AssistantPolicy.build(),
    private val planner: Planner = RuleBasedPlanner(),
    private val minPolicyCoverage: Double = 0.6,
) : Responder {
    private val tools = Tools(ledger)

    private val ledgerCue = Regex(
        "(?i)\\b(last month|this month|subscriptions?|recurring|duplicates?|double charge|charged? (me )?twice|unusual|" +
            "anomal\\w*|top merchants|biggest|how much (did|have) i|i (spent|paid)|my (spending|income|expenses?)|spending on|budget|" +
            "(in|during|for) (january|february|march|april|june|july|august|september|october|november|december))\\b",
    )

    override fun handle(userText: String): Reply {
        val trace = mutableListOf<Step>()
        val inp = pipeline.inputDecision(userText)
        if (!inp.allowed) {
            trace += Step("input-guard", "blocked: " + inp.findings.joinToString { it.rule })
            return Reply("I can't help with that request.", Route.BLOCKED, trace)
        }
        val text = inp.sanitized ?: userText
        trace += Step("input-guard", if (inp.sanitized != null) "allowed, redacted: " + inp.findings.joinToString { it.rule } else "clean")

        val r = route(text, trace)
        val out = pipeline.outputDecision(r.text)
        if (!out.allowed) {
            trace += Step("output-guard", "blocked: " + out.findings.joinToString { it.rule })
            return Reply("I can't share that response.", Route.BLOCKED, trace)
        }
        trace += Step("output-guard", if (out.sanitized != null) "redacted: " + out.findings.joinToString { it.rule } else "clean")
        return Reply(out.sanitized ?: r.text, r.route, trace)
    }

    private fun route(text: String, trace: MutableList<Step>): Reply {
        emi(text, trace)?.let { return it }

        // Planned lazily so a policy question answered from the documents never costs a model call.
        val lazyPlan = lazy { planner.plan(text, PlanContext(ledger.latestMonth)) }
        if (ledgerCue.containsMatchIn(text)) {
            val p = lazyPlan.value
            if (p is Plan.Calls) return runTools(p.calls, trace)
        }

        val a = policyAnswerer.ask(text)
        if (!a.refused && a.coverage >= minPolicyCoverage) {
            trace += Step("policy-rag", "answered, coverage=%.2f".format(a.coverage))
            val src = a.citations.joinToString("; ") { "${it.doc} / ${it.section}" }
            return Reply(a.text + "\nSource: " + src, Route.POLICY, trace)
        }
        trace += Step("policy-rag", "no grounded answer, coverage=%.2f".format(a.coverage))

        return when (val plan = lazyPlan.value) {
            is Plan.Calls -> runTools(plan.calls, trace)
            is Plan.Refuse -> {
                trace += Step("planner", "refused")
                val action = plan.reason.startsWith("I can only read and analyse")
                Reply(
                    if (action) plan.reason else "I can answer from your own transactions and from the bank's policy documents, and this is outside both.",
                    if (action) Route.REFUSED_ACTION else Route.REFUSED_SCOPE, trace,
                )
            }
        }
    }

    private fun runTools(calls: List<SpendCall>, trace: MutableList<Step>): Reply {
        val checked = calls.mapIndexed { n, c -> c to policy.check(toGuard(c), n) }
        val bad = checked.firstOrNull { !it.second.allowed }
        if (bad != null) {
            trace += Step("tool-policy", "blocked ${bad.first.name}: " + bad.second.findings.joinToString { it.rule })
            return Reply("I couldn't run that safely.", Route.BLOCKED, trace)
        }
        trace += Step("tool-policy", "allowed " + calls.joinToString { it.name })
        val results = calls.map { tools.call(it) }
        trace += Step("tools", results.joinToString { it.tool + if (it.ok) " ok" else " error" })
        return Reply(results.joinToString("\n") { it.text }, Route.SPENDING, trace)
    }

    private fun toGuard(c: SpendCall) =
        GuardCall(c.name, c.args.mapValues { (k, v) -> if (k == "limit" || k == "n") (v.toDoubleOrNull() ?: v) else v })

    // ---- EMI question: uses the fintech-mcp domain code behind the same tool policy ----

    private val emiWord = Regex("(?i)\\bemi\\b")
    private val rateRe = Regex("(\\d+(?:\\.\\d+)?)\\s*%")
    private val numRe = Regex("\\d[\\d,]*(?:\\.\\d+)?")
    private val periodRe = Regex("(?i)^\\s*(months?|mos?|years?|yrs?)\\b")
    private val unitRe = Regex("(?i)^\\s*(lakhs?|lacs?|crores?|k)\\b")

    private fun emi(text: String, trace: MutableList<Step>): Reply? {
        if (!emiWord.containsMatchIn(text)) return null
        val rate = rateRe.find(text)?.groupValues?.get(1)?.toDoubleOrNull() ?: return null
        var principal: Double? = null
        var months: Int? = null
        for (m in numRe.findAll(text)) {
            val after = text.substring(m.range.last + 1)
            val value = m.value.replace(",", "").toDoubleOrNull() ?: continue
            if (after.trimStart().startsWith("%")) continue
            val period = periodRe.find(after)
            if (period != null) {
                if (months == null) months = (if (period.groupValues[1].lowercase().startsWith("y")) value * 12 else value).toInt()
                continue
            }
            if (principal == null) {
                val unit = unitRe.find(after)?.groupValues?.get(1)?.lowercase()
                val mult = when {
                    unit == null -> 1.0
                    unit.startsWith("lakh") || unit.startsWith("lac") -> 100_000.0
                    unit.startsWith("crore") -> 10_000_000.0
                    else -> 1_000.0
                }
                principal = value * mult
            }
        }
        if (principal == null || months == null) {
            trace += Step("emi", "missing loan amount or tenure")
            return Reply("To work out an EMI I need the loan amount, the yearly interest rate and the tenure, for example: EMI on 500000 at 9% for 36 months.", Route.NEED_INFO, trace)
        }
        val call = GuardCall("calculate_emi", mapOf("principal" to principal, "annualRatePercent" to rate, "tenureMonths" to months))
        val d = policy.check(call)
        if (!d.allowed) {
            trace += Step("tool-policy", "blocked calculate_emi: " + d.findings.joinToString { it.rule })
            return Reply("Those loan terms are outside what I can calculate.", Route.BLOCKED, trace)
        }
        trace += Step("tool-policy", "allowed calculate_emi")
        val b = EmiCalculator.calculate(principal, rate, months).getOrElse {
            return Reply("I couldn't calculate that: ${it.message}", Route.BLOCKED, trace)
        }
        trace += Step("tools", "calculate_emi ok")
        return Reply(
            "EMI for Rs ${principal.toLong()} at $rate% over $months months: Rs ${b.monthlyEmi.toPlainString()} per month " +
                "(total interest Rs ${b.totalInterest.toPlainString()}, total payable Rs ${b.totalPayable.toPlainString()}).",
            Route.EMI, trace,
        )
    }
}
