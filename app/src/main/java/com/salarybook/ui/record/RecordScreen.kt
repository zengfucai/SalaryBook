package com.salarybook.ui.record
import androidx.compose.foundation.lazy.LazyColumn
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.salarybook.data.BackupManager
import com.salarybook.data.SalaryRepository
import com.salarybook.data.local.SalaryDatabase
import com.salarybook.data.local.WorkProfileEntity
import com.salarybook.data.local.WorkRecordEntity
import com.salarybook.domain.salary.SalaryCalculationInput
import com.salarybook.domain.salary.SalaryItemConfig
import com.salarybook.domain.salary.salaryTypeName
import com.salarybook.domain.salary.SalaryCalculator
import com.salarybook.domain.salary.WorkSegment
import com.salarybook.domain.salary.WorkSegmentJson
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

private const val OVERTIME_NONE = "NONE"
private const val OVERTIME_WEEKDAY = "WEEKDAY"
private const val OVERTIME_REST_DAY = "REST_DAY"
private const val OVERTIME_HOLIDAY = "HOLIDAY"

private const val TEMPLATE_PREFS = BackupManager.TEMPLATE_PREFS

/**
 * 工作时段模板
 */
private data class WorkSegmentTemplate(
    val id: String,
    val name: String,
    val segments: List<WorkSegment>
)

/**
 * 根据日期自动识别加班类型。
 *
 * 周六、周日：休息日加班
 * 周一至周五：平时加班
 * 法定节假日：保留手动选择
 * 未勾选加班：NONE
 */
private fun classifySegmentsForDate(
    segments: List<WorkSegment>,
    date: LocalDate
): List<WorkSegment> {
    val isWeekend = date.dayOfWeek.value == 6 ||
            date.dayOfWeek.value == 7

    return segments.map { segment ->
        when {
            // 明确指定法定节假日的，保留节假日类型
            segment.isOvertime &&
                    segment.overtimeType == OVERTIME_HOLIDAY -> {
                segment.copy(isOvertime = true)
            }

            // 周六、周日：全部时段自动计入休息日加班
            isWeekend -> {
                segment.copy(
                    isOvertime = true,
                    overtimeType = OVERTIME_REST_DAY
                )
            }

            // 工作日：保留原有手动加班设置
            segment.isOvertime -> {
                segment.copy(
                    overtimeType = OVERTIME_WEEKDAY
                )
            }

            else -> {
                segment.copy(
                    isOvertime = false,
                    overtimeType = OVERTIME_NONE
                )
            }
        }
    }
}

/**
 * 模板本地存储
 *
 * 每个薪资模式独立保存模板。
 * 使用 SharedPreferences，不需要修改 Room 数据库。
 */
private fun loadTemplates(
    context: Context,
    profileId: Any
): List<WorkSegmentTemplate> {
    return try {
        val preferences = context.getSharedPreferences(
            TEMPLATE_PREFS,
            Context.MODE_PRIVATE
        )

        val json = preferences.getString(
            "profile_${profileId}",
            "[]"
        ) ?: "[]"

        val array = JSONArray(json)

        buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue

                val segments = WorkSegmentJson.decode(
                    item.optString("segments", "[]")
                )

                add(
                    WorkSegmentTemplate(
                        id = item.optString("id"),
                        name = item.optString("name"),
                        segments = segments
                    )
                )
            }
        }
    } catch (_: Exception) {
        emptyList()
    }
}

private fun saveTemplates(
    context: Context,
    profileId: Any,
    templates: List<WorkSegmentTemplate>
) {
    val array = JSONArray()

    templates.forEach { template ->
        array.put(
            JSONObject().apply {
                put("id", template.id)
                put("name", template.name)
                put(
                    "segments",
                    WorkSegmentJson.encode(template.segments)
                )
            }
        )
    }

    context.getSharedPreferences(
        TEMPLATE_PREFS,
        Context.MODE_PRIVATE
    ).edit()
        .putString("profile_${profileId}", array.toString())
        .apply()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordScreen(
    requestedDate: LocalDate? = null,
    requestedProfileId: Long? = null,
    requestKey: Long = 0L,
    onRequestHandled: () -> Unit = {},
    onRecordSaved: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val repository = remember {
        SalaryRepository(SalaryDatabase.getInstance(context))
    }

    val profiles by repository.getAllProfiles()
        .collectAsState(initial = emptyList())

    val activeProfile by repository.getActiveProfile()
        .collectAsState(initial = null)

    var selectedProfile by remember {
        mutableStateOf<WorkProfileEntity?>(null)
    }

    var profileExpanded by remember {
        mutableStateOf(false)
    }

    var workDate by remember {
        mutableStateOf(LocalDate.now())
    }

    var segments by remember {
        mutableStateOf(listOf<WorkSegment>())
    }

    var templates by remember {
        mutableStateOf(listOf<WorkSegmentTemplate>())
    }

    var showTemplateDialog by remember {
        mutableStateOf(false)
    }

    var templateMenuExpanded by remember {
        mutableStateOf(false)
    }

    var pieceCount by remember { mutableStateOf("") }
    var commissionBase by remember { mutableStateOf("") }
    var commissionPay by remember { mutableStateOf("") }
    var bonus by remember { mutableStateOf("") }
    var allowance by remember { mutableStateOf("") }
    var nightHours by remember { mutableStateOf("") }
    var nightAllowance by remember { mutableStateOf("") }
    var deduction by remember { mutableStateOf("") }
    var paidUnits by remember { mutableStateOf("1") }
    var notes by remember { mutableStateOf("") }

    var customIncome by remember {
        mutableStateOf(mapOf<String, String>())
    }

    var customDeduction by remember {
        mutableStateOf(mapOf<String, String>())
    }
    var existingRecord by remember {
        mutableStateOf<WorkRecordEntity?>(null)
    }

    var statusMessage by remember {
        mutableStateOf("")
    }

    var isSaving by remember {
        mutableStateOf(false)
    }

    val profile = selectedProfile ?: activeProfile

    LaunchedEffect(activeProfile) {
        if (selectedProfile == null) {
            selectedProfile = activeProfile
        }
    }

    // 处理从日历页面跳转过来的日期/档案请求
    LaunchedEffect(requestKey, profiles) {
        if (requestKey == 0L ||
            (requestedDate == null && requestedProfileId == null)
        ) {
            return@LaunchedEffect
        }

        requestedDate?.let { workDate = it }

        val targetProfileId = requestedProfileId
        if (targetProfileId == null) {
            onRequestHandled()
        } else {
            val target = profiles.firstOrNull { it.id == targetProfileId }
            if (target != null) {
                selectedProfile = target
                onRequestHandled()
            }
        }
    }

    // 切换薪资模式时，加载对应档案的模板
    LaunchedEffect(profile?.id) {
        templates = profile?.id?.let {
            loadTemplates(context, it)
        } ?: emptyList()
    }

    // 切换日期或薪资模式时，加载当天记录
    LaunchedEffect(profile?.id, workDate) {
        val currentProfile = profile ?: return@LaunchedEffect

        val record = repository.getRecordByDate(workDate.toString())

        existingRecord = record

        // 工时记录全局共享；编辑旧记录时自动切回它原本所属的薪资模式
        if (record != null) {
            val originalProfile = repository.getProfileById(record.profileId)
            if (originalProfile != null && originalProfile.id != currentProfile.id) {
                selectedProfile = originalProfile
                return@LaunchedEffect
            }
        }

        if (record == null) {
            val previousRecord = repository
                .getAllRecords()
                .first()
                .filter {
                    it.workDate < workDate.toString()
                }
                .maxByOrNull {
                    it.workDate
                }

            val previousSegments = previousRecord?.let {
                WorkSegmentJson.decode(it.workSegmentsJson)
            }.orEmpty()

            val loadedSegments = when {
                previousSegments.isNotEmpty() -> {
                    previousSegments.map {
                        it.copy(id = UUID.randomUUID().toString())
                    }
                }

                previousRecord != null -> {
                    val start = previousRecord.startTimeMillis?.let {
                        java.time.Instant.ofEpochMilli(it)
                            .atZone(ZoneId.systemDefault())
                            .toLocalTime()
                            .format(
                                DateTimeFormatter.ofPattern("HH:mm")
                            )
                    } ?: "09:00"

                    val end = previousRecord.endTimeMillis?.let {
                        java.time.Instant.ofEpochMilli(it)
                            .atZone(ZoneId.systemDefault())
                            .toLocalTime()
                            .format(
                                DateTimeFormatter.ofPattern("HH:mm")
                            )
                    } ?: "18:00"

                    listOf(
                        WorkSegment(
                            id = UUID.randomUUID().toString(),
                            startTime = start,
                            endTime = end
                        )
                    )
                }

                else -> {
                    listOf(
                        WorkSegment(
                            id = UUID.randomUUID().toString(),
                            startTime = "09:00",
                            endTime = "18:00"
                        )
                    )
                }
            }

            // 新日期自动识别周末加班类型
            segments = classifySegmentsForDate(
                loadedSegments,
                workDate
            )

            pieceCount = ""
            commissionBase = ""
            commissionPay = ""
            bonus = ""
            allowance = ""
            nightHours = ""
            nightAllowance = ""
            deduction = ""
            paidUnits = "1"
            notes = ""
            customIncome = emptyMap()
            customDeduction = emptyMap()

        } else {
            val decoded = WorkSegmentJson.decode(
                record.workSegmentsJson
            )

            val loadedSegments = if (decoded.isNotEmpty()) {
                decoded
            } else {
                val start = record.startTimeMillis?.let {
                    java.time.Instant.ofEpochMilli(it)
                        .atZone(ZoneId.systemDefault())
                        .toLocalTime()
                        .format(
                            DateTimeFormatter.ofPattern("HH:mm")
                        )
                } ?: "09:00"

                val end = record.endTimeMillis?.let {
                    java.time.Instant.ofEpochMilli(it)
                        .atZone(ZoneId.systemDefault())
                        .toLocalTime()
                        .format(
                            DateTimeFormatter.ofPattern("HH:mm")
                        )
                } ?: "18:00"

                listOf(
                    WorkSegment(
                        id = UUID.randomUUID().toString(),
                        startTime = start,
                        endTime = end
                    )
                )
            }

            segments = classifySegmentsForDate(
                loadedSegments,
                workDate
            )

            pieceCount = record.pieceCount.toString()
            commissionBase = record.commissionBase.toString()
            commissionPay = record.commissionPay.toString()
            bonus = record.bonus.toString()
            allowance = record.allowance.toString()
            nightHours = record.nightHours.toString()
            nightAllowance = record.nightAllowance.toString()
            deduction = record.deduction.toString()
            paidUnits = record.paidUnits.toString()
            notes = record.notes
            customIncome = decodeValues(record.customIncomeValues)
            customDeduction = decodeValues(record.customDeductionValues)
        }
    }

    val classifiedSegments = remember(segments, workDate) {
        classifySegmentsForDate(segments, workDate)
    }

    val normalMinutes = classifiedSegments
        .filter { !it.isOvertime }
        .sumOf { it.durationMinutes() }

    val weekdayOvertimeMinutes = classifiedSegments
        .filter {
            it.isOvertime &&
                    it.actualOvertimeType() == OVERTIME_WEEKDAY
        }
        .sumOf { it.durationMinutes() }

    val restDayOvertimeMinutes = classifiedSegments
        .filter {
            it.isOvertime &&
                    it.actualOvertimeType() == OVERTIME_REST_DAY
        }
        .sumOf { it.durationMinutes() }

    val holidayOvertimeMinutes = classifiedSegments
        .filter {
            it.isOvertime &&
                    it.actualOvertimeType() == OVERTIME_HOLIDAY
        }
        .sumOf { it.durationMinutes() }

    val totalMinutes = normalMinutes +
            weekdayOvertimeMinutes +
            restDayOvertimeMinutes +
            holidayOvertimeMinutes

    val input = remember(
        profile,
        workDate,
        normalMinutes,
        weekdayOvertimeMinutes,
        restDayOvertimeMinutes,
        holidayOvertimeMinutes,
        pieceCount,
        commissionBase,
        commissionPay,
        bonus,
        allowance,
        nightHours,
        nightAllowance,
        deduction,
        paidUnits,
        customIncome,
        customDeduction
    ) {
        val p = profile

        SalaryCalculationInput(
            salaryType = p?.salaryType ?: "HOURLY",
            monthlySalary = p?.monthlySalary ?: 0.0,
            hourlyRate = p?.hourlyRate ?: 0.0,
            dailyRate = p?.dailyRate ?: 0.0,
            weeklyRate = p?.weeklyRate ?: 0.0,
            monthlyAllocationDays = p?.monthlyAllocationDays ?: 0.0,
            calendarDaysInMonth = workDate.lengthOfMonth(),
            weeklyAllocationDays = p?.weeklyAllocationDays ?: 0.0,
            paidUnits = paidUnits.toDoubleOrNull() ?: 1.0,
            basePayUnits = if (
                workDate.dayOfWeek.value in 1..5 &&
                holidayOvertimeMinutes == 0 &&
                (
                        normalMinutes +
                                weekdayOvertimeMinutes +
                                restDayOvertimeMinutes
                        ) > 0
            ) {
                paidUnits.toDoubleOrNull() ?: 1.0
            } else {
                0.0
            },
            normalMinutes = normalMinutes,
            overtimeMinutes = 0,
            overtimeMultiplier = p?.weekdayOvertimeMultiplier ?: 1.5,
            weekdayOvertimeMinutes = weekdayOvertimeMinutes,
            restDayOvertimeMinutes = restDayOvertimeMinutes,
            holidayOvertimeMinutes = holidayOvertimeMinutes,
            weekdayOvertimeMultiplier = p?.weekdayOvertimeMultiplier ?: 1.5,
            restDayOvertimeMultiplier = p?.restDayOvertimeMultiplier ?: 2.0,
            holidayOvertimeMultiplier = p?.holidayOvertimeMultiplier ?: 3.0,
            standardHoursPerDay = p?.standardHoursPerDay ?: 8.0,
            pieceCount = pieceCount.toDoubleOrNull() ?: 0.0,
            pieceRate = p?.pieceRate ?: 0.0,
            commissionBase = commissionBase.toDoubleOrNull() ?: 0.0,
            commissionRate = p?.commissionRate ?: 0.0,
            commissionPay = commissionPay.toDoubleOrNull() ?: 0.0,
            bonus = bonus.toDoubleOrNull() ?: 0.0,
            allowance = allowance.toDoubleOrNull() ?: 0.0,
            nightHours = nightHours.toDoubleOrNull() ?: 0.0,
            nightAllowancePerHour = p?.nightAllowancePerHour ?: 0.0,
            nightAllowance = nightAllowance.toDoubleOrNull() ?: 0.0,
            deduction = deduction.toDoubleOrNull() ?: 0.0,
            customIncome = customIncome.values.sumOf {
                it.toDoubleOrNull() ?: 0.0
            },
            customDeduction = customDeduction.values.sumOf {
                it.toDoubleOrNull() ?: 0.0
            }
        )
    }

    val calculation = remember(input) {
        SalaryCalculator.calculate(input)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                "记录工时",
                style = MaterialTheme.typography.headlineSmall
            )
        }

        // 薪资模式和日期
        item {
            Card {
                Column(
                    Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        "薪资模式",
                        style = MaterialTheme.typography.titleMedium
                    )

                    ExposedDropdownMenuBox(
                        expanded = profileExpanded,
                        onExpandedChange = {
                            profileExpanded = it
                        }
                    ) {
                        OutlinedTextField(
                            value = profile?.let { salaryTypeName(it.salaryType) } ?: "暂无薪资模式",
                            onValueChange = {},
                            readOnly = true,
                            label = {
                                Text("选择薪资模式")
                            },
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(
                                    profileExpanded
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .menuAnchor()
                        )

                        ExposedDropdownMenu(
                            expanded = profileExpanded,
                            onDismissRequest = {
                                profileExpanded = false
                            }
                        ) {
                            profiles.forEach { item ->
                                DropdownMenuItem(
                                    text = {
                                        Text(salaryTypeName(item.salaryType))
                                    },
                                    onClick = {
                                        selectedProfile = item
                                        profileExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            DatePickerDialog(
                                context,
                                { _, year, month, day ->
                                    workDate = LocalDate.of(
                                        year,
                                        month + 1,
                                        day
                                    )
                                },
                                workDate.year,
                                workDate.monthValue - 1,
                                workDate.dayOfMonth
                            ).show()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("工作日期：$workDate")
                    }
                }
            }
        }

        // 工作时段：主界面仅显示已选中的紧凑时间段，详细设置统一在「工作时段管理」中
        item {
            Card {
                Column(
                    Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "工作时段",
                            style = MaterialTheme.typography.titleMedium
                        )

                        Spacer(Modifier.weight(1f))

                        TextButton(
                            enabled = profile != null,
                            onClick = {
                                showTemplateDialog = true
                            }
                        ) {
                            Text("工作时段管理")
                        }
                    }

                    if (profile != null && templates.isNotEmpty()) {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { templateMenuExpanded = true },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("选择已保存的工作时段")
                                Spacer(Modifier.weight(1f))
                                Text("▼")
                            }

                            DropdownMenu(
                                expanded = templateMenuExpanded,
                                onDismissRequest = { templateMenuExpanded = false },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                templates.forEach { template ->
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(
                                                    template.name,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                Text(
                                                    template.segmentSummary(),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        },
                                        onClick = {
                                            segments = classifySegmentsForDate(
                                                template.segments.map {
                                                    it.copy(id = UUID.randomUUID().toString())
                                                },
                                                workDate
                                            )
                                            templateMenuExpanded = false
                                            statusMessage = "已选择工作时段：${template.name}"
                                        }
                                    )
                                }
                            }
                        }
                    }

                    if (segments.isEmpty()) {
                        Text(
                            "尚未选择工作时段，可点击上方选择已保存时段，或进入「工作时段管理」新建。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    segments.forEach { segment ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "${segment.startTime} - ${segment.endTime}",
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp
                                )

                                Spacer(Modifier.weight(1f))

                                Text(
                                    if (segment.isOvertime) {
                                        overtimeTypeName(segment.actualOvertimeType())
                                    } else {
                                        "正常工时"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (segment.isOvertime) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                    }

                    Text(
                        "周六、周日全天自动计为休息日加班，工作日加班可在「工作时段管理」中设置。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    HorizontalDivider()

                    SummaryLine(
                        "正常工时",
                        formatHours(normalMinutes)
                    )

                    SummaryLine(
                        "平时加班",
                        formatHours(weekdayOvertimeMinutes)
                    )

                    SummaryLine(
                        "休息日加班",
                        formatHours(restDayOvertimeMinutes)
                    )

                    SummaryLine(
                        "法定节假日加班",
                        formatHours(holidayOvertimeMinutes)
                    )

                    SummaryLine(
                        "总工时",
                        formatHours(totalMinutes),
                        true
                    )

                    if (
                        normalMinutes > 0 &&
                        normalMinutes >
                        ((profile?.standardHoursPerDay ?: 8.0) * 60).toInt()
                    ) {
                        Text(
                            "当天工时超过档案标准工时，请检查工作时段分类。",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }

        // 工资项目
        item {
            Card {
                Column(
                    Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "工资项目",
                        style = MaterialTheme.typography.titleMedium
                    )

                    val enabledItems = SalaryItemConfig.parseEnabled(profile?.enabledSalaryItems)
                    val hasAnyBuiltIn = SalaryItemConfig.BUILT_IN.any { it.key in enabledItems }

                    if (!hasAnyBuiltIn) {
                        Text(
                            "当前薪资模式未启用任何内置工资项目，可在「我的 → 薪资模式」中配置。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if ("pieceCount" in enabledItems) {
                        NumberField("计件数量", pieceCount) {
                            pieceCount = it
                        }
                    }

                    if ("commissionBase" in enabledItems) {
                        NumberField("提成基数", commissionBase) {
                            commissionBase = it
                        }
                    }

                    if ("commissionPay" in enabledItems) {
                        NumberField("直接提成", commissionPay) {
                            commissionPay = it
                        }
                    }

                    if ("bonus" in enabledItems) {
                        NumberField("奖金", bonus) {
                            bonus = it
                        }
                    }

                    if ("allowance" in enabledItems) {
                        NumberField("补贴", allowance) {
                            allowance = it
                        }
                    }

                    if ("nightHours" in enabledItems) {
                        NumberField("夜班时长（小时）", nightHours) {
                            nightHours = it
                        }
                    }

                    if ("deduction" in enabledItems) {
                        NumberField("扣款", deduction) {
                            deduction = it
                        }
                    }
                    // 说明：「夜班补贴」已由薪资模式中的夜班每小时补贴 × 夜班时长自动计算；
                    // 「计薪单位」属于高级折算参数，不再作为日常输入项。
                }
            }
        }

        // 自定义收入
        item {
            Card {
                Column(
                    Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "自定义收入",
                        style = MaterialTheme.typography.titleMedium
                    )

                    profile?.customIncomeNames
                        ?.split("\n")
                        ?.map { it.trim() }
                        ?.filter { it.isNotBlank() }
                        ?.distinct()
                        ?.forEach { name ->
                            NumberField(
                                name,
                                customIncome[name] ?: ""
                            ) {
                                customIncome = customIncome + (name to it)
                            }
                        }

                    HorizontalDivider()

                    Text(
                        "自定义扣款",
                        style = MaterialTheme.typography.titleMedium
                    )

                    profile?.customDeductionNames
                        ?.split("\n")
                        ?.map { it.trim() }
                        ?.filter { it.isNotBlank() }
                        ?.distinct()
                        ?.forEach { name ->
                            NumberField(
                                name,
                                customDeduction[name] ?: ""
                            ) {
                                customDeduction = customDeduction + (name to it)
                            }
                        }
                }
            }
        }

        // 工资预览
        item {
            Card {
                Column(
                    Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "工资预览",
                        style = MaterialTheme.typography.titleMedium
                    )

                    SummaryLine(
                        "正常工资",
                        money(calculation.normalPay)
                    )

                    SummaryLine(
                        "加班工资",
                        money(calculation.overtimePay)
                    )

                    SummaryLine(
                        "其他收入",
                        money(calculation.extraPay)
                    )

                    SummaryLine(
                        "扣款",
                        money(calculation.deduction)
                    )

                    HorizontalDivider()

                    SummaryLine(
                        "预计应得工资",
                        money(calculation.netPay),
                        true
                    )
                }
            }
        }

        // 备注
        item {
            OutlinedTextField(
                value = notes,
                onValueChange = {
                    notes = it
                },
                label = {
                    Text("备注")
                },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3
            )
        }

        // 保存记录
        item {
            Button(
                onClick = {
                    val currentProfile = profile

                    if (currentProfile == null) {
                        statusMessage = "请先创建薪资模式"
                        return@Button
                    }

                    if (segments.any {
                            it.durationMinutes() <= 0
                        }
                    ) {
                        statusMessage = "请检查工作时段的开始和结束时间"
                        return@Button
                    }

                    scope.launch {
                        isSaving = true

                        try {
                            // 保存前再次根据日期自动识别加班类型
                            val finalSegments = classifySegmentsForDate(
                                segments,
                                workDate
                            )

                            segments = finalSegments

                            val finalNormalMinutes = finalSegments
                                .filter { !it.isOvertime }
                                .sumOf { it.durationMinutes() }

                            val finalWeekdayMinutes = finalSegments
                                .filter {
                                    it.isOvertime &&
                                            it.actualOvertimeType() == OVERTIME_WEEKDAY
                                }
                                .sumOf { it.durationMinutes() }

                            val finalRestDayMinutes = finalSegments
                                .filter {
                                    it.isOvertime &&
                                            it.actualOvertimeType() == OVERTIME_REST_DAY
                                }
                                .sumOf { it.durationMinutes() }

                            val finalHolidayMinutes = finalSegments
                                .filter {
                                    it.isOvertime &&
                                            it.actualOvertimeType() == OVERTIME_HOLIDAY
                                }
                                .sumOf { it.durationMinutes() }

                            val finalInput = input.copy(
                                normalMinutes = finalNormalMinutes,
                                weekdayOvertimeMinutes = finalWeekdayMinutes,
                                restDayOvertimeMinutes = finalRestDayMinutes,
                                holidayOvertimeMinutes = finalHolidayMinutes
                            )

                            val finalCalculation =
                                SalaryCalculator.calculate(finalInput)

                            val startMillis = finalSegments
                                .firstOrNull()
                                ?.let {
                                    timeToMillis(
                                        workDate,
                                        it.startTime
                                    )
                                }

                            val endMillis = finalSegments
                                .lastOrNull()
                                ?.let {
                                    timeToMillis(
                                        workDate,
                                        it.endTime,
                                        it.startTime
                                    )
                                }

                            val overtimeTypes = finalSegments
                                .filter { it.isOvertime }
                                .map { it.actualOvertimeType() }
                                .distinct()

                            val overtimeType = when {
                                overtimeTypes.isEmpty() -> OVERTIME_NONE
                                overtimeTypes.size == 1 -> overtimeTypes.first()
                                else -> "MIXED"
                            }

                            val old = existingRecord

                            val record = WorkRecordEntity(
                                id = old?.id ?: 0L,
                                profileId = old?.profileId ?: currentProfile.id,
                                workDate = workDate.toString(),
                                startTimeMillis = startMillis,
                                endTimeMillis = endMillis,
                                breakMinutes = 0,
                                normalMinutes = finalNormalMinutes,
                                overtimeMinutes = finalWeekdayMinutes +
                                        finalRestDayMinutes +
                                        finalHolidayMinutes,
                                overtimeType = overtimeType,
                                pieceCount = pieceCount.toDoubleOrNull() ?: 0.0,
                                piecePay = finalCalculation.piecePay,
                                commissionBase = commissionBase.toDoubleOrNull() ?: 0.0,
                                commissionPay = finalCalculation.commissionPay,
                                bonus = bonus.toDoubleOrNull() ?: 0.0,
                                allowance = allowance.toDoubleOrNull() ?: 0.0,
                                nightHours = nightHours.toDoubleOrNull() ?: 0.0,
                                nightAllowance = nightAllowance.toDoubleOrNull() ?: 0.0,
                                deduction = deduction.toDoubleOrNull() ?: 0.0,
                                paidUnits = paidUnits.toDoubleOrNull() ?: 1.0,
                                customIncomeValues = encodeValues(customIncome),
                                customDeductionValues = encodeValues(customDeduction),
                                notes = notes,
                                snapshotHourlyRate = old?.snapshotHourlyRate
                                    ?: currentProfile.hourlyRate,

                                snapshotOvertimeMultiplier = old?.snapshotOvertimeMultiplier
                                    ?: currentProfile.weekdayOvertimeMultiplier,

                                snapshotPieceRate = old?.snapshotPieceRate
                                    ?: currentProfile.pieceRate,

                                salaryRuleSnapshot = old?.salaryRuleSnapshot
                                    ?.takeIf { it.isNotBlank() }
                                    ?: profileSnapshot(currentProfile),
                                calculationDetails = "",
                                normalPay = finalCalculation.normalPay,
                                overtimePay = finalCalculation.overtimePay,
                                totalPay = finalCalculation.netPay,
                                workSegmentsJson = WorkSegmentJson.encode(finalSegments),
                                receivedPay = old?.receivedPay,
                                receivedAt = old?.receivedAt,
                                createdAt = old?.createdAt ?: System.currentTimeMillis(),
                                updatedAt = System.currentTimeMillis(),
                                profileNameSnapshot = old?.profileNameSnapshot
                                    ?.takeIf { it.isNotBlank() }
                                    ?: salaryTypeName(currentProfile.salaryType)
                            )

                            if (old == null) {
                                repository.saveRecord(record)
                            } else {
                                repository.updateRecord(record)
                            }

                            existingRecord = record
                            statusMessage = "保存成功"
                            onRecordSaved()

                        } catch (e: Exception) {
                            statusMessage = "保存失败：${e.message}"
                        } finally {
                            isSaving = false
                        }
                    }
                },
                enabled = !isSaving && profile != null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    if (isSaving) "保存中..." else "保存记录"
                )
            }

            if (statusMessage.isNotBlank()) {
                Text(
                    statusMessage,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }

    // 工作时段管理弹窗
    if (showTemplateDialog && profile != null) {
        WorkPeriodManagerDialog(
            templates = templates,
            workDate = workDate,
            onDismiss = {
                showTemplateDialog = false
            },
            onSaveTemplate = { updated ->
                val exists = templates.any { it.id == updated.id }
                templates = if (exists) {
                    templates.map { if (it.id == updated.id) updated else it }
                } else {
                    templates + updated
                }

                saveTemplates(context, profile.id, templates)
                statusMessage = "工作时段已保存：${updated.name}"
            },
            onApplyTemplate = { template ->
                segments = classifySegmentsForDate(
                    template.segments.map {
                        it.copy(id = UUID.randomUUID().toString())
                    },
                    workDate
                )

                showTemplateDialog = false
                statusMessage = "已选择工作时段：${template.name}"
            },
            onDeleteTemplate = { template ->
                templates = templates.filter { it.id != template.id }
                saveTemplates(context, profile.id, templates)
                statusMessage = "已删除工作时段：${template.name}"
            }
        )
    }
}

/**
 * 工作时段管理弹窗
 *
 * - 列表页：点击卡片直接选用该工作时段；可编辑、删除或新建
 * - 编辑页：设置名称、起止时间和加班类型
 */
@Composable
private fun WorkPeriodManagerDialog(
    templates: List<WorkSegmentTemplate>,
    workDate: LocalDate,
    onDismiss: () -> Unit,
    onSaveTemplate: (WorkSegmentTemplate) -> Unit,
    onApplyTemplate: (WorkSegmentTemplate) -> Unit,
    onDeleteTemplate: (WorkSegmentTemplate) -> Unit
) {
    var editingId by remember { mutableStateOf<String?>(null) }
    var draftName by remember { mutableStateOf("") }
    var draftSegments by remember { mutableStateOf(listOf<WorkSegment>()) }
    var errorMessage by remember { mutableStateOf("") }
    var copiedName by remember { mutableStateOf<String?>(null) }
    var copiedSegments by remember { mutableStateOf<List<WorkSegment>?>(null) }

    fun startCreate() {
        editingId = NEW_TEMPLATE_ID
        draftName = ""
        draftSegments = listOf(
            WorkSegment(
                id = UUID.randomUUID().toString(),
                startTime = "09:00",
                endTime = "18:00"
            )
        )
        errorMessage = ""
    }

    fun startEdit(template: WorkSegmentTemplate) {
        editingId = template.id
        draftName = template.name
        draftSegments = template.segments.map {
            it.copy(id = UUID.randomUUID().toString())
        }
        errorMessage = ""
    }

    val editing = editingId != null

    Dialog(
        onDismissRequest = onDismiss
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 720.dp),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "工作时段管理",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )

                if (!editing) {
                    Text(
                        "点击任意工作时段卡片即可选用；右侧可复制、编辑或删除。复制后可在新建或编辑时粘贴，再修改少量时间即可。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    copiedSegments?.let { copied ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "已复制：${copiedName ?: "未命名"}（${copied.size} 个时段）",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    if (templates.isEmpty()) {
                        Text(
                            "还没有保存的工作时段，点击下方按钮新建。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    templates.forEach { template ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onApplyTemplate(template) },
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    template.name,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp
                                )

                                Text(
                                    template.segmentSummary(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TextButton(
                                        onClick = {
                                            copiedName = template.name
                                            copiedSegments = template.segments.map {
                                                it.copy(id = UUID.randomUUID().toString())
                                            }
                                        }
                                    ) {
                                        Text("复制")
                                    }
                                    TextButton(onClick = { startEdit(template) }) {
                                        Text("编辑")
                                    }
                                    TextButton(
                                        onClick = { onDeleteTemplate(template) },
                                        colors = ButtonDefaults.textButtonColors(
                                            contentColor = MaterialTheme.colorScheme.error
                                        )
                                    ) {
                                        Text("删除")
                                    }
                                }
                            }
                        }
                    }

                    Button(
                        onClick = { startCreate() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Add, null)
                        Spacer(Modifier.width(6.dp))
                        Text("新建工作时段")
                    }

                    Text(
                        "规则：工作日可设置加班时段；周六、周日自动计为休息日加班；法定节假日可单独选择。结束时间早于开始时间时按次日计算。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        if (editingId == NEW_TEMPLATE_ID) "新建工作时段" else "编辑工作时段",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )

                    OutlinedTextField(
                        value = draftName,
                        onValueChange = { draftName = it },
                        label = { Text("时段名称") },
                        placeholder = { Text("例如：白班、夜班、两班倒") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )

                    copiedSegments?.let { copied ->
                        OutlinedButton(
                            onClick = {
                                draftSegments = copied.map {
                                    it.copy(id = UUID.randomUUID().toString())
                                }
                                if (draftName.isBlank()) {
                                    draftName = (copiedName ?: "工作时段") + " 副本"
                                }
                                errorMessage = ""
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("粘贴已复制的时段（${copiedName ?: "未命名"}）")
                        }
                    }

                    draftSegments.forEachIndexed { index, segment ->
                        WorkSegmentEditor(
                            index = index,
                            segment = segment,
                            // 管理模板时使用工作日，允许预先设置加班类型；
                            // 实际选用于周末时会按规则自动转为休息日加班。
                            workDate = LocalDate.of(2026, 1, 5),
                            onChange = { changed ->
                                draftSegments = draftSegments.toMutableList().also {
                                    it[index] = changed
                                }
                            },
                            onDelete = {
                                draftSegments = draftSegments.filterIndexed { i, _ ->
                                    i != index
                                }
                            }
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            draftSegments = draftSegments + WorkSegment(
                                id = UUID.randomUUID().toString(),
                                startTime = "09:00",
                                endTime = "18:00"
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Add, null)
                        Spacer(Modifier.width(6.dp))
                        Text("添加时段")
                    }

                    if (errorMessage.isNotBlank()) {
                        Text(
                            errorMessage,
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 12.sp
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                editingId = null
                                errorMessage = ""
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("返回")
                        }

                        Button(
                            onClick = {
                                if (draftName.isBlank()) {
                                    errorMessage = "请输入时段名称"
                                    return@Button
                                }
                                if (draftSegments.isEmpty()) {
                                    errorMessage = "请至少添加一个工作时段"
                                    return@Button
                                }
                                onSaveTemplate(
                                    WorkSegmentTemplate(
                                        id = if (editingId == NEW_TEMPLATE_ID) {
                                            UUID.randomUUID().toString()
                                        } else {
                                            editingId ?: UUID.randomUUID().toString()
                                        },
                                        name = draftName.trim(),
                                        segments = draftSegments.map {
                                            it.copy(id = UUID.randomUUID().toString())
                                        }
                                    )
                                )
                                editingId = null
                                errorMessage = ""
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("保存")
                        }
                    }
                }
            }
        }
    }
}

private const val NEW_TEMPLATE_ID = "__new__"

private fun WorkSegmentTemplate.segmentSummary(): String {
    if (segments.isEmpty()) return "未设置时段"
    return segments.joinToString("、") {
        "${it.startTime}-${it.endTime}" +
                if (it.isOvertime) "（${overtimeTypeName(it.actualOvertimeType())}）" else ""
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorkSegmentEditor(
    index: Int,
    segment: WorkSegment,
    workDate: LocalDate,
    onChange: (WorkSegment) -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(
            Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "时段 ${index + 1}",
                    style = MaterialTheme.typography.titleSmall
                )

                Spacer(Modifier.weight(1f))

                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = "删除时段"
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val time = LocalTime.parse(segment.startTime)

                        TimePickerDialog(
                            context,
                            { _, hour, minute ->
                                onChange(
                                    segment.copy(
                                        startTime = "%02d:%02d".format(
                                            hour,
                                            minute
                                        )
                                    )
                                )
                            },
                            time.hour,
                            time.minute,
                            true
                        ).show()
                    }
                ) {
                    Text("开始 ${segment.startTime}")
                }

                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val time = LocalTime.parse(segment.endTime)

                        TimePickerDialog(
                            context,
                            { _, hour, minute ->
                                onChange(
                                    segment.copy(
                                        endTime = "%02d:%02d".format(
                                            hour,
                                            minute
                                        )
                                    )
                                )
                            },
                            time.hour,
                            time.minute,
                            true
                        ).show()
                    }
                ) {
                    Text("结束 ${segment.endTime}")
                }
            }

            Text(
                "时长：${formatHours(segment.durationMinutes())}"
            )

            val isWeekend = workDate.dayOfWeek.value == 6 ||
                    workDate.dayOfWeek.value == 7

            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = if (isWeekend) true else segment.isOvertime,
                    enabled = !isWeekend,
                    onCheckedChange = { checked ->
                        onChange(
                            segment.copy(
                                isOvertime = checked,
                                overtimeType = if (checked) {
                                    OVERTIME_WEEKDAY
                                } else {
                                    OVERTIME_NONE
                                }
                            )
                        )
                    }
                )

                Text(
                    if (isWeekend) {
                        "周末自动计为休息日加班"
                    } else {
                        "此时段计为加班"
                    }
                )
            }
            if (segment.isOvertime) {
                var expanded by remember(segment.id) {
                    mutableStateOf(false)
                }

                ExposedDropdownMenuBox(
                    expanded = expanded,
                    onExpandedChange = {
                        expanded = it
                    }
                ) {
                    OutlinedTextField(
                        value = overtimeTypeName(
                            segment.actualOvertimeType()
                        ),
                        onValueChange = {},
                        readOnly = true,
                        label = {
                            Text("加班类型")
                        },
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(
                                expanded
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor()
                    )

                    ExposedDropdownMenu(
                        expanded = expanded,
                        onDismissRequest = {
                            expanded = false
                        }
                    ) {
                        listOf(
                            OVERTIME_WEEKDAY to "平时加班",
                            OVERTIME_REST_DAY to "休息日加班",
                            OVERTIME_HOLIDAY to "法定节假日加班"
                        ).forEach { (value, label) ->
                            DropdownMenuItem(
                                text = {
                                    Text(label)
                                },
                                onClick = {
                                    onChange(
                                        segment.copy(
                                            overtimeType = value
                                        )
                                    )

                                    expanded = false
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NumberField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = { input ->
            if (
                input.isEmpty() ||
                input.matches(Regex("^\\d*\\.?\\d*$"))
            ) {
                onValueChange(input)
            }
        },
        label = {
            Text(label)
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Decimal
        ),
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun SummaryLine(
    label: String,
    value: String,
    strong: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label)

        Text(
            value,
            style = if (strong) {
                MaterialTheme.typography.titleMedium
            } else {
                MaterialTheme.typography.bodyMedium
            }
        )
    }
}

private fun formatHours(minutes: Int): String {
    return "%.2f 小时".format(minutes / 60.0)
}

private fun money(value: Double): String {
    return if (value < 0) "-¥%.2f".format(-value) else "¥%.2f".format(value)
}

private fun overtimeTypeName(type: String): String {
    return when (type) {
        OVERTIME_REST_DAY -> "休息日加班"
        OVERTIME_HOLIDAY -> "法定节假日加班"
        else -> "平时加班"
    }
}

private fun timeToMillis(
    date: LocalDate,
    time: String,
    startTime: String? = null
): Long {
    val parsedTime = LocalTime.parse(time)
    var dateTime = date.atTime(parsedTime)

    if (
        startTime != null &&
        parsedTime <= LocalTime.parse(startTime)
    ) {
        dateTime = dateTime.plusDays(1)
    }

    return dateTime
        .atZone(ZoneId.systemDefault())
        .toInstant()
        .toEpochMilli()
}

private fun encodeValues(
    values: Map<String, String>
): String {
    return JSONObject(
        values.filterValues {
            it.isNotBlank()
        }.mapValues {
            it.value.toDoubleOrNull() ?: 0.0
        }
    ).toString()
}

private fun decodeValues(
    json: String
): Map<String, String> {
    return try {
        val obj = JSONObject(json)

        buildMap {
            val keys = obj.keys()

            while (keys.hasNext()) {
                val key = keys.next()
                put(key, obj.optDouble(key).toString())
            }
        }
    } catch (_: Exception) {
        emptyMap()
    }
}

private fun profileSnapshot(
    profile: WorkProfileEntity
): String {
    return JSONObject().apply {
        put("salaryType", profile.salaryType)
        put("monthlySalary", profile.monthlySalary)
        put("hourlyRate", profile.hourlyRate)
        put("dailyRate", profile.dailyRate)
        put("weeklyRate", profile.weeklyRate)
        put("pieceRate", profile.pieceRate)
        put("commissionRate", profile.commissionRate)
        put("monthlyAllocationDays", profile.monthlyAllocationDays)
        put("weeklyAllocationDays", profile.weeklyAllocationDays)
        put("standardHoursPerDay", profile.standardHoursPerDay)
        put(
            "weekdayOvertimeMultiplier",
            profile.weekdayOvertimeMultiplier
        )
        put(
            "restDayOvertimeMultiplier",
            profile.restDayOvertimeMultiplier
        )
        put(
            "holidayOvertimeMultiplier",
            profile.holidayOvertimeMultiplier
        )
        put("nightAllowancePerHour", profile.nightAllowancePerHour)
    }.toString()
}