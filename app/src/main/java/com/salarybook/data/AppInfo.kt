package com.salarybook.data

object AppInfo {
    const val VERSION_CODE = 9
    const val VERSION_NAME = "1.8"
    const val DEVELOPER_EMAIL = "zengyu6239@gmail.com"
    const val ALIPAY_ACCOUNT = "19104916239"

    val CHANGELOG: List<String> = listOf(
        "「工作档案」更名为「薪资模式」，界面文案更直观",
        "工资报表隐藏开发提示文案；工资构成仅展示实际有金额的项目，零金额项目自动隐藏",
        "报表与工资条导出文件名改为「公司名_姓名_日期/工资条」，不再以 App 名称开头"
    )
}