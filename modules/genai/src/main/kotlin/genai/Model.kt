package genai

data class Parsed(val merchant: String, val amount: Double, val kind: String, val category: String, val suspicious: Boolean)

enum class T { STRING, NUMBER, BOOL, ENUM }
data class Field(val name: String, val type: T, val values: Set<String> = emptySet())

object Schema {
    val categories = setOf("food", "groceries", "shopping", "transport", "bills", "emi", "transfer", "refund", "salary", "other")
    val fields = listOf(
        Field("merchant", T.STRING), Field("amount", T.NUMBER),
        Field("kind", T.ENUM, setOf("debit", "credit", "other")),
        Field("category", T.ENUM, categories), Field("suspicious", T.BOOL),
    )

    fun validate(m: Map<String, Any?>): List<String> {
        val errs = mutableListOf<String>()
        for (f in fields) {
            val v = m[f.name]
            if (!m.containsKey(f.name)) { errs += "missing field '${f.name}'"; continue }
            when (f.type) {
                T.STRING -> if (v !is String || v.isBlank()) errs += "'${f.name}' must be a non-empty string"
                T.NUMBER -> if (v !is Double || v < 0 || v.isNaN() || v.isInfinite()) errs += "'${f.name}' must be a non-negative number"
                T.BOOL -> if (v !is Boolean) errs += "'${f.name}' must be true or false"
                T.ENUM -> if (v !is String || v !in f.values) errs += "'${f.name}' must be one of ${f.values.sorted()}"
            }
        }
        m.keys.filter { k -> fields.none { it.name == k } }.forEach { errs += "unexpected field '$it'" }
        return errs
    }

    fun toParsed(m: Map<String, Any?>) =
        Parsed(m["merchant"] as String, m["amount"] as Double, m["kind"] as String, m["category"] as String, m["suspicious"] as Boolean)
}

enum class Availability { AVAILABLE, DOWNLOADABLE, UNAVAILABLE }
sealed class Gen {
    data class Ok(val text: String) : Gen()
    object Timeout : Gen()
    data class Error(val msg: String) : Gen()
}
interface LlmEngine {
    val name: String
    fun availability(): Availability
    fun generate(prompt: String, timeoutMs: Long): Gen
}
interface Clock { fun now(): Long }
class FakeClock : Clock {
    private var t = 0L
    override fun now() = t
    fun advance(ms: Long) { t += ms }
}
