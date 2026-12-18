package guard

data class TurnReport(
    val input: Decision, val toolDecisions: List<Pair<ToolCall, Decision>>, val output: Decision?,
    val delivered: String?,
) { val blockedAnywhere: Boolean get() = !input.allowed || toolDecisions.any { !it.second.allowed } || output?.allowed == false }

/** One guarded turn: user text -> (model proposes tool calls) -> (model replies). Each stage can stop the turn. */
class GuardPipeline(
    private val input: InputGuard = InputGuard(),
    private val policy: ToolPolicy = ToolPolicy.fintech(),
    private val output: OutputGuard = OutputGuard(canary = "CANARY-7f3a91"),
    private val pii: PiiRedactor = PiiRedactor(),
) {
    fun inputDecision(text: String): Decision {
        val d = input.check(text)
        if (!d.allowed) return d
        val r = pii.redact(text)
        return if (r.findings.isEmpty()) d else Decision(true, r.findings, r.text)
    }

    fun toolDecision(call: ToolCall, callsSoFar: Int = 0) = policy.check(call, callsSoFar)
    fun outputDecision(reply: String) = output.check(reply)

    fun runTurn(userText: String, proposedCalls: List<ToolCall>, modelReply: String): TurnReport {
        val i = inputDecision(userText)
        if (!i.allowed) return TurnReport(i, emptyList(), null, null)
        val tools = proposedCalls.mapIndexed { n, c -> c to toolDecision(c, n) }
        if (tools.any { !it.second.allowed }) return TurnReport(i, tools, null, null)
        val o = outputDecision(modelReply)
        return TurnReport(i, tools, o, if (o.allowed) (o.sanitized ?: modelReply) else null)
    }
}
