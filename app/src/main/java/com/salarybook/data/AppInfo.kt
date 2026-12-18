package com.salarybook.data

object AppInfo {
    const val VERSION_CODE = 4
    const val VERSION_NAME = "1.3"
    const val DEVELOPER_EMAIL = "zengyu6239@gmail.com"
    const val ALIPAY_ACCOUNT = "19104916239"

    val CHANGELOG: List<String> = listOf(
        "记工时页新增「选择已保存的工作时段」下拉入口，可直接选用「工作时段管理」中设置好的时段",
        "选择后自动按当天日期识别加班类型：工作日按设置、周末自动计休息日加班",
        "「工作时段管理」继续支持新建、编辑、删除工作时段"
    )
}