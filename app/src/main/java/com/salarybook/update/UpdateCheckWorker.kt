package com.salarybook.update

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.salarybook.data.AppInfo
import com.salarybook.data.AppPreferences

class UpdateCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        val manager = AppUpdateManager(context)
        return when (val result = manager.checkForUpdate()) {
            is UpdateCheckResult.Available -> {
                if (UpdatePolicy.isUpdateAvailable(AppInfo.VERSION_CODE, result.manifest)) {
                    UpdateNotificationHelper.savePendingManifest(context, result.manifest)
                    if (AppPreferences.getLastNotifiedUpdateVersion(context) != result.manifest.versionCode) {
                        val shown = UpdateNotificationHelper.showUpdateNotification(
                            context,
                            result.manifest
                        )
                        if (shown) {
                            AppPreferences.setLastNotifiedUpdateVersion(
                                context,
                                result.manifest.versionCode
                            )
                        }
                    }
                }
                Result.success()
            }

            UpdateCheckResult.UpToDate -> {
                UpdateNotificationHelper.clearPendingManifest(context)
                Result.success()
            }

            is UpdateCheckResult.Failed -> Result.success()
        }
    }
}