
package com.salarybook.ui.calendar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salarybook.data.local.SalaryDatabase
import com.salarybook.data.SalaryRepository
import com.salarybook.data.local.WorkRecordEntity
import com.salarybook.domain.report.ReportExporter
import com.salarybook.domain.salary.BaseSalaryAdjuster
import com.salarybook.domain.salary.WorkSegment
import com.salarybook.domain.salary.WorkSegmentJson
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

@Composable
fun CalendarScreen(
    onOpenDay: (LocalDate) -> Unit = {}
) {
    val context = androidx.compose.ui.platform.LocalContext.current

    val repository = remember {
        SalaryRepository(SalaryDatabase.getInstance(context))
    }

    val activeProfile by repository.getActiveProfile()
        .collectAsState(initial = null)

    val records by repository.getAllRecords()
        .collectAsState(initial = emptyList())

    val personalProfile by repository.getPersonalProfile()
        .collectAsState(initial = null)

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

    var displayedMonth by remember {
        mutableStateOf(YearMonth.now())
    }

    val monthRecords = remember(records, displayedMonth) {
        records.filter {
            it.workDate.startsWith(displayedMonth.toString())
        }
    }

    val today = LocalDate.now()

    val monthReport = remember(
        activeProfile?.salaryType, displayedMonth, monthRecords, personalProfile, restDateSet, absentDateSet
    ) {
        ReportExporter.buildData(
            profileName = activeProfile?.let {
                com.salarybook.domain.salary.salaryTypeName(it.salaryType)
            } ?: "未命名档案",
            startDate = displayedMonth.atDay(1),
            endDate = displayedMonth.atEndOfMonth(),
            records = monthRecords,
            personalProfile = personalProfile,
            restDays = restDateSet,
            absentDays = absentDateSet
        )
    }
    val totalPay = monthReport.totals.netPay
    // 单日格子只展示当天实际底薪与加班费；底薪缺勤重算只用于月度汇总
    val displayMonthRecords = monthRecords
    val absentDisplayDates = remember(monthRecords, displayedMonth, today, restDateSet, absentDateSet) {
        BaseSalaryAdjuster.missingDates(
            records = monthRecords,
            month = displayedMonth,
            today = today,
            restDays = restDateSet,
            absentDays = absentDateSet
        ) + absentDateSet.filter { absentDate ->
            YearMonth.from(absentDate) == displayedMonth &&
                    monthRecords.none { it.workDate == absentDate.toString() }
        }
    }
    val workDays = monthRecords.map { it.workDate }.distinct().size

    val totalMinutes = monthRecords.sumOf {
        recordTotalMinutes(it)
    }

    val overtimeMinutes = monthRecords.sumOf {
        it.overtimeMinutes
    }

    val averagePay = if (workDays > 0) {
        totalPay / workDays
    } else {
        0.0
    }

    val isCurrentMonth = displayedMonth == YearMonth.now()
    val monthLabel = displayedMonth.format(DateTimeFormatter.ofPattern("yyyy年MM月"))

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(bottom = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        "工资日历",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "$monthLabel · 点击日期查看当天工时",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                ) {
                    Text(
                        if (isCurrentMonth) "本月" else monthLabel.take(4) + "年",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // 月度收入主卡片
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = Color.Transparent)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF2F72C8), Color(0xFF17365F))
                            )
                        )
                        .padding(20.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "本月累计实发",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.78f)
                        )

                        Text(
                            money(totalPay),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "日均工资  ${money(averagePay)}",
                                color = Color.White.copy(alpha = 0.75f),
                                fontSize = 12.sp
                            )
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = Color.White.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    "共 $workDays 天记录",
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    color = Color.White,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            }

            // 月度统计三宫格
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MonthStatCard(
                    label = "工作天数",
                    value = "$workDays 天",
                    accent = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                MonthStatCard(
                    label = "累计工时",
                    value = formatHours(totalMinutes).removeSuffix(" 小时"),
                    accent = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f)
                )
                MonthStatCard(
                    label = "加班工时",
                    value = formatHours(overtimeMinutes).removeSuffix(" 小时"),
                    accent = Color(0xFFE08A2E),
                    modifier = Modifier.weight(1f)
                )
            }

            // 日历卡片
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            IconButton(
                                onClick = {
                                    displayedMonth = displayedMonth.minusMonths(1)
                                }
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "上个月",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    monthLabel,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "本月 ${monthRecords.size} 条记录",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }

                            IconButton(
                                onClick = {
                                    displayedMonth = displayedMonth.plusMonths(1)
                                }
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = "下个月",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf("日", "一", "二", "三", "四", "五", "六")
                            .forEachIndexed { index, day ->
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(vertical = 2.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = day,
                                        textAlign = TextAlign.Center,
                                        color = when (index) {
                                            0, 6 -> MaterialTheme.colorScheme.error.copy(alpha = 0.8f)
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                    }

                    val firstDay = displayedMonth.atDay(1)
                    val offset = firstDay.dayOfWeek.value % 7
                    val daysInMonth = displayedMonth.lengthOfMonth()
                    val totalCells = ((offset + daysInMonth + 6) / 7) * 7

                    val days = (0 until totalCells).map { index ->
                        val dayNumber = index - offset + 1

                        if (dayNumber in 1..daysInMonth) {
                            displayedMonth.atDay(dayNumber)
                        } else {
                            null
                        }
                    }

                    val gridSpacing = 4.dp
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val cellWidth = (maxWidth - gridSpacing * 6f) / 7f
                        // 接近常见月历的方正比例，避免日期格被拉成细长条
                        val cellHeight = (cellWidth * 1.08f).coerceIn(42.dp, 68.dp)
                        val compactCell = cellWidth < 48.dp
                        val baseDensity = LocalDensity.current
                        val gridFontScale = if (compactCell) {
                            baseDensity.fontScale.coerceIn(0.85f, 1f)
                        } else {
                            baseDensity.fontScale.coerceIn(0.85f, 1.15f)
                        }

                        CompositionLocalProvider(
                            LocalDensity provides Density(baseDensity.density, gridFontScale)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(gridSpacing)) {
                                days.chunked(7).forEach { week ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(gridSpacing)
                                    ) {
                                        week.forEach { date ->
                                            if (date == null) {
                                                Box(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(cellHeight)
                                                )
                                            } else {
                                                val record = displayMonthRecords.firstOrNull {
                                                    it.workDate == date.toString()
                                                }

                                                CalendarDayCell(
                                                    date = date,
                                                    record = record,
                                                    isToday = date == today,
                                                    isRestDay = date in restDateSet,
                                                    isAbsent = date in absentDisplayDates,
                                                    cellHeight = cellHeight,
                                                    compact = compactCell,
                                                    onClick = {
                                                        onOpenDay(date)
                                                    },
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant
                    )

                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val compactLegend = maxWidth < 300.dp
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CalendarLegendItem(
                                label = "有工资记录",
                                color = MaterialTheme.colorScheme.primary,
                                compact = compactLegend
                            )
                            CalendarLegendItem(
                                label = "今天",
                                color = MaterialTheme.colorScheme.secondary,
                                compact = compactLegend
                            )
                            CalendarLegendItem(
                                label = "休息日",
                                color = RestDayAccent,
                                compact = compactLegend
                            )
                            CalendarLegendItem(
                                label = "缺勤",
                                color = AbsentDayAccent,
                                compact = compactLegend
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthStatCard(
    label: String,
    value: String,
    accent: Color,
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
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(22.dp)
                    .height(4.dp)
                    .background(accent, RoundedCornerShape(50))
            )
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun CalendarLegendItem(
    label: String,
    color: Color,
    compact: Boolean = false
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(if (compact) 6.dp else 8.dp)
                .background(color, RoundedCornerShape(50))
        )
        Text(
            label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = if (compact) 10.sp else 11.sp
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false
        )
    }
}

private val RestDayAccent = Color(0xFFE67E22)
private val AbsentDayAccent = Color(0xFFD64545)

@Composable
private fun CalendarDayCell(
    date: LocalDate,
    record: WorkRecordEntity?,
    isToday: Boolean,
    isRestDay: Boolean,
    isAbsent: Boolean,
    cellHeight: Dp,
    compact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isWeekend = date.dayOfWeek.value == 6 || date.dayOfWeek.value == 7
    val background = when {
        isRestDay -> RestDayAccent.copy(alpha = 0.16f)
        isAbsent -> AbsentDayAccent.copy(alpha = 0.12f)
        record != null -> MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
        isToday -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.10f)
        isWeekend -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.50f)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.26f)
    }
    val borderColor = when {
        isRestDay -> RestDayAccent
        isAbsent -> AbsentDayAccent
        isToday -> MaterialTheme.colorScheme.secondary
        record != null -> MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
        else -> Color.Transparent
    }
    val markerText = when {
        isRestDay -> "休"
        isAbsent -> "缺"
        else -> null
    }
    val markerColor = if (isRestDay) RestDayAccent else AbsentDayAccent
    val compactTextStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = if (compact) 9.sp else 11.sp,
        lineHeight = if (compact) 10.sp else 13.sp
    )

    Surface(
        modifier = modifier
            .height(cellHeight)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = background,
        border = BorderStroke(if (borderColor == Color.Transparent) 0.dp else 1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 2.dp, vertical = 3.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    date.dayOfMonth.toString(),
                    fontSize = if (compact) 13.sp else 14.sp,
                    lineHeight = if (compact) 15.sp else 17.sp,
                    fontWeight = if (isToday || record != null || isRestDay || isAbsent) FontWeight.Bold else FontWeight.Medium,
                    color = when {
                        isToday -> MaterialTheme.colorScheme.secondary
                        isRestDay -> Color(0xFFB45309)
                        isAbsent -> AbsentDayAccent
                        isWeekend -> MaterialTheme.colorScheme.error.copy(alpha = 0.85f)
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    softWrap = false
                )
                if (record != null && markerText != null) {
                    if (compact) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .size(6.dp)
                                .background(markerColor, RoundedCornerShape(50))
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .size(15.dp)
                                .background(markerColor, RoundedCornerShape(50)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                markerText,
                                color = Color.White,
                                fontSize = 9.sp,
                                lineHeight = 9.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = if (record != null) Alignment.BottomCenter else Alignment.Center
            ) {
                if (record != null) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        Text(
                            moneyShort(record.totalPay),
                            style = compactTextStyle,
                            color = if (record.totalPay < 0) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )

                        Text(
                            formatHours(recordTotalMinutes(record)),
                            style = compactTextStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                } else if (markerText != null) {
                    if (compact) {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .background(markerColor, RoundedCornerShape(50)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                markerText,
                                color = Color.White,
                                fontSize = 9.sp,
                                lineHeight = 10.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    } else {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = markerColor
                        ) {
                            Text(
                                if (isRestDay) "休息日" else "缺勤",
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                color = Color.White,
                                fontSize = 9.sp,
                                lineHeight = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun RecordDetailCard(record: WorkRecordEntity) {
    val segments = remember(record.workSegmentsJson) {
        WorkSegmentJson.decode(record.workSegmentsJson)
    }

    val reportRow = remember(record) {
        ReportExporter.buildRows(listOf(record)).firstOrNull()
    }

    Card(
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "工作时段",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            if (segments.isNotEmpty()) {
                segments.forEachIndexed { index, segment ->
                    SegmentDetailRow(index, segment)
                }
            } else {
                Text(
                    "旧版记录：${record.startTimeMillis?.let(::formatTime) ?: "--:--"} - " +
                            "${record.endTimeMillis?.let(::formatTime) ?: "--:--"}",
                    style = MaterialTheme.typography.bodyMedium
                )

                Text(
                    "旧记录没有保存各段加班的具体位置，以下仅展示原有工时统计。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            HorizontalDivider()

            Text(
                "工时统计",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            DetailRow("正常工时", formatHours(record.normalMinutes))
            DetailRow("加班工时", formatHours(record.overtimeMinutes))
            DetailRow("总工时", formatHours(recordTotalMinutes(record)), true)

            HorizontalDivider()

            Text(
                "工资明细",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            DetailRow("正常工资", money(reportRow?.normalPay ?: record.normalPay))
            DetailRow("加班工资", money(reportRow?.overtimePay ?: record.overtimePay))
            DetailRow(
                "计件及提成",
                money(reportRow?.pieceAndCommission ?: (record.piecePay + record.commissionPay))
            )
            DetailRow(
                "奖金及补贴",
                money(reportRow?.bonusAndAllowance ?: (record.bonus + record.allowance + record.nightAllowance))
            )
            DetailRow("扣款", money(reportRow?.deduction ?: record.deduction))

            HorizontalDivider()

            DetailRow("当天应得工资", money(record.totalPay), true)

            if (record.notes.isNotBlank()) {
                HorizontalDivider()

                Text(
                    "备注",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

                Text(record.notes)
            }
        }
    }
}

@Composable
internal fun SegmentDetailRow(
    index: Int,
    segment: WorkSegment
) {
    val overtimeText = when (segment.actualOvertimeType()) {
        "WEEKDAY" -> "平时加班"
        "REST_DAY" -> "休息日加班"
        "HOLIDAY" -> "法定节假日加班"
        else -> "正常工时"
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                "时段 ${index + 1}：${segment.startTime} - ${segment.endTime}",
                fontWeight = FontWeight.Medium
            )

            Text(
                overtimeText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Text(
            formatHours(segment.durationMinutes()),
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun MonthStatistic(
    label: String,
    value: String
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )

        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
internal fun DetailRow(
    label: String,
    value: String,
    strong: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            label,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Text(
            value,
            fontWeight = if (strong) FontWeight.Bold else FontWeight.Normal
        )
    }
}

internal fun recordTotalMinutes(record: WorkRecordEntity): Int {
    val segments = WorkSegmentJson.decode(record.workSegmentsJson)

    return if (segments.isNotEmpty()) {
        segments.sumOf { it.durationMinutes() }
    } else {
        record.normalMinutes + record.overtimeMinutes
    }
}

internal fun formatTime(millis: Long): String {
    return try {
        java.time.Instant.ofEpochMilli(millis)
            .atZone(java.time.ZoneId.systemDefault())
            .toLocalTime()
            .format(DateTimeFormatter.ofPattern("HH:mm"))
    } catch (_: Exception) {
        "--:--"
    }
}

internal fun formatHours(minutes: Int): String {
    return "%.2fh".format(minutes / 60.0)
}

internal fun money(value: Double): String {
    return if (value < 0) "-¥%.2f".format(-value) else "¥%.2f".format(value)
}

internal fun moneyShort(value: Double): String {
    return if (value >= 10000) {
        "¥%.1f万".format(value / 10000)
    } else {
        "¥%.0f".format(value)
    }
}

