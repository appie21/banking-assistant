package dev.arpit.fintechmcp.domain

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.pow

data class EmiBreakdown(
    val monthlyEmi: BigDecimal,
    val totalInterest: BigDecimal,
    val totalPayable: BigDecimal,
)

/** Reducing-balance EMI, as used by Indian and UAE retail lenders. */
object EmiCalculator {

    fun calculate(principal: Double, annualRatePercent: Double, tenureMonths: Int): Result<EmiBreakdown> = runCatching {
        require(principal > 0) { "principal must be > 0" }
        require(annualRatePercent in 0.0..100.0) { "annualRatePercent must be between 0 and 100" }
        require(tenureMonths in 1..600) { "tenureMonths must be between 1 and 600" }

        val r = annualRatePercent / 12 / 100
        val emi = if (r == 0.0) {
            principal / tenureMonths
        } else {
            val growth = (1 + r).pow(tenureMonths)
            principal * r * growth / (growth - 1)
        }

        val monthly = emi.money()
        val total = monthly.multiply(BigDecimal(tenureMonths))
        EmiBreakdown(
            monthlyEmi = monthly,
            totalInterest = total.subtract(principal.money()).max(BigDecimal.ZERO),
            totalPayable = total,
        )
    }

    private fun Double.money(): BigDecimal = BigDecimal.valueOf(this).setScale(2, RoundingMode.HALF_EVEN)
}
