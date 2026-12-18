package com.salarybook

import com.salarybook.domain.salary.SalaryModeValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SalaryModeValidatorTest {

    private fun validate(
        salaryType: String,
        monthly: Double = 0.0,
        hourly: Double = 0.0,
        daily: Double = 0.0,
        weekly: Double = 0.0,
        piece: Double = 0.0,
        monthlyDays: Double = 21.75,
        weeklyDays: Double = 7.0,
        standardHours: Double = 8.0
    ): String? = SalaryModeValidator.validate(
        salaryType = salaryType,
        monthlySalary = monthly,
        hourlyRate = hourly,
        dailyRate = daily,
        weeklyRate = weekly,
        pieceRate = piece,
        monthlyAllocationDays = monthlyDays,
        weeklyAllocationDays = weeklyDays,
        standardHoursPerDay = standardHours
    )

    @Test
    fun zeroSalaryRateIsRejectedForAllStandardTypes() {
        assertEquals(
            SalaryModeValidator.INVALID_SALARY_STANDARD_MESSAGE,
            validate("MONTHLY", monthly = 0.0)
        )
        assertEquals(
            SalaryModeValidator.INVALID_SALARY_STANDARD_MESSAGE,
            validate("BASE_OVERTIME", monthly = 0.0)
        )
        assertEquals(
            SalaryModeValidator.INVALID_SALARY_STANDARD_MESSAGE,
            validate("HOURLY", hourly = 0.0)
        )
        assertEquals(
            SalaryModeValidator.INVALID_SALARY_STANDARD_MESSAGE,
            validate("DAILY", daily = 0.0)
        )
    }

    @Test
    fun positiveSalaryRatesAreAccepted() {
        assertNull(validate("MONTHLY", monthly = 6000.0))
        assertNull(validate("BASE_OVERTIME", monthly = 2380.0, monthlyDays = 21.75))
        assertNull(validate("HOURLY", hourly = 20.0))
        assertNull(validate("DAILY", daily = 200.0))
    }

    @Test
    fun baseOvertimeRequiresPositiveAllocationDays() {
        assertEquals(
            SalaryModeValidator.INVALID_MONTHLY_DAYS_MESSAGE,
            validate("BASE_OVERTIME", monthly = 2380.0, monthlyDays = 0.0)
        )
    }

    @Test
    fun legacyAndMixedTypesAreValidated() {
        assertEquals(
            SalaryModeValidator.INVALID_SALARY_STANDARD_MESSAGE,
            validate("WEEKLY", weekly = 0.0)
        )
        assertEquals(
            SalaryModeValidator.INVALID_WEEKLY_DAYS_MESSAGE,
            validate("WEEKLY", weekly = 1000.0, weeklyDays = 0.0)
        )
        assertEquals(
            SalaryModeValidator.INVALID_SALARY_STANDARD_MESSAGE,
            validate("PIECEWORK", piece = 0.0)
        )
        assertEquals(
            SalaryModeValidator.INVALID_MIXED_MESSAGE,
            validate("MIXED")
        )
        assertNull(validate("MIXED", monthly = 3000.0))
    }

    @Test
    fun standardHoursMustBePositive() {
        assertEquals(
            SalaryModeValidator.INVALID_STANDARD_HOURS_MESSAGE,
            validate("HOURLY", hourly = 20.0, standardHours = 0.0)
        )
    }

    @Test
    fun rawValueValidationRejectsNegativeAndNonFiniteNumbers() {
        assertEquals(
            SalaryModeValidator.INVALID_NUMBER_MESSAGE,
            SalaryModeValidator.validateRawValues(listOf(1.0, -1.0))
        )
        assertEquals(
            SalaryModeValidator.INVALID_NUMBER_MESSAGE,
            SalaryModeValidator.validateRawValues(listOf(1.0, Double.NaN))
        )
        assertNull(SalaryModeValidator.validateRawValues(listOf(1.0, 0.0)))
    }
}