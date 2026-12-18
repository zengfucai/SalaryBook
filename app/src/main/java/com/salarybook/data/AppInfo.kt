package com.salarybook.data

object AppInfo {
    const val VERSION_CODE = 28
    const val VERSION_NAME = "3.7"

    const val DEVELOPER_EMAIL = "zengyu6239@gmail.com"
    const val ALIPAY_ACCOUNT = "19104916239"

    val CHANGELOG: List<String> = listOf(
        "优化单日详情手动休息日卡片样式，卡片保持普通背景不再整块变色",
        "已标记休息日时按钮变为醒目橙色填充样式，取消标记后恢复描边按钮",
        "修复日历单日工资虚高：单日只显示当天底薪与加班费，底薪缺勤重算仅在月度汇总中体现"
    )
}







