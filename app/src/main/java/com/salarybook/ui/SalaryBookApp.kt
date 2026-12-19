package com.salarybook.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.salarybook.data.AppInfo
import com.salarybook.data.AppPreferences
import com.salarybook.ui.theme.SalaryBookTheme
import com.salarybook.update.AppUpdateManager
import com.salarybook.update.UpdateCheckResult
import com.salarybook.update.UpdateManifest
import com.salarybook.update.UpdatePolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun SalaryBookApp() {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext }
    val updateManager = remember(appContext) { AppUpdateManager(appContext) }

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

    // 启动后在后台静默检查更新，不阻塞首页加载
    LaunchedEffect(Unit) {
        val result = withContext(Dispatchers.IO) {
            updateManager.checkForUpdate()
        }
        if (result is UpdateCheckResult.Available) {
            val skippedVersion = AppPreferences.getSkippedUpdateVersion(appContext)
            if (UpdatePolicy.shouldPromptOnStartup(AppInfo.VERSION_CODE, result.manifest, skippedVersion)) {
                remoteUpdateManifest = result.manifest
                showRemoteUpdateDialog = true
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
                        AppPreferences.setSkippedUpdateVersion(appContext, pendingUpdate.versionCode)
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