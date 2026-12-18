package com.salarybook.data

object AppInfo {
    const val VERSION_CODE = 21
    const val VERSION_NAME = "3.0"
    const val DEVELOPER_EMAIL = "zengyu6239@gmail.com"
    const val ALIPAY_ACCOUNT = "19104916239"

    val CHANGELOG: List<String> = listOf(
        "工资明细单导出改版为工资报表同款横向项目表：月份按行排列，工资项目全部展开在表头",
        "PDF/Word/Excel 同步使用深蓝表头、浅蓝分组与合计高亮、统一边框，导出效果与工资报表保持一致",
        "自定义固定收入、自定义固定扣款自动生成独立项目列，多个月份合并为一张长条工资明细表",
        "修复工资日历日期格工时显示为“12.00hh”的问题，统一显示为“12.00h”",
        "修复工资日历累计工时超过实际记录天数的问题：自动清理历史上同一天因切换薪资模式产生的重复工时记录"
    )
}







