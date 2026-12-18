package rag

import kotlin.math.ln
import kotlin.math.sqrt

fun interface Embedder { fun embed(text: String): FloatArray }

/**
 * Feature-hashing embedder: unigrams + bigrams hashed into [dim] signed buckets with sublinear tf,
 * then L2-normalised. It is lexical, NOT a neural model. The point is the pipeline: swap in a real
 * model (ONNX / ML Kit / an API) by implementing [Embedder]; nothing else changes.
 */
class HashingEmbedder(private val dim: Int = 1024) : Embedder {
    override fun embed(text: String): FloatArray {
        val toks = Text.tokens(text)
        val feats = HashMap<String, Int>()
        toks.forEach { feats.merge(it, 1, Int::plus) }
        toks.zipWithNext { a, b -> feats.merge("$a $b", 1, Int::plus) }
        val v = FloatArray(dim)
        for ((f, c) in feats) {
            val h = mix(f.hashCode())
            val idx = (h ushr 1) % dim
            val sign = if (h and 1 == 0) 1f else -1f
            v[idx] += sign * (1f + ln(c.toFloat()))
        }
        val norm = sqrt(v.sumOf { (it * it).toDouble() }).toFloat()
        if (norm > 0f) for (i in v.indices) v[i] /= norm
        return v
    }

    private fun mix(x: Int): Int {
        var h = x * -0x61c88647
        h = h xor (h ushr 15)
        h *= 0x2c1b3c6d
        h = h xor (h ushr 12)
        return h and Int.MAX_VALUE
    }
}

fun cosine(a: FloatArray, b: FloatArray): Float {
    var s = 0f
    for (i in a.indices) s += a[i] * b[i]
    return s
}
