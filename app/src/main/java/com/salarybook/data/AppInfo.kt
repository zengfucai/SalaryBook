package com.salarybook.data

object AppInfo {
    const val VERSION_CODE = 18
    const val VERSION_NAME = "2.7"
    const val DEVELOPER_EMAIL = "zengyu6239@gmail.com"
    const val ALIPAY_ACCOUNT = "19104916239"

    val CHANGELOG: List<String> = listOf(
        "工资报表导出改版为横向项目表头：项目名称全部位于表头一行，数值位于下一行，不再使用项目竖排列表",
        "报表导出增加彩色表格样式：深蓝白字表头、浅蓝分组栏与合计高亮、统一边框与字体，PDF/Word/Excel 同步美化",
        "自定义固定收入、自定义固定扣款会按个人档案动态生成导出列；新增项目自动出现在报表，删除项目自动消失",
        "清理界面中面向开发说明的提示文案，保留预览与导出功能本身"
    )
}




