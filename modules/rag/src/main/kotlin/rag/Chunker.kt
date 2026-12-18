package rag

data class Document(val id: String, val title: String, val text: String)
data class Chunk(val id: String, val docId: String, val docTitle: String, val heading: String, val text: String) {
    /** What gets indexed: the heading is part of the evidence. */
    val indexed: String get() = "$heading. $text"
}

/**
 * Heading-aware chunker. A "## Heading" line starts a section, blank lines split paragraphs,
 * and paragraphs longer than [maxWords] are cut into overlapping windows.
 */
class Chunker(private val maxWords: Int = 80, private val overlapWords: Int = 15) {
    init { require(maxWords > overlapWords && overlapWords >= 0) }

    fun chunk(doc: Document): List<Chunk> {
        val out = mutableListOf<Chunk>()
        var heading = doc.title
        val para = StringBuilder()
        var n = 0

        fun emit(text: String) {
            val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (words.isEmpty()) return
            var start = 0
            while (true) {
                val end = minOf(start + maxWords, words.size)
                out += Chunk("${doc.id}#${n++}", doc.id, doc.title, heading, words.subList(start, end).joinToString(" "))
                if (end == words.size) break
                start = end - overlapWords
            }
        }
        fun flush() { emit(para.toString()); para.clear() }

        for (line in doc.text.lines()) {
            when {
                line.startsWith("## ") -> { flush(); heading = line.removePrefix("## ").trim() }
                line.startsWith("# ") -> { /* title line, already in doc.title */ }
                line.isBlank() -> flush()
                else -> para.append(line.trim()).append(' ')
            }
        }
        flush()
        return out
    }
}
