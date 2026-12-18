package com.salarybook.data

object AppInfo {
    const val VERSION_CODE = 3
    const val VERSION_NAME = "1.2"
    const val DEVELOPER_EMAIL = "zengyu6239@gmail.com"
    const val ALIPAY_ACCOUNT = "19104916239"

    val CHANGELOG: List<String> = listOf(
        "「模板管理」升级为「工作时段管理」：可统一新建、编辑、删除多个常用工作时段",
        "记工时页不再展开显示每个时段的起止和加班设置，只显示当前选用的时间段摘要",
        "点击已保存的工作时段卡片即可一键选用，去掉「应用 / 覆盖」等冗余操作",
        "保留原有规则：工作日可设置加班、周末自动计休息日加班、法定节假日单独设置"
    )
}