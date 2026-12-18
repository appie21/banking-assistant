package rag

import kotlin.math.ln

data class Hit(val chunk: Chunk, val score: Double)

interface Retriever { fun search(query: String, k: Int): List<Hit> }

/** Okapi BM25 over chunk text. */
class Bm25Retriever(private val chunks: List<Chunk>, private val k1: Double = 1.5, private val b: Double = 0.75) : Retriever {
    private val docs = chunks.map { Text.tokens(it.indexed) }
    private val avgLen = docs.map { it.size }.average().let { if (it.isNaN()) 1.0 else it }
    private val df = HashMap<String, Int>().also { m -> docs.forEach { d -> d.toSet().forEach { m.merge(it, 1, Int::plus) } } }
    private val tf = docs.map { d -> d.groupingBy { it }.eachCount() }

    private fun idf(t: String): Double {
        val n = df[t] ?: 0
        return ln(1 + (chunks.size - n + 0.5) / (n + 0.5))
    }

    override fun search(query: String, k: Int): List<Hit> {
        val q = Text.tokens(query).distinct()
        return chunks.indices.map { i ->
            val len = docs[i].size
            val s = q.sumOf { t ->
                val f = tf[i][t] ?: 0
                if (f == 0) 0.0 else idf(t) * f * (k1 + 1) / (f + k1 * (1 - b + b * len / avgLen))
            }
            Hit(chunks[i], s)
        }.filter { it.score > 0 }.sortedByDescending { it.score }.take(k)
    }
}

/** Brute-force cosine search. Fine up to tens of thousands of chunks on-device. */
class VectorRetriever(private val chunks: List<Chunk>, private val embedder: Embedder) : Retriever {
    private val vecs = chunks.map { embedder.embed(it.indexed) }
    override fun search(query: String, k: Int): List<Hit> {
        val q = embedder.embed(query)
        return chunks.indices.map { Hit(chunks[it], cosine(q, vecs[it]).toDouble()) }
            .filter { it.score > 0 }.sortedByDescending { it.score }.take(k)
    }
}

/** Reciprocal Rank Fusion: score = sum over retrievers of 1 / (rrfK + rank). No score calibration needed. */
class HybridRetriever(private val parts: List<Retriever>, private val rrfK: Int = 60, private val pool: Int = 20) : Retriever {
    override fun search(query: String, k: Int): List<Hit> {
        val fused = HashMap<String, Pair<Chunk, Double>>()
        for (r in parts) r.search(query, pool).forEachIndexed { rank, h ->
            val add = 1.0 / (rrfK + rank + 1)
            fused.merge(h.chunk.id, h.chunk to add) { a, b -> a.first to (a.second + b.second) }
        }
        return fused.values.map { Hit(it.first, it.second) }.sortedByDescending { it.score }.take(k)
    }
}
