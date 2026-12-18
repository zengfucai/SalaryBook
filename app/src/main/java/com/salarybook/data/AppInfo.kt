package com.salarybook.data

object AppInfo {
    const val VERSION_CODE = 25
    const val VERSION_NAME = "3.4"

    const val DEVELOPER_EMAIL = "zengyu6239@gmail.com"
    const val ALIPAY_ACCOUNT = "19104916239"

    val CHANGELOG: List<String> = listOf(
        "新增薪资模式工资标准校验，工资标准为 0 时禁止保存，避免收入被误算为 0",
        "修复周末或休息日加班工时超过标准工时后出现误导性工作日提示的问题",
        "完善数据备份、恢复确认和关于页说明，补充个人档案与手动休息日数据"
    )
}







