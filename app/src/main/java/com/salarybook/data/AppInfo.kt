package com.salarybook.data

object AppInfo {
    const val VERSION_CODE = 2
    const val VERSION_NAME = "1.1"
    const val DEVELOPER_EMAIL = "zengyu6239@gmail.com"
    const val ALIPAY_ACCOUNT = "19104916239"

    val CHANGELOG: List<String> = listOf(
        "工作档案统一管理工资项目：内置项目可启用/停用，自定义收入与扣款项目支持增删改查",
        "新增个人档案：记录姓名、工作岗位、公司名称，以及每月社保、公积金、年金、固定补贴/奖金等",
        "新增工资条导出：可任选多个月份，支持 PDF / Word / Excel / CSV，按纸质工资明细单样式排版",
        "报表支持选择任意月份、季度、年度，支持多格式导出，负数工资不再被强制归零",
        "优化版本升级：直接覆盖安装即可保留原有数据，首次打开新版本会弹出更新内容提醒",
        "全新「关于应用」页面：功能介绍、使用说明、版本号与作者打赏方式"
    )
}