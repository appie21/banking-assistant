package spend

fun main(args: Array<String>) {
    when (args.firstOrNull()) {
        "eval" -> println(Eval.report())
        "ask" -> {
            val g = Generator.generate()
            val reply = Agent(Ledger(g.txns)).ask(args.drop(1).joinToString(" "))
            println(reply.answer)
            if (reply.calls.isNotEmpty()) println("[tool: ${reply.calls.joinToString { it.name + it.args }}]")
        }
        else -> println("usage: eval | ask <question>")
    }
}
