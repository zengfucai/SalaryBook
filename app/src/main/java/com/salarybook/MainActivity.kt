
package com.salarybook

import android.Manifest
import android.app.ActivityManager
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.salarybook.data.AppPreferences
import com.salarybook.ui.SalaryBookApp

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val icon = BitmapFactory.decodeResource(
            resources,
            R.mipmap.ic_launcher
        )

        setTaskDescription(
            ActivityManager.TaskDescription(
                getString(R.string.app_name),
                icon
            )
        )

        enableEdgeToEdge()

        setContent {
            SalaryBookApp()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !AppPreferences.hasAskedNotificationPermission(this)
        ) {
            AppPreferences.setAskedNotificationPermission(this)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1002)
        }
    }
}
