package com.salarybook.data

object AppInfo {
    const val VERSION_CODE = 20
    const val VERSION_NAME = "2.9"
    const val DEVELOPER_EMAIL = "zengyu6239@gmail.com"
    const val ALIPAY_ACCOUNT = "19104916239"

    val CHANGELOG: List<String> = listOf(
        "修复工资日历日期格工时显示为“12.00hh”的问题，统一显示为“12.00h”",
        "修复工资日历累计工时超过实际记录天数的问题：自动清理历史上同一天因切换薪资模式产生的重复工时记录",
        "数据库升级到版本 7，为工作日期增加唯一约束，同一天全局只允许存在一条工时记录",
        "保存/编辑工时时自动按日期去重合并，避免重复记录导致首页、日历、报表、工资条金额和工时重复累计",
        "备份恢复时自动按日期去重，防止旧备份把重复记录重新导入"
    )
}






