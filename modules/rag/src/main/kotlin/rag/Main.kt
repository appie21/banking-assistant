package rag

fun main(args: Array<String>) {
    val chunks = Corpus.chunks()
    val retriever = HybridRetriever(listOf(Bm25Retriever(chunks), VectorRetriever(chunks, HashingEmbedder())))
    when (args.firstOrNull()) {
        "eval" -> print(Eval.table(Eval.ablation(chunks, Corpus.evalCases())))
        "ask" -> {
            val a = Answerer(retriever).ask(args.drop(1).joinToString(" "))
            println(a.text)
            a.citations.forEach { println("  [source] ${it.doc} / ${it.section} (${it.chunkId})") }
            println("  coverage=%.2f refused=%b".format(a.coverage, a.refused))
        }
        else -> println("usage: ask <question> | eval   (${chunks.size} chunks indexed)")
    }
}
