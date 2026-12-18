package genai

class JsonError(msg: String) : Exception(msg)

/** Tiny strict JSON parser (objects, arrays, strings, numbers, booleans, null). No dependencies. */
object Json {
    fun parseObject(s: String): Map<String, Any?> {
        val p = P(s)
        val v = p.value()
        p.ws()
        if (p.i != s.length) throw JsonError("trailing characters at ${p.i}")
        @Suppress("UNCHECKED_CAST")
        return v as? Map<String, Any?> ?: throw JsonError("expected a JSON object")
    }

    private class P(val s: String) {
        var i = 0
        fun peek(): Char? = s.getOrNull(i)
        fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun expect(c: Char) { if (peek() != c) throw JsonError("expected '$c' at $i"); i++ }

        fun value(): Any? {
            ws()
            val c = peek() ?: throw JsonError("unexpected end of input")
            return when {
                c == '{' -> obj()
                c == '[' -> arr()
                c == '"' -> str()
                c == 't' || c == 'f' -> bool()
                c == 'n' -> nul()
                c == '-' || c.isDigit() -> num()
                else -> throw JsonError("unexpected '$c' at $i")
            }
        }
        fun obj(): Map<String, Any?> {
            expect('{'); val m = LinkedHashMap<String, Any?>(); ws()
            if (peek() == '}') { i++; return m }
            while (true) {
                ws()
                if (peek() != '"') throw JsonError("expected a key at $i")
                val k = str(); ws(); expect(':'); m[k] = value(); ws()
                when (peek()) {
                    ',' -> i++
                    '}' -> { i++; return m }
                    else -> throw JsonError("expected ',' or '}' at $i")
                }
            }
        }
        fun arr(): List<Any?> {
            expect('['); val l = mutableListOf<Any?>(); ws()
            if (peek() == ']') { i++; return l }
            while (true) {
                l += value(); ws()
                when (peek()) {
                    ',' -> i++
                    ']' -> { i++; return l }
                    else -> throw JsonError("expected ',' or ']' at $i")
                }
            }
        }
        fun str(): String {
            expect('"'); val sb = StringBuilder()
            while (true) {
                val c = peek() ?: throw JsonError("unterminated string")
                i++
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        val e = peek() ?: throw JsonError("bad escape"); i++
                        when (e) {
                            '"' -> sb.append('"'); '\\' -> sb.append('\\'); '/' -> sb.append('/')
                            'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r')
                            'b' -> sb.append('\b'); 'f' -> sb.append('\u000c')
                            'u' -> {
                                if (i + 4 > s.length) throw JsonError("bad unicode escape")
                                sb.append(s.substring(i, i + 4).toIntOrNull(16)?.toChar() ?: throw JsonError("bad unicode escape")); i += 4
                            }
                            else -> throw JsonError("bad escape '\\$e'")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }
        fun num(): Double {
            val m = Regex("-?\\d+(\\.\\d+)?([eE][+-]?\\d+)?").matchAt(s, i) ?: throw JsonError("bad number at $i")
            i += m.value.length
            return m.value.toDouble()
        }
        fun bool(): Boolean = when {
            s.startsWith("true", i) -> { i += 4; true }
            s.startsWith("false", i) -> { i += 5; false }
            else -> throw JsonError("bad literal at $i")
        }
        fun nul(): Any? { if (!s.startsWith("null", i)) throw JsonError("bad literal at $i"); i += 4; return null }
    }
}

/** Pulls the JSON object out of messy model output: code fences, chatter, trailing commas. */
object StructuredParser {
    fun extract(text: String): String {
        val t = text.replace("```json", "").replace("```", "")
        val start = t.indexOf('{')
        if (start < 0) return t.trim()
        var depth = 0; var inStr = false; var esc = false
        for (k in start until t.length) {
            val c = t[k]
            if (inStr) { if (esc) esc = false else if (c == '\\') esc = true else if (c == '"') inStr = false; continue }
            when (c) {
                '"' -> inStr = true
                '{' -> depth++
                '}' -> { depth--; if (depth == 0) return t.substring(start, k + 1).replace(Regex(",\\s*([}\\]])"), "$1") }
            }
        }
        return t.substring(start).trim()
    }
}
