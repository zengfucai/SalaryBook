package com.salarybook.data

object AppInfo {
    const val VERSION_CODE = 10
    const val VERSION_NAME = "1.9"
    const val DEVELOPER_EMAIL = "zengyu6239@gmail.com"
    const val ALIPAY_ACCOUNT = "19104916239"

    val CHANGELOG: List<String> = listOf(
        "精简工资项目配置：移除「计薪单位」「手动夜班补贴」等重复或过于专业的项目，保留奖金、补贴、夜班时长、扣款、计件数量、提成基数、直接提成",
        "工资项目配置新增每项用途说明，并按当前薪资模式给出推荐开启项",
        "优化「导出工资条」弹窗 UI：月份改为 4 列对称选择、快捷选择 3 列对齐、导出格式 2 列等宽，窄屏也整齐不挤压",
        "报表导出的列名、标题和抬头更贴近现实工资单格式（包含公司、姓名、岗位）"
    )
}