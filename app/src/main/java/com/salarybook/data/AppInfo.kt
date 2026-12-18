package com.salarybook.data

object AppInfo {
    const val VERSION_CODE = 23
    const val VERSION_NAME = "3.2"

    const val DEVELOPER_EMAIL = "zengyu6239@gmail.com"
    const val ALIPAY_ACCOUNT = "19104916239"

    val CHANGELOG: List<String> = listOf(
        "底薪满勤判断升级为实时口径：当月截至今天已应出勤的工作日全部出勤即按全额底薪计算，今天尚未打卡不提前算缺勤",
        "新增中国法定节假日日历（2025-2027 年），节假日落在周一至周五时不计入应出勤日、不扣缺勤",
        "首页、工资日历、单日详情、工资报表、报表与工资条导出统一使用实时满勤与节假日口径"
    )
}







