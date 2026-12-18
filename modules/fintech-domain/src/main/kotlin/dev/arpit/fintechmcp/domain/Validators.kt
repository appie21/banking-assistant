package dev.arpit.fintechmcp.domain

data class Validation(val valid: Boolean, val normalized: String, val reason: String? = null)

/** Format-level checks only — no network calls, no bank lookups. */
object Validators {

    private val IFSC = Regex("^[A-Z]{4}0[A-Z0-9]{6}$")
    private val UPI = Regex("^[a-zA-Z0-9._-]{2,256}@[a-zA-Z][a-zA-Z0-9]{2,64}$")

    /** Expected IBAN lengths for the markets this server cares about; others fall back to 15..34. */
    private val IBAN_LENGTHS = mapOf("AE" to 23, "SA" to 24, "QA" to 29, "BH" to 22, "KW" to 30, "OM" to 23, "GB" to 22, "DE" to 22)

    fun ifsc(input: String): Validation {
        val code = input.trim().uppercase()
        return if (IFSC.matches(code)) {
            Validation(true, code)
        } else {
            Validation(false, code, "Expected 4 letters (bank), '0', then 6 alphanumerics (branch), e.g. HDFC0001234")
        }
    }

    fun upiId(input: String): Validation {
        val vpa = input.trim()
        return if (UPI.matches(vpa)) {
            Validation(true, vpa.lowercase())
        } else {
            Validation(false, vpa, "Expected <handle>@<psp>, e.g. arpit.b@okhdfcbank")
        }
    }

    fun iban(input: String): Validation {
        val iban = input.replace(" ", "").uppercase()
        if (!iban.matches(Regex("^[A-Z]{2}[0-9]{2}[A-Z0-9]+$"))) {
            return Validation(false, iban, "Must start with a 2-letter country code and 2 check digits")
        }
        val expected = IBAN_LENGTHS[iban.take(2)]
        if (expected != null && iban.length != expected) {
            return Validation(false, iban, "${iban.take(2)} IBANs are $expected characters, got ${iban.length}")
        }
        if (iban.length !in 15..34) {
            return Validation(false, iban, "IBAN length must be 15..34, got ${iban.length}")
        }
        return if (mod97(iban.drop(4) + iban.take(4)) == 1) {
            Validation(true, iban.chunked(4).joinToString(" "))
        } else {
            Validation(false, iban, "Check digits failed (ISO 13616 mod-97)")
        }
    }

    /** Streaming mod-97 so we never build a 30+ digit BigInteger. */
    private fun mod97(rearranged: String): Int =
        rearranged.fold(0) { acc, c ->
            val digits = if (c.isLetter()) (c - 'A' + 10).toString() else c.toString()
            digits.fold(acc) { a, d -> (a * 10 + (d - '0')) % 97 }
        }
}
