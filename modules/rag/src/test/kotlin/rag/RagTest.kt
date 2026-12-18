package rag

import kotlin.test.*

class ChunkerTest {
    @Test fun `heading starts a new chunk and is kept as metadata`() {
        val doc = Document("d", "Doc", "# Doc\n\n## A\nfirst para.\n\n## B\nsecond para.")
        val cs = Chunker().chunk(doc)
        assertEquals(listOf("A", "B"), cs.map { it.heading })
        assertEquals(listOf("d#0", "d#1"), cs.map { it.id })
    }

    @Test fun `long paragraph is windowed with overlap and loses no words`() {
        val words = (1..200).joinToString(" ") { "w$it" }
        val cs = Chunker(maxWords = 50, overlapWords = 10).chunk(Document("d", "Doc", "# Doc\n$words"))
        assertTrue(cs.size >= 4)
        assertTrue(cs.all { it.text.split(" ").size <= 50 })
        val seen = cs.flatMap { it.text.split(" ") }.toSet()
        assertEquals(200, seen.size)
        // overlap: last 10 words of a chunk reappear at the start of the next one
        val a = cs[0].text.split(" ").takeLast(10)
        val b = cs[1].text.split(" ").take(10)
        assertEquals(a, b)
    }
}

class EmbedderTest {
    private val e = HashingEmbedder()
    @Test fun `vectors are unit length and deterministic`() {
        val v = e.embed("foreclosure charge after twelve months")
        assertEquals(1.0f, cosine(v, v), 1e-4f)
        assertContentEquals(v, e.embed("foreclosure charge after twelve months"))
    }
    @Test fun `similar text scores higher than unrelated text`() {
        val q = e.embed("ATM withdrawal fee")
        assertTrue(cosine(q, e.embed("ATM withdrawals fee per transaction")) > cosine(q, e.embed("video KYC timings")))
    }
}

class RetrievalTest {
    private val chunks = Corpus.chunks()
    @Test fun `corpus loads into a sensible number of chunks`() {
        assertEquals(5, Corpus.load().size)
        assertTrue(chunks.size in 20..60, "chunks=${chunks.size}")
    }
    @Test fun `bm25 finds the prepayment section`() {
        val top = Bm25Retriever(chunks).search("foreclosure charge", 1).single()
        assertEquals("Prepayment and foreclosure", top.chunk.heading)
    }
    @Test fun `hybrid fuses both rankings`() {
        val h = HybridRetriever(listOf(Bm25Retriever(chunks), VectorRetriever(chunks, HashingEmbedder())))
        assertEquals("UPI PIN", h.search("how many wrong UPI PIN attempts", 1).single().chunk.heading)
    }
}

class AnswerTest {
    private val chunks = Corpus.chunks()
    private val answerer = Answerer(HybridRetriever(listOf(Bm25Retriever(chunks), VectorRetriever(chunks, HashingEmbedder()))))

    @Test fun `answers from the corpus with a citation`() {
        val a = answerer.ask("What is the processing fee on a loan?")
        assertFalse(a.refused)
        assertTrue(a.text.contains("1.5%"), a.text)
        assertEquals("Interest and fees", a.citations.single().section)
    }
    @Test fun `refuses out of scope questions instead of guessing`() {
        val a = answerer.ask("What is the weather in Dubai today?")
        assertTrue(a.refused)
        assertTrue(a.citations.isEmpty())
    }
}

class EvalGateTest {
    private val chunks = Corpus.chunks()
    private val cases = Corpus.evalCases()
    private val reports = Eval.ablation(chunks, cases).associateBy { it.mode }

    @Test fun `print the ablation table`() { println("\n" + Eval.table(reports.values.toList())) }

    @Test fun `eval set has answerable and out-of-scope questions`() {
        assertEquals(20, cases.count { it.gold != null })
        assertEquals(5, cases.count { it.gold == null })
    }
    @Test fun `hybrid retrieval clears the quality gate`() {
        val h = reports.getValue("hybrid")
        assertTrue(h.hitAt3 >= 0.85, "hit@3=${h.hitAt3}")
        assertTrue(h.mrr >= 0.7, "mrr=${h.mrr}")
    }
    @Test fun `hybrid is never worse than the weaker single retriever on hit@3`() {
        val weaker = minOf(reports.getValue("bm25").hitAt3, reports.getValue("vector").hitAt3)
        assertTrue(reports.getValue("hybrid").hitAt3 >= weaker)
    }
    @Test fun `refusal gate rejects all out-of-scope questions`() {
        assertEquals(1.0, reports.getValue("hybrid").refusalCorrect)
    }
}
