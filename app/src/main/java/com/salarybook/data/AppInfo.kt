package com.salarybook.data

object AppInfo {
    const val VERSION_CODE = 32
    const val VERSION_NAME = "3.11"

    const val DEVELOPER_EMAIL = "zengyu6239@gmail.com"
    const val ALIPAY_ACCOUNT = "19104916239"

    val CHANGELOG: List<String> = listOf(
        "修复旧版本工时记录因快照类型不同被漏出月度底薪重算，导致满勤底薪多算一天的问题",
        "周末、法定节假日等非计薪日的旧记录不再叠加基本工资，仅保留加班费、补贴等收入",
        "工资报表、工资条与首页统一按当前底薪规则兼容历史记录"
    )
}







