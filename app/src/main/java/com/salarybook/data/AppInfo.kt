package com.salarybook.data

object AppInfo {
    const val VERSION_CODE = 5
    const val VERSION_NAME = "1.4"
    const val DEVELOPER_EMAIL = "zengyu6239@gmail.com"
    const val ALIPAY_ACCOUNT = "19104916239"

    val CHANGELOG: List<String> = listOf(
        "工资日历页不再直接展示当天记录明细",
        "点击日历中的任意一天，进入独立的「单日记录详情」页面",
        "详情页可查看工作时段、工时统计和工资明细，并支持新增、编辑、删除当天工时记录"
    )
}