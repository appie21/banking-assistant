package spend

import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.max

data class Recurring(val merchant: String, val count: Int, val lastPaise: Long, val oldPaise: Long?, val newPaise: Long?)
data class Anomaly(val txn: Txn, val score: Double, val typicalPaise: Long)

internal fun median(xs: List<Double>): Double {
    val s = xs.sorted(); val n = s.size
    return if (n % 2 == 1) s[n / 2] else (s[n / 2 - 1] + s[n / 2]) / 2
}

class Ledger(val txns: List<Txn>) {
    val latestMonth: String = txns.maxOf { it.month }
    fun months(): List<String> = txns.map { it.month }.distinct().sorted()
    fun debits(month: String? = null): List<Txn> =
        txns.filter { it.paise < 0 && (month == null || it.month == month) }

    fun categoryTotals(month: String? = null): Map<String, Long> =
        debits(month).groupBy { it.category }.mapValues { e -> e.value.sumOf { it.spent } }
            .entries.sortedByDescending { it.value }.associate { it.key to it.value }

    fun topMerchants(n: Int, month: String? = null): List<Pair<String, Long>> =
        debits(month).groupBy { it.merchant }.map { it.key to it.value.sumOf { t -> t.spent } }
            .sortedByDescending { it.second }.take(n)

    fun trend(category: String): Map<String, Long> =
        months().associateWith { m -> debits(m).filter { it.category == category }.sumOf { it.spent } }

    fun income(month: String): Long = txns.filter { it.paise > 0 && it.month == month }.sumOf { it.paise }
    fun spent(month: String): Long = debits(month).sumOf { it.spent }

    /** Monthly cadence (25..35 day median gap, none outside 20..40) and at most one amount step. */
    fun recurring(): List<Recurring> =
        debits().groupBy { it.merchant }.mapNotNull { (m, list) ->
            val s = list.sortedBy { it.date }
            if (s.size < 3) return@mapNotNull null
            val gaps = s.zipWithNext { a, b -> ChronoUnit.DAYS.between(a.date, b.date) }
            val medGap = gaps.sorted()[gaps.size / 2]
            if (medGap !in 25..35 || gaps.any { it !in 20..40 }) return@mapNotNull null
            val amts = s.map { it.spent }
            val steps = amts.zipWithNext().filter { (a, b) -> abs(b - a).toDouble() / a > 0.02 }
            if (steps.size > 1) return@mapNotNull null
            Recurring(m, s.size, amts.last(), steps.firstOrNull()?.first, steps.firstOrNull()?.second)
        }.sortedBy { it.merchant }

    /** Robust z-score (median/MAD) inside each category, ignoring recurring merchants. */
    fun anomalies(): List<Anomaly> {
        val skip = recurring().map { it.merchant }.toSet()
        return debits().filter { it.merchant !in skip }.groupBy { it.category }.flatMap { (_, list) ->
            if (list.size < 8) return@flatMap emptyList<Anomaly>()
            val amts = list.map { it.spent.toDouble() }
            val med = median(amts)
            var mad = median(amts.map { abs(it - med) })
            if (mad < 1.0) mad = max(1.0, 0.1 * med)
            list.mapNotNull { t ->
                val z = 0.6745 * (t.spent - med) / mad
                if (z > 3.5 && t.spent >= 2.5 * med) Anomaly(t, z, med.toLong()) else null
            }
        }.sortedByDescending { it.score }
    }

    /** Same merchant and exact amount within 3 days: (first, second). */
    fun duplicates(): List<Pair<Txn, Txn>> {
        val out = mutableListOf<Pair<Txn, Txn>>()
        debits().groupBy { it.merchant to it.paise }.values.forEach { g ->
            val s = g.sortedBy { it.date }
            for (i in 1 until s.size) if (ChronoUnit.DAYS.between(s[i - 1].date, s[i].date) <= 3) out.add(s[i - 1] to s[i])
        }
        return out.sortedBy { it.second.date }
    }
}
