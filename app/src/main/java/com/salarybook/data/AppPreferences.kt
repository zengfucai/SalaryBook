package com.salarybook.data

import android.content.Context

object AppPreferences {

    private const val PREFS_NAME = "app_settings"
    private const val KEY_DARK_MODE = "dark_mode"
    private const val KEY_LAST_SEEN_VERSION = "last_seen_version_code"
    private const val KEY_SKIPPED_UPDATE_VERSION = "skipped_update_version_code"
    private const val KEY_LAST_NOTIFIED_UPDATE_VERSION = "last_notified_update_version_code"
    private const val KEY_NOTIFICATION_PERMISSION_ASKED = "notification_permission_asked"

    fun isDarkMode(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_DARK_MODE, false)
    }

    fun setDarkMode(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DARK_MODE, enabled)
            .apply()
    }

    /**
     * 返回上次用户确认过的版本号；首次安装或数据被清空时为 0。
     */
    fun getLastSeenVersion(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_LAST_SEEN_VERSION, 0)
    }

    fun setLastSeenVersion(context: Context, versionCode: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_LAST_SEEN_VERSION, versionCode)
            .apply()
    }

    /**
     * 用户选择“稍后更新”的版本号，同一版本启动时不再自动弹窗。
     */
    fun getSkippedUpdateVersion(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_SKIPPED_UPDATE_VERSION, 0)
    }

    fun setSkippedUpdateVersion(context: Context, versionCode: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_SKIPPED_UPDATE_VERSION, versionCode)
            .apply()
    }

    fun getLastNotifiedUpdateVersion(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_LAST_NOTIFIED_UPDATE_VERSION, 0)
    }

    fun setLastNotifiedUpdateVersion(context: Context, versionCode: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_LAST_NOTIFIED_UPDATE_VERSION, versionCode)
            .apply()
    }

    fun hasAskedNotificationPermission(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_NOTIFICATION_PERMISSION_ASKED, false)
    }

    fun setAskedNotificationPermission(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_NOTIFICATION_PERMISSION_ASKED, true)
            .apply()
    }
}