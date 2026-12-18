package com.salarybook.data

object AppInfo {
    const val VERSION_CODE = 16
    const val VERSION_NAME = "2.5"
    const val DEVELOPER_EMAIL = "zengyu6239@gmail.com"
    const val ALIPAY_ACCOUNT = "19104916239"

    val CHANGELOG: List<String> = listOf(
        "工资条同步个人档案自定义固定扣款/收入项目，并补充自动化测试验证工资条明细与导出内容一致",
        "优化报表预览工资汇总表：收入与扣款左右分栏独立对齐，金额列统一右对齐",
        "重做工资报表导出效果：PDF/Word 增加完整表格边框、固定列宽、金额右对齐，每日工时明细列宽合理不再挤压错乱",
        "Excel 报表改为「工资汇总」「每日工时明细」两个规范工作表，带表头底色、边框与金额格式"
    )
}


