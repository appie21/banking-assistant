package guard

/** Validation helpers used by the redactor and tool policy. */
object Checks {
    fun luhn(digits: String): Boolean {
        if (digits.length !in 13..19 || !digits.all { it.isDigit() }) return false
        var sum = 0
        digits.reversed().forEachIndexed { i, c ->
            var d = c - '0'
            if (i % 2 == 1) { d *= 2; if (d > 9) d -= 9 }
            sum += d
        }
        return sum % 10 == 0
    }

    /** ISO 13616 mod-97 check, done digit by digit so no BigInteger is needed. */
    fun iban(raw: String): Boolean {
        val s = raw.replace(" ", "").uppercase()
        if (s.length !in 15..34 || !s.matches(Regex("[A-Z]{2}\\d{2}[A-Z0-9]+"))) return false
        val rearranged = s.substring(4) + s.substring(0, 4)
        var rem = 0
        for (c in rearranged) {
            val v = if (c.isDigit()) (c - '0').toString() else (c - 'A' + 10).toString()
            for (d in v) rem = (rem * 10 + (d - '0')) % 97
        }
        return rem == 1
    }
}
