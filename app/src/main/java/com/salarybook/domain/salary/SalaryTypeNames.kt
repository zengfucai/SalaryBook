package com.salarybook.domain.salary

/** 工资类型对应的统一展示名称（界面上的薪资模式直接用工资类型显示，无需用户手动起名）。 */
fun salaryTypeName(type: String): String {
    return when (type) {
        "MONTHLY" -> "固定月薪制"
        "BASE_OVERTIME" -> "底薪 + 加班费"
        "HOURLY" -> "时薪制"
        "DAILY" -> "日薪制"
        "WEEKLY" -> "周薪制（旧版）"
        "PIECEWORK" -> "计件工资（旧版）"
        "MIXED" -> "混合工资（旧版）"
        else -> "自定义工资"
    }
}