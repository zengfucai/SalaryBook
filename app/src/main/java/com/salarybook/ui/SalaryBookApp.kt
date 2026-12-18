package com.salarybook.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.salarybook.data.AppInfo
import com.salarybook.data.AppPreferences
import com.salarybook.ui.theme.SalaryBookTheme

@Composable
fun SalaryBookApp() {
    val context = LocalContext.current

    var darkMode by remember {
        mutableStateOf(AppPreferences.isDarkMode(context))
    }

    var showUpdateDialog by remember {
        mutableStateOf(
            AppPreferences.getLastSeenVersion(context) != AppInfo.VERSION_CODE
        )
    }

    SalaryBookTheme(darkTheme = darkMode) {
        AppNavigation(
            darkMode = darkMode,
            onDarkModeChange = { enabled ->
                darkMode = enabled
                AppPreferences.setDarkMode(context, enabled)
            }
        )

        if (showUpdateDialog) {
            AppUpdateDialog(
                onDismiss = {
                    AppPreferences.setLastSeenVersion(context, AppInfo.VERSION_CODE)
                    showUpdateDialog = false
                }
            )
        }
    }
}