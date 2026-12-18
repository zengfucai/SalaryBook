package com.salarybook.domain.salary

import java.time.LocalDate

/**
 * 中国法定节假日日历（按国务院办公厅公布的年度放假安排整理）。
 * 用于底薪满勤判断：法定节假日所在日期不计入应出勤工作日。
 */
object ChineseHolidayCalendar {

    private fun range(start: String, end: String): List<LocalDate> {
        val s = LocalDate.parse(start)
        val e = LocalDate.parse(end)
        return generateSequence(s) { it.plusDays(1) }
            .takeWhile { !it.isAfter(e) }
            .toList()
    }

    private fun single(date: String): List<LocalDate> = listOf(LocalDate.parse(date))

    private val HOLIDAYS: Set<LocalDate> = buildSet {
        // 2025 年
        addAll(single("2025-01-01"))
        addAll(range("2025-01-28", "2025-02-04"))
        addAll(range("2025-04-04", "2025-04-06"))
        addAll(range("2025-05-01", "2025-05-05"))
        addAll(range("2025-05-31", "2025-06-02"))
        addAll(range("2025-10-01", "2025-10-08"))

        // 2026 年
        addAll(range("2026-01-01", "2026-01-03"))
        addAll(range("2026-02-15", "2026-02-23"))
        addAll(range("2026-04-04", "2026-04-06"))
        addAll(range("2026-05-01", "2026-05-05"))
        addAll(range("2026-06-19", "2026-06-21"))
        addAll(range("2026-09-25", "2026-09-27"))
        addAll(range("2026-10-01", "2026-10-07"))

        // 2027 年
        addAll(range("2027-01-01", "2027-01-03"))
        addAll(range("2027-02-05", "2027-02-13"))
        addAll(range("2027-04-03", "2027-04-05"))
        addAll(range("2027-05-01", "2027-05-05"))
        addAll(single("2027-06-09"))
        addAll(single("2027-09-15"))
        addAll(range("2027-10-01", "2027-10-07"))
    }

    fun isStatutoryHoliday(date: LocalDate): Boolean = date in HOLIDAYS
}