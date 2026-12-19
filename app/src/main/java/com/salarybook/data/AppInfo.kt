package com.salarybook.data

object AppInfo {
    const val VERSION_CODE = 34
    const val VERSION_NAME = "3.13"

    const val DEVELOPER_EMAIL = "zengyu6239@gmail.com"
    const val ALIPAY_ACCOUNT = "19104916239"

    val CHANGELOG: List<String> = listOf(
        "新增版本检查与自动更新提醒，启动时后台静默检查最新版本",
        "设置页新增「检查更新」入口，支持手动检查并提示当前是否已是最新版本",
        "新增更新弹窗、强制更新、APK 下载进度、SHA-256 校验与系统安装",
        "优化“我的”页面薪资模式操作按钮与编辑、删除等操作样式",
        "优化工资日历日期格比例和单行图例，改善不同屏幕尺寸下的适配"
    )
}







