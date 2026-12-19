package com.salarybook.data

object AppInfo {
    const val VERSION_CODE = 34
    const val VERSION_NAME = "3.13"

    const val DEVELOPER_EMAIL = "zengyu6239@gmail.com"
    const val ALIPAY_ACCOUNT = "19104916239"

    val CHANGELOG: List<String> = listOf(
        "新增 GitHub 版本检查与自动更新提醒，启动时后台静默检查最新版本",
        "设置页新增「检查更新」入口，支持手动检查并提示当前是否已是最新版本",
        "新增更新弹窗、强制更新、APK 下载进度与 SHA-256 校验，更新保留原有数据"
    )
}







