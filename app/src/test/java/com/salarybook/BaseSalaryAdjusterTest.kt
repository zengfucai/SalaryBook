package com.salarybook

import com.salarybook.data.local.WorkRecordEntity
import com.salarybook.domain.report.ReportExporter
import com.salarybook.domain.report.SalarySlipExporter
import com.salarybook.domain.salary.BaseSalaryAdjuster
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class BaseSalaryAdjusterTest {

    private val baseSnapshot =
        """{"salaryType":"BASE_OVERTIME","monthlySalary":2380.0,"monthlyAllocationDays":21.75}"""

    private fun record(
        id: Long,
        date: String,
        normalPay: Double = 109.43,
        overtimePay: Double = 0.0,
        snapshot: String = baseSnapshot
    ): WorkRecordEntity = WorkRecordEntity(
        id = id,
        profileId = 1,
        workDate = date,
        normalMinutes = 480,
        overtimeMinutes = if (overtimePay > 0) 60 else 0,
        normalPay = normalPay,
        overtimePay = overtimePay,
        totalPay = normalPay + overtimePay,
        salaryRuleSnapshot = snapshot
    )

    private fun weekdaysOf(year: Int, month: Int): List<LocalDate> =
        (1..LocalDate.of(year, month, 1).lengthOfMonth())
            .map { LocalDate.of(year, month, it) }
            .filter { it.dayOfWeek != DayOfWeek.SATURDAY && it.dayOfWeek != DayOfWeek.SUNDAY }

    @Test
    fun completedMonth_fullWeekdayAttendance_paysFullBaseSalary() {
        val records = weekdaysOf(2026, 11).mapIndexed { index, date ->
            record(index + 1L, date.toString())
        }

        val adjusted = BaseSalaryAdjuster.adjustAll(records, LocalDate.of(2026, 12, 18))

        assertEquals(2380.0, adjusted.sumOf { it.normalPay }, 0.001)
        assertEquals(2380.0, adjusted.sumOf { it.totalPay }, 0.001)
    }

    @Test
    fun completedMonth_oneAbsentWeekday_deductsOneDailyRate() {
        val weekdays = weekdaysOf(2026, 11)
        val records = weekdays.drop(1).mapIndexed { index, date ->
            record(index + 1L, date.toString())
        }

        val adjusted = BaseSalaryAdjuster.adjustAll(records, LocalDate.of(2026, 12, 18))

        assertEquals(2270.57, adjusted.sumOf { it.normalPay }, 0.001)
    }

    @Test
    fun completedMonth_sundayRecordDoesNotIncreaseAttendanceOrDeduct() {
        val records = weekdaysOf(2026, 11).mapIndexed { index, date ->
            record(index + 1L, date.toString())
        } + record(
            id = 99,
            date = "2026-11-29",
            normalPay = 0.0,
            overtimePay = 218.86,
            snapshot = """{"salaryType":"BASE_OVERTIME","monthlySalary":2380.0,"monthlyAllocationDays":21.75}"""
        )

        val adjusted = BaseSalaryAdjuster.adjustAll(records, LocalDate.of(2026, 12, 18))
        val sunday = adjusted.first { it.workDate == "2026-11-29" }

        assertEquals(2380.0, adjusted.filter { it.workDate != "2026-11-29" }.sumOf { it.normalPay }, 0.001)
        assertEquals(0.0, sunday.normalPay, 0.001)
        assertEquals(218.86, sunday.overtimePay, 0.001)
    }

    @Test
    fun currentMonth_partialAttendance_keepsProratedPreview() {
        val records = listOf(
            record(1, "2026-12-16"),
            record(2, "2026-12-17"),
            record(3, "2026-12-18")
        )

        val adjusted = BaseSalaryAdjuster.adjustAll(records, LocalDate.of(2026, 12, 18))

        assertEquals(328.29, adjusted.sumOf { it.normalPay }, 0.001)
    }

    @Test
    fun otherSalaryType_isNotAdjusted() {
        val snapshot = """{"salaryType":"HOURLY","hourlyRate":20.0,"monthlyAllocationDays":21.75}"""
        val records = listOf(record(1, "2026-11-02", normalPay = 160.0, snapshot = snapshot))

        val adjusted = BaseSalaryAdjuster.adjustAll(records, LocalDate.of(2026, 12, 18))

        assertEquals(160.0, adjusted.single().normalPay, 0.001)
    }

    @Test
    fun reportExporter_usesAdjustedBaseSalary() {
        val records = weekdaysOf(2026, 11).mapIndexed { index, date ->
            record(index + 1L, date.toString())
        }

        val data = ReportExporter.buildData(
            profileName = "底薪 + 加班费",
            startDate = LocalDate.of(2026, 11, 1),
            endDate = LocalDate.of(2026, 11, 30),
            records = records,
            today = LocalDate.of(2026, 12, 18)
        )

        assertEquals(2380.0, data.totals.normalPay, 0.001)
    }

    @Test
    fun salarySlip_usesAdjustedBaseSalary() {
        val records = weekdaysOf(2026, 11).mapIndexed { index, date ->
            record(index + 1L, date.toString())
        }

        val slips = SalarySlipExporter.buildMonthlySlips(
            profileName = "底薪 + 加班费",
            personalProfile = null,
            months = listOf(java.time.YearMonth.of(2026, 11)),
            records = records
        )

        assertEquals(2380.0, slips.single().basicPay, 0.001)
    }
}