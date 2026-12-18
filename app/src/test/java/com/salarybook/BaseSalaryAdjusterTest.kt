package com.salarybook

import com.salarybook.data.local.WorkRecordEntity
import com.salarybook.domain.report.ReportExporter
import com.salarybook.domain.report.SalarySlipExporter
import com.salarybook.domain.salary.BaseSalaryAdjuster
import com.salarybook.domain.salary.ChineseHolidayCalendar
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
    fun currentMonth_partialAttendance_deductsOnlyElapsedMissingDays() {
        val records = listOf(
            record(1, "2026-12-16"),
            record(2, "2026-12-17"),
            record(3, "2026-12-18")
        )

        val adjusted = BaseSalaryAdjuster.adjustAll(records, LocalDate.of(2026, 12, 18))

        // 截至 12-18 共 14 个应出勤工作日（含已打卡的今天），缺 11 天
        assertEquals(1176.27, adjusted.sumOf { it.normalPay }, 0.001)
    }

    @Test
    fun manualAbsentToday_deductsOneDailyRate() {
        val records = listOf(
            record(1, "2026-12-16"),
            record(2, "2026-12-17")
        )
        val today = LocalDate.of(2026, 12, 18)
        val withoutMark = BaseSalaryAdjuster.adjustAll(records, today)
        val withMark = BaseSalaryAdjuster.adjustAll(
            records = records,
            today = today,
            absentDays = setOf(today)
        )

        // 今天尚未录工时原本不算缺勤；手动标记缺勤后扣减一天
        assertEquals(1176.27, withoutMark.sumOf { it.normalPay }, 0.001)
        assertEquals(1066.84, withMark.sumOf { it.normalPay }, 0.001)
    }

    @Test
    fun manualAbsentFutureDay_isDeductedOnlyAfterDateArrives() {
        val records = listOf(
            record(1, "2026-12-16"),
            record(2, "2026-12-17")
        )
        val tomorrow = LocalDate.of(2026, 12, 18)
        val adjusted = BaseSalaryAdjuster.adjustAll(
            records = records,
            today = LocalDate.of(2026, 12, 17),
            absentDays = setOf(tomorrow)
        )

        // 12-17 当天已出勤，截至 12-17 无缺勤吗？1-15 共 11 个工作日缺勤
        assertEquals(1176.27, adjusted.sumOf { it.normalPay }, 0.001)
    }

    @Test
    fun missingDates_includesAutomaticAndManualAbsence_andRespectsRestDays() {
        val records = listOf(
            record(1, "2026-12-16"),
            record(2, "2026-12-17")
        )
        val today = LocalDate.of(2026, 12, 18)
        val rest = LocalDate.of(2026, 12, 15)

        val missing = BaseSalaryAdjuster.missingDates(
            records = records,
            month = java.time.YearMonth.of(2026, 12),
            today = today,
            restDays = setOf(rest),
            absentDays = setOf(today)
        )

        assertEquals(true, today in missing)
        assertEquals(false, rest in missing)
        assertEquals(false, LocalDate.of(2026, 12, 16) in missing)
        assertEquals(11, missing.size) // 原 12 个缺勤工作日，去掉休息日后 11 个，含手动缺勤的今天
    }

    @Test
    fun reportAndSlip_receiveManualAbsentDays() {
        val records = listOf(
            record(1, "2026-12-16"),
            record(2, "2026-12-17")
        )
        val today = LocalDate.of(2026, 12, 18)
        val data = ReportExporter.buildData(
            profileName = "底薪 + 加班费",
            startDate = LocalDate.of(2026, 12, 1),
            endDate = LocalDate.of(2026, 12, 31),
            records = records,
            today = today,
            absentDays = setOf(today)
        )
        assertEquals(1066.84, data.totals.normalPay, 0.001)

        val slips = SalarySlipExporter.buildMonthlySlips(
            profileName = "底薪 + 加班费",
            personalProfile = null,
            months = listOf(java.time.YearMonth.of(2026, 12)),
            records = records,
            absentDays = setOf(today)
        )
        assertEquals(1066.84, slips.single().basicPay, 0.001)
    }

    @Test
    fun dailyBaseDisplay_notInflatedByMonthlyAdjustment() {
        val records = listOf(
            record(1, "2026-12-16", overtimePay = 61.55).copy(normalMinutes = 480, overtimeMinutes = 180),
            record(2, "2026-12-17", overtimePay = 82.07).copy(normalMinutes = 480, overtimeMinutes = 240),
            record(3, "2026-12-18", overtimePay = 61.55).copy(normalMinutes = 480, overtimeMinutes = 180)
        )

        // 单日记录保持当天底薪 109.43 + 当天加班费，不因当月缺勤被摊高
        assertEquals(170.98, records[0].totalPay, 0.001)
        assertEquals(191.50, records[1].totalPay, 0.001)
        assertEquals(170.98, records[2].totalPay, 0.001)

        // 月度汇总仍按底薪缺勤规则得到 1176.27
        val data = ReportExporter.buildData(
            profileName = "底薪 + 加班费",
            startDate = LocalDate.of(2026, 12, 1),
            endDate = LocalDate.of(2026, 12, 31),
            records = records,
            today = LocalDate.of(2026, 12, 18)
        )
        assertEquals(1176.27, data.totals.normalPay, 0.001)
    }

    @Test
    fun currentMonth_fullElapsedAttendance_paysFullBaseBeforeMonthEnds() {
        val today = LocalDate.of(2026, 12, 18)
        val elapsed = (1..17).map { LocalDate.of(2026, 12, it) }
            .filter { it.dayOfWeek != DayOfWeek.SATURDAY && it.dayOfWeek != DayOfWeek.SUNDAY }
        val records = elapsed.mapIndexed { index, date ->
            record(index + 1L, date.toString())
        }

        // 今天还没录工时，不把今天算缺勤
        val beforeToday = BaseSalaryAdjuster.adjustAll(records, today)
        assertEquals(2380.0, beforeToday.sumOf { it.normalPay }, 0.001)

        // 今天录了工时后仍为满勤
        val withToday = BaseSalaryAdjuster.adjustAll(
            records + record(99, "2026-12-18"),
            today
        )
        assertEquals(2380.0, withToday.sumOf { it.normalPay }, 0.001)
    }

    @Test
    fun statutoryHolidayWeekdays_areExcludedFromExpectedAttendance() {
        val holidays = listOf(
            "2026-10-01", "2026-10-02", "2026-10-05",
            "2026-10-06", "2026-10-07"
        )
        assertEquals(true, ChineseHolidayCalendar.isStatutoryHoliday(LocalDate.of(2026, 10, 5)))
        assertEquals(false, ChineseHolidayCalendar.isStatutoryHoliday(LocalDate.of(2026, 10, 8)))

        val workdays = weekdaysOf(2026, 10).filter { it.toString() !in holidays }
        val records = workdays.mapIndexed { index, date ->
            record(index + 1L, date.toString())
        }

        val adjusted = BaseSalaryAdjuster.adjustAll(records, LocalDate.of(2026, 11, 10))

        assertEquals(2380.0, adjusted.sumOf { it.normalPay }, 0.001)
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
    fun manualRestDay_excludedFromExpectedAttendance_keepsFullBaseSalary() {
        val weekdays = weekdaysOf(2026, 11)
        val absentDay = weekdays.first()
        val records = weekdays.drop(1).mapIndexed { index, date ->
            record(index + 1L, date.toString())
        }

        val adjusted = BaseSalaryAdjuster.adjustAll(
            records = records,
            today = LocalDate.of(2026, 12, 18),
            restDays = setOf(absentDay)
        )

        assertEquals(2380.0, adjusted.sumOf { it.normalPay }, 0.001)
    }

    @Test
    fun reportAndSlip_receiveRestDays() {
        val weekdays = weekdaysOf(2026, 11)
        val absentDay = weekdays.first()
        val records = weekdays.drop(1).mapIndexed { index, date ->
            record(index + 1L, date.toString())
        }

        val data = ReportExporter.buildData(
            profileName = "底薪 + 加班费",
            startDate = LocalDate.of(2026, 11, 1),
            endDate = LocalDate.of(2026, 11, 30),
            records = records,
            today = LocalDate.of(2026, 12, 18),
            restDays = setOf(absentDay)
        )
        assertEquals(2380.0, data.totals.normalPay, 0.001)

        val slips = SalarySlipExporter.buildMonthlySlips(
            profileName = "底薪 + 加班费",
            personalProfile = null,
            months = listOf(java.time.YearMonth.of(2026, 11)),
            records = records,
            restDays = setOf(absentDay)
        )
        assertEquals(2380.0, slips.single().basicPay, 0.001)
    }

    @Test
    fun legacyWeekdayRecordWithOldSnapshot_stillIncludedInMonthlyBase() {
        val weekdays = weekdaysOf(2026, 11)
        val oldSnapshot = """{"salaryType":"MONTHLY","monthlySalary":2380.0,"monthlyAllocationDays":21.75}"""
        val records = weekdays.mapIndexed { index, date ->
            if (index == 0) record(index + 1L, date.toString(), snapshot = oldSnapshot)
            else record(index + 1L, date.toString())
        }

        val adjusted = BaseSalaryAdjuster.adjustAll(records, LocalDate.of(2026, 12, 18))

        assertEquals(2380.0, adjusted.sumOf { it.normalPay }, 0.001)
        assertEquals(2380.0, adjusted.sumOf { it.totalPay }, 0.001)
    }

    @Test
    fun legacyWeekendRecordWithNormalPay_doesNotAddExtraBase() {
        val records = weekdaysOf(2026, 11).mapIndexed { index, date ->
            record(index + 1L, date.toString())
        } + record(
            id = 99,
            date = "2026-11-29",
            normalPay = 109.43,
            overtimePay = 218.86
        )

        val adjusted = BaseSalaryAdjuster.adjustAll(records, LocalDate.of(2026, 12, 18))
        val sunday = adjusted.first { it.workDate == "2026-11-29" }

        assertEquals(2380.0, adjusted.sumOf { it.normalPay }, 0.001)
        assertEquals(0.0, sunday.normalPay, 0.001)
        assertEquals(218.86, sunday.overtimePay, 0.001)
        assertEquals(218.86, sunday.totalPay, 0.001)
    }

    @Test
    fun legacyExtraRecord_reportAndSlipStillPayOnly2380Base() {
        val weekdays = weekdaysOf(2026, 11)
        val oldSnapshot = """{"salaryType":"MONTHLY","monthlySalary":2380.0,"monthlyAllocationDays":21.75}"""
        val records = weekdays.mapIndexed { index, date ->
            if (index == 0) record(index + 1L, date.toString(), snapshot = oldSnapshot)
            else record(index + 1L, date.toString())
        } + record(
            id = 99,
            date = "2026-11-29",
            normalPay = 109.43,
            overtimePay = 218.86
        )

        val data = ReportExporter.buildData(
            profileName = "底薪 + 加班费",
            startDate = LocalDate.of(2026, 11, 1),
            endDate = LocalDate.of(2026, 11, 30),
            records = records,
            today = LocalDate.of(2026, 12, 18)
        )
        assertEquals(2380.0, data.totals.normalPay, 0.001)

        val slips = SalarySlipExporter.buildMonthlySlips(
            profileName = "底薪 + 加班费",
            personalProfile = null,
            months = listOf(java.time.YearMonth.of(2026, 11)),
            records = records
        )
        assertEquals(2380.0, slips.single().basicPay, 0.001)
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