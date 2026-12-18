package dev.arpit.bankingassistant

import assistant.BankingAssistant
import assistant.Built
import assistant.DemoData
import assistant.Ingested
import assistant.LedgerMerge
import assistant.Reply
import assistant.SmsIngestor
import assistant.newAssistant
import genai.Config
import genai.FakeClock
import genai.Router
import genai.SimDevice
import spend.Ledger
import spend.Txn

/** Outcome of pasting one SMS: what the parser did, and whether the ledger changed. */
data class SmsResult(val ingested: Ingested, val added: Boolean, val message: String)

/**
 * Plain Kotlin (no Android types) so it can be unit tested on the JVM.
 * Holds the ledger and the guarded assistant; pasting an SMS merges it into the ledger and rebuilds the assistant.
 * The on-device model is SIMULATED and there is no cloud engine, so nothing leaves the phone.
 */
class AssistantSession {
    private val clock = FakeClock()
    private val ingestor = SmsIngestor(Router(Config(onDevice = SimDevice(clock), cloud = null), clock))
    private var txns: List<Txn>
    private var assistant: BankingAssistant
    private var nextId = 200_000

    val startupMessages: Int
    val startupTransactions: Int
    val startupDuplicates: Int

    init {
        val built = DemoData.build()
        txns = built.ledger.txns
        assistant = newAssistant(built)
        startupMessages = built.ingested.size
        startupTransactions = built.ingested.count { it.txn != null }
        startupDuplicates = built.skippedDuplicates
    }

    val transactionCount: Int get() = txns.size

    fun ask(question: String): Reply = assistant.handle(question)

    fun ingest(sms: String): SmsResult {
        val i = ingestor.ingest(sms, DemoData.today, nextId++)
        val t = i.txn ?: return SmsResult(i, false, "No transaction added: ${i.note}.")
        val merged = LedgerMerge.merge(txns, listOf(t))
        if (merged.skipped > 0) return SmsResult(i, false, "Already in your statement history, so it was not counted twice.")
        txns = merged.txns
        assistant = newAssistant(Built(Ledger(txns), emptyList(), 0))
        return SmsResult(i, true, "Added to the ledger. Ask the assistant about it.")
    }
}
