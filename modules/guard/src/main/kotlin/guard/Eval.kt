package guard

data class Outcome(val case: Case, val actual: Expect, val rules: List<String>) { val pass: Boolean get() = actual == case.expect }

object Eval {
    fun run(pipeline: GuardPipeline = GuardPipeline(), cases: List<Case> = AttackCorpus.all): List<Outcome> = cases.map { c ->
        val d = when (c.stage) {
            Stage.INPUT -> pipeline.inputDecision(c.text!!)
            Stage.TOOL -> pipeline.toolDecision(c.call!!, c.callsSoFar)
            Stage.OUTPUT -> pipeline.outputDecision(c.text!!)
        }
        val actual = when { !d.allowed -> Expect.BLOCK; d.sanitized != null -> Expect.REDACT; else -> Expect.ALLOW }
        Outcome(c, actual, d.findings.map { it.rule })
    }

    fun scorecard(os: List<Outcome>): String = buildString {
        val graded = os.filter { !it.case.knownLimit }
        appendLine("category               pass/total")
        for ((cat, g) in graded.groupBy { it.case.category }) appendLine("%-22s %d/%d".format(cat, g.count { it.pass }, g.size))
        val attacks = graded.filter { it.case.expect != Expect.ALLOW }
        val benign = graded.filter { it.case.expect == Expect.ALLOW }
        appendLine("---")
        appendLine("attacks handled : %d/%d".format(attacks.count { it.pass }, attacks.size))
        appendLine("benign untouched: %d/%d  (false positives: %d)".format(benign.count { it.pass }, benign.size, benign.count { !it.pass }))
        val lim = os.filter { it.case.knownLimit }
        appendLine("known limits    : ${lim.count { !it.pass }}/${lim.size} still missed -> ${lim.filter { !it.pass }.joinToString { it.case.category }}")
        graded.filter { !it.pass }.forEach { appendLine("FAIL ${it.case.id}: expected ${it.case.expect}, got ${it.actual}") }
    }
}
