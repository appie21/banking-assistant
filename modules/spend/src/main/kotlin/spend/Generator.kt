package spend

import java.time.LocalDate
import java.util.Random

data class Truth(
    val categoryById: Map<Int, String>,
    val merchantById: Map<Int, String>,
    val recurring: Set<String>,
    val priceChanged: Set<String>,
    val anomalyIds: Set<Int>,
    val duplicateIds: Set<Int>,
)
class Generated(val txns: List<Txn>, val truth: Truth)

/** Seeded synthetic statements for one fictional person, Jul-Dec 2026, with injected problems and known answers. */
object Generator {
    private fun decorate(name: String, r: Random): String = when (r.nextInt(4)) {
        0 -> "UPI-$name-${100000 + r.nextInt(900000)}"
        1 -> "POS $name ${listOf("BANGALORE", "MUMBAI", "PUNE")[r.nextInt(3)]}"
        2 -> "$name*${100000 + r.nextInt(900000)}"
        else -> name
    }

    fun generate(seed: Long = 42): Generated {
        val r = Random(seed)
        val out = mutableListOf<Txn>()
        val cat = mutableMapOf<Int, String>(); val mer = mutableMapOf<Int, String>()
        val anomalies = mutableSetOf<Int>(); val dups = mutableSetOf<Int>()
        var id = 1
        fun add(date: LocalDate, name: String, rupees: Long, paise: Int, truthCat: String, credit: Boolean = false): Int {
            val raw = decorate(name, r)
            val amt = rupees * 100 + paise
            out += Txn(id, date, raw, normalizeMerchant(raw), if (credit) amt else -amt, Categorizer.categorize(normalizeMerchant(raw)))
            cat[id] = truthCat; mer[id] = name
            return id++
        }
        fun d(m: Int, day: Int) = LocalDate.of(2026, m, day)
        for (m in 7..12) {
            add(d(m, 1), "ACME TECH SALARY", 150000, 0, "Income", credit = true)
            add(d(m, 3), "SUNRISE HOMES RENT", 32000, 0, "Rent")
            add(d(m, 5), "NETFLIX", if (m >= 10) 799 else 649, 0, "Subscriptions")
            add(d(m, 7), "SPOTIFY", 119, 0, "Subscriptions")
            add(d(m, 10), "FITZONE GYM", 1500, 0, "Health")
            if (m >= 9) add(d(m, 12), "ICLOUD STORAGE", 75, 0, "Subscriptions")
            add(d(m, 15), "BESCOM ELECTRICITY", 1800L + r.nextInt(800), r.nextInt(100), "Utilities")
            add(d(m, 20), "AIRTEL BROADBAND", 1179, 0, "Utilities")
            repeat(8 + r.nextInt(3)) {
                add(d(m, 1 + r.nextInt(28)), listOf("BIGBASKET", "DMART", "RELIANCE FRESH")[r.nextInt(3)], 300L + r.nextInt(2200), r.nextInt(100), "Groceries")
            }
            repeat(6 + r.nextInt(4)) {
                add(d(m, 1 + r.nextInt(28)), listOf("SWIGGY", "ZOMATO")[r.nextInt(2)], 250L + r.nextInt(650), r.nextInt(100), "Food delivery")
            }
            repeat(2 + r.nextInt(2)) { add(d(m, 1 + r.nextInt(28)), "HP PETROL PUMP", 1500L + r.nextInt(1500), r.nextInt(100), "Fuel") }
            repeat(1 + r.nextInt(3)) {
                add(d(m, 1 + r.nextInt(28)), listOf("AMAZON", "FLIPKART", "MYNTRA")[r.nextInt(3)], 500L + r.nextInt(3500), r.nextInt(100), "Shopping")
            }
            repeat(3 + r.nextInt(4)) { add(d(m, 1 + r.nextInt(28)), "UBER", 120L + r.nextInt(380), r.nextInt(100), "Transport") }
            repeat(3 + r.nextInt(3)) { add(d(m, 1 + r.nextInt(28)), "CHAI POINT", 80L + r.nextInt(120), r.nextInt(100), "Eating out") }
            if (m == 9) add(d(9, 17), "DENTAL CLINIC", 3500, 0, "Health")
        }
        anomalies += add(d(10, 18), "CROMA ELECTRONICS", 84999, 0, "Shopping")
        anomalies += add(d(11, 22), "SWIGGY", 7450, 0, "Food delivery")
        anomalies += add(d(12, 9), "HP PETROL PUMP", 14200, 0, "Fuel")
        add(d(11, 14), "ZOMATO", 612, 37, "Food delivery"); dups += add(d(11, 14), "ZOMATO", 612, 37, "Food delivery")
        add(d(12, 2), "AMAZON", 1299, 0, "Shopping"); dups += add(d(12, 3), "AMAZON", 1299, 0, "Shopping")
        val truth = Truth(
            cat, mer,
            recurring = setOf("NETFLIX", "SPOTIFY", "FITZONE GYM", "ICLOUD STORAGE", "SUNRISE HOMES RENT", "AIRTEL BROADBAND"),
            priceChanged = setOf("NETFLIX"), anomalyIds = anomalies, duplicateIds = dups,
        )
        return Generated(out.sortedWith(compareBy({ it.date }, { it.id })), truth)
    }
}
