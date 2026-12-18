package rag

import kotlin.math.sqrt

data class Citation(val chunkId: String, val doc: String, val section: String)
data class Answer(val text: String, val citations: List<Citation>, val refused: Boolean, val coverage: Double)

/**
 * Extractive, grounded answerer. It can only say what the corpus says, and it refuses when the
 * best chunk covers too few of the question's content words. No LLM involved, so it is deterministic and testable.
 */
class Answerer(
    private val retriever: Retriever,
    private val topK: Int = 3,
    private val minCoverage: Double = 0.5,
    private val maxSentences: Int = 2,
) {
    fun ask(question: String): Answer {
        val q = Text.tokens(question).distinct()
        val hits = retriever.search(question, topK)
        val best = hits.firstOrNull() ?: return refuse(0.0)
        val coverage = coverage(q, best.chunk)
        if (q.isEmpty() || coverage < minCoverage) return refuse(coverage)

        val picked = Text.sentences(best.chunk.text)
            .mapIndexed { i, s -> Triple(i, s, sentenceScore(q, s)) }
            .filter { it.third > 0 }
            .sortedByDescending { it.third }.take(maxSentences)
            .sortedBy { it.first }
        if (picked.isEmpty()) return refuse(coverage)

        val c = best.chunk
        return Answer(
            text = picked.joinToString(" ") { it.second },
            citations = listOf(Citation(c.id, c.docTitle, c.heading)),
            refused = false,
            coverage = coverage,
        )
    }

    private fun coverage(q: List<String>, c: Chunk): Double {
        if (q.isEmpty()) return 0.0
        val ct = Text.tokens(c.indexed).toSet()
        return q.count { it in ct }.toDouble() / q.size
    }

    private fun sentenceScore(q: List<String>, s: String): Double {
        val st = Text.tokens(s)
        if (st.isEmpty()) return 0.0
        return q.count { it in st }.toDouble() / sqrt(st.size.toDouble())
    }

    private fun refuse(cov: Double) = Answer(
        "I can't answer that from the policy documents I have.", emptyList(), refused = true, coverage = cov,
    )
}
