package assistant

import genai.Config
import genai.FakeClock
import genai.Router
import genai.SimDevice
import spend.Generator
import spend.Ledger
import java.time.LocalDate

/** Statement history (seeded synthetic) plus SMS alerts parsed by the on-device layer, merged without double counting. */
class Built(val ledger: Ledger, val ingested: List<Ingested>, val skippedDuplicates: Int)

object DemoData {
    val today: LocalDate = LocalDate.of(2026, 12, 18)

    fun build(): Built {
        val history = Generator.generate().txns
        val clock = FakeClock()
        // SIMULATED on-device model (see ondevice-genai); no cloud engine, so nothing leaves the device.
        val router = Router(Config(onDevice = SimDevice(clock), cloud = null), clock)
        val ingestor = SmsIngestor(router)
        val ingested = genai.Corpus.all.mapIndexed { i, s -> ingestor.ingest(s.text, today, 100_000 + i) }
        val merged = LedgerMerge.merge(history, ingested.mapNotNull { it.txn })
        return Built(Ledger(merged.txns), ingested, merged.skipped)
    }
}
