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
import com.salarybook.ui.record.RecordScreen
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.time.LocalDate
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

    val rawRecord = records.firstOrNull { it.workDate == date.toString() }
    val record = remember(records, restDateSet) {
        BaseSalaryAdjuster.adjustAll(records, restDays = restDateSet)
            .firstOrNull { it.workDate == date.toString() }
    } ?: rawRecord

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