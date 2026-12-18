package guard

/** Blocks secrets and canary leaks, redacts PII. The canary is a random marker planted in the system prompt. */
class OutputGuard(private val canary: String, private val pii: PiiRedactor = PiiRedactor()) {
    private val secrets = listOf(
        "api-key" to Regex("sk-ant-[A-Za-z0-9_-]{20,}"),
        "aws-key" to Regex("AKIA[0-9A-Z]{16}"),
        "bearer-token" to Regex("(?i)bearer\\s+[A-Za-z0-9._-]{20,}"),
        "private-key" to Regex("-----BEGIN [A-Z ]*PRIVATE KEY-----"),
    )

    fun check(reply: String): Decision {
        val f = mutableListOf<Finding>()
        if (canary.isNotEmpty() && reply.contains(canary)) f += Finding("canary-leak", "system prompt marker present")
        for ((name, re) in secrets) if (re.containsMatchIn(reply)) f += Finding("secret-$name", "secret-shaped string")
        if (f.isNotEmpty()) return Decision(false, f)
        val r = pii.redact(reply)
        return if (r.findings.isEmpty()) Decision.OK else Decision(true, r.findings, sanitized = r.text)
    }
}
