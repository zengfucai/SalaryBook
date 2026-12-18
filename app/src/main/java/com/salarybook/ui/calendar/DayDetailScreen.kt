package com.salarybook.ui.calendar

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salarybook.data.SalaryRepository
import com.salarybook.data.local.SalaryDatabase
import com.salarybook.data.local.WorkRecordEntity
import com.salarybook.domain.salary.BaseSalaryAdjuster
import com.salarybook.domain.salary.ChineseHolidayCalendar
import com.salarybook.ui.record.RecordScreen
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private val RestMarkAccent = Color(0xFFE67E22)
private val AbsentMarkAccent = Color(0xFFD64545)

/**
 * 单日工时记录详情页：
 * - 从工资日历点击某一天进入；
 * - 未记录时突出「记录当天工时」入口；
 * - 查看当天工作时段、工时统计和工资明细；
 * - 支持新增、编辑（完整表单）和删除当天工时记录；
 * - 支持手动标记休息日 / 缺勤日。
 */
@Composable
fun DayDetailScreen(
    date: LocalDate,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val repository = remember {
        SalaryRepository(SalaryDatabase.getInstance(context))
    }

    val activeProfile by repository.getActiveProfile()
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
    val isRestDay = date in restDateSet

    val absentDays by repository.getAllAbsentDays()
        .collectAsState(initial = emptyList())
    val absentDateSet = remember(absentDays) {
        absentDays.mapNotNull {
            runCatching { LocalDate.parse(it.workDate) }.getOrNull()
        }.toSet()
    }
    val isManualAbsent = date in absentDateSet
    val isScheduledWorkday = date.dayOfWeek != DayOfWeek.SATURDAY &&
            date.dayOfWeek != DayOfWeek.SUNDAY &&
            !ChineseHolidayCalendar.isStatutoryHoliday(date)
    val today = LocalDate.now()
    val countedMissingDates = remember(records, date, today, restDateSet, absentDateSet) {
        BaseSalaryAdjuster.missingDates(
            records = records,
            month = YearMonth.from(date),
            today = today,
            restDays = restDateSet,
            absentDays = absentDateSet
        )
    }
    val isAutoAbsent = date in countedMissingDates && !isManualAbsent
    val isAbsent = isManualAbsent || isAutoAbsent

    val record = records.firstOrNull { it.workDate == date.toString() }

    var editing by remember(date) { mutableStateOf(false) }
    var editorKey by remember(date) { mutableStateOf(0L) }
    var deletingRecord by remember(date) { mutableStateOf<WorkRecordEntity?>(null) }

    val dateTitle = date.format(DateTimeFormatter.ofPattern("yyyy年M月d日"))
    val weekdayText = date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.CHINA)

    BackHandler {
        if (editing) {
            editing = false
        } else {
            onBack()
        }
    }

    if (editing) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { editing = false }) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回记录详情"
                    )
                }
                Text(
                    if (record == null) "新增工时 · $dateTitle" else "编辑工时 · $dateTitle",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            Box(modifier = Modifier.weight(1f)) {
                RecordScreen(
                    requestedDate = date,
                    requestedProfileId = record?.profileId ?: activeProfile?.id,
                    requestKey = editorKey,
                    onRequestHandled = {},
                    onRecordSaved = { editing = false }
                )
            }
        }
        return
    }

    val statusText: String
    val statusColor: Color
    when {
        record != null -> {
            statusText = "已记录工时"
            statusColor = MaterialTheme.colorScheme.secondary
        }
        isRestDay -> {
            statusText = "休息日"
            statusColor = RestMarkAccent
        }
        isAbsent -> {
            statusText = "缺勤"
            statusColor = AbsentMarkAccent
        }
        else -> {
            statusText = "未记录"
            statusColor = MaterialTheme.colorScheme.onSurfaceVariant
        }
    }

    val toggleRestDay: () -> Unit = {
        scope.launch {
            try {
                repository.setRestDay(date.toString(), !isRestDay)
            } catch (_: Exception) {
            }
        }
    }
    val toggleAbsentDay: () -> Unit = {
        scope.launch {
            try {
                repository.setAbsentDay(date.toString(), !isManualAbsent)
            } catch (_: Exception) {
            }
        }
    }
    val startRecording: () -> Unit = {
        editorKey += 1
        editing = true
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // 顶部标题栏：日期 + 星期 + 当天状态
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 2.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回工资日历"
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        dateTitle,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        weekdayText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = statusColor.copy(alpha = 0.12f)
                ) {
                    Text(
                        statusText,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        color = statusColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 28.dp)),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (record == null) {
                RecordEmptyHeroCard(
                    hasProfile = activeProfile != null,
                    onClick = startRecording
                )

                AttendanceMarkCard(
                    isRestDay = isRestDay,
                    isManualAbsent = isManualAbsent,
                    isAutoAbsent = isAutoAbsent,
                    isScheduledWorkday = isScheduledWorkday,
                    hasRecord = false,
                    isFutureDate = date.isAfter(today),
                    onToggleRestDay = toggleRestDay,
                    onToggleAbsentDay = toggleAbsentDay
                )
            } else {
                RecordDetailCard(record)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = startRecording,
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("编辑工时记录", fontWeight = FontWeight.SemiBold)
                    }

                    OutlinedButton(
                        onClick = { deletingRecord = record },
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Text("删除记录")
                    }
                }

                AttendanceMarkCard(
                    isRestDay = isRestDay,
                    isManualAbsent = isManualAbsent,
                    isAutoAbsent = isAutoAbsent,
                    isScheduledWorkday = isScheduledWorkday,
                    hasRecord = true,
                    isFutureDate = date.isAfter(today),
                    onToggleRestDay = toggleRestDay,
                    onToggleAbsentDay = toggleAbsentDay
                )
            }

            Spacer(Modifier.height(4.dp))
        }
    }

    deletingRecord?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingRecord = null },
            title = { Text("删除工时记录") },
            text = {
                Text("确定删除 ${target.workDate} 的工时记录吗？删除后无法恢复。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        deletingRecord = null
                        scope.launch {
                            try {
                                repository.deleteRecord(target)
                            } catch (_: Exception) {
                            }
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text("确认删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingRecord = null }) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun RecordEmptyHeroCard(
    hasProfile: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF3B82D9), Color(0xFF1D4D8A))
                )
            )
            .padding(20.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(Color.White.copy(alpha = 0.16f), RoundedCornerShape(13.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        "还没有当天工时记录",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "补记上班时段、加班和收入",
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 12.sp
                    )
                }
            }

            Text(
                "记录后会自动计算当天工资，并同步到日历、工资报表和工资条。",
                color = Color.White.copy(alpha = 0.86f),
                fontSize = 13.sp,
                lineHeight = 19.sp
            )

            if (hasProfile) {
                Button(
                    onClick = onClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(15.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = Color(0xFF1D5FAE)
                    )
                ) {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "记录当天工时",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color.White.copy(alpha = 0.16f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "请先在「我的」中创建薪资模式，再记录工时",
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
private fun AttendanceMarkCard(
    isRestDay: Boolean,
    isManualAbsent: Boolean,
    isAutoAbsent: Boolean,
    isScheduledWorkday: Boolean,
    hasRecord: Boolean,
    isFutureDate: Boolean,
    onToggleRestDay: () -> Unit,
    onToggleAbsentDay: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .height(18.dp)
                        .background(
                            MaterialTheme.colorScheme.primary,
                            RoundedCornerShape(50)
                        )
                )
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(
                        "考勤标记",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "标记结果会联动日历和底薪计算",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            val restDesc = when {
                isRestDay -> "已生效：不计缺勤，不影响底薪满勤"
                hasRecord -> "当天已有工作记录，可正常标记休息日"
                else -> "因个人原因休息，不影响满勤，日历显示橙标"
            }
            AttendanceOptionRow(
                badgeText = "休",
                badgeColor = RestMarkAccent,
                title = if (isRestDay) "已标记休息日" else "标记为休息日",
                description = restDesc,
                active = isRestDay,
                enabled = true,
                actionText = if (isRestDay) "取消" else "标记",
                onClick = onToggleRestDay
            )

            val absentEnabled = !hasRecord && isScheduledWorkday &&
                    (isManualAbsent || !isAutoAbsent)
            val absentActive = isManualAbsent || isAutoAbsent
            val absentTitle = when {
                isManualAbsent -> "已标记缺勤"
                !isScheduledWorkday && !hasRecord -> "缺勤"
                isAutoAbsent -> "已按缺勤扣减"
                else -> "标记为缺勤"
            }
            val absentDesc = when {
                hasRecord -> "已有工作记录，不按缺勤重复扣减底薪"
                !isScheduledWorkday -> "周末或法定节假日无需标记缺勤"
                isManualAbsent && isFutureDate -> "到该日期后扣减一天底薪，日历显示红标"
                isManualAbsent -> "已扣减一天底薪，日历显示红色缺勤标识"
                isAutoAbsent -> "当天未录工时，已按缺勤扣减一天底薪"
                isRestDay -> "当前按休息日处理；改为缺勤将取消休息日"
                else -> "未出勤扣减一天底薪，日历显示红色缺勤标识"
            }
            AttendanceOptionRow(
                badgeText = "缺",
                badgeColor = AbsentMarkAccent,
                title = absentTitle,
                description = absentDesc,
                active = absentActive,
                enabled = absentEnabled,
                actionText = if (isManualAbsent) "取消" else "标记",
                disabledText = when {
                    hasRecord -> "已记录"
                    isAutoAbsent -> "已扣勤"
                    else -> "无需标记"
                },
                onClick = onToggleAbsentDay
            )
        }
    }
}

@Composable
private fun AttendanceOptionRow(
    badgeText: String,
    badgeColor: Color,
    title: String,
    description: String,
    active: Boolean,
    enabled: Boolean,
    actionText: String,
    disabledText: String = "无需标记",
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = if (active) {
            badgeColor.copy(alpha = 0.10f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (active) badgeColor.copy(alpha = 0.45f) else Color.Transparent
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .background(
                        if (active) badgeColor else badgeColor.copy(alpha = 0.14f),
                        RoundedCornerShape(12.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    badgeText,
                    color = if (active) Color.White else badgeColor,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            }

            Spacer(Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    description,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.width(8.dp))

            if (enabled) {
                if (active) {
                    Button(
                        onClick = onClick,
                        modifier = Modifier.height(36.dp),
                        shape = RoundedCornerShape(50),
                        contentPadding = PaddingValues(horizontal = 13.dp, vertical = 0.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = badgeColor,
                            contentColor = Color.White
                        )
                    ) {
                        Text(actionText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                } else {
                    OutlinedButton(
                        onClick = onClick,
                        modifier = Modifier.height(36.dp),
                        shape = RoundedCornerShape(50),
                        contentPadding = PaddingValues(horizontal = 13.dp, vertical = 0.dp),
                        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.65f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = badgeColor
                        )
                    ) {
                        Text(actionText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        disabledText,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}