package com.salarybook.data

object AppInfo {
    const val VERSION_CODE = 7
    const val VERSION_NAME = "1.6"
    const val DEVELOPER_EMAIL = "zengyu6239@gmail.com"
    const val ALIPAY_ACCOUNT = "19104916239"

    val CHANGELOG: List<String> = listOf(
        "工资报表已与「个人档案」实时联动：社保、公积金、年金、其他固定扣款、固定补贴、固定奖金自动计入报表",
        "月度/季度/年度报表按所选期间包含的月份数自动累计个人档案固定项目",
        "工资报表页面实时展示应发合计、扣款合计与实发工资，个人档案修改后立即刷新",
        "PDF / Word / Excel / CSV 报表导出同步包含个人档案固定项目明细与实发工资"
    )
}