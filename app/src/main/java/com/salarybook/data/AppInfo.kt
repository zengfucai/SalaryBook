package com.salarybook.data

object AppInfo {
    const val VERSION_CODE = 8
    const val VERSION_NAME = "1.7"
    const val DEVELOPER_EMAIL = "zengyu6239@gmail.com"
    const val ALIPAY_ACCOUNT = "19104916239"

    val CHANGELOG: List<String> = listOf(
        "工资报表联动的个人档案固定项目（社保、公积金、年金、固定补贴、固定奖金等）只在有工时记录的月份计入",
        "季度/年度报表按期间内实际有工时记录的月份数累计固定项目，没有工作记录的月份不再计入",
        "没有任何工时记录的期间不计算个人档案固定项目"
    )
}