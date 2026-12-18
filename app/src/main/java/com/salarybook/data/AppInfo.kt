package com.salarybook.data

object AppInfo {
    const val VERSION_CODE = 12
    const val VERSION_NAME = "2.1"
    const val DEVELOPER_EMAIL = "zengyu6239@gmail.com"
    const val ALIPAY_ACCOUNT = "19104916239"

    val CHANGELOG: List<String> = listOf(
        "个人档案支持自定义每月固定收入、固定扣款项目，可添加、修改、删除，并自动同步到工资报表、工资条和备份",
        "工资报表导出改为规范的企业工资报表格式：工资汇总表 + 每日工时明细表，全部为完整表格",
        "薪资模式不再需要手动起名：界面统一直接显示工资类型（固定月薪制、底薪 + 加班费、时薪制、日薪制）",
        "首页同步显示「当前薪资模式：底薪 + 加班费」等工资类型"
    )
}