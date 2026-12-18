package com.salarybook.data

object AppInfo {
    const val VERSION_CODE = 13
    const val VERSION_NAME = "2.2"
    const val DEVELOPER_EMAIL = "zengyu6239@gmail.com"
    const val ALIPAY_ACCOUNT = "19104916239"

    val CHANGELOG: List<String> = listOf(
        "全面检查并统一个人档案自定义项目与工资报表、工资条导出、备份恢复、设置页摘要的联动",
        "首页与工资日历的本月累计改为「实发」口径，与工资报表保持一致（计入个人档案固定项目，仅在有工时记录的月份生效）",
        "个人档案仅填写了自定义项目时，设置页也会正确显示摘要，不再显示未填写提示",
        "修复薪资模式名称相关遗留引用，统一按工资类型显示"
    )
}