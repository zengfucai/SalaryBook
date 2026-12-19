
package com.salarybook.ui.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.salarybook.data.AppInfo
import com.salarybook.data.BackupManager
import com.salarybook.data.SalaryRepository
import com.salarybook.data.local.PersonalFixedItemCodec
import com.salarybook.data.local.PersonalProfileEntity
import com.salarybook.data.local.SalaryDatabase
import com.salarybook.data.local.WorkProfileEntity
import com.salarybook.domain.salary.SalaryItemConfig
import com.salarybook.domain.salary.SalaryModeValidator
import com.salarybook.domain.salary.salaryTypeName
import com.salarybook.update.AppUpdateManager
import com.salarybook.update.UpdateCheckResult
import com.salarybook.update.UpdateManifest
import com.salarybook.update.UpdateNotificationHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private val SettingsSecondary = Color(0xFF8792A5)
private val SettingsGreen = Color(0xFF159B70)

@Composable
fun SettingsScreen(
    darkMode: Boolean = false,
    onDarkModeChange: (Boolean) -> Unit = {},
    onUpdateFound: (UpdateManifest) -> Unit = {}
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val updateManager = remember { AppUpdateManager(context) }

    val repository = remember {
        SalaryRepository(SalaryDatabase.getInstance(context))
    }

    val backupManager = remember {
        BackupManager(context, SalaryDatabase.getInstance(context))
    }

    val profiles by repository.getAllProfiles()
        .collectAsState(initial = emptyList())

    val activeProfile by repository.getActiveProfile()
        .collectAsState(initial = null)

    val personalProfile by repository.getPersonalProfile()
        .collectAsState(initial = null)

    var personalEditorVisible by remember { mutableStateOf(false) }
    var slipExportVisible by remember { mutableStateOf(false) }

    var editorVisible by remember { mutableStateOf(false) }
    var editingProfile by remember {
        mutableStateOf<WorkProfileEntity?>(null)
    }
    var deletingProfile by remember {
        mutableStateOf<WorkProfileEntity?>(null)
    }

    var message by remember { mutableStateOf("") }
    var showAboutDialog by remember { mutableStateOf(false) }
    var checkingUpdate by remember { mutableStateOf(false) }
    var pendingRestoreJson by remember { mutableStateOf<String?>(null) }

    val triggerUpdateCheck = {
        if (!checkingUpdate) {
            checkingUpdate = true
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    updateManager.checkForUpdate()
                }
                checkingUpdate = false
                when (result) {
                    is UpdateCheckResult.Available -> {
                        UpdateNotificationHelper.savePendingManifest(context, result.manifest)
                        onUpdateFound(result.manifest)
                    }
                    UpdateCheckResult.UpToDate -> {
                        UpdateNotificationHelper.clearPendingManifest(context)
                        Toast.makeText(
                            context,
                            "当前已是最新版本",
                            Toast.LENGTH_SHORT
                        ).show()
                    }

                    is UpdateCheckResult.Failed -> Toast.makeText(
                        context,
                        "检查更新失败：${result.message}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult

        scope.launch {
            try {
                val json = backupManager.exportToJson()

                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { output ->
                        output.write(json.toByteArray(Charsets.UTF_8))
                    } ?: error("无法写入目标文件")
                }

                message = "数据备份成功"
            } catch (e: Exception) {
                message = "备份失败：${e.message}"
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult

        scope.launch {
            try {
                val json = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        input.readBytes().toString(Charsets.UTF_8)
                    } ?: error("无法读取备份文件")
                }

                pendingRestoreJson = json
            } catch (e: Exception) {
                message = "读取备份失败：${e.message}"
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(18.dp)
    ) {
        Text(
            "我的",
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold
        )

        Spacer(Modifier.height(18.dp))

        SettingsCard {
            Text(
                "工资工时",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(Modifier.height(5.dp))

            Text(
                "个人工资与工时管理工具",
                color = SettingsSecondary,
                fontSize = 13.sp
            )
        }

        Spacer(Modifier.height(16.dp))

        SettingsCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "薪资模式",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )

                SettingsPrimaryActionButton(
                    text = "+ 新建薪资模式",
                    onClick = {
                        editingProfile = null
                        editorVisible = true
                    }
                )
            }

            if (profiles.isEmpty()) {
                Text(
                    "暂无薪资模式，请先创建一个。",
                    color = SettingsSecondary,
                    fontSize = 13.sp
                )
            }

            profiles.forEach { profile ->
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(vertical = 10.dp)
                )

                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                salaryTypeName(profile.salaryType),
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp
                            )
                        }

                        if (profile.id == activeProfile?.id) {
                            Text(
                                "当前使用",
                                color = SettingsGreen,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .background(
                                        SettingsGreen.copy(alpha = 0.12f),
                                        RoundedCornerShape(999.dp)
                                    )
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(7.dp))

                    Text(
                        profileSalaryDescription(profile),
                        color = SettingsSecondary,
                        fontSize = 12.sp
                    )

                    Spacer(Modifier.height(6.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (profile.id != activeProfile?.id) {
                            SettingsPrimaryActionButton(
                                text = "设为当前",
                                onClick = {
                                    scope.launch {
                                        try {
                                            repository.switchProfile(profile.id)
                                            message = "已切换到：${salaryTypeName(profile.salaryType)}"
                                        } catch (e: Exception) {
                                            message = "切换失败：${e.message}"
                                        }
                                    }
                                }
                            )
                        }

                        SettingsOutlineActionButton(
                            text = "编辑",
                            onClick = {
                                editingProfile = profile
                                editorVisible = true
                            }
                        )

                        SettingsDangerActionButton(
                            text = "删除",
                            onClick = {
                                if (profiles.size <= 1) {
                                    message = "至少需要保留一个薪资模式，不能删除最后一个薪资模式。"
                                } else {
                                    deletingProfile = profile
                                }
                            },
                            enabled = profiles.size > 1
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        // 个人档案
        SettingsCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "个人档案",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )

                SettingsOutlineActionButton(
                    text = "编辑",
                    onClick = { personalEditorVisible = true }
                )
            }

            val info = personalProfile
            if (info == null || (info.name.isBlank() && info.company.isBlank() &&
                        info.jobTitle.isBlank() && info.socialSecurity == 0.0 &&
                        info.housingFund == 0.0 && info.annuity == 0.0 &&
                        info.otherDeduction == 0.0 && info.fixedAllowance == 0.0 &&
                        info.fixedBonus == 0.0 &&
                        PersonalFixedItemCodec.decode(info.customIncomeJson).isEmpty() &&
                        PersonalFixedItemCodec.decode(info.customDeductionJson).isEmpty())
            ) {
                Text(
                    "记录姓名、工作岗位、公司名称，以及每月固定社保、公积金、年金、补贴、奖金、自定义项目等，导出工资条和工资报表时会自动使用。",
                    color = SettingsSecondary,
                    fontSize = 13.sp
                )
            } else {
                val displayName = info.name.ifBlank { "未填写姓名" }
                Text(
                    displayName,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp
                )

                Spacer(Modifier.height(4.dp))

                val subParts = buildList {
                    if (info.jobTitle.isNotBlank()) add("岗位：${info.jobTitle}")
                    if (info.company.isNotBlank()) add("公司：${info.company}")
                }
                if (subParts.isNotEmpty()) {
                    Text(
                        subParts.joinToString(" · "),
                        color = SettingsSecondary,
                        fontSize = 12.sp
                    )
                }

                Spacer(Modifier.height(4.dp))

                val fixedParts = buildList {
                    if (info.socialSecurity != 0.0) add("社保 %.2f".format(info.socialSecurity))
                    if (info.housingFund != 0.0) add("公积金 %.2f".format(info.housingFund))
                    if (info.annuity != 0.0) add("年金 %.2f".format(info.annuity))
                    if (info.otherDeduction != 0.0) add("其他扣款 %.2f".format(info.otherDeduction))
                    if (info.fixedAllowance != 0.0) add("固定补贴 %.2f".format(info.fixedAllowance))
                    if (info.fixedBonus != 0.0) add("固定奖金 %.2f".format(info.fixedBonus))
                    PersonalFixedItemCodec.decode(info.customIncomeJson).forEach {
                        add("${it.name} +%.2f".format(it.amount))
                    }
                    PersonalFixedItemCodec.decode(info.customDeductionJson).forEach {
                        add("${it.name} -%.2f".format(it.amount))
                    }
                }
                if (fixedParts.isNotEmpty()) {
                    Text(
                        "每月固定：" + fixedParts.joinToString(" · "),
                        color = SettingsSecondary,
                        fontSize = 12.sp
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Button(
                onClick = { slipExportVisible = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("导出工资条")
            }

            Spacer(Modifier.height(4.dp))

            Text(
                "支持按月、多个月、季度或全年导出，可选 PDF / Word / Excel / CSV 格式。",
                color = SettingsSecondary,
                fontSize = 12.sp
            )
        }

        Spacer(Modifier.height(16.dp))

        SettingsCard {
            Text(
                "应用设置",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
            ) {
                Column {
                    Text("深色模式")
                    Text(
                        "切换应用整体配色，设置会自动保存",
                        color = SettingsSecondary,
                        fontSize = 12.sp
                    )
                }

                Switch(
                    checked = darkMode,
                    onCheckedChange = onDarkModeChange
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 14.dp),
                color = MaterialTheme.colorScheme.outlineVariant
            )

            SettingItem(
                title = "数据备份",
                description = "将薪资模式、个人档案、工时记录、时段模板、休息日和缺勤标记导出为 JSON 文件",
                onClick = {
                    val timestamp = LocalDateTime.now().format(
                        DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")
                    )
                    exportBackupLauncher.launch("SalaryBook_backup_$timestamp.json")
                }
            )

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 6.dp),
                color = MaterialTheme.colorScheme.outlineVariant
            )

            SettingItem(
                title = "数据恢复",
                description = "从备份文件恢复数据（会覆盖当前全部数据）",
                onClick = {
                    importBackupLauncher.launch(
                        arrayOf("application/json", "text/plain", "*/*")
                    )
                }
            )

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 6.dp),
                color = MaterialTheme.colorScheme.outlineVariant
            )

            SettingItem(
                title = if (checkingUpdate) "正在检查更新…" else "检查更新",
                description = "当前版本 ${AppInfo.VERSION_NAME} · 检查是否有新版本",
                onClick = { triggerUpdateCheck() }
            )

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 6.dp),
                color = MaterialTheme.colorScheme.outlineVariant
            )

            SettingItem(
                title = "关于应用",
                description = "SalaryBook 版本 ${AppInfo.VERSION_NAME} · 功能介绍与作者信息",
                onClick = {
                    showAboutDialog = true
                }
            )
        }

        if (message.isNotBlank()) {
            Spacer(Modifier.height(12.dp))

            Text(
                message,
                color = SettingsGreen,
                fontSize = 13.sp
            )
        }

        Spacer(Modifier.height(20.dp))

        Text(
            "zengyu6239@gmail.com",
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            color = Color(0xFF9AA3B0),
            fontSize = 12.sp
        )

        Spacer(Modifier.height(20.dp))
    }

    if (showAboutDialog) {
        AboutDialog(
            onDismiss = { showAboutDialog = false }
        )
    }

    pendingRestoreJson?.let { json ->
        AlertDialog(
            onDismissRequest = { pendingRestoreJson = null },
            title = { Text("确认恢复数据") },
            text = {
                Text(
                    "恢复备份会覆盖当前的全部薪资模式、个人档案、工时记录、时段模板、休息日和缺勤标记，且无法撤销。\n\n确定要继续吗？"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingRestoreJson = null
                        scope.launch {
                            try {
                                backupManager.importFromJson(json)
                                message = "数据恢复成功"
                            } catch (e: Exception) {
                                message = "恢复失败：${e.message}"
                            }
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text("确认恢复")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestoreJson = null }) {
                    Text("取消")
                }
            }
        )
    }

    if (editorVisible) {
        ProfileEditorDialog(
            profile = editingProfile,
            onDismiss = {
                editorVisible = false
            },
            onSave = { profile ->
                scope.launch {
                    try {
                        if (profile.id == 0L) {
                            repository.addProfile(profile)
                        } else {
                            repository.updateProfile(profile)
                        }

                        message = "工资方案保存成功"
                        editorVisible = false
                    } catch (e: Exception) {
                        message = "保存失败：${e.message}"
                    }
                }
            }
        )
    }

    if (personalEditorVisible) {
        PersonalProfileDialog(
            profile = personalProfile,
            defaultName = activeProfile?.name.orEmpty(),
            onDismiss = { personalEditorVisible = false },
            onSave = { entity ->
                scope.launch {
                    try {
                        repository.savePersonalProfile(entity)
                        message = "个人档案保存成功"
                        personalEditorVisible = false
                    } catch (e: Exception) {
                        message = "保存失败：${e.message}"
                    }
                }
            }
        )
    }

    if (slipExportVisible) {
        SalarySlipExportDialog(
            onDismiss = { slipExportVisible = false }
        )
    }

    deletingProfile?.let { profile ->
        AlertDialog(
            onDismissRequest = {
                deletingProfile = null
            },
            title = {
                Text("删除薪资模式")
            },
            text = {
                Text(
                    "确定删除「${salaryTypeName(profile.salaryType)}」吗？\n\n" +
                            "删除后，该薪资模式将不再显示在薪资模式列表中。" +
                            "但该薪资模式关联的历史工资记录会完整保留，不会被删除。"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            try {
                                if (profiles.size <= 1) {
                                    message = "至少需要保留一个薪资模式。"
                                    deletingProfile = null
                                    return@launch
                                }

                                if (activeProfile?.id == profile.id) {
                                    val replacement = profiles.firstOrNull {
                                        it.id != profile.id
                                    }

                                    if (replacement == null) {
                                        message = "没有可切换的薪资模式，无法删除。"
                                        deletingProfile = null
                                        return@launch
                                    }

                                    repository.switchProfile(replacement.id)
                                }

                                repository.deleteProfile(profile)

                                message = "薪资模式「${salaryTypeName(profile.salaryType)}」已删除，历史工资记录已保留。"
                                deletingProfile = null
                            } catch (e: Exception) {
                                message = "删除失败：${e.message}"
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
                TextButton(
                    onClick = {
                        deletingProfile = null
                    }
                ) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun ProfileEditorDialog(
    profile: WorkProfileEntity?,
    onDismiss: () -> Unit,
    onSave: (WorkProfileEntity) -> Unit
) {
    

    var salaryType by remember(profile?.id) {
        mutableStateOf(profile?.salaryType ?: "HOURLY")
    }

    var monthlySalary by remember(profile?.id) {
        mutableStateOf((profile?.monthlySalary ?: 0.0).toString())
    }

    var hourlyRate by remember(profile?.id) {
        mutableStateOf((profile?.hourlyRate ?: 0.0).toString())
    }

    var dailyRate by remember(profile?.id) {
        mutableStateOf((profile?.dailyRate ?: 0.0).toString())
    }

    var weeklyRate by remember(profile?.id) {
        mutableStateOf((profile?.weeklyRate ?: 0.0).toString())
    }

    var pieceRate by remember(profile?.id) {
        mutableStateOf((profile?.pieceRate ?: 0.0).toString())
    }

    var commissionRate by remember(profile?.id) {
        mutableStateOf((profile?.commissionRate ?: 0.0).toString())
    }

    var monthlyAllocationDays by remember(profile?.id) {
        mutableStateOf((profile?.monthlyAllocationDays ?: 0.0).toString())
    }

    var weeklyAllocationDays by remember(profile?.id) {
        mutableStateOf((profile?.weeklyAllocationDays ?: 0.0).toString())
    }

    var standardHours by remember(profile?.id) {
        mutableStateOf((profile?.standardHoursPerDay ?: 8.0).toString())
    }

    var weekdayMultiplier by remember(profile?.id) {
        mutableStateOf((profile?.weekdayOvertimeMultiplier ?: 1.5).toString())
    }

    var restDayMultiplier by remember(profile?.id) {
        mutableStateOf((profile?.restDayOvertimeMultiplier ?: 2.0).toString())
    }

    var holidayMultiplier by remember(profile?.id) {
        mutableStateOf((profile?.holidayOvertimeMultiplier ?: 3.0).toString())
    }

    var nightAllowancePerHour by remember(profile?.id) {
        mutableStateOf((profile?.nightAllowancePerHour ?: 0.0).toString())
    }

    var enabledSalaryItems by remember(profile?.id) {
        mutableStateOf(SalaryItemConfig.parseEnabled(profile?.enabledSalaryItems))
    }

    var customIncomeList by remember(profile?.id) {
        mutableStateOf(parseCustomNames(profile?.customIncomeNames))
    }

    var customDeductionList by remember(profile?.id) {
        mutableStateOf(parseCustomNames(profile?.customDeductionNames))
    }

    var errorMessage by remember { mutableStateOf("") }
    var typeMenuExpanded by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss) {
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
                    if (profile == null) "新建薪资模式" else "编辑薪资模式",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )

                Text(
                    "工资类型",
                    fontSize = 13.sp,
                    color = SettingsSecondary
                )

                Box {
                    OutlinedButton(
                        onClick = { typeMenuExpanded = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(salaryTypeName(salaryType))
                    }

                    DropdownMenu(
                        expanded = typeMenuExpanded,
                        onDismissRequest = { typeMenuExpanded = false }
                    ) {
                        listOf(
                            "MONTHLY" to "固定月薪制",
                            "BASE_OVERTIME" to "底薪 + 加班费",
                            "HOURLY" to "时薪制",
                            "DAILY" to "日薪制"
                        ).forEach { item ->
                            DropdownMenuItem(
                                text = { Text(item.second) },
                                onClick = {
                                    salaryType = item.first
                                    typeMenuExpanded = false
                                }
                            )
                        }
                    }
                }

                HorizontalDivider()

                Text(
                    "工资标准",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )

                when (salaryType) {
                    "MONTHLY" -> {
                        ProfileInput("固定月薪（元）", monthlySalary) {
                            monthlySalary = it
                        }

                        Text(
                            "系统会自动按当月实际自然天数分摊月薪，不另外计算加班费。",
                            fontSize = 12.sp,
                            color = SettingsSecondary
                        )
                    }

                    "BASE_OVERTIME" -> {
                        ProfileInput("固定底薪（元）", monthlySalary) {
                            monthlySalary = it
                        }

                        ProfileInput(
                            "底薪分摊天数（自行设置）",
                            monthlyAllocationDays
                        ) {
                            monthlyAllocationDays = it
                        }

                        Text(
                            "满勤按全额底薪计算，缺勤按设置的分摊天数折算扣减（法定节假日不计缺勤）；工作日、休息日和法定节假日加班费另计。",
                            fontSize = 12.sp,
                            color = SettingsSecondary)
                    }


                "HOURLY" -> {
                ProfileInput("每小时工资（元）", hourlyRate) {
                    hourlyRate = it
                }
            }

                "DAILY" -> {
                ProfileInput("每日工资（元）", dailyRate) {
                    dailyRate = it
                }
            }

                // 旧档案类型兼容显示，避免编辑旧档案时丢失参数。
                "WEEKLY" -> {
                ProfileInput("周薪（元）", weeklyRate) {
                    weeklyRate = it
                }

                ProfileInput(
                    "周薪分摊天数",
                    weeklyAllocationDays
                ) {
                    weeklyAllocationDays = it
                }
            }

                "PIECEWORK" -> {
                ProfileInput("每件单价（元）", pieceRate) {
                    pieceRate = it
                }
            }

                "MIXED" -> {
                ProfileInput("月薪（元）", monthlySalary) {
                    monthlySalary = it
                }

                ProfileInput("时薪（元）", hourlyRate) {
                    hourlyRate = it
                }

                ProfileInput("日薪（元）", dailyRate) {
                    dailyRate = it
                }

                ProfileInput("周薪（元）", weeklyRate) {
                    weeklyRate = it
                }

                ProfileInput("每件单价（元）", pieceRate) {
                    pieceRate = it
                }

                ProfileInput(
                    "提成比例（例如 0.05 表示 5%）",
                    commissionRate
                ) {
                    commissionRate = it
                }
            }
            }

            HorizontalDivider()

            Text(
                "工时与加班规则",
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )

            ProfileInput("每日标准工时", standardHours) {
                standardHours = it
            }

            if (salaryType == "BASE_OVERTIME") {
                ProfileInput("工作日加班倍率", weekdayMultiplier) {
                    weekdayMultiplier = it
                }

                ProfileInput("休息日加班倍率", restDayMultiplier) {
                    restDayMultiplier = it
                }

                ProfileInput("法定节假日加班倍率", holidayMultiplier) {
                    holidayMultiplier = it
                }
            } else if (
                salaryType == "WEEKLY" ||
                salaryType == "MIXED"
            ) {
                ProfileInput("平时加班倍率", weekdayMultiplier) {
                    weekdayMultiplier = it
                }

                ProfileInput("休息日加班倍率", restDayMultiplier) {
                    restDayMultiplier = it
                }

                ProfileInput("法定节假日加班倍率", holidayMultiplier) {
                    holidayMultiplier = it
                }
            }

            ProfileInput(
                "夜班每小时补贴（元）",
                nightAllowancePerHour
            ) {
                nightAllowancePerHour = it
            }

            HorizontalDivider()

            SalaryItemEditor(
                enabledKeys = enabledSalaryItems,
                onEnabledKeysChange = { enabledSalaryItems = it },
                customIncomeNames = customIncomeList,
                onCustomIncomeNamesChange = { customIncomeList = it },
                customDeductionNames = customDeductionList,
                onCustomDeductionNamesChange = { customDeductionList = it },
                salaryType = salaryType
            )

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
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("取消")
                }

                Button(
                    onClick = {
                        val monthly = monthlySalary.toDoubleOrNull()
                        val hourly = hourlyRate.toDoubleOrNull()
                        val daily = dailyRate.toDoubleOrNull()
                        val weekly = weeklyRate.toDoubleOrNull()
                        val piece = pieceRate.toDoubleOrNull()
                        val commission = commissionRate.toDoubleOrNull()
                        val monthlyDays =
                            monthlyAllocationDays.toDoubleOrNull()
                        val weeklyDays =
                            weeklyAllocationDays.toDoubleOrNull()
                        val standard = standardHours.toDoubleOrNull()
                        val weekday = weekdayMultiplier.toDoubleOrNull()
                        val restDay = restDayMultiplier.toDoubleOrNull()
                        val holiday = holidayMultiplier.toDoubleOrNull()
                        val night = nightAllowancePerHour.toDoubleOrNull()

                        val values = listOf(
                            monthly,
                            hourly,
                            daily,
                            weekly,
                            piece,
                            commission,
                            monthlyDays,
                            weeklyDays,
                            standard,
                            weekday,
                            restDay,
                            holiday,
                            night
                        )

                        SalaryModeValidator.validateRawValues(values)?.let {
                            errorMessage = it
                            return@Button
                        }

                        SalaryModeValidator.validate(
                            salaryType = salaryType,
                            monthlySalary = monthly!!,
                            hourlyRate = hourly!!,
                            dailyRate = daily!!,
                            weeklyRate = weekly!!,
                            pieceRate = piece!!,
                            monthlyAllocationDays = monthlyDays!!,
                            weeklyAllocationDays = weeklyDays!!,
                            standardHoursPerDay = standard!!
                        )?.let {
                            errorMessage = it
                            return@Button
                        }

                        val newProfile = WorkProfileEntity(
                            id = profile?.id ?: 0L,
                            name = salaryTypeName(salaryType),
                            salaryType = salaryType,
                            monthlySalary = monthly!!,
                            hourlyRate = hourly!!,
                            dailyRate = daily!!,
                            weeklyRate = weekly!!,
                            pieceRate = piece!!,
                            commissionRate = commission!!,
                            monthlyAllocationDays = monthlyDays!!,
                            weeklyAllocationDays = weeklyDays!!,
                            standardHoursPerDay = standard!!,
                            weekdayOvertimeMultiplier = weekday!!,
                            restDayOvertimeMultiplier = restDay!!,
                            holidayOvertimeMultiplier = holiday!!,
                            nightAllowancePerHour = night!!,
                            customIncomeNames = customIncomeList
                                .map { it.trim() }
                                .filter { it.isNotBlank() }
                                .distinct()
                                .joinToString("\n"),
                            customDeductionNames = customDeductionList
                                .map { it.trim() }
                                .filter { it.isNotBlank() }
                                .distinct()
                                .joinToString("\n"),
                            enabledSalaryItems = SalaryItemConfig.serializeEnabled(enabledSalaryItems),
                            isActive = profile?.isActive ?: true,
                            createdAt = profile?.createdAt
                                ?: System.currentTimeMillis()
                        )

                        onSave(newProfile)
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

@Composable
fun ProfileInput(
    label: String,
    value: String,
    onValueChange: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(
            label,
            fontSize = 12.sp,
            color = SettingsSecondary
        )

        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(12.dp)
        )
    }
}

@Composable
private fun SettingsPrimaryActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 36.dp),
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
            contentColor = MaterialTheme.colorScheme.primary,
            disabledContainerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
            disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        )
    ) {
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SettingsOutlineActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 36.dp),
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
        border = BorderStroke(
            1.dp,
            if (enabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.outlineVariant
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = MaterialTheme.colorScheme.primary,
            disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        )
    ) {
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun SettingsDangerActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 36.dp),
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
        border = BorderStroke(
            1.dp,
            if (enabled) MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
            else MaterialTheme.colorScheme.outlineVariant
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = MaterialTheme.colorScheme.error,
            disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        )
    ) {
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun SettingsCard(
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            content = content
        )
    }
}

@Composable
private fun SettingItem(
    title: String,
    description: String,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp)
    ) {
        Text(
            title,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium
        )

        Spacer(Modifier.height(4.dp))

        Text(
            description,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun parseCustomNames(raw: String?): List<String> {
    return raw.orEmpty()
        .split("\n")
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .distinct()
}



private fun profileSalaryDescription(
    profile: WorkProfileEntity
): String {
    return when (profile.salaryType) {
        "MONTHLY" ->
            "固定月薪：¥${profile.monthlySalary} · 按当月自然天数分摊"

        "BASE_OVERTIME" ->
            "固定底薪：¥${profile.monthlySalary} · 分摊天数：${profile.monthlyAllocationDays} · 另计加班费"

        "HOURLY" ->
            "时薪：¥${profile.hourlyRate}"

        "DAILY" ->
            "日薪：¥${profile.dailyRate}"

        "WEEKLY" ->
            "周薪：¥${profile.weeklyRate} · 分摊天数：${profile.weeklyAllocationDays}"

        "PIECEWORK" ->
            "每件：¥${profile.pieceRate}"

        "MIXED" ->
            "月薪 ¥${profile.monthlySalary} · 时薪 ¥${profile.hourlyRate} · 日薪 ¥${profile.dailyRate}"

        else -> "自定义工资方案"
    }
}
