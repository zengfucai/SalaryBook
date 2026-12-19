package com.salarybook.data

object AppInfo {
    const val VERSION_CODE = 33
    const val VERSION_NAME = "3.12"

    const val DEVELOPER_EMAIL = "zengyu6239@gmail.com"
    const val ALIPAY_ACCOUNT = "19104916239"

    val CHANGELOG: List<String> = listOf(
        "优化工资日历在不同屏幕尺寸下的自适应布局，日历格高度随屏幕宽度调整",
        "窄屏设备上休息日、缺勤标记改用紧凑图标，避免文字被裁切或重叠",
        "图例改为双行排列并限制日历字体缩放，提高小屏与大字模式下的显示稳定性"
    )
}







