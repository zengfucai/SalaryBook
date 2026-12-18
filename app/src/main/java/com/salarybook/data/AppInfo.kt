package com.salarybook.data

object AppInfo {
    const val VERSION_CODE = 22
    const val VERSION_NAME = "3.1"

    const val DEVELOPER_EMAIL = "zengyu6239@gmail.com"
    const val ALIPAY_ACCOUNT = "19104916239"

    val CHANGELOG: List<String> = listOf(
        "优化「底薪 + 加班费」基本工资规则：当月工作日满勤按全额底薪计算，休息日不出勤不影响底薪",
        "缺勤工作日按「底薪 ÷ 分摊天数 × 缺勤天数」扣减，加班费仍按原倍率另外计算",
        "首页、工资日历、单日详情、工资报表、报表导出与工资条导出统一使用调整后的月度底薪"
    )
}







