package com.salarybook.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.salarybook.data.AppInfo
import com.salarybook.data.AppPreferences
import com.salarybook.ui.theme.SalaryBookTheme
import com.salarybook.update.AppUpdateManager
import com.salarybook.update.UpdateCheckResult
import com.salarybook.update.UpdateManifest
import com.salarybook.update.UpdateNotificationHelper
import com.salarybook.update.UpdateOpenSignal
import com.salarybook.update.UpdatePolicy
import com.salarybook.update.UpdateScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun SalaryBookApp() {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext }
    val updateManager = remember(appContext) { AppUpdateManager(appContext) }
    val lifecycleOwner = LocalLifecycleOwner.current

    var darkMode by remember {
        mutableStateOf(AppPreferences.isDarkMode(context))
    }

    var showWhatsNewDialog by remember {
        mutableStateOf(
            AppPreferences.getLastSeenVersion(context) != AppInfo.VERSION_CODE
        )
    }

    var remoteUpdateManifest by remember { mutableStateOf<UpdateManifest?>(null) }
    var showRemoteUpdateDialog by remember { mutableStateOf(false) }

    // 点击通知栏更新提醒时，立即展示缓存的最新版本或重新检查一次
    LaunchedEffect(Unit) {
        UpdateOpenSignal.events.collect { stamp ->
            if (stamp <= 0L) return@collect
            UpdateNotificationHelper.cancel(appContext)
            val cached = UpdateNotificationHelper.loadPendingManifest(appContext)
            if (cached != null && UpdatePolicy.isUpdateAvailable(AppInfo.VERSION_CODE, cached)) {
                remoteUpdateManifest = cached
                showRemoteUpdateDialog = true
            } else {
                val result = withContext(Dispatchers.IO) {
                    updateManager.checkForUpdate()
                }
                if (result is UpdateCheckResult.Available) {
                    UpdateNotificationHelper.savePendingManifest(appContext, result.manifest)
                    remoteUpdateManifest = result.manifest
                    showRemoteUpdateDialog = true
                }
            }
        }
    }

    // 每次回到前台都检查更新：先显示上次缓存的可用版本，再后台拉取最新清单，不阻塞首页
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            UpdateScheduler.schedule(appContext)
            UpdateNotificationHelper.cancel(appContext)

            val cached = UpdateNotificationHelper.loadPendingManifest(appContext)
            if (cached != null && UpdatePolicy.isUpdateAvailable(AppInfo.VERSION_CODE, cached)) {
                remoteUpdateManifest = cached
                showRemoteUpdateDialog = true
            }

            val result = withContext(Dispatchers.IO) {
                updateManager.checkForUpdate()
            }
            when (result) {
                is UpdateCheckResult.Available -> {
                    UpdateNotificationHelper.savePendingManifest(appContext, result.manifest)
                    remoteUpdateManifest = result.manifest
                    showRemoteUpdateDialog = true
                }

                UpdateCheckResult.UpToDate -> {
                    UpdateNotificationHelper.clearPendingManifest(appContext)
                    remoteUpdateManifest = null
                    showRemoteUpdateDialog = false
                }

                is UpdateCheckResult.Failed -> {
                    // 网络异常时保留已有缓存提醒，不打断正常使用
                }
            }
        }
    }

    SalaryBookTheme(darkTheme = darkMode) {
        AppNavigation(
            darkMode = darkMode,
            onDarkModeChange = { enabled ->
                darkMode = enabled
                AppPreferences.setDarkMode(context, enabled)
            },
            onUpdateFound = { manifest ->
                UpdateNotificationHelper.savePendingManifest(appContext, manifest)
                remoteUpdateManifest = manifest
                showRemoteUpdateDialog = true
            }
        )

        if (showWhatsNewDialog) {
            AppUpdateDialog(
                onDismiss = {
                    AppPreferences.setLastSeenVersion(context, AppInfo.VERSION_CODE)
                    showWhatsNewDialog = false
                }
            )
        } else {
            val pendingUpdate = remoteUpdateManifest
            if (showRemoteUpdateDialog && pendingUpdate != null) {
                UpdateAvailableDialog(
                    manifest = pendingUpdate,
                    onLater = {
                        UpdateNotificationHelper.showUpdateNotification(appContext, pendingUpdate)
                        showRemoteUpdateDialog = false
                    },
                    onExitApp = {
                        context.findActivity()?.finishAffinity()
                    }
                )
            }
        }
    }
}