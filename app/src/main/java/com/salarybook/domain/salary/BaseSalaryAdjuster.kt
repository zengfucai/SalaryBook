package com.salarybook.domain.salary

import com.salarybook.data.local.WorkRecordEntity
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

/**
 * 「底薪 + 加班费」月度底薪规则：
 * - 当月已结束：满勤（当月所有周一至周五都有工时记录）发全额底薪；
 *   缺勤工作日按「底薪 ÷ 分摊天数 × 缺勤天数」扣减，休息日不出勤不影响底薪。
 * - 当月进行中：先按已出勤工作日的日薪累计预览，最高不超过全额底薪，
 *   等月份结束后再按满勤/缺勤口径结算。
 *
 * 只调整用于展示和汇总的副本，不修改数据库中的原始单日折算记录；
 * 加班费、计件提成、奖金补贴、扣款均保持不变。
 */
object BaseSalaryAdjuster {

    private const val SALARY_TYPE_BASE_OVERTIME = "BASE_OVERTIME"

    fun adjustAll(
        records: List<WorkRecordEntity>,
        today: LocalDate = LocalDate.now()
    ): List<WorkRecordEntity> {
        if (records.isEmpty()) return records

        val currentMonth = YearMonth.from(today)
        val result = records.toMutableList()
        val indicesByMonth = records.indices.groupBy { monthOf(records[it].workDate) }

        indicesByMonth.forEach { (month, indices) ->
            if (month == null) return@forEach
            val monthRecords = indices.map { records[it] }

            val baseIndices = indices.filter { salaryTypeOf(records[it]) == SALARY_TYPE_BASE_OVERTIME }
            if (baseIndices.isEmpty()) return@forEach

            val ruleIndex = baseIndices.firstOrNull {
                monthlySalaryOf(records[it]) > 0.0 && allocationDaysOf(records[it]) > 0.0
            } ?: return@forEach
            val rule = records[ruleIndex]

            val monthlySalary = monthlySalaryOf(rule)
            val allocationDays = allocationDaysOf(rule)
            val dailyRate = money(monthlySalary / allocationDays)
            val expectedWeekdays = countWeekdays(month)
            val attendedWeekdays = attendedWeekdays(monthRecords)

            val targetBase = if (month < currentMonth) {
                val missingDays = (expectedWeekdays - attendedWeekdays).coerceAtLeast(0)
                (monthlySalary - dailyRate * missingDays).coerceAtLeast(0.0)
            } else {
                // 当前月/未来月：不把未到来的日期当作缺勤，先按出勤工作日累计，上限为全额底薪
                baseIndices.sumOf { records[it].normalPay.coerceAtLeast(0.0) }
                    .coerceAtMost(monthlySalary)
            }

            val roundedTarget = money(targetBase)
            val eligibleIndices = baseIndices.filter { isWeekday(records[it].workDate) }
            val weights = eligibleIndices.map { records[it].normalPay.coerceAtLeast(0.0) }
            val totalWeight = weights.sum()
            val distributed = distribute(roundedTarget, weights, totalWeight)

            val adjustedBaseByIndex = HashMap<Int, Double>()
            eligibleIndices.forEachIndexed { position, recordIndex ->
                adjustedBaseByIndex[recordIndex] = distributed[position]
            }
            baseIndices.filterNot { isWeekday(records[it].workDate) }.forEach { recordIndex ->
                adjustedBaseByIndex[recordIndex] = records[recordIndex].normalPay
            }

            indices.forEach { recordIndex ->
                val record = records[recordIndex]
                val newNormalPay = adjustedBaseByIndex[recordIndex]
                if (newNormalPay != null) {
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

    private fun monthOf(dateText: String): YearMonth? =
        runCatching { YearMonth.from(LocalDate.parse(dateText)) }.getOrNull()

    private fun parseDate(dateText: String): LocalDate? =
        runCatching { LocalDate.parse(dateText) }.getOrNull()

    private fun isWeekday(dateText: String): Boolean {
        val day = parseDate(dateText)?.dayOfWeek ?: return false
        return day != DayOfWeek.SATURDAY && day != DayOfWeek.SUNDAY
    }

    private fun countWeekdays(month: YearMonth): Int {
        var count = 0
        for (day in 1..month.lengthOfMonth()) {
            val dow = month.atDay(day).dayOfWeek
            if (dow != DayOfWeek.SATURDAY && dow != DayOfWeek.SUNDAY) count++
        }
        return count
    }

    private fun attendedWeekdays(records: List<WorkRecordEntity>): Int =
        records.mapNotNull { record ->
            val date = parseDate(record.workDate) ?: return@mapNotNull null
            val dow = date.dayOfWeek
            if (dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY) return@mapNotNull null
            val worked = record.normalMinutes + record.overtimeMinutes > 0 || record.normalPay > 0.0
            if (worked) date else null
        }.distinct().size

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