package dev.arpit.fintechmcp.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EmiCalculatorTest {

    @Test
    fun `home loan 25L at 8_5 percent for 20 years`() {
        val b = EmiCalculator.calculate(2_500_000.0, 8.5, 240).getOrThrow()
        assertEquals("21695.58", b.monthlyEmi.toPlainString())
        assertEquals("5206939.20", b.totalPayable.toPlainString())
        assertEquals("2706939.20", b.totalInterest.toPlainString())
    }

    @Test
    fun `zero interest splits principal evenly`() {
        val b = EmiCalculator.calculate(120_000.0, 0.0, 12).getOrThrow()
        assertEquals("10000.00", b.monthlyEmi.toPlainString())
        assertEquals("0.00", b.totalInterest.toPlainString())
    }

    @Test
    fun `rejects non positive principal`() {
        assertTrue(EmiCalculator.calculate(0.0, 10.0, 12).isFailure)
    }
}

class ValidatorsTest {

    @Test fun `valid ifsc is normalised to upper case`() = assertEquals(Validation(true, "HDFC0001234"), Validators.ifsc(" hdfc0001234 "))
    @Test fun `ifsc fifth char must be zero`() = assertFalse(Validators.ifsc("HDFC1001234").valid)

    @Test fun `valid upi id`() = assertTrue(Validators.upiId("arpit.b@okhdfcbank").valid)
    @Test fun `upi id without psp is invalid`() = assertFalse(Validators.upiId("arpit.b").valid)

    @Test fun `valid uae iban is grouped in fours`() =
        assertEquals(Validation(true, "AE07 0331 2345 6789 0123 456"), Validators.iban("ae07 0331 2345 6789 0123 456"))

    @Test fun `valid uk iban`() = assertTrue(Validators.iban("GB82WEST12345698765432").valid)
    @Test fun `bad check digits fail mod 97`() = assertFalse(Validators.iban("AE080331234567890123456").valid)
    @Test fun `wrong length for country fails`() = assertFalse(Validators.iban("AE07033123456789012345").valid)
}
