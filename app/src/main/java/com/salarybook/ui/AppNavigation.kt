package com.salarybook.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salarybook.ui.calendar.CalendarScreen
import com.salarybook.ui.calendar.DayDetailScreen
import com.salarybook.ui.home.HomeScreen
import com.salarybook.ui.record.RecordScreen
import com.salarybook.ui.report.ReportScreen
import com.salarybook.ui.settings.SettingsScreen
import com.salarybook.update.UpdateManifest
import java.time.LocalDate

enum class AppPage(
    val title: String,
    val symbol: String
) {
    HOME("首页", "⌂"),
    CALENDAR("日历", "▦"),
    RECORD("记工时", "＋"),
    REPORT("工资报表", "▤"),
    SETTINGS("我的", "☷")
}

@Composable
fun AppNavigation(
    darkMode: Boolean = false,
    onDarkModeChange: (Boolean) -> Unit = {},
    onUpdateFound: (UpdateManifest) -> Unit = {}
) {
    var currentPage by remember {
        mutableStateOf(AppPage.HOME)
    }

    // 从日历点击某一天后进入独立的单日记录详情页
    var detailDate by remember {
        mutableStateOf<LocalDate?>(null)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (detailDate == null) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 8.dp
                ) {
                    AppPage.entries.forEach { page ->
                        NavigationBarItem(
                            selected = currentPage == page,
                            onClick = {
                                currentPage = page
                            },
                            icon = {
                                Text(
                                    text = page.symbol,
                                    fontSize = 23.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            label = {
                                Text(
                                    text = page.title,
                                    fontSize = 11.sp
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.surfaceVariant,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val openDate = detailDate
            if (openDate != null) {
                DayDetailScreen(
                    date = openDate,
                    onBack = { detailDate = null }
                )
            } else {
                when (currentPage) {
                    AppPage.HOME -> HomeScreen()
                    AppPage.CALENDAR -> CalendarScreen(
                        onOpenDay = { date ->
                            detailDate = date
                        }
                    )

                    AppPage.RECORD -> RecordScreen()
                    AppPage.REPORT -> ReportScreen()
                    AppPage.SETTINGS -> SettingsScreen(
                        darkMode = darkMode,
                        onDarkModeChange = onDarkModeChange,
                        onUpdateFound = onUpdateFound
                    )
                }
            }
        }
    }
}