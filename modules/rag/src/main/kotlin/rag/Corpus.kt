package rag

object Corpus {
    private fun read(path: String): String =
        Corpus::class.java.getResourceAsStream("/$path")?.bufferedReader()?.readText()
            ?: error("missing resource $path")

    fun load(): List<Document> = read("corpus/index.txt").lines().filter { it.isNotBlank() }.map { file ->
        val text = read("corpus/$file")
        val title = text.lines().first { it.startsWith("# ") }.removePrefix("# ").trim()
        Document(file.removeSuffix(".md"), title, text)
    }

    fun chunks(chunker: Chunker = Chunker()): List<Chunk> = load().flatMap(chunker::chunk)
    fun evalCases(): List<EvalCase> = read("eval.tsv").lines()
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .map { l -> l.split('\t').let { EvalCase(it[0], it[1].takeIf { g -> g != "-" }) } }
}

/** [gold] is a phrase that must appear in a retrieved chunk; null = out-of-scope, should be refused. */
data class EvalCase(val question: String, val gold: String?)
