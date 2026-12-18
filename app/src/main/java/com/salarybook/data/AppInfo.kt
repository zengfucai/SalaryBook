package com.salarybook.data

object AppInfo {
    const val VERSION_CODE = 15
    const val VERSION_NAME = "2.4"
    const val DEVELOPER_EMAIL = "zengyu6239@gmail.com"
    const val ALIPAY_ACCOUNT = "19104916239"

    val CHANGELOG: List<String> = listOf(
        "修复切换薪资模式后历史工时记录消失的问题：工时记录全局共享，切换模式不再隐藏旧数据",
        "首页、工资日历、工资报表、工资条导出统一读取全部工时记录，不同薪资模式记录的工资按各自保存时的计算结果累计",
        "编辑历史记录时自动切回该记录原本所属的薪资模式，避免误用当前模式重新计算",
        "切换薪资模式后可直接按新模式继续记录工时（如时薪制按小时计薪）"
    )
}

