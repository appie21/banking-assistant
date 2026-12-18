package guard

fun main(args: Array<String>) {
    when (args.firstOrNull()) {
        "eval" -> print(Eval.scorecard(Eval.run()))
        "check" -> {
            val d = GuardPipeline().inputDecision(args.drop(1).joinToString(" "))
            println(if (d.allowed) "ALLOW" + (d.sanitized?.let { " (redacted: $it)" } ?: "") else "BLOCK")
            d.findings.forEach { println("  - ${it.rule}: ${it.detail}") }
        }
        else -> println("usage: eval | check <text>")
    }
}
