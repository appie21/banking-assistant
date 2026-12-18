package rag

/** Tokenising + a deliberately tiny stemmer. No external NLP library. */
object Text {
    private val stop = setOf(
        "a", "an", "the", "is", "are", "was", "were", "be", "to", "of", "and", "or", "in", "on", "for", "at", "by",
        "with", "from", "it", "this", "that", "as", "can", "may", "will", "shall", "do", "does", "i", "my", "me",
        "we", "our", "you", "your", "what", "how", "when", "which", "who", "if", "any", "not", "no", "there",
    )
    private val word = Regex("[a-z0-9]+")
    private val suffixes = listOf("ations", "ation", "ments", "ment", "ing", "ies", "ied", "ed", "es", "s")

    fun tokens(text: String): List<String> =
        word.findAll(text.lowercase()).map { it.value }.filter { it !in stop }.map(::stem).toList()

    fun stem(w: String): String {
        if (w.length <= 3 || w.all { it.isDigit() }) return w
        for (suf in suffixes) {
            if (w.endsWith(suf) && w.length - suf.length >= 3) {
                return if (suf == "ies" || suf == "ied") w.dropLast(3) + "y" else w.dropLast(suf.length)
            }
        }
        return w
    }

    fun sentences(text: String): List<String> =
        text.split(Regex("(?<=[.!?])\\s+")).map { it.trim() }.filter { it.isNotEmpty() }

    fun norm(s: String): String = s.lowercase().replace(Regex("\\s+"), " ").trim()
}
