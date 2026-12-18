package rag

data class ModeReport(
    val mode: String, val hitAt1: Double, val hitAt3: Double, val mrr: Double,
    val refusalCorrect: Double, val wrongRefusal: Double,
)

object Eval {
    fun run(cases: List<EvalCase>, mode: String, retriever: Retriever, minCoverage: Double = 0.5): ModeReport {
        val answerable = cases.filter { it.gold != null }
        val oos = cases.filter { it.gold == null }
        var h1 = 0; var h3 = 0; var rr = 0.0
        for (c in answerable) {
            val gold = Text.norm(c.gold!!)
            val rank = retriever.search(c.question, 5).indexOfFirst { Text.norm(it.chunk.text).contains(gold) }
            if (rank == 0) h1++
            if (rank in 0..2) h3++
            if (rank >= 0) rr += 1.0 / (rank + 1)
        }
        val answerer = Answerer(retriever, minCoverage = minCoverage)
        val okRefusals = oos.count { answerer.ask(it.question).refused }
        val wrongRefusals = answerable.count { answerer.ask(it.question).refused }
        fun d(a: Int, b: Int) = if (b == 0) 0.0 else a.toDouble() / b
        return ModeReport(mode, d(h1, answerable.size), d(h3, answerable.size),
            if (answerable.isEmpty()) 0.0 else rr / answerable.size, d(okRefusals, oos.size), d(wrongRefusals, answerable.size))
    }

    fun ablation(chunks: List<Chunk>, cases: List<EvalCase>): List<ModeReport> {
        val bm25 = Bm25Retriever(chunks)
        val vec = VectorRetriever(chunks, HashingEmbedder())
        return listOf(
            run(cases, "bm25", bm25),
            run(cases, "vector", vec),
            run(cases, "hybrid", HybridRetriever(listOf(bm25, vec))),
        )
    }

    fun table(rs: List<ModeReport>): String = buildString {
        appendLine("mode     hit@1  hit@3  MRR   oos-refused  wrongly-refused")
        for (r in rs) appendLine("%-8s %.2f   %.2f   %.2f  %.2f         %.2f".format(r.mode, r.hitAt1, r.hitAt3, r.mrr, r.refusalCorrect, r.wrongRefusal))
    }
}
