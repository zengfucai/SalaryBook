package com.salarybook.data

object AppInfo {
    const val VERSION_CODE = 14
    const val VERSION_NAME = "2.3"
    const val DEVELOPER_EMAIL = "zengyu6239@gmail.com"
    const val ALIPAY_ACCOUNT = "19104916239"

    val CHANGELOG: List<String> = listOf(
        "工资报表新增「预览报表」：导出前可查看工资汇总表与每日工时明细，预览页可直接去导出",
        "工资条新增「预览工资条」：逐月查看应发项目、应扣项目、自定义项目明细与实发工资，再导出文件",
        "预览内容与导出文件使用同一份数据计算，确保预览与导出一致"
    )
}
