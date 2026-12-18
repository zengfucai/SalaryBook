package com.salarybook.data

object AppInfo {
    const val VERSION_CODE = 11
    const val VERSION_NAME = "2.0"
    const val DEVELOPER_EMAIL = "zengyu6239@gmail.com"
    const val ALIPAY_ACCOUNT = "19104916239"

    val CHANGELOG: List<String> = listOf(
        "工资日历界面全新改版：渐变收入主卡片、三宫格月度统计、日历卡片分区与今日高亮，层次更清晰",
        "工资报表文案简化：「个人档案固定项目」改为「固定项目」，「工时收入小计」改为「收入小计」，「工时扣款」改为「扣款」",
        "同步清理已移除工资项目在记工时页面的关联代码，保持界面与配置一致"
    )
}