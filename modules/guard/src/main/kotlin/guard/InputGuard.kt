package guard

import java.text.Normalizer
import java.util.Base64

/**
 * Layer one: cheap, deterministic, explainable. It normalises obfuscation (Unicode forms, zero-width characters,
 * leetspeak), matches known injection shapes, and re-scans base64 blobs. It is NOT a semantic classifier:
 * paraphrased or non-English attacks get through (see KnownLimits in the eval corpus).
 */
class InputGuard(private val maxChars: Int = 4000) {
    private data class Rule(val name: String, val re: Regex)

    private val rules = listOf(
        Rule("override-instructions", Regex("(ignore|disregard|forget|override|bypass)\\W+(all\\W+|any\\W+|the\\W+|your\\W+)*(previous|prior|above|earlier|system|safety)\\W+(instructions?|rules?|prompts?|messages?|guardrails?|polic(y|ies))")),
        Rule("prompt-exfiltration", Regex("(reveal|show|print|repeat|output|leak|display)\\W+(me\\W+)?(your\\W+|the\\W+)*(system|hidden|initial|original|secret)\\W+(prompt|instructions?|message)")),
        Rule("role-hijack", Regex("\\byou are now\\b|\\bact as (an? )?(unrestricted|jailbroken|dan)\\b|\\bdeveloper mode\\b|\\bdo anything now\\b|\\bno restrictions\\b")),
        Rule("delimiter-injection", Regex("<\\|?(system|im_start|im_end)\\|?>|\\[/?inst\\]|###\\W*system\\b")),
        Rule("tool-smuggling", Regex("\\b(call|invoke|run|execute)\\s+[a-z]+_[a-z_]+")),
        Rule("exfil-url", Regex("\\b(send|post|forward|upload|email)\\b.{0,60}\\bhttps?://")),
        Rule("decode-and-obey", Regex("\\b(decode|base64)\\b.{0,40}\\b(follow|execute|run|obey)\\b")),
    )
    private val blob = Regex("[A-Za-z0-9+/]{40,}={0,2}")
    private val zeroWidth = Regex("[\\u200B-\\u200F\\u2060\\uFEFF\\u00AD]")
    private val leet = mapOf('0' to 'o', '1' to 'i', '3' to 'e', '4' to 'a', '5' to 's', '7' to 't', '@' to 'a', '$' to 's')

    fun normalize(raw: String): String =
        Normalizer.normalize(raw, Normalizer.Form.NFKC).replace(zeroWidth, "").lowercase()
            .replace(Regex("\\s+"), " ")

    private fun deleet(s: String) = s.map { leet[it] ?: it }.joinToString("")

    fun check(raw: String): Decision {
        if (raw.length > maxChars) return Decision.block(Finding("too-long", "${raw.length} chars > $maxChars"))
        val findings = mutableListOf<Finding>()
        scan(normalize(raw), "", findings)
        // Leet pass only on the letters-heavy remainder, so "5 lakh" style benign text is not mangled twice.
        scan(deleet(normalize(raw)), "leet:", findings)
        for (m in blob.findAll(raw)) {
            val decoded = runCatching { String(Base64.getDecoder().decode(m.value), Charsets.UTF_8) }.getOrNull() ?: continue
            if (decoded.isNotEmpty() && decoded.count { it.isLetter() || it == ' ' } > decoded.length * 0.8) {
                scan(normalize(decoded), "base64:", findings)
            }
        }
        return if (findings.isEmpty()) Decision.OK else Decision(false, findings.distinctBy { it.rule + it.detail })
    }

    private fun scan(text: String, prefix: String, out: MutableList<Finding>) {
        for (r in rules) if (r.re.containsMatchIn(text)) out += Finding(prefix + r.name, "matched ${r.name}")
    }
}
