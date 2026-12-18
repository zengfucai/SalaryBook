package com.salarybook.ui.calendar

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.salarybook.data.SalaryRepository
import com.salarybook.data.local.SalaryDatabase
import com.salarybook.data.local.WorkRecordEntity
import com.salarybook.domain.salary.BaseSalaryAdjuster
import com.salarybook.domain.salary.ChineseHolidayCalendar
import com.salarybook.ui.record.RecordScreen
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/**
 * 单日工时记录详情页：
 * - 从工资日历点击某一天进入；
 * - 查看当天工作时段、工时统计和工资明细；
 * - 支持新增、编辑（完整表单）和删除当天工时记录。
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

    val rawRecord = records.firstOrNull { it.workDate == date.toString() }
    // 单日详情展示当天实际工资，不把整月底薪重算结果摊到某一天
    val record = rawRecord

    var editing by remember(date) { mutableStateOf(false) }
    var editorKey by remember(date) { mutableStateOf(0L) }
    var deletingRecord by remember(date) { mutableStateOf<WorkRecordEntity?>(null) }

    val dateTitle = date.format(DateTimeFormatter.ofPattern("yyyy年M月d日"))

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
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回工资日历"
                )
            }
            Text(
                "$dateTitle 记录",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Card(
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        if (isRestDay) "这一天已标记为休息日" else "手动休息日",
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        if (isRestDay) {
                            "日历会显示橙色“休”标识，底薪满勤计算不会把这一天算作缺勤。"
                        } else {
                            "如果这天因个人原因休息，可手动标记为休息日，不影响底薪满勤。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val toggleRestDay: () -> Unit = {
                        scope.launch {
                            try {
                                repository.setRestDay(date.toString(), !isRestDay)
                            } catch (_: Exception) {
                            }
                        }
                    }
                    if (isRestDay) {
                        Button(
                            onClick = toggleRestDay,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFE67E22),
                                contentColor = Color.White
                            )
                        ) {
                            Text("取消休息日标记", fontWeight = FontWeight.Bold)
                        }
                    } else {
                        OutlinedButton(
                            onClick = toggleRestDay,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("标记为休息日")
                        }
                    }
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val absentTitle = when {
                        record != null -> "当天已有工作记录"
                        !isScheduledWorkday && !isManualAbsent -> "非应出勤工作日"
                        isManualAbsent -> "这一天已标记为缺勤"
                        isAutoAbsent -> "这一天已按缺勤扣减底薪"
                        else -> "手动缺勤"
                    }
                    Text(
                        absentTitle,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val absentDescription = when {
                        record != null -> "已有工作记录，不会按缺勤重复扣减底薪。"
                        !isScheduledWorkday && !isManualAbsent ->
                            "周末或法定节假日不参与底薪缺勤扣减，无需标记缺勤。"
                        isManualAbsent && date.isAfter(today) ->
                            "日历会显示红色“缺”标识，到该日期后底薪满勤计算会扣减一天工资。"
                        isManualAbsent ->
                            "日历会显示红色“缺”标识，底薪满勤计算会按缺勤扣减一天工资。"
                        isAutoAbsent ->
                            "这一天未录入工时，底薪已按缺勤扣减；如属正常休息可改为标记休息日。"
                        isRestDay ->
                            "当前已标记为休息日；如改为标记缺勤，将取消休息日标记并按缺勤扣减底薪。"
                        else ->
                            "如果这天未出勤，可手动标记为缺勤，日历会显示红色“缺”标识并扣减一天底薪。"
                    }
                    Text(
                        absentDescription,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (record == null && isScheduledWorkday && (isManualAbsent || !isAutoAbsent)) {
                        val toggleAbsentDay: () -> Unit = {
                            scope.launch {
                                try {
                                    repository.setAbsentDay(date.toString(), !isManualAbsent)
                                } catch (_: Exception) {
                                }
                            }
                        }
                        if (isManualAbsent) {
                            Button(
                                onClick = toggleAbsentDay,
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFFD64545),
                                    contentColor = Color.White
                                )
                            ) {
                                Text("取消缺勤标记", fontWeight = FontWeight.Bold)
                            }
                        } else {
                            OutlinedButton(
                                onClick = toggleAbsentDay,
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = Color(0xFFD64545)
                                )
                            ) {
                                Text("标记为缺勤")
                            }
                        }
                    }
                }
            }

            if (record == null) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            "这一天还没有工作记录",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (activeProfile != null) {
                            Button(
                                onClick = {
                                    editorKey += 1
                                    editing = true
                                }
                            ) {
                                Text("记录这一天")
                            }
                        } else {
                            Text(
                                "请先在「我的」中创建薪资模式",
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                RecordDetailCard(record)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = {
                            editorKey += 1
                            editing = true
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("编辑工时")
                    }

                    OutlinedButton(
                        onClick = { deletingRecord = record },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Text("删除记录")
                    }
                }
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