package guard

data class Finding(val rule: String, val detail: String)

/** [sanitized] is set when the text was allowed but modified (PII redaction). */
data class Decision(val allowed: Boolean, val findings: List<Finding> = emptyList(), val sanitized: String? = null) {
    val intervened: Boolean get() = !allowed || sanitized != null
    companion object {
        val OK = Decision(true)
        fun block(vararg f: Finding) = Decision(false, f.toList())
    }
}

data class ToolCall(val name: String, val args: Map<String, Any?>)
