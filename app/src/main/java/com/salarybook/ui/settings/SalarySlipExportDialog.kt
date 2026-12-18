package com.salarybook.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.salarybook.data.SalaryRepository
import com.salarybook.data.local.SalaryDatabase
import com.salarybook.domain.report.SalarySlipData
import com.salarybook.domain.report.SalarySlipExporter
import com.salarybook.domain.salary.salaryTypeName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.YearMonth
import java.util.Locale

private enum class SlipFormat(
    val label: String,
    val extension: String,
    val mimeType: String
) {
    PDF("PDF", "pdf", "application/pdf"),
    DOCX("Word", "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
    XLSX("Excel", "xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    CSV("CSV", "csv", "text/csv")
}

private data class ExportedSlipFile(
    val file: File,
    val format: SlipFormat
)

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SalarySlipExportDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val repository = remember {
        SalaryRepository(SalaryDatabase.getInstance(context))
    }

    val profiles by repository.getAllProfiles()
        .collectAsState(initial = emptyList())
    val activeProfile = profiles.firstOrNull { it.isActive } ?: profiles.firstOrNull()
    val personalProfile by repository.getPersonalProfile()
        .collectAsState(initial = null)

    val records by repository.getAllRecords()
        .collectAsState(initial = emptyList())

    val restDays by repository.getAllRestDays()
        .collectAsState(initial = emptyList())
    val restDateSet = remember(restDays) {
        restDays.mapNotNull {
            runCatching { java.time.LocalDate.parse(it.workDate) }.getOrNull()
        }.toSet()
    }

    val absentDays by repository.getAllAbsentDays()
        .collectAsState(initial = emptyList())
    val absentDateSet = remember(absentDays) {
        absentDays.mapNotNull {
            runCatching { java.time.LocalDate.parse(it.workDate) }.getOrNull()
        }.toSet()
    }

    var year by remember { mutableStateOf(YearMonth.now().year) }
    var selectedMonths by remember { mutableStateOf(setOf<Int>()) }
    var format by remember { mutableStateOf(SlipFormat.PDF) }
    var errorMessage by remember { mutableStateOf("") }
    var exportedFile by remember { mutableStateOf<ExportedSlipFile?>(null) }
    var showPreview by remember { mutableStateOf(false) }

    fun buildSlips(): List<SalarySlipData> {
        val months = selectedMonths.sorted().map { YearMonth.of(year, it) }
        return SalarySlipExporter.buildMonthlySlips(
            profileName = activeProfile?.let { salaryTypeName(it.salaryType) } ?: "未命名档案",
            personalProfile = personalProfile,
            months = months,
            records = records,
            restDays = restDateSet,
            absentDays = absentDateSet
        )
    }

    fun buildFileName(): String {
        val sorted = selectedMonths.sorted()
        val range = if (sorted.isEmpty()) {
            "${year}-01"
        } else if (sorted.size == 1) {
            String.format(Locale.CHINA, "%d-%02d", year, sorted.first())
        } else {
            String.format(
                Locale.CHINA,
                "%d-%02d_to_%d-%02d",
                year, sorted.first(), year, sorted.last()
            )
        }
        val company = personalProfile?.company?.trim().orEmpty()
        val userName = personalProfile?.name?.trim().orEmpty()
        val prefix = listOf(company, userName)
            .filter { it.isNotBlank() }
            .joinToString("_")
            .ifBlank { activeProfile?.let { salaryTypeName(it.salaryType) } ?: "工资条" }
            .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
        return "${prefix}_工资条_${range}.${format.extension}"
    }

    fun handleExport(uri: Uri?) {
        if (uri == null) return
        val chosenFormat = format
        val slips = buildSlips()
        if (slips.isEmpty()) {
            errorMessage = "请至少选择一个月份"
            return
        }

        scope.launch {
            try {
                val bytes = withContext(Dispatchers.Default) {
                    when (chosenFormat) {
                        SlipFormat.PDF -> SalarySlipExporter.buildPdf(slips)
                        SlipFormat.DOCX -> SalarySlipExporter.buildDocx(slips)
                        SlipFormat.XLSX -> SalarySlipExporter.buildXlsx(slips)
                        SlipFormat.CSV -> SalarySlipExporter.buildCsv(slips)
                    }
                }

                val cacheCopy = withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { output ->
                        output.write(bytes)
                    } ?: error("无法写入目标文件")

                    val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
                    val copy = File(exportDir, buildFileName())
                    copy.writeBytes(bytes)
                    copy
                }

                errorMessage = ""
                exportedFile = ExportedSlipFile(cacheCopy, chosenFormat)
            } catch (e: Exception) {
                errorMessage = "导出失败：${e.message}"
            }
        }
    }

    val pdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(SlipFormat.PDF.mimeType)
    ) { uri -> handleExport(uri) }

    val docxLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(SlipFormat.DOCX.mimeType)
    ) { uri -> handleExport(uri) }

    val xlsxLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(SlipFormat.XLSX.mimeType)
    ) { uri -> handleExport(uri) }

    val csvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(SlipFormat.CSV.mimeType)
    ) { uri -> handleExport(uri) }

    fun launchExport() {
        if (selectedMonths.isEmpty()) {
            errorMessage = "请至少选择一个月"
            return
        }
        val name = buildFileName()
        when (format) {
            SlipFormat.PDF -> pdfLauncher.launch(name)
            SlipFormat.DOCX -> docxLauncher.launch(name)
            SlipFormat.XLSX -> xlsxLauncher.launch(name)
            SlipFormat.CSV -> csvLauncher.launch(name)
        }
    }

    fun openExported(info: ExportedSlipFile) {
        try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                info.file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, info.format.mimeType)
                addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_ACTIVITY_NEW_TASK
                )
            }
            context.startActivity(Intent.createChooser(intent, "选择打开方式"))
            exportedFile = null
        } catch (_: Exception) {
            errorMessage = "未找到可打开该格式的应用，请尝试使用「分享」发送到 WPS 或 Office"
            exportedFile = null
        }
    }

    fun shareExported(info: ExportedSlipFile) {
        try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                info.file
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = info.format.mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "分享工资条"))
            exportedFile = null
        } catch (e: Exception) {
            errorMessage = "分享失败：${e.message}"
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp)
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
                    .padding(horizontal = 18.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "导出工资条",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )

                Text(
                    "按工资报表同款横向明细表样式导出，工资条会自动带入个人档案中的社保、公积金、年金等扣款信息。",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // 年份选择
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "选择年份",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { year -= 1; selectedMonths = emptySet() }) {
                            Text("◀")
                        }
                        Text(
                            "$year 年",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                        TextButton(onClick = { year += 1; selectedMonths = emptySet() }) {
                            Text("▶")
                        }
                    }
                }

                // 月份多选：4 列等宽，12 个月形成整齐的 3 行
                Text(
                    "选择月份（可多选）",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    (1..12).chunked(4).forEach { rowMonths ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            rowMonths.forEach { month ->
                                val selected = month in selectedMonths
                                val onClick = {
                                    selectedMonths = if (selected) {
                                        selectedMonths - month
                                    } else {
                                        selectedMonths + month
                                    }
                                }
                                val padding = PaddingValues(vertical = 8.dp)
                                if (selected) {
                                    Button(
                                        onClick = onClick,
                                        modifier = Modifier.weight(1f),
                                        contentPadding = padding
                                    ) {
                                        Text("${month}月")
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = onClick,
                                        modifier = Modifier.weight(1f),
                                        contentPadding = padding
                                    ) {
                                        Text("${month}月")
                                    }
                                }
                            }
                        }
                    }
                }

                // 快捷选择：3 列等宽
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val quickActions = listOf(
                        "全年" to (1..12).toSet(),
                        "一季度" to setOf(1, 2, 3),
                        "二季度" to setOf(4, 5, 6),
                        "三季度" to setOf(7, 8, 9),
                        "四季度" to setOf(10, 11, 12),
                        "清空" to emptySet()
                    )
                    quickActions.chunked(3).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            rowItems.forEach { (label, months) ->
                                OutlinedButton(
                                    onClick = { selectedMonths = months },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(vertical = 6.dp)
                                ) {
                                    Text(label, fontSize = 13.sp)
                                }
                            }
                        }
                    }
                }

                Text(
                    "已选择：${
                        if (selectedMonths.isEmpty()) "无"
                        else selectedMonths.sorted().joinToString("、") { "${it}月" }
                    }",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary
                )

                // 格式选择：2 列等宽，窄屏也不会挤压
                Text(
                    "导出格式",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SlipFormat.entries.chunked(2).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            rowItems.forEach { item ->
                                val selected = format == item
                                if (selected) {
                                    Button(
                                        onClick = { format = item },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(item.label)
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = { format = item },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(item.label)
                                    }
                                }
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = {
                        errorMessage = ""
                        if (selectedMonths.isEmpty()) {
                            errorMessage = "请至少选择一个月"
                        } else {
                            showPreview = true
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("预览工资条")
                }

                if (errorMessage.isNotBlank()) {
                    Text(
                        errorMessage,
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 12.sp
                    )
                }

                Spacer(Modifier.height(2.dp))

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
                            errorMessage = ""
                            launchExport()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("导出工资条")
                    }
                }
            }
        }
    }

    if (showPreview) {
        SalarySlipPreviewDialog(
            slips = buildSlips(),
            onDismiss = { showPreview = false },
            onExport = {
                showPreview = false
                launchExport()
            }
        )
    }

    exportedFile?.let { info ->
        AlertDialog(
            onDismissRequest = { exportedFile = null },
            title = { Text("导出成功") },
            text = {
                Text(
                    "工资条已导出为 ${info.format.label} 文件：\n${info.file.name}\n\n" +
                            "请点击「打开」选择 WPS、Office 或 PDF 阅读器查看，不要使用文本查看器直接打开表格/文档文件。"
                )
            },
            confirmButton = {
                TextButton(onClick = { openExported(info) }) {
                    Text("打开")
                }
            },
            dismissButton = {
                TextButton(onClick = { shareExported(info) }) {
                    Text("分享")
                }
            }
        )
    }
}
@Composable
private fun SalarySlipPreviewDialog(
    slips: List<SalarySlipData>,
    onDismiss: () -> Unit,
    onExport: () -> Unit
) {
    val moneyFmt = { value: Double ->
        if (value < 0) "-" + String.format(Locale.CHINA, "%,.2f", -value)
        else String.format(Locale.CHINA, "%,.2f", value)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 16.dp)
                .heightIn(max = 760.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 10.dp, top = 14.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("工资条预览", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "共 ${slips.size} 张",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = onDismiss) { Text("关闭") }
                }

                HorizontalDivider()

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    slips.forEach { slip ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    if (slip.company.isNotBlank()) {
                                        Text(
                                            slip.company,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                    Text(
                                        "工资明细单（${slip.monthLabel}）",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        "姓名：${slip.name.ifBlank { "-" }}    岗位：${slip.jobTitle.ifBlank { "-" }}",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                }

                                HorizontalDivider()

                                Text(
                                    "应发项目",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                listOf(
                                    "基本工资" to slip.basicPay,
                                    "绩效工资" to slip.performancePay,
                                    "奖金" to slip.bonus,
                                    "补贴" to slip.allowance,
                                    "加班工资" to slip.overtimePay,
                                    "其他应发" to slip.otherIncome
                                ).filter { it.second != 0.0 || it.first == "基本工资" }
                                    .forEach { (label, amount) ->
                                        SlipPreviewRow(label, "¥${moneyFmt(amount)}")
                                    }
                                slip.extraIncomeItems.forEach { (name, amount) ->
                                    SlipPreviewRow(
                                        "  其中：$name",
                                        "¥${moneyFmt(amount)}",
                                        subtle = true
                                    )
                                }
                                SlipPreviewRow("应发工资合计", "¥${moneyFmt(slip.grossPay)}", bold = true)

                                HorizontalDivider()

                                Text(
                                    "应扣项目",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                listOf(
                                    "社保" to slip.socialSecurity,
                                    "公积金" to slip.housingFund,
                                    "年金" to slip.annuity,
                                    "其他扣款" to slip.otherDeduction
                                ).filter { it.second != 0.0 }
                                    .forEach { (label, amount) ->
                                        SlipPreviewRow(label, "¥${moneyFmt(amount)}")
                                    }
                                slip.extraDeductionItems.forEach { (name, amount) ->
                                    SlipPreviewRow(
                                        "  其中：$name",
                                        "¥${moneyFmt(amount)}",
                                        subtle = true
                                    )
                                }
                                SlipPreviewRow(
                                    "应扣工资合计",
                                    "¥${moneyFmt(slip.totalDeduction)}",
                                    bold = true
                                )

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                                            RoundedCornerShape(8.dp)
                                        )
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("实发工资", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    Text(
                                        "¥${moneyFmt(slip.netPay)}",
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("返回")
                    }
                    Button(
                        onClick = onExport,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("去导出")
                    }
                }
            }
        }
    }
}

@Composable
private fun SlipPreviewRow(
    label: String,
    value: String,
    bold: Boolean = false,
    subtle: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            label,
            fontSize = if (subtle) 10.sp else 12.sp,
            color = if (subtle) MaterialTheme.colorScheme.onSurfaceVariant
            else MaterialTheme.colorScheme.onSurface,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal
        )
        Text(
            value,
            fontSize = if (subtle) 10.sp else 12.sp,
            color = if (subtle) MaterialTheme.colorScheme.onSurfaceVariant
            else MaterialTheme.colorScheme.onSurface,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal
        )
    }
}

