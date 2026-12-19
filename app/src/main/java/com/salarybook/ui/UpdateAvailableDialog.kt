package com.salarybook.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.salarybook.data.AppInfo
import com.salarybook.update.AppUpdateManager
import com.salarybook.update.UpdateManifest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class UpdateStage {
    IDLE,
    DOWNLOADING,
    VERIFYING,
    ERROR
}

@Composable
fun UpdateAvailableDialog(
    manifest: UpdateManifest,
    onLater: () -> Unit,
    onExitApp: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = remember(context) { AppUpdateManager(context) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    val forceUpdate = manifest.isForceFor(AppInfo.VERSION_CODE)

    var stage by remember(manifest.versionCode) { mutableStateOf(UpdateStage.IDLE) }
    var progress by remember(manifest.versionCode) { mutableStateOf<Float?>(0f) }
    var downloadedBytes by remember(manifest.versionCode) { mutableStateOf(0L) }
    var totalBytes by remember(manifest.versionCode) { mutableStateOf(0L) }
    var errorMessage by remember(manifest.versionCode) { mutableStateOf<String?>(null) }
    var infoMessage by remember(manifest.versionCode) { mutableStateOf<String?>(null) }

    val isBusy = stage == UpdateStage.DOWNLOADING || stage == UpdateStage.VERIFYING

    // 强制更新或下载过程中屏蔽系统返回键，避免退出弹窗暴露主界面
    BackHandler(enabled = forceUpdate || isBusy) { }

    DisposableEffect(Unit) {
        onDispose {
            mainHandler.removeCallbacksAndMessages(null)
        }
    }

    fun startUpdate() {
        if (isBusy) return
        errorMessage = null
        infoMessage = null

        if (!manager.canRequestPackageInstalls()) {
            manager.openInstallPermissionSettings()
            stage = UpdateStage.ERROR
            errorMessage = "请先允许本应用安装未知应用，返回后再次点击「立即更新」。"
            return
        }

        scope.launch {
            stage = UpdateStage.DOWNLOADING
            progress = 0f
            downloadedBytes = 0L
            totalBytes = 0L

            val result = runCatching {
                withContext(Dispatchers.IO) {
                    manager.downloadAndVerifyApk(
                        manifest = manifest,
                        onProgress = { downloaded, total ->
                            mainHandler.post {
                                downloadedBytes = downloaded
                                totalBytes = total
                                progress = if (total > 0) {
                                    (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                } else {
                                    null
                                }
                            }
                        },
                        onVerifying = {
                            mainHandler.post {
                                stage = UpdateStage.VERIFYING
                            }
                        }
                    )
                }
            }

            result.onSuccess { apkFile ->
                runCatching {
                    manager.installApk(apkFile)
                }.onSuccess {
                    stage = UpdateStage.IDLE
                    progress = 1f
                    infoMessage = "安装包校验通过，已打开系统安装界面。按提示完成更新即可，原有数据会自动保留。"
                }.onFailure { e ->
                    stage = UpdateStage.ERROR
                    errorMessage = "无法打开系统安装界面：${e.message ?: "未知错误"}"
                }
            }.onFailure { e ->
                stage = UpdateStage.ERROR
                errorMessage = e.message?.takeIf { it.isNotBlank() } ?: "更新失败，请重试"
            }
        }
    }

    AlertDialog(
        onDismissRequest = {
            if (!forceUpdate && !isBusy) onLater()
        },
        properties = DialogProperties(
            dismissOnBackPress = !forceUpdate && !isBusy,
            dismissOnClickOutside = !forceUpdate && !isBusy
        ),
        title = {
            Text(
                if (forceUpdate) "发现重要更新 v${manifest.versionName}"
                else "发现新版本 v${manifest.versionName}",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "当前 v${AppInfo.VERSION_NAME}",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "最新 v${manifest.versionName}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                if (forceUpdate) {
                    Text(
                        "当前版本需要更新后才能继续使用，请完成更新。",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Medium
                    )
                }

                Text(
                    "更新内容",
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )

                manifest.changelog.forEach { item ->
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "•  ",
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            item,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if (stage != UpdateStage.IDLE || infoMessage != null) {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 2.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                }

                when (stage) {
                    UpdateStage.DOWNLOADING -> {
                        val currentProgress = progress
                        Text(
                            if (currentProgress != null) {
                                "正在下载更新 ${(currentProgress * 100).toInt()}%"
                            } else {
                                "正在下载更新…"
                            },
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                        if (currentProgress != null) {
                            LinearProgressIndicator(
                                progress = { currentProgress },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        if (totalBytes > 0) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "${formatBytes(downloadedBytes)} / ${formatBytes(totalBytes)}",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    UpdateStage.VERIFYING -> {
                        Text(
                            "正在校验安装包 SHA-256…",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }

                    UpdateStage.ERROR -> {
                        Text(
                            errorMessage ?: "更新失败，请重试",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    UpdateStage.IDLE -> {
                        infoMessage?.let {
                            Text(
                                it,
                                fontSize = 13.sp,
                                color = Color(0xFF159B70),
                                lineHeight = 18.sp
                            )
                        }
                    }
                }

                if (stage != UpdateStage.DOWNLOADING && stage != UpdateStage.VERIFYING) {
                    Text(
                        "更新将覆盖安装，不会清除工资记录、历史数据和个人档案。",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { startUpdate() },
                enabled = !isBusy
            ) {
                Text(
                    when {
                        stage == UpdateStage.ERROR -> "重新更新"
                        infoMessage != null -> "打开安装界面"
                        else -> "立即更新"
                    }
                )
            }
        },
        dismissButton = {
            if (forceUpdate) {
                TextButton(onClick = onExitApp) {
                    Text(
                        "退出 APP",
                        color = MaterialTheme.colorScheme.error
                    )
                }
            } else {
                TextButton(
                    onClick = onLater,
                    enabled = !isBusy
                ) {
                    Text("稍后更新")
                }
            }
        }
    )
}

internal tailrec fun Context.findActivity(): Activity? {
    return when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "%.1f KB".format(kb)
    return "%.2f MB".format(kb / 1024.0)
}