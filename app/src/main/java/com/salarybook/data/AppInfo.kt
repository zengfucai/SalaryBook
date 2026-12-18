package com.salarybook.data

object AppInfo {
    const val VERSION_CODE = 24
    const val VERSION_NAME = "3.3"

    const val DEVELOPER_EMAIL = "zengyu6239@gmail.com"
    const val ALIPAY_ACCOUNT = "19104916239"

    val CHANGELOG: List<String> = listOf(
        "工资日历支持手动标记/取消休息日，标记后在日历中显示醒目的橙色“休”标识与底色",
        "被手动标记为休息日的日期不计入底薪满勤缺勤扣减，并联动首页、单日详情、工资报表和工资条",
        "手动休息日数据接入备份与恢复；数据库升级至 v8，旧数据自动迁移"
    )
}







