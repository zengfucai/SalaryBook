package com.salarybook.data

object AppInfo {
    const val VERSION_CODE = 31
    const val VERSION_NAME = "3.10"

    const val DEVELOPER_EMAIL = "zengyu6239@gmail.com"
    const val ALIPAY_ACCOUNT = "19104916239"

    val CHANGELOG: List<String> = listOf(
        "修复工资报表与工资条 Excel 导出金额出现长小数的问题，统一保留两位小数",
        "修复个人档案自定义项目重名导致工资条分项与合计不一致的问题，并拦截内置项目重名",
        "修复从备份恢复数据时未清除旧个人档案的问题，确保恢复后与备份完全一致"
    )
}







