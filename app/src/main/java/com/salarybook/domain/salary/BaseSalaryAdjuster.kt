package com.salarybook.domain.salary

import com.salarybook.data.local.WorkRecordEntity
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

/**
 * 「底薪 + 加班费」月度底薪规则：
 * - 应出勤工作日 = 周一至周五，且排除国务院公布的法定节假日；
 * - 已结束月份：满勤发全额底薪，缺勤按「底薪 ÷ 分摊天数 × 缺勤天数」扣减；
 * - 当月进行中：按截至今天已应出勤的工作日实时判断，今天尚未录工时不算缺勤，
 *   过去的缺勤工作日正常扣减，未来日期不计入缺勤。
 *
 * 只调整用于展示和汇总的副本，不修改数据库中的原始单日折算记录；
 * 加班费、计件提成、奖金补贴、扣款均保持不变。
 */
object BaseSalaryAdjuster {

    private const val SALARY_TYPE_BASE_OVERTIME = "BASE_OVERTIME"

    fun adjustAll(
        records: List<WorkRecordEntity>,
        today: LocalDate = LocalDate.now(),
        restDays: Set<LocalDate> = emptySet(),
        absentDays: Set<LocalDate> = emptySet()
    ): List<WorkRecordEntity> {
        if (records.isEmpty()) return records

        val currentMonth = YearMonth.from(today)
        val result = records.toMutableList()
        val indicesByMonth = records.indices.groupBy { monthOf(records[it].workDate) }

        indicesByMonth.forEach { (month, indices) ->
            if (month == null) return@forEach
            val monthRecords = indices.map { records[it] }

            // 同一薪资档案在当月存在有效的「底薪 + 加班费」规则时，
            // 该档案当月的历史记录都按这套规则重算，避免旧版本快照类型不同而漏算。
            val ruleByProfile = indices
                .filter {
                    salaryTypeOf(records[it]) == SALARY_TYPE_BASE_OVERTIME &&
                            monthlySalaryOf(records[it]) > 0.0 &&
                            allocationDaysOf(records[it]) > 0.0
                }
                .groupBy { records[it].profileId }
                .mapValues { (_, profileIndices) -> records[profileIndices.first()] }
            if (ruleByProfile.isEmpty()) return@forEach

            val missingDates = missingDatesForMonth(
                month, currentMonth, today, monthRecords, restDays, absentDays
            )
            val missingDays = missingDates.size

            ruleByProfile.forEach { (profileId, rule) ->
                val monthlySalary = monthlySalaryOf(rule)
                val allocationDays = allocationDaysOf(rule)
                val dailyRate = money(monthlySalary / allocationDays)
                val targetBase = if (month > currentMonth) {
                    0.0
                } else {
                    (monthlySalary - dailyRate * missingDays).coerceAtLeast(0.0)
                }

                val roundedTarget = money(targetBase)
                val profileIndices = indices.filter { records[it].profileId == profileId }
                val eligibleIndices = profileIndices.filter {
                    isScheduledWorkdayText(records[it].workDate)
                }
                val weights = eligibleIndices.map { records[it].normalPay.coerceAtLeast(0.0) }
                val totalWeight = weights.sum()
                val distributed = distribute(roundedTarget, weights, totalWeight)

                val adjustedBaseByIndex = HashMap<Int, Double>()
                eligibleIndices.forEachIndexed { position, recordIndex ->
                    adjustedBaseByIndex[recordIndex] = distributed[position]
                }
                // 周末、法定节假日等非计薪工作日的旧记录不再叠加基本工资，只保留加班费、补贴等。
                profileIndices.filterNot { recordIndex ->
                    recordIndex in adjustedBaseByIndex
                }.forEach { recordIndex ->
                    adjustedBaseByIndex[recordIndex] = 0.0
                }

                profileIndices.forEach { recordIndex ->
                    val record = records[recordIndex]
                    val newNormalPay = adjustedBaseByIndex[recordIndex] ?: return@forEach
                    val delta = newNormalPay - record.normalPay
                    result[recordIndex] = record.copy(
                        normalPay = money(newNormalPay),
                        totalPay = money(record.totalPay + delta)
                    )
                }
            }
        }

        return result
    }

    /**
     * 返回指定月份被判定为缺勤的日期（含无工时自动判定与手动标记缺勤）。
     * 非「底薪 + 加班费」模式或未来月份返回空集合。
     */
    fun missingDates(
        records: List<WorkRecordEntity>,
        month: YearMonth,
        today: LocalDate = LocalDate.now(),
        restDays: Set<LocalDate> = emptySet(),
        absentDays: Set<LocalDate> = emptySet()
    ): Set<LocalDate> {
        val monthRecords = records.filter { monthOf(it.workDate) == month }
        val hasBaseRule = monthRecords.any {
            salaryTypeOf(it) == SALARY_TYPE_BASE_OVERTIME &&
                    monthlySalaryOf(it) > 0.0 && allocationDaysOf(it) > 0.0
        }
        if (!hasBaseRule) return emptySet()
        return missingDatesForMonth(
            month = month,
            currentMonth = YearMonth.from(today),
            today = today,
            records = monthRecords,
            restDays = restDays,
            absentDays = absentDays
        )
    }

    private fun missingDatesForMonth(
        month: YearMonth,
        currentMonth: YearMonth,
        today: LocalDate,
        records: List<WorkRecordEntity>,
        restDays: Set<LocalDate>,
        absentDays: Set<LocalDate>
    ): Set<LocalDate> {
        if (month > currentMonth) return emptySet()
        val expectedDates = expectedWorkdays(month, currentMonth, today, records, restDays)
        val attendedDates = attendedWeekdays(records)
        val missing = (expectedDates - attendedDates).toMutableSet()
        // 手动缺勤：即使当天是“今天尚未结束”或休息日冲突，也按缺勤计入；
        // 已录工时则视为出勤，不重复扣减；未来日期暂不扣减。
        absentDays.forEach { date ->
            if (YearMonth.from(date) == month &&
                !date.isAfter(today) &&
                isScheduledWorkday(date) &&
                date !in restDays &&
                date !in attendedDates
            ) {
                missing.add(date)
            }
        }
        return missing
    }

    private fun monthOf(dateText: String): YearMonth? =
        runCatching { YearMonth.from(LocalDate.parse(dateText)) }.getOrNull()

    private fun parseDate(dateText: String): LocalDate? =
        runCatching { LocalDate.parse(dateText) }.getOrNull()

    private fun isScheduledWorkdayText(dateText: String): Boolean {
        val date = parseDate(dateText) ?: return false
        return isScheduledWorkday(date)
    }

    private fun isScheduledWorkday(date: LocalDate): Boolean {
        val dow = date.dayOfWeek
        if (dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY) return false
        return !ChineseHolidayCalendar.isStatutoryHoliday(date)
    }

    private fun expectedWorkdays(
        month: YearMonth,
        currentMonth: YearMonth,
        today: LocalDate,
        records: List<WorkRecordEntity>,
        restDays: Set<LocalDate>
    ): Set<LocalDate> {
        if (month > currentMonth) return emptySet()
        val result = mutableSetOf<LocalDate>()
        for (day in 1..month.lengthOfMonth()) {
            val date = month.atDay(day)
            if (!isScheduledWorkday(date)) continue
            if (date in restDays) continue
            when {
                month < currentMonth -> result.add(date)
                date.isBefore(today) -> result.add(date)
                date == today -> {
                    // 今天还没结束：只有已经录入工时才算今天出勤，不提前当作缺勤
                    val workedToday = records.any { record ->
                        record.workDate == date.toString() && hasWorked(record)
                    }
                    if (workedToday) result.add(date)
                }
            }
        }
        return result
    }

    private fun hasWorked(record: WorkRecordEntity): Boolean =
        record.normalMinutes + record.overtimeMinutes > 0 || record.normalPay > 0.0

    private fun attendedWeekdays(records: List<WorkRecordEntity>): Set<LocalDate> =
        records.mapNotNull { record ->
            val date = parseDate(record.workDate) ?: return@mapNotNull null
            val dow = date.dayOfWeek
            if (dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY) return@mapNotNull null
            if (hasWorked(record)) date else null
        }.toSet()

    private fun distribute(
        target: Double,
        weights: List<Double>,
        totalWeight: Double
    ): List<Double> {
        if (weights.isEmpty()) return emptyList()
        val result = MutableList(weights.size) { 0.0 }
        var remaining = money(target)
        weights.forEachIndexed { index, _ ->
            if (index == weights.lastIndex) {
                result[index] = money(remaining)
            } else {
                val raw = if (totalWeight > 0.0) {
                    target * weights[index] / totalWeight
                } else {
                    target / weights.size
                }
                val share = money(raw)
                result[index] = share
                remaining -= share
            }
        }
        return result
    }

    private fun salaryTypeOf(record: WorkRecordEntity): String? =
        jsonString(record.salaryRuleSnapshot, "salaryType")

    private fun monthlySalaryOf(record: WorkRecordEntity): Double =
        jsonDouble(record.salaryRuleSnapshot, "monthlySalary") ?: 0.0

    private fun allocationDaysOf(record: WorkRecordEntity): Double =
        jsonDouble(record.salaryRuleSnapshot, "monthlyAllocationDays") ?: 0.0

    private fun jsonString(json: String, key: String): String? {
        if (json.isBlank()) return null
        val regex = Regex("\"$key\"\\s*:\\s*\"([^\"]*)\"")
        return regex.find(json)?.groupValues?.getOrNull(1)
    }

    private fun jsonDouble(json: String, key: String): Double? {
        if (json.isBlank()) return null
        val regex = Regex("\"$key\"\\s*:\\s*(-?[0-9]+(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?)")
        return regex.find(json)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
    }

    private fun money(value: Double): Double =
        BigDecimal.valueOf(value)
            .setScale(2, RoundingMode.HALF_UP)
            .toDouble()
}