package com.salarybook.update

import java.io.File
import java.security.MessageDigest

data class UpdateManifest(
    val versionCode: Int,
    val versionName: String,
    val changelog: List<String>,
    val apkUrl: String,
    val sha256: String,
    val forceUpdate: Boolean = false,
    val minSupportedVersionCode: Int = 0
) {
    fun isForceFor(currentVersionCode: Int): Boolean {
        return forceUpdate || (minSupportedVersionCode > 0 && currentVersionCode < minSupportedVersionCode)
    }
}

sealed interface UpdateCheckResult {
    data class Available(val manifest: UpdateManifest) : UpdateCheckResult
    data object UpToDate : UpdateCheckResult
    data class Failed(val message: String) : UpdateCheckResult
}

object UpdatePolicy {
    private val SHA256_REGEX = Regex("^[0-9a-f]{64}$")

    fun isUpdateAvailable(currentVersionCode: Int, manifest: UpdateManifest): Boolean {
        return manifest.versionCode > currentVersionCode
    }

    fun shouldPromptOnStartup(
        currentVersionCode: Int,
        manifest: UpdateManifest,
        skippedVersionCode: Int
    ): Boolean {
        if (!isUpdateAvailable(currentVersionCode, manifest)) return false
        if (manifest.isForceFor(currentVersionCode)) return true
        return manifest.versionCode != skippedVersionCode
    }

    fun normalizeSha256(raw: String): String {
        return raw.trim().lowercase()
    }

    fun isValidSha256(raw: String): Boolean {
        return SHA256_REGEX.matches(normalizeSha256(raw))
    }
}

object Sha256Verifier {
    private val HEX = "0123456789abcdef".toCharArray()

    fun digest(bytes: ByteArray): String {
        return toHex(MessageDigest.getInstance("SHA-256").digest(bytes))
    }

    fun digest(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                md.update(buffer, 0, read)
            }
        }
        return toHex(md.digest())
    }

    fun verify(file: File, expectedSha256: String): Boolean {
        if (!file.isFile) return false
        val expected = UpdatePolicy.normalizeSha256(expectedSha256)
        if (!UpdatePolicy.isValidSha256(expected)) return false
        return runCatching { digest(file) == expected }.getOrDefault(false)
    }

    private fun toHex(bytes: ByteArray): String {
        val chars = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val value = bytes[i].toInt() and 0xFF
            chars[i * 2] = HEX[value ushr 4]
            chars[i * 2 + 1] = HEX[value and 0x0F]
        }
        return String(chars)
    }
}