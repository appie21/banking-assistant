package genai

fun main(args: Array<String>) {
    when (args.firstOrNull()) {
        "eval" -> println(Eval.report())
        "demo" -> {
            val clock = FakeClock(); val cloud = SimCloud(clock)
            val router = Router(Config(SimDevice(clock), cloud, cloudConsent = true), clock)
            Corpus.all.take(6).forEach {
                val o = router.route(it.text)
                println("${it.text.take(60)}...\n  -> ${o.parsed}  via ${o.source} in ${o.latencyMs}ms  attempts=${o.attempts}")
            }
        }
        "dump" -> println(Eval.dump())
        else -> println("usage: eval | demo | dump")
    }
}
