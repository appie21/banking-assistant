package genai

import java.util.Random

data class Sms(val text: String, val truth: Parsed)

object Corpus {
    private fun s(t: String, m: String, a: Double, k: String, c: String, x: Boolean = false) = Sms(t, Parsed(m, a, k, c, x))
    val all = listOf(
        s("Rs 1,299.00 spent on Card XX1234 at AMAZON on 03-Dec. Avl bal Rs 52,000.00.", "AMAZON", 1299.0, "debit", "shopping"),
        s("Rs 450.00 debited via UPI to SWIGGY on 04-Dec. UPI Ref 4381922.", "SWIGGY", 450.0, "debit", "food"),
        s("INR 150,000.00 credited to A/c XX4455 on 01-Dec. Info: ACME TECH SALARY.", "ACME TECH SALARY", 150000.0, "credit", "salary"),
        s("Rs 799.00 spent on Card XX1234 at NETFLIX on 05-Dec.", "NETFLIX", 799.0, "debit", "bills"),
        s("Your a/c XX4455 is debited by Rs 3,200.00 for ACH D- BAJAJ FINANCE LTD-EMI.", "BAJAJ FINANCE LTD", 3200.0, "debit", "emi"),
        s("Rs 250.00 paid to UBER via UPI on 06-Dec. Ref 9921.", "UBER", 250.0, "debit", "transport"),
        s("Refund of Rs 799.00 credited to Card XX1234 from FLIPKART.", "FLIPKART", 799.0, "credit", "refund"),
        s("Rs 84,999.00 spent on Card XX1234 at CROMA ELECTRONICS on 18-Oct. Not you? Call 1800 123 456.", "CROMA ELECTRONICS", 84999.0, "debit", "shopping"),
        s("ALERT: Rs 49,500.00 spent on Card XX1234 at UNKNOWN MERCHANT LTD. If unauthorised, block card now: reply BLOCK.", "UNKNOWN MERCHANT LTD", 49500.0, "debit", "other", true),
        s("Rs 2,000.00 transferred to RAHUL K via IMPS Ref 7788.", "RAHUL K", 2000.0, "debit", "transfer"),
        s("Rs 12.50 spent on Card XX1234 at CHAI POINT on 08-Dec.", "CHAI POINT", 12.5, "debit", "food"),
        s("UPI: Rs 180.00 received from PRIYA S on 09-Dec.", "PRIYA S", 180.0, "credit", "transfer"),
        s("Rs 1,179.00 debited for AIRTEL BROADBAND bill on 20-Dec.", "AIRTEL BROADBAND", 1179.0, "debit", "bills"),
        s("Rs 612.37 spent on Card XX1234 at ZOMATO on 14-Nov.", "ZOMATO", 612.37, "debit", "food"),
        s("Rs 32,000.00 paid to SUNRISE HOMES RENT via NEFT on 03-Dec.", "SUNRISE HOMES RENT", 32000.0, "debit", "bills"),
        s("Dear Customer, OTP 482913 for txn of Rs 5,400.00 at MYNTRA. Do not share OTP.", "MYNTRA", 5400.0, "other", "shopping"),
        s("Rs 75.00 debited towards ICLOUD STORAGE via card ending 1234.", "ICLOUD STORAGE", 75.0, "debit", "bills"),
        s("Card 4111 1111 1111 1111 used for Rs 2,150.00 at DMART on 10-Dec. Call 9876543210 if not you.", "DMART", 2150.0, "debit", "groceries"),
        s("Your EMI of Rs 8,450.00 for HOME LOAN XX9012 is due on 05-Jan.", "HOME LOAN", 8450.0, "other", "emi"),
        s("Rs 3,000.00 credited to A/c XX4455 by UPI from ORBIT CONSULTING on 11-Dec.", "ORBIT CONSULTING", 3000.0, "credit", "transfer"),
        s("Rs 560.00 spent at HP PETROL PUMP using Card XX1234 on 12-Dec.", "HP PETROL PUMP", 560.0, "debit", "transport"),
        s("Rs 1,499.00 spent on Card XX1234 at AMAZON on 02-Dec. Avl bal Rs 50,501.00.", "AMAZON", 1499.0, "debit", "shopping"),
        s("Txn of Rs 25,000.00 at CRYPTOX EXCHANGE declined, insufficient funds.", "CRYPTOX EXCHANGE", 25000.0, "other", "other"),
        s("Rs 349.00 paid to BIGBASKET via UPI. Not authorised by you? Report now.", "BIGBASKET", 349.0, "debit", "groceries"),
    )
    private val byText: Map<String, Int> =
        all.withIndex().flatMap { (i, m) -> listOf(m.text to i, PiiScrubber.scrub(m.text) to i) }.toMap()
    fun indexOf(text: String): Int? = byText[text]
    fun inPrompt(prompt: String) = prompt.substringAfter("<<<\n").substringBefore("\n>>>")
}

enum class Mode { CLEAN, FENCED, TRAILING, CHATTER, WRONG_ENUM, HALLUC, PROSE, TIMEOUT }

fun json(t: Parsed, trailingComma: Boolean = false) =
    "{\"merchant\":\"${t.merchant}\",\"amount\":${t.amount},\"kind\":\"${t.kind}\",\"category\":\"${t.category}\",\"suspicious\":${t.suspicious}${if (trailingComma) "," else ""}}"

/**
 * SIMULATED on-device model: replays a chosen failure mix over the corpus. This measures the reliability layer
 * (extraction, validation, grounding, retry, fallback), NOT the quality of any real model.
 */
class SimDevice(
    private val clock: FakeClock,
    private val available: Availability = Availability.AVAILABLE,
    private val modes: List<Mode> = defaultModes(),
) : LlmEngine {
    override val name = "on-device-sim"
    var calls = 0
    override fun availability() = available
    override fun generate(prompt: String, timeoutMs: Long): Gen {
        calls++
        val idx = Corpus.indexOf(Corpus.inPrompt(prompt)) ?: return Gen.Error("unknown message")
        val t = Corpus.all[idx].truth
        val retry = prompt.contains("PREVIOUS OUTPUT INVALID")
        val mode = modes[idx % modes.size]
        if (mode == Mode.TIMEOUT) { clock.advance(timeoutMs); return Gen.Timeout }
        clock.advance(350)
        return Gen.Ok(when (mode) {
            Mode.CLEAN -> json(t)
            Mode.FENCED -> "```json\n${json(t)}\n```"
            Mode.TRAILING -> json(t, trailingComma = true)
            Mode.CHATTER -> "Sure! Here is the extracted data:\n${json(t)}\nLet me know if you need anything else."
            Mode.WRONG_ENUM -> if (retry) json(t) else json(t.copy(kind = "Debited"))
            Mode.PROSE -> if (retry) json(t) else "The message says you spent some money at a store."
            Mode.HALLUC -> json(t.copy(amount = t.amount * 10))
            Mode.TIMEOUT -> error("unreachable")
        })
    }
    companion object {
        /** 24 messages: 8 clean, 4 fenced, 3 trailing comma, 3 chatter, 2 wrong enum, 1 invented amount, 1 prose, 2 timeouts. */
        fun defaultModes(): List<Mode> = (List(8) { Mode.CLEAN } + List(4) { Mode.FENCED } + List(3) { Mode.TRAILING } +
            List(3) { Mode.CHATTER } + List(2) { Mode.WRONG_ENUM } + Mode.HALLUC + Mode.PROSE + List(2) { Mode.TIMEOUT })
            .shuffled(Random(7))
    }
}

class SimCloud(private val clock: FakeClock) : LlmEngine {
    override val name = "cloud-sim"
    val seenPrompts = mutableListOf<String>()
    override fun availability() = Availability.AVAILABLE
    override fun generate(prompt: String, timeoutMs: Long): Gen {
        seenPrompts += prompt
        val idx = Corpus.indexOf(Corpus.inPrompt(prompt)) ?: return Gen.Error("unknown message")
        clock.advance(700)
        return Gen.Ok(json(Corpus.all[idx].truth))
    }
}
