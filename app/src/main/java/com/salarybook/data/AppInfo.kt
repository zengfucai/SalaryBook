package com.salarybook.data

object AppInfo {
    const val VERSION_CODE = 6
    const val VERSION_NAME = "1.5"
    const val DEVELOPER_EMAIL = "zengyu6239@gmail.com"
    const val ALIPAY_ACCOUNT = "19104916239"

    val CHANGELOG: List<String> = listOf(
        "「工作时段管理」新增复制功能：工作时段卡片右侧可直接复制已有时段",
        "新建或编辑工作时段时可一键粘贴已复制的时段，再按需修改少量时间或加班设置",
        "时段名称留空时自动填充为“原名称 副本”"
    )
}