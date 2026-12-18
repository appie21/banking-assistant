package assistant

import genai.Outcome
import genai.Router
import spend.Categorizer
import spend.Txn
import spend.normalizeMerchant
import java.time.DateTimeException
import java.time.LocalDate

/** One SMS after parsing. [txn] is null when the message is not money movement or could not be parsed. */
data class Ingested(val sms: String, val outcome: Outcome, val txn: Txn?, val note: String)

/**
 * SMS text -> validated structured fields (genai reliability layer) -> ledger transaction (spend module).
 * OTPs, declined payments and due-date reminders carry a kind of "other" and never become transactions.
 */
class SmsIngestor(private val router: Router) {
    private val monthNames = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val dateRe = Regex("\\b(\\d{1,2})-([A-Za-z]{3})\\b")

    /** Date written in the SMS ("03-Dec"), with the year taken from [fallback]; [fallback] if there is none. */
    fun dateIn(sms: String, fallback: LocalDate): LocalDate {
        val m = dateRe.find(sms) ?: return fallback
        val month = monthNames.indexOf(m.groupValues[2].lowercase()) + 1
        if (month == 0) return fallback
        return try { LocalDate.of(fallback.year, month, m.groupValues[1].toInt()) } catch (e: DateTimeException) { fallback }
    }

    fun ingest(sms: String, receivedOn: LocalDate, id: Int): Ingested {
        val out = router.route(sms)
        val p = out.parsed ?: return Ingested(sms, out, null, "could not be parsed safely")
        if (p.kind != "debit" && p.kind != "credit") return Ingested(sms, out, null, "not a transaction (${p.kind})")
        val merchant = normalizeMerchant(p.merchant)
        val paise = Math.round(p.amount * 100)
        val signed = if (p.kind == "debit") -paise else paise
        val txn = Txn(id, dateIn(sms, receivedOn), sms, merchant, signed, Categorizer.categorize(merchant))
        return Ingested(sms, out, txn, "ok")
    }
}

/** Statement history and SMS alerts overlap in real life, so an SMS that matches a known transaction is skipped. */
object LedgerMerge {
    data class Merged(val txns: List<Txn>, val skipped: Int)

    private fun same(a: Txn, b: Txn) =
        a.date == b.date && a.paise == b.paise && (a.merchant.contains(b.merchant) || b.merchant.contains(a.merchant))

    fun merge(history: List<Txn>, fresh: List<Txn>): Merged {
        val kept = mutableListOf<Txn>()
        var skipped = 0
        var nextId = (history.maxOfOrNull { it.id } ?: 0) + 1
        for (t in fresh) {
            if ((history + kept).any { same(it, t) }) { skipped++; continue }
            kept += t.copy(id = nextId++)
        }
        return Merged(history + kept, skipped)
    }
}
