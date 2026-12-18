package com.salarybook.domain.salary

/**
 * 薪资模式表单校验。
 *
 * 除检查所有数值均为非负有限数外，还要求当前工资类型对应的工资标准必须大于 0，
 * 避免创建出时薪 0 / 底薪 0 的薪资模式后把首页和报表金额全部算成 0。
 */
object SalaryModeValidator {

    const val INVALID_NUMBER_MESSAGE = "工资、工时和倍率必须填写有效的非负数字"
    const val INVALID_SALARY_STANDARD_MESSAGE = "工资标准必须大于 0"
    const val INVALID_STANDARD_HOURS_MESSAGE = "每日标准工时必须大于 0"
    const val INVALID_MONTHLY_DAYS_MESSAGE = "底薪分摊天数必须大于 0"
    const val INVALID_WEEKLY_DAYS_MESSAGE = "周薪分摊天数必须大于 0"
    const val INVALID_MIXED_MESSAGE = "至少填写一项大于 0 的工资标准"

    fun validateRawValues(values: List<Double?>): String? {
        return if (values.any { it == null || !it.isFinite() || it < 0.0 }) {
            INVALID_NUMBER_MESSAGE
        } else {
            null
        }
    }

    fun validate(
        salaryType: String,
        monthlySalary: Double,
        hourlyRate: Double,
        dailyRate: Double,
        weeklyRate: Double,
        pieceRate: Double,
        monthlyAllocationDays: Double,
        weeklyAllocationDays: Double,
        standardHoursPerDay: Double
    ): String? {
        if (standardHoursPerDay <= 0.0) {
            return INVALID_STANDARD_HOURS_MESSAGE
        }

        when (salaryType) {
            "MONTHLY" -> {
                if (monthlySalary <= 0.0) return INVALID_SALARY_STANDARD_MESSAGE
            }

            "BASE_OVERTIME" -> {
                if (monthlySalary <= 0.0) return INVALID_SALARY_STANDARD_MESSAGE
                if (monthlyAllocationDays <= 0.0) return INVALID_MONTHLY_DAYS_MESSAGE
            }

            "HOURLY" -> {
                if (hourlyRate <= 0.0) return INVALID_SALARY_STANDARD_MESSAGE
            }

            "DAILY" -> {
                if (dailyRate <= 0.0) return INVALID_SALARY_STANDARD_MESSAGE
            }

            "WEEKLY" -> {
                if (weeklyRate <= 0.0) return INVALID_SALARY_STANDARD_MESSAGE
                if (weeklyAllocationDays <= 0.0) return INVALID_WEEKLY_DAYS_MESSAGE
            }

            "PIECEWORK" -> {
                if (pieceRate <= 0.0) return INVALID_SALARY_STANDARD_MESSAGE
            }

            "MIXED" -> {
                val hasPositiveSalary = listOf(
                    monthlySalary,
                    hourlyRate,
                    dailyRate,
                    weeklyRate,
                    pieceRate
                ).any { it > 0.0 }
                if (!hasPositiveSalary) return INVALID_MIXED_MESSAGE
            }
        }

        return null
    }
}