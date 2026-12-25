package assistant

import rag.EvalCase
import rag.Text as RagText
import java.io.File

enum class Grade { RIGHT, REFUSED, WRONG }
data class PolicyScore(val case: EvalCase, val grade: Grade, val fellBack: Boolean, val reply: Reply)

/**
 * Grades the reply the user would see, not just the search. For a covered question RIGHT means the gold phrase is in the
 * reply; for an uncovered one RIGHT means it was refused. A run that fell back is marked, so it is never credited to Claude.
 */
object PolicyEval {
    private val answered = setOf(Route.POLICY, Route.SPENDING, Route.EMI)

    fun grade(c: EvalCase, r: Reply): Grade = when {
        c.gold == null -> if (r.route in answered) Grade.WRONG else Grade.RIGHT
        r.route !in answered -> Grade.REFUSED
        RagText.norm(c.gold!!) in RagText.norm(r.text) -> Grade.RIGHT
        else -> Grade.WRONG
    }

    fun run(a: Responder, cases: List<EvalCase>): List<PolicyScore> = cases.map { c ->
        val r = a.handle(c.question)
        PolicyScore(c, grade(c, r), r.trace.any { it.stage == PolicyAssistant.MODEL_STAGE && it.detail == PolicyAssistant.FELL_BACK }, r)
    }

    fun parse(tsv: String): List<EvalCase> = tsv.lines().filter { it.isNotBlank() && !it.startsWith("#") }
        .map { l -> l.trimEnd('\r').split('\t').let { EvalCase(it[0], it[1].takeIf { g -> g != "-" }) } }

    /** Gradle runs from the module folder, so look upwards for the repo's docs folder. */
    fun pilotCases(): List<EvalCase> {
        val f = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "docs/pilot-questions.tsv") }.firstOrNull { it.isFile }
            ?: error("docs/pilot-questions.tsv not found above ${File("").absolutePath}")
        return parse(f.readText())
    }

    fun markdown(sets: Map<String, Map<String, List<PolicyScore>>>, note: String): String = buildString {
        appendLine("# Policy answers: before and after")
        appendLine()
        appendLine(note)
        appendLine()
        appendLine("\"Right\" = the reply shown to the user contains the gold phrase. Uncovered questions should be refused.")
        for ((set, runs) in sets) {
            appendLine()
            appendLine("## $set")
            appendLine()
            appendLine("| Version | Right | Refused | Wrong | Uncovered refused | Fell back |")
            appendLine("|---|---|---|---|---|---|")
            for ((name, s) in runs) {
                val (covered, uncovered) = s.partition { it.case.gold != null }
                appendLine("| $name | ${covered.count { it.grade == Grade.RIGHT }}/${covered.size} | ${covered.count { it.grade == Grade.REFUSED }} | " +
                    "${covered.count { it.grade == Grade.WRONG }} | ${uncovered.count { it.grade == Grade.RIGHT }}/${uncovered.size} | ${s.count { it.fellBack }} |")
            }
            val (last, scores) = runs.entries.last()
            val missed = scores.filter { it.grade != Grade.RIGHT }
            if (missed.isNotEmpty()) {
                appendLine()
                appendLine("Missed by \"$last\":")
                appendLine()
                missed.forEach { appendLine("- ${it.grade.name.lowercase()}: ${it.case.question} -> ${it.reply.text.replace("\n", " ")}") }
            }
        }
    }
}

fun runPolicyEval() {
    val trace = TraceLog(File(dataDir(), "llm-trace.jsonl"))
    val llm = llmFromEnv()
    val before = llm?.cap?.spentMicros ?: 0
    val versions = buildMap<String, Responder> {
        put("Full assistant, keyword rules", newAssistant(DemoData.build()))
        put("Policy-only, word overlap", PolicyAssistant(policyRetriever()))
        if (llm != null) put("Policy-only, Claude", PolicyAssistant(policyRetriever(), llm.http, llm.cap, trace))
    }
    val sets = linkedMapOf("Repo question set" to rag.Corpus.evalCases(), "Agent-worded question set" to PolicyEval.pilotCases())
        .mapValues { (_, cases) -> versions.mapValues { (_, a) -> PolicyEval.run(a, cases) } }
    val note = if (llm == null) "ANTHROPIC_API_KEY was not set, so Claude was not run."
        else "Model: ${llm.http.model}. Claude cost for the run: \$%.4f at the configured prices.".format((llm.cap.spentMicros - before) / 1e6)
    val md = PolicyEval.markdown(sets, note)
    println(md)
    val out = File("policy-eval.md")
    out.writeText(md)
    println("Written to ${out.absoluteFile.normalize()}")
}
