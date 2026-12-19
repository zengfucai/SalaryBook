package com.salarybook.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.salarybook.MainActivity
import org.json.JSONArray
import org.json.JSONObject

object UpdateNotificationHelper {

    private const val CHANNEL_ID = "salarybook_update"
    private const val NOTIFICATION_ID = 10001
    private const val PREFS_NAME = "update_notification_state"
    private const val KEY_PENDING_MANIFEST = "pending_update_manifest"

    fun savePendingManifest(context: Context, manifest: UpdateManifest) {
        val json = JSONObject().apply {
            put("versionCode", manifest.versionCode)
            put("versionName", manifest.versionName)
            put("apkUrl", manifest.apkUrl)
            put("sha256", manifest.sha256)
            put("forceUpdate", manifest.forceUpdate)
            put("minSupportedVersionCode", manifest.minSupportedVersionCode)
            put("changelog", JSONArray(manifest.changelog))
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PENDING_MANIFEST, json.toString())
            .apply()
    }

    fun loadPendingManifest(context: Context): UpdateManifest? {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_PENDING_MANIFEST, null) ?: return null
        return runCatching {
            val root = JSONObject(raw)
            val changelogArray = root.optJSONArray("changelog") ?: JSONArray()
            val changelog = (0 until changelogArray.length()).mapNotNull { index ->
                changelogArray.optString(index).trim().takeIf { it.isNotBlank() }
            }
            UpdateManifest(
                versionCode = root.optInt("versionCode", 0),
                versionName = root.optString("versionName").trim(),
                changelog = changelog,
                apkUrl = root.optString("apkUrl").trim(),
                sha256 = root.optString("sha256").trim().lowercase(),
                forceUpdate = root.optBoolean("forceUpdate", false),
                minSupportedVersionCode = root.optInt("minSupportedVersionCode", 0)
            )
        }.getOrNull()?.takeIf {
            it.versionCode > 0 && it.versionName.isNotBlank() && it.apkUrl.isNotBlank()
        }
    }

    fun clearPendingManifest(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_PENDING_MANIFEST)
            .apply()
    }

    fun showUpdateNotification(context: Context, manifest: UpdateManifest): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false

        createChannel(context)

        val intent = Intent(context, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_OPEN_UPDATE, true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val detail = manifest.changelog.joinToString("\n") { "• $it" }
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("发现新版本 v${manifest.versionName}")
            .setContentText("点击打开应用查看更新内容并升级")
            .setStyle(NotificationCompat.BigTextStyle().bigText(
                if (detail.isBlank()) "点击打开应用查看更新内容并升级" else detail
            ))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)

        return try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, builder.build())
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun cancel(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    private fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "版本更新",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "APP 新版本发布提醒"
            enableVibration(true)
        }
        manager.createNotificationChannel(channel)
    }
}