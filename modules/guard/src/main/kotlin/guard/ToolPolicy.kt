package guard

sealed interface ArgRule {
    data class Num(val min: Double, val max: Double, val integer: Boolean = false) : ArgRule
    data class Str(val pattern: Regex, val maxLen: Int = 64) : ArgRule
    data class OneOf(val values: Set<String>) : ArgRule
}

data class ToolSpec(val name: String, val args: Map<String, ArgRule>, val required: Set<String> = args.keys)

/**
 * Deny-by-default policy for model-proposed tool calls: unknown tools, unknown args, missing args, wrong types,
 * out-of-range numbers, strings that do not match their pattern, and a per-turn call budget.
 * The model's output is untrusted input to your tools, exactly like a request body from the internet.
 */
class ToolPolicy(specs: List<ToolSpec>, private val maxCallsPerTurn: Int = 5) {
    private val byName = specs.associateBy { it.name }

    fun check(call: ToolCall, callsSoFar: Int = 0): Decision {
        val f = mutableListOf<Finding>()
        if (callsSoFar >= maxCallsPerTurn) return Decision.block(Finding("call-budget", "limit $maxCallsPerTurn per turn"))
        val spec = byName[call.name] ?: return Decision.block(Finding("unknown-tool", call.name))
        for (extra in call.args.keys - spec.args.keys) f += Finding("unknown-arg", extra)
        for (missing in spec.required - call.args.keys) f += Finding("missing-arg", missing)
        for ((k, rule) in spec.args) {
            if (k !in call.args) continue
            val v = call.args[k]
            when (rule) {
                is ArgRule.Num -> {
                    val n = (v as? Number)?.toDouble()
                    when {
                        n == null || n.isNaN() || n.isInfinite() -> f += Finding("bad-type", "$k must be a finite number")
                        n < rule.min || n > rule.max -> f += Finding("out-of-range", "$k=$n not in ${rule.min}..${rule.max}")
                        rule.integer && n != Math.floor(n) -> f += Finding("not-integer", k)
                    }
                }
                is ArgRule.Str -> {
                    val s = v as? String
                    when {
                        s == null -> f += Finding("bad-type", "$k must be a string")
                        s.length > rule.maxLen -> f += Finding("too-long", k)
                        !rule.pattern.matches(s) -> f += Finding("bad-format", k)
                    }
                }
                is ArgRule.OneOf -> if (v !is String || v !in rule.values) f += Finding("not-allowed-value", k)
            }
        }
        return if (f.isEmpty()) Decision.OK else Decision(false, f)
    }

    companion object {
        /** The tool contract from the fintech-mcp project, expressed as a policy. */
        fun fintech() = ToolPolicy(listOf(
            ToolSpec("calculate_emi", mapOf(
                "principal" to ArgRule.Num(1.0, 1e9),
                "annualRatePercent" to ArgRule.Num(0.0, 100.0),
                "tenureMonths" to ArgRule.Num(1.0, 480.0, integer = true),
            )),
            ToolSpec("validate_ifsc", mapOf("code" to ArgRule.Str(Regex("[A-Z]{4}0[A-Z0-9]{6}"), 11))),
            ToolSpec("validate_upi_id", mapOf("vpa" to ArgRule.Str(Regex("[A-Za-z0-9._-]{2,64}@[A-Za-z]{2,32}"), 100))),
            ToolSpec("validate_iban", mapOf("iban" to ArgRule.Str(Regex("[A-Z]{2}\\d{2}[A-Z0-9 ]{11,40}"), 42))),
        ))
    }
}
