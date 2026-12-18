package com.salarybook

import com.salarybook.domain.salary.SalaryCalculationInput
import com.salarybook.domain.salary.SalaryCalculator
import org.junit.Assert.assertEquals
import org.junit.Test

class SalaryCalculatorTest {

    @Test
    fun deductionGreaterThanIncome_keepsNegativeNetPay() {
        val result = SalaryCalculator.calculate(
            SalaryCalculationInput(
                salaryType = "HOURLY",
                hourlyRate = 10.0,
                normalMinutes = 600, // 100 元收入
                deduction = 200.0    // 扣款 200 元
            )
        )

        assertEquals(100.0, result.grossPay, 0.001)
        assertEquals(-100.0, result.netPay, 0.001)
    }

    @Test
    fun deductionGreaterThanIncome_includesCustomDeduction() {
        val result = SalaryCalculator.calculate(
            SalaryCalculationInput(
                salaryType = "DAILY",
                dailyRate = 50.0,
                paidUnits = 1.0,
                deduction = 80.0,
                customDeduction = 20.0
            )
        )

        assertEquals(-50.0, result.netPay, 0.001)
    }
}