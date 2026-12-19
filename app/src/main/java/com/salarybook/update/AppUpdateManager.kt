package com.salarybook.update

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import com.salarybook.BuildConfig
import com.salarybook.data.AppInfo
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

class AppUpdateManager(context: Context) {
    private val appContext = context.applicationContext

    fun checkForUpdate(): UpdateCheckResult {
        return try {
            val jsonText = fetchText(BuildConfig.UPDATE_MANIFEST_URL)
            val manifest = parseManifest(jsonText)
            if (UpdatePolicy.isUpdateAvailable(AppInfo.VERSION_CODE, manifest)) {
                UpdateCheckResult.Available(manifest)
            } else {
                UpdateCheckResult.UpToDate
            }
        } catch (e: SocketTimeoutException) {
            Log.w(TAG, "检查更新超时", e)
            UpdateCheckResult.Failed("连接超时")
        } catch (e: UnknownHostException) {
            Log.w(TAG, "检查更新失败：无法连接网络", e)
            UpdateCheckResult.Failed("无法连接网络")
        } catch (e: Exception) {
            Log.w(TAG, "检查更新失败", e)
            UpdateCheckResult.Failed(e.message?.takeIf { it.isNotBlank() } ?: "获取版本信息失败")
        }
    }

    /**
     * 下载安装包到应用缓存目录，并校验 SHA-256。
     * 已存在且校验通过的安装包会直接复用。
     */
    fun downloadAndVerifyApk(
        manifest: UpdateManifest,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
        onVerifying: () -> Unit
    ): File {
        val updateDir = File(appContext.cacheDir, "updates").apply { mkdirs() }
        val safeVersion = manifest.versionName
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .ifBlank { manifest.versionCode.toString() }
        val target = File(updateDir, "SalaryBook-${safeVersion}-${manifest.versionCode}.apk")

        if (target.isFile && Sha256Verifier.verify(target, manifest.sha256)) {
            onProgress(target.length(), target.length())
            return target
        }

        val part = File(updateDir, "${target.name}.part")
        if (part.exists()) part.delete()

        val connection = openFollowingRedirects(
            urlString = manifest.apkUrl,
            connectTimeoutMs = 15_000,
            readTimeoutMs = 30_000,
            accept = "application/vnd.android.package-archive"
        )

        try {
            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                throw IOException("下载失败（HTTP $responseCode）")
            }

            val totalBytes = connection.contentLengthLong
            var downloadedBytes = 0L
            var lastReportAt = 0L

            connection.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloadedBytes += read

                        val now = SystemClock.elapsedRealtime()
                        if (now - lastReportAt >= 100L || (totalBytes > 0 && downloadedBytes >= totalBytes)) {
                            lastReportAt = now
                            onProgress(downloadedBytes, totalBytes)
                        }
                    }
                }
            }

            if (totalBytes > 0 && downloadedBytes != totalBytes) {
                throw IOException("安装包下载不完整，请重试")
            }

            onVerifying()
            if (!Sha256Verifier.verify(part, manifest.sha256)) {
                throw IOException("安装包校验失败，文件可能已损坏，请重试")
            }

            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }

            onProgress(target.length(), target.length())
            return target
        } catch (e: Exception) {
            part.delete()
            throw e
        } finally {
            connection.disconnect()
        }
    }

    fun canRequestPackageInstalls(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
                appContext.packageManager.canRequestPackageInstalls()
    }

    fun openInstallPermissionSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${appContext.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(intent)
        }
    }

    fun installApk(apkFile: File) {
        val uri = FileProvider.getUriForFile(
            appContext,
            "${appContext.packageName}.fileprovider",
            apkFile
        )

        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            clipData = ClipData.newRawUri("apk", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        appContext.startActivity(intent)
    }

    private fun fetchText(urlString: String): String {
        if (urlString.isBlank()) throw IOException("未配置版本信息地址")
        val separator = if (urlString.contains("?")) "&" else "?"
        val requestUrl = "$urlString${separator}t=${System.currentTimeMillis()}"

        val connection = openFollowingRedirects(
            urlString = requestUrl,
            connectTimeoutMs = 8_000,
            readTimeoutMs = 8_000,
            accept = "application/json"
        )
        return try {
            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                throw IOException("HTTP $responseCode")
            }
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun openFollowingRedirects(
        urlString: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        accept: String
    ): HttpURLConnection {
        var currentUrl = URL(urlString)
        repeat(MAX_REDIRECTS + 1) { redirectCount ->
            val connection = (currentUrl.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                setRequestProperty("Accept", accept)
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("User-Agent", "SalaryBook/${AppInfo.VERSION_NAME} Android")
            }

            val responseCode = connection.responseCode
            if (responseCode in 300..399) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank() || redirectCount >= MAX_REDIRECTS) {
                    throw IOException("下载地址重定向异常")
                }
                currentUrl = URL(currentUrl, location)
            } else {
                return connection
            }
        }
        throw IOException("下载地址重定向过多")
    }

    private fun parseManifest(jsonText: String): UpdateManifest {
        val root = JSONObject(jsonText)
        val versionCode = root.optInt("versionCode", 0)
        val versionName = root.optString("versionName").trim()
        val apkUrl = root.optString("apkUrl").trim()
        val sha256 = UpdatePolicy.normalizeSha256(root.optString("sha256"))

        require(versionCode > 0) { "版本号无效" }
        require(versionName.isNotBlank()) { "版本名称无效" }
        require(apkUrl.startsWith("https://") || apkUrl.startsWith("http://")) { "安装包地址无效" }
        require(UpdatePolicy.isValidSha256(sha256)) { "缺少有效的 SHA-256 校验值" }

        val changelog = when (val raw = root.opt("changelog")) {
            is JSONArray -> {
                (0 until raw.length()).mapNotNull { index ->
                    raw.optString(index).trim().takeIf { it.isNotBlank() }
                }
            }

            is String -> {
                raw.lines().mapNotNull { line ->
                    line.trim().removePrefix("-").trim().takeIf { it.isNotBlank() }
                }
            }

            else -> emptyList()
        }.ifEmpty { listOf("修复已知问题，提升使用体验") }

        return UpdateManifest(
            versionCode = versionCode,
            versionName = versionName,
            changelog = changelog,
            apkUrl = apkUrl,
            sha256 = sha256,
            forceUpdate = root.optBoolean("forceUpdate", false),
            minSupportedVersionCode = root.optInt("minSupportedVersionCode", 0)
        )
    }

    companion object {
        private const val TAG = "AppUpdateManager"
        private const val MAX_REDIRECTS = 5
    }
}