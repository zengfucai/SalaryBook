package com.salarybook.data

object AppInfo {
    const val VERSION_CODE = 17
    const val VERSION_NAME = "2.6"
    const val DEVELOPER_EMAIL = "zengyu6239@gmail.com"
    const val ALIPAY_ACCOUNT = "19104916239"

    val CHANGELOG: List<String> = listOf(
        "工资报表预览与导出统一为两张表：一、工资构成表（基本工资、加班工资、收入小计、固定项目、应发合计、扣款合计、实发合计）；二、工时统计表（正常工时、加班工时、工作天数）",
        "PDF、Word、Excel、CSV 报表全部按工资构成表 + 工时统计表输出，与工资报表页面结构一致，不再分散",
        "工资条明细单改为动态项目明细：个人档案新增的自定义固定收入、固定扣款会自动作为明细行同步到工资条预览和导出的 PDF/Word/Excel/CSV 文件中",
        "工资条导出同步展示应发项目、应扣项目、合计与实发工资，新增项目随个人档案实时联动"
    )
}



