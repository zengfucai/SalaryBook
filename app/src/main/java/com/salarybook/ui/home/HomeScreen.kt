
package com.salarybook.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import com.salarybook.data.SalaryRepository
import com.salarybook.data.local.SalaryDatabase
import com.salarybook.data.local.WorkRecordEntity
import com.salarybook.domain.report.ReportExporter
import com.salarybook.domain.salary.salaryTypeName
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

private val HomeNavy = Color(0xFF193B68)
private val HomeGreen = Color(0xFF80E0B6)

@Composable
fun HomeScreen() {

    val context = LocalContext.current

    val repository = remember {
        SalaryRepository(
            SalaryDatabase.getInstance(context)
        )
    }

    val activeProfile by repository.getActiveProfile()
        .collectAsState(initial = null)

    val personalProfile by repository.getPersonalProfile()
        .collectAsState(initial = null)

    val records by repository.getAllRecords()
        .collectAsState(initial = emptyList())

    val restDays by repository.getAllRestDays()
        .collectAsState(initial = emptyList())
    val restDateSet = remember(restDays) {
        restDays.mapNotNull {
            runCatching { LocalDate.parse(it.workDate) }.getOrNull()
        }.toSet()
    }

    val absentDays by repository.getAllAbsentDays()
        .collectAsState(initial = emptyList())
    val absentDateSet = remember(absentDays) {
        absentDays.mapNotNull {
            runCatching { LocalDate.parse(it.workDate) }.getOrNull()
        }.toSet()
    }

    val currentMonth = YearMonth.now()
    val monthPrefix = currentMonth.toString()

    val monthRecords = records.filter {
        it.workDate.startsWith(monthPrefix)
    }

    val monthStart = currentMonth.atDay(1)
    val monthEnd = currentMonth.atEndOfMonth()
    val monthReport = remember(
        activeProfile?.salaryType, monthRecords, personalProfile, monthPrefix, restDateSet, absentDateSet
    ) {
        ReportExporter.buildData(
            profileName = activeProfile?.let { salaryTypeName(it.salaryType) } ?: "未命名档案",
            startDate = monthStart,
            endDate = monthEnd,
            records = monthRecords,
            personalProfile = personalProfile,
            restDays = restDateSet,
            absentDays = absentDateSet
        )
    }
    val totalPay = monthReport.totals.netPay
    val normalPay = monthReport.totals.normalPay
    val overtimePay = monthReport.totals.overtimePay

    // 最近记录展示单日实际工资；月度底薪缺勤重算只在月度汇总中体现
    val displayRecords = records

    val workDays = monthRecords.size

    val normalMinutes = monthRecords.sumOf {
        it.normalMinutes
    }

    val overtimeMinutes = monthRecords.sumOf {
        it.overtimeMinutes
    }

    val totalMinutes = normalMinutes + overtimeMinutes

    val averagePay = if (workDays > 0) {
        totalPay / workDays
    } else {
        0.0
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {

        item {
            Column {
                Text(
                    "工资工时",
                    fontSize = 25.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Spacer(Modifier.height(5.dp))

                Text(
                    activeProfile?.let { "当前薪资模式：${salaryTypeName(it.salaryType)}" }
                        ?: "请先创建薪资模式",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = HomeNavy
                )
            ) {
                Column(
                    modifier = Modifier.padding(22.dp)
                ) {
                    Text(
                        "本月累计实发收入",
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 14.sp
                    )

                    Spacer(Modifier.height(10.dp))

                    Text(
                        "¥ ${money(totalPay)}",
                        color = Color.White,
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Spacer(Modifier.height(20.dp))

                    HorizontalDivider(
                        color = Color.White.copy(alpha = 0.2f)
                    )

                    Spacer(Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                "正常工资",
                                color = Color.White.copy(alpha = 0.7f),
                                fontSize = 12.sp
                            )
                            Text(
                                "¥ ${money(normalPay)}",
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 17.sp
                            )
                        }

                        Column {
                            Text(
                                "加班工资",
                                color = Color.White.copy(alpha = 0.7f),
                                fontSize = 12.sp
                            )
                            Text(
                                "¥ ${money(overtimePay)}",
                                color = HomeGreen,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 17.sp
                            )
                        }
                    }
                }
            }
        }

        item {
            Text(
                "本月工作情况",
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                StatisticCard(
                    title = "工作天数",
                    value = "$workDays 天",
                    modifier = Modifier.weight(1f)
                )

                StatisticCard(
                    title = "总工时",
                    value = "${formatHours(totalMinutes)} 小时",
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                StatisticCard(
                    title = "加班时长",
                    value = "${formatHours(overtimeMinutes)} 小时",
                    modifier = Modifier.weight(1f)
                )

                StatisticCard(
                    title = "日均收入",
                    value = "¥ ${money(averagePay)}",
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Text(
                "最近记录",
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
        }

        if (displayRecords.isEmpty()) {
            item {
                EmptyRecordsCard()
            }
        } else {
            items(
                items = displayRecords.take(5),
                key = { it.id }
            ) { record ->
                RecentRecordCard(record)
            }
        }

        item {
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun StatisticCard(
    title: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Text(
                title,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )

            Spacer(Modifier.height(10.dp))

            Text(
                value,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun RecentRecordCard(
    record: WorkRecordEntity
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    record.workDate,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Spacer(Modifier.height(5.dp))

                Text(
                    "正常 ${formatHours(record.normalMinutes)} 小时 · 加班 ${formatHours(record.overtimeMinutes)} 小时",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Text(
                "¥ ${money(record.totalPay)}",
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF159B70)
            )
        }
    }
}

@Composable
private fun EmptyRecordsCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                "暂时还没有工时记录",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp
            )

            Spacer(Modifier.height(6.dp))

            Text(
                "添加第一条记录，开始管理你的工资吧。",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp
            )
        }
    }
}

private fun money(value: Double): String {
    return String.format(Locale.CHINA, "%.2f", value)
}

private fun formatHours(minutes: Int): String {
    return String.format(
        Locale.CHINA,
        "%.1f",
        minutes / 60.0
    )
}
