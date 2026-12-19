package com.salarybook.data

object AppInfo {
    const val VERSION_CODE = 35
    const val VERSION_NAME = "3.14"

    const val DEVELOPER_EMAIL = "zengyu6239@gmail.com"
    const val ALIPAY_ACCOUNT = "19104916239"

    val CHANGELOG: List<String> = listOf(
        "新增后台定时检查更新，未打开 APP 时也可在通知栏收到新版本提醒",
        "打开 APP 时自动检查新版本并弹出更新提示，无需手动点击检查更新",
        "点击更新通知或重新打开 APP 都会展示更新弹窗，升级后原有数据继续保留"
    )
}