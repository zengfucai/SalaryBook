package com.salarybook.ui.report

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.salarybook.data.SalaryRepository
import com.salarybook.data.local.SalaryDatabase
import com.salarybook.domain.report.ReportExporter
import com.salarybook.domain.salary.salaryTypeName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

private enum class ExportFormat(
    val label: String,
    val extension: String,
    val mimeType: String
) {
    XLSX("Excel 表格 (.xlsx)", "xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    DOCX("Word 文档 (.docx)", "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
    PDF("PDF 文档 (.pdf)", "pdf", "application/pdf"),
    CSV("CSV 表格 (.csv)", "csv", "text/csv")
}

private data class ExportedFile(
    val file: File,
    val format: ExportFormat
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val repository = remember {
        SalaryRepository(SalaryDatabase.getInstance(context))
    }

    val profiles by repository.getAllProfiles()
        .collectAsState(initial = emptyList())

    val activeProfile = profiles.firstOrNull { it.isActive }
        ?: profiles.firstOrNull()

    val personalProfile by repository.getPersonalProfile()
        .collectAsState(initial = null)

    val records by repository.getAllRecords()
        .collectAsState(initial = emptyList())

    var period by remember { mutableStateOf("月度") }
    var anchorDate by remember { mutableStateOf(LocalDate.now()) }
    var showPeriodPicker by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var showPreview by remember { mutableStateOf(false) }
    var exportMessage by remember { mutableStateOf("") }
    var exportedFile by remember { mutableStateOf<ExportedFile?>(null) }

    val startDate: LocalDate
    val endDate: LocalDate

    when (period) {
        "季度" -> {
            val startMonth = ((anchorDate.monthValue - 1) / 3) * 3 + 1
            startDate = LocalDate.of(anchorDate.year, startMonth, 1)
            endDate = startDate.plusMonths(3).minusDays(1)
        }

        "年度" -> {
            startDate = LocalDate.of(anchorDate.year, 1, 1)
            endDate = LocalDate.of(anchorDate.year, 12, 31)
        }

        else -> {
            val month = YearMonth.from(anchorDate)
            startDate = month.atDay(1)
            endDate = month.atEndOfMonth()
        }
    }

    val periodRecords = remember(records, startDate, endDate) {
        records.filter { record ->
            val date = runCatching {
                LocalDate.parse(record.workDate)
            }.getOrNull()

            date != null && !date.isBefore(startDate) && !date.isAfter(endDate)
        }
    }

    val reportData = remember(activeProfile?.salaryType, startDate, endDate, periodRecords, personalProfile) {
        ReportExporter.buildData(
            profileName = activeProfile?.let { salaryTypeName(it.salaryType) } ?: "未命名档案",
            startDate = startDate,
            endDate = endDate,
            records = periodRecords,
            personalProfile = personalProfile
        )
    }

    fun buildExportFileName(format: ExportFormat): String {
        val company = personalProfile?.company?.trim().orEmpty()
        val userName = personalProfile?.name?.trim().orEmpty()
        val prefix = listOf(company, userName)
            .filter { it.isNotBlank() }
            .joinToString("_")
            .ifBlank { activeProfile?.let { salaryTypeName(it.salaryType) } ?: "工资报表" }
            .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
        return "${prefix}_${startDate}_${endDate}.${format.extension}"
    }

    fun handleExport(uri: Uri?, format: ExportFormat) {
        if (uri == null) return

        scope.launch {
            try {
                val bytes = withContext(Dispatchers.Default) {
                    when (format) {
                        ExportFormat.XLSX -> ReportExporter.buildXlsx(reportData)
                        ExportFormat.DOCX -> ReportExporter.buildDocx(reportData)
                        ExportFormat.PDF -> ReportExporter.buildPdf(reportData)
                        ExportFormat.CSV -> ReportExporter.buildCsv(reportData)
                    }
                }

                val cacheCopy = withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { output ->
                        output.write(bytes)
                    } ?: error("无法写入目标文件")

                    val exportDir = File(context.cacheDir, "exports").apply {
                        mkdirs()
                    }
                    val copy = File(exportDir, buildExportFileName(format))
                    copy.writeBytes(bytes)
                    copy
                }

                exportMessage = "已导出：${format.label}"
                exportedFile = ExportedFile(cacheCopy, format)
            } catch (e: Exception) {
                exportMessage = "导出失败：${e.message}"
            }
        }
    }

    fun openExported(info: ExportedFile) {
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
        } catch (e: Exception) {
            exportMessage = "未找到可打开该格式的应用，请尝试使用「分享」发送到 WPS 或 Office"
        }
    }

    fun shareExported(info: ExportedFile) {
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
            context.startActivity(Intent.createChooser(intent, "分享报表"))
            exportedFile = null
        } catch (e: Exception) {
            exportMessage = "分享失败：${e.message}"
        }
    }

    val xlsxLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ExportFormat.XLSX.mimeType)
    ) { uri -> handleExport(uri, ExportFormat.XLSX) }

    val docxLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ExportFormat.DOCX.mimeType)
    ) { uri -> handleExport(uri, ExportFormat.DOCX) }

    val pdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ExportFormat.PDF.mimeType)
    ) { uri -> handleExport(uri, ExportFormat.PDF) }

    val csvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ExportFormat.CSV.mimeType)
    ) { uri -> handleExport(uri, ExportFormat.CSV) }

    fun launchExport(format: ExportFormat) {
        val filename = buildExportFileName(format)

        when (format) {
            ExportFormat.XLSX -> xlsxLauncher.launch(filename)
            ExportFormat.DOCX -> docxLauncher.launch(filename)
            ExportFormat.PDF -> pdfLauncher.launch(filename)
            ExportFormat.CSV -> csvLauncher.launch(filename)
        }
    }

    val totals = reportData.totals
    val normalPay = totals.normalPay
    val overtimePay = totals.overtimePay
    val pieceAndCommission = totals.pieceAndCommission
    val bonusAndAllowance = totals.bonusAndAllowance
    val deduction = totals.deduction
    val recordGrossPay = totals.recordGrossPay
    val grossPay = totals.grossPay
    val netPay = totals.netPay
    val totalDeduction = totals.deduction + totals.fixedDeductionTotal
    val fixedMonths = totals.fixedMonths

    val normalMinutes = totals.normalMinutes
    val overtimeMinutes = totals.weekdayOvertimeMinutes +
            totals.restDayOvertimeMinutes +
            totals.holidayOvertimeMinutes
    val workDays = periodRecords.map { it.workDate }.distinct().size

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(18.dp)
    ) {
        Text(
            text = "工资报表",
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )

        Spacer(Modifier.height(6.dp))

        Text(
            text = activeProfile?.let { salaryTypeName(it.salaryType) } ?: "暂无薪资模式",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(18.dp))

        SingleChoiceSegmentedButtonRow(
            modifier = Modifier.fillMaxWidth()
        ) {
            listOf("月度", "季度", "年度").forEachIndexed { index, value ->
                SegmentedButton(
                    selected = period == value,
                    onClick = { period = value },
                    shape = SegmentedButtonDefaults.itemShape(
                        index = index,
                        count = 3
                    )
                ) {
                    Text(value)
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // 期间选择：上一期 / 点击选择 / 下一期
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
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = {
                        anchorDate = when (period) {
                            "季度" -> anchorDate.minusMonths(3)
                            "年度" -> anchorDate.minusYears(1)
                            else -> anchorDate.minusMonths(1)
                        }
                    }
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "上一期"
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { showPeriodPicker = true }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = periodLabel(period, anchorDate),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Spacer(Modifier.height(2.dp))

                    Text(
                        text = "点击切换具体${
                            when (period) {
                                "季度" -> "季度"
                                "年度" -> "年份"
                                else -> "月份"
                            }
                        } · ${startDate} 至 ${endDate}",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                IconButton(
                    onClick = {
                        anchorDate = when (period) {
                            "季度" -> anchorDate.plusMonths(3)
                            "年度" -> anchorDate.plusYears(1)
                            else -> anchorDate.plusMonths(1)
                        }
                    }
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = "下一期"
                    )
                }
            }
        }

        Spacer(Modifier.height(18.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(
                containerColor = Color(0xFF193B68)
            )
        ) {
            Column(Modifier.padding(22.dp)) {
                Text(
                    text = "统计期间实发工资",
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 13.sp
                )

                Spacer(Modifier.height(10.dp))

                Text(
                    text = "¥ ${money(netPay)}",
                    color = if (netPay < 0) Color(0xFFFFB4AB) else Color.White,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold
                )

                Spacer(Modifier.height(8.dp))

                Text(
                    text = "${periodLabel(period, anchorDate)} · $startDate 至 $endDate",
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 12.sp
                )
            }
        }

        Spacer(Modifier.height(18.dp))

        Text(
            text = "工资构成",
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )

        Spacer(Modifier.height(12.dp))

        fun showIfPositive(value: Double): Boolean = kotlin.math.abs(value) > 0.0001

        val recordItemCount = listOf(
            normalPay, overtimePay, pieceAndCommission, bonusAndAllowance, deduction
        ).count { showIfPositive(it) }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface
            )
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(17.dp)
            ) {
                if (showIfPositive(normalPay)) ReportItem("基本工资", "¥ ${money(normalPay)}")
                if (showIfPositive(overtimePay)) ReportItem("加班工资", "¥ ${money(overtimePay)}")
                if (showIfPositive(pieceAndCommission)) ReportItem("计件及提成", "¥ ${money(pieceAndCommission)}")
                if (showIfPositive(bonusAndAllowance)) ReportItem("奖金及补贴", "¥ ${money(bonusAndAllowance)}")
                if (recordItemCount > 1) ReportItem("收入小计", "¥ ${money(recordGrossPay)}")
                if (showIfPositive(deduction)) ReportItem("扣款", "-¥ ${money(deduction)}")

                val hasFixedItems = listOf(
                    totals.fixedBonus, totals.fixedAllowance,
                    totals.socialSecurity, totals.housingFund,
                    totals.annuity, totals.otherFixedDeduction
                ).any { showIfPositive(it) } ||
                        totals.extraIncomeItems.isNotEmpty() ||
                        totals.extraDeductionItems.isNotEmpty()
                if (hasFixedItems) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Text(
                        "固定项目",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (showIfPositive(totals.fixedBonus)) ReportItem("固定奖金", "+¥ ${money(totals.fixedBonus)}")
                    if (showIfPositive(totals.fixedAllowance)) ReportItem("固定补贴", "+¥ ${money(totals.fixedAllowance)}")
                    if (showIfPositive(totals.socialSecurity)) ReportItem("社保", "-¥ ${money(totals.socialSecurity)}")
                    if (showIfPositive(totals.housingFund)) ReportItem("公积金", "-¥ ${money(totals.housingFund)}")
                    if (showIfPositive(totals.annuity)) ReportItem("年金", "-¥ ${money(totals.annuity)}")
                    if (showIfPositive(totals.otherFixedDeduction)) ReportItem("其他固定扣款", "-¥ ${money(totals.otherFixedDeduction)}")
                    totals.extraIncomeItems.forEach { (name, amount) ->
                        if (showIfPositive(amount)) ReportItem(name, "+¥ ${money(amount)}")
                    }
                    totals.extraDeductionItems.forEach { (name, amount) ->
                        if (showIfPositive(amount)) ReportItem(name, "-¥ ${money(amount)}")
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                ReportItem("应发合计", "¥ ${money(grossPay)}")
                if (showIfPositive(totalDeduction)) ReportItem("扣款合计", "-¥ ${money(totalDeduction)}")
                ReportItem(
                    "实发合计",
                    "¥ ${money(netPay)}",
                    true
                )
            }
        }

        Spacer(Modifier.height(18.dp))

        Text(
            text = "工时统计",
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )

        Spacer(Modifier.height(12.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ReportStat(
                "正常工时",
                "${hours(normalMinutes)} 小时",
                Modifier.weight(1f)
            )

            ReportStat(
                "加班工时",
                "${hours(overtimeMinutes)} 小时",
                Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(12.dp))

        ReportStat(
            "工作天数",
            "$workDays 天",
            Modifier.fillMaxWidth()
        )

        if (periodRecords.isEmpty()) {
            Spacer(Modifier.height(20.dp))

            Text(
                text = "当前统计期间还没有工时记录",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp
            )
        }

        Spacer(Modifier.height(18.dp))

        OutlinedButton(
            onClick = { showPreview = true },
            enabled = activeProfile != null && periodRecords.isNotEmpty(),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("预览报表")
        }

        Spacer(Modifier.height(10.dp))

        Button(
            onClick = { showExportDialog = true },
            enabled = activeProfile != null && periodRecords.isNotEmpty(),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("导出报表")
        }

        Spacer(Modifier.height(10.dp))

        OutlinedButton(
            onClick = {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "SalaryBook 工资报表")
                    putExtra(Intent.EXTRA_TEXT, ReportExporter.buildSummary(reportData))
                }
                context.startActivity(
                    Intent.createChooser(intent, "分享工资报表")
                )
            },
            enabled = activeProfile != null && periodRecords.isNotEmpty(),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("分享报表摘要")
        }

        if (exportMessage.isNotBlank()) {
            Spacer(Modifier.height(10.dp))

            Text(
                text = exportMessage,
                color = MaterialTheme.colorScheme.primary,
                fontSize = 13.sp
            )
        }

        Spacer(Modifier.height(20.dp))
    }

    if (showPeriodPicker) {
        PeriodPickerDialog(
            period = period,
            anchorDate = anchorDate,
            onDismiss = { showPeriodPicker = false },
            onConfirm = { picked ->
                anchorDate = picked
                showPeriodPicker = false
            }
        )
    }

    if (showPreview) {
        ReportPreviewDialog(
            data = reportData,
            periodTitle = periodLabel(period, anchorDate),
            onDismiss = { showPreview = false },
            onExport = {
                showPreview = false
                showExportDialog = true
            }
        )
    }

    if (showExportDialog) {
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            title = { Text("选择导出格式") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "当前期间：${periodLabel(period, anchorDate)}",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    ExportFormat.entries.forEach { format ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showExportDialog = false
                                    launchExport(format)
                                },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = format.label,
                                modifier = Modifier.padding(
                                    horizontal = 14.dp,
                                    vertical = 13.dp
                                ),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showExportDialog = false }) {
                    Text("取消")
                }
            }
        )
    }

    exportedFile?.let { info ->
        AlertDialog(
            onDismissRequest = { exportedFile = null },
            title = { Text("导出成功") },
            text = {
                Text(
                    "文件已保存为 .${info.format.extension} 格式。\n\n" +
                            "提示：Excel / Word 文件本质上是压缩包，请勿使用文本查看器打开，" +
                            "否则会看到 PK 开头的二进制乱码。\n\n" +
                            "请点击「打开」选择 WPS / Office 等应用，或点击「分享」发送到对应应用。"
                )
            },
            confirmButton = {
                Row {
                    TextButton(
                        onClick = { shareExported(info) }
                    ) {
                        Text("分享")
                    }

                    TextButton(
                        onClick = { openExported(info) }
                    ) {
                        Text("打开")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { exportedFile = null }) {
                    Text("完成")
                }
            }
        )
    }
}

@Composable
private fun PeriodPickerDialog(
    period: String,
    anchorDate: LocalDate,
    onDismiss: () -> Unit,
    onConfirm: (LocalDate) -> Unit
) {
    var year by remember(anchorDate) { mutableStateOf(anchorDate.year) }
    var month by remember(anchorDate) { mutableStateOf(anchorDate.monthValue) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when (period) {
                    "季度" -> "选择季度"
                    "年度" -> "选择年份"
                    else -> "选择月份"
                }
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = { year -= 1 }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "上一年"
                        )
                    }

                    Text(
                        "$year 年",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )

                    IconButton(onClick = { year += 1 }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = "下一年"
                        )
                    }
                }

                when (period) {
                    "季度" -> {
                        val currentQuarter = ((month - 1) / 3) + 1
                        listOf(
                            1 to listOf("第一季度", "1月 - 3月"),
                            2 to listOf("第二季度", "4月 - 6月"),
                            3 to listOf("第三季度", "7月 - 9月"),
                            4 to listOf("第四季度", "10月 - 12月")
                        ).chunked(2).forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowItems.forEach { (quarter, texts) ->
                                    val selected = quarter == currentQuarter
                                    if (selected) {
                                        Button(
                                            onClick = {
                                                month = (quarter - 1) * 3 + 1
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text(texts[0])
                                        }
                                    } else {
                                        OutlinedButton(
                                            onClick = {
                                                month = (quarter - 1) * 3 + 1
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text(texts[0])
                                        }
                                    }
                                }
                            }
                        }
                    }

                    "年度" -> {
                        Text(
                            "点击确定查看 $year 年全年报表",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    else -> {
                        (1..12).chunked(3).forEach { rowMonths ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowMonths.forEach { m ->
                                    val selected = m == month
                                    if (selected) {
                                        Button(
                                            onClick = { month = m },
                                            modifier = Modifier.weight(1f),
                                            contentPadding = PaddingValues(vertical = 8.dp)
                                        ) {
                                            Text("${m}月")
                                        }
                                    } else {
                                        OutlinedButton(
                                            onClick = { month = m },
                                            modifier = Modifier.weight(1f),
                                            contentPadding = PaddingValues(vertical = 8.dp)
                                        ) {
                                            Text("${m}月")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val safeMonth = when (period) {
                        "季度" -> ((month - 1) / 3) * 3 + 1
                        "年度" -> 1
                        else -> month
                    }
                    onConfirm(LocalDate.of(year, safeMonth, 1))
                }
            ) {
                Text("确定")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
private fun ReportItem(
    title: String,
    amount: String,
    important: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp
        )

        Text(
            text = amount,
            color = if (important) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun ReportStat(
    title: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(15.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = title,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(8.dp))

            Text(
                text = value,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

private fun periodLabel(period: String, anchorDate: LocalDate): String {
    return when (period) {
        "季度" -> {
            val quarter = ((anchorDate.monthValue - 1) / 3) + 1
            "${anchorDate.year}年 第${quarter}季度"
        }

        "年度" -> "${anchorDate.year}年"

        else -> "${anchorDate.year}年${anchorDate.monthValue}月"
    }
}

private fun money(value: Double): String {
    return if (value < 0) {
        "-" + String.format(Locale.CHINA, "%,.2f", -value)
    } else {
        String.format(Locale.CHINA, "%,.2f", value)
    }
}

private fun hours(minutes: Int): String {
    return String.format(Locale.CHINA, "%.1f", minutes / 60.0)
}
@Composable
private fun ReportPreviewDialog(
    data: com.salarybook.domain.report.ReportExportData,
    periodTitle: String,
    onDismiss: () -> Unit,
    onExport: () -> Unit
) {
    val t = data.totals
    val incomeItems = ReportExporter.incomeBreakdown(data)
    val deductionItems = ReportExporter.deductionBreakdown(data)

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
                        Text("报表预览", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "职工工资报表 · 预览内容与导出文件一致",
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
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // 抬头
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            data.company.ifBlank { "工资报表" },
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text("职工工资报表", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            listOf(
                                "姓名：${data.personalName.ifBlank { data.profileName }}",
                                "岗位：${data.jobTitle.ifBlank { "-" }}",
                                "期间：${data.startDate} 至 ${data.endDate}（$periodTitle）"
                            ).joinToString("    "),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }

                    // 一、工资汇总表
                    Text("一、工资汇总表", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                // 收入列
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        PreviewHeaderCell("收入项目", Modifier.weight(1f))
                                        PreviewHeaderCell(
                                            "金额（元）",
                                            Modifier.width(78.dp),
                                            TextAlign.End
                                        )
                                    }
                                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                                    incomeItems.forEach { (label, amount) ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 3.dp)
                                        ) {
                                            PreviewCell(label, Modifier.weight(1f))
                                            PreviewCell(
                                                "¥${money(amount)}",
                                                Modifier.width(78.dp),
                                                TextAlign.End
                                            )
                                        }
                                    }
                                    if (incomeItems.isEmpty()) {
                                        Spacer(Modifier.height(24.dp))
                                    }
                                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        PreviewCell(
                                            "应发合计",
                                            Modifier.weight(1f),
                                            bold = true
                                        )
                                        PreviewCell(
                                            "¥${money(t.grossPay)}",
                                            Modifier.width(78.dp),
                                            TextAlign.End,
                                            bold = true
                                        )
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .width(1.dp)
                                        .heightIn(min = 150.dp)
                                        .background(MaterialTheme.colorScheme.outlineVariant)
                                )

                                // 扣款列
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        PreviewHeaderCell("扣款项目", Modifier.weight(1f))
                                        PreviewHeaderCell(
                                            "金额（元）",
                                            Modifier.width(78.dp),
                                            TextAlign.End
                                        )
                                    }
                                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                                    deductionItems.forEach { (label, amount) ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 3.dp)
                                        ) {
                                            PreviewCell(label, Modifier.weight(1f))
                                            PreviewCell(
                                                "¥${money(amount)}",
                                                Modifier.width(78.dp),
                                                TextAlign.End
                                            )
                                        }
                                    }
                                    if (deductionItems.isEmpty()) {
                                        Spacer(Modifier.height(24.dp))
                                    }
                                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        PreviewCell(
                                            "扣款合计",
                                            Modifier.weight(1f),
                                            bold = true
                                        )
                                        PreviewCell(
                                            "¥${money(t.deduction + t.fixedDeductionTotal)}",
                                            Modifier.width(78.dp),
                                            TextAlign.End,
                                            bold = true
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                                        RoundedCornerShape(8.dp)
                                    )
                                    .padding(horizontal = 8.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("实发工资", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text(
                                    "¥${money(t.netPay)}",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 18.sp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    // 二、每日工时明细
                    Text("二、每日工时明细", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .horizontalScroll(rememberScrollState())
                                .padding(10.dp)
                        ) {
                            Row {
                                PreviewHeaderCell("日期", Modifier.width(84.dp))
                                PreviewHeaderCell("正常工时", Modifier.width(66.dp), TextAlign.End)
                                PreviewHeaderCell("加班工时", Modifier.width(66.dp), TextAlign.End)
                                PreviewHeaderCell("基本工资", Modifier.width(78.dp), TextAlign.End)
                                PreviewHeaderCell("加班费", Modifier.width(72.dp), TextAlign.End)
                                PreviewHeaderCell("绩效提成", Modifier.width(74.dp), TextAlign.End)
                                PreviewHeaderCell("奖金补贴", Modifier.width(74.dp), TextAlign.End)
                                PreviewHeaderCell("扣款", Modifier.width(66.dp), TextAlign.End)
                                PreviewHeaderCell("当日工资", Modifier.width(82.dp), TextAlign.End)
                                PreviewHeaderCell("备注", Modifier.width(90.dp))
                            }
                            HorizontalDivider(Modifier.padding(vertical = 5.dp))
                            data.rows.forEach { row ->
                                val overtimeMinutes = row.weekdayOvertimeMinutes +
                                        row.restDayOvertimeMinutes + row.holidayOvertimeMinutes
                                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                    PreviewCell("${row.workDate} ${row.weekday}", Modifier.width(84.dp))
                                    PreviewCell(hours(row.normalMinutes), Modifier.width(66.dp), TextAlign.End)
                                    PreviewCell(hours(overtimeMinutes), Modifier.width(66.dp), TextAlign.End)
                                    PreviewCell(money(row.normalPay), Modifier.width(78.dp), TextAlign.End)
                                    PreviewCell(money(row.overtimePay), Modifier.width(72.dp), TextAlign.End)
                                    PreviewCell(money(row.pieceAndCommission), Modifier.width(74.dp), TextAlign.End)
                                    PreviewCell(money(row.bonusAndAllowance), Modifier.width(74.dp), TextAlign.End)
                                    PreviewCell(money(row.deduction), Modifier.width(66.dp), TextAlign.End)
                                    PreviewCell(money(row.totalPay), Modifier.width(82.dp), TextAlign.End, bold = true)
                                    PreviewCell(row.notes.ifBlank { "-" }, Modifier.width(90.dp))
                                }
                            }
                            HorizontalDivider(Modifier.padding(vertical = 5.dp))
                            Row(Modifier.fillMaxWidth()) {
                                PreviewCell("合计", Modifier.width(84.dp), bold = true)
                                PreviewCell(hours(t.normalMinutes), Modifier.width(66.dp), TextAlign.End, bold = true)
                                PreviewCell(
                                    hours(
                                        t.weekdayOvertimeMinutes + t.restDayOvertimeMinutes +
                                                t.holidayOvertimeMinutes
                                    ),
                                    Modifier.width(66.dp), TextAlign.End, bold = true
                                )
                                PreviewCell(money(t.normalPay), Modifier.width(78.dp), TextAlign.End, bold = true)
                                PreviewCell(money(t.overtimePay), Modifier.width(72.dp), TextAlign.End, bold = true)
                                PreviewCell(money(t.pieceAndCommission), Modifier.width(74.dp), TextAlign.End, bold = true)
                                PreviewCell(money(t.bonusAndAllowance), Modifier.width(74.dp), TextAlign.End, bold = true)
                                PreviewCell(money(t.deduction), Modifier.width(66.dp), TextAlign.End, bold = true)
                                PreviewCell(money(t.recordGrossPay - t.deduction), Modifier.width(82.dp), TextAlign.End, bold = true)
                                PreviewCell("", Modifier.width(90.dp))
                            }
                        }
                    }

                    Text(
                        "注：固定项目（社保、公积金、年金、固定奖金/补贴、自定义项目）已按有工时记录的月份计入工资汇总表；表格可左右滑动查看完整列。",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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
private fun PreviewHeaderCell(
    text: String,
    modifier: Modifier,
    align: TextAlign = TextAlign.Start
) {
    Text(
        text = text,
        modifier = modifier,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = align,
        maxLines = 2
    )
}

@Composable
private fun PreviewCell(
    text: String,
    modifier: Modifier,
    align: TextAlign = TextAlign.Start,
    bold: Boolean = false
) {
    Text(
        text = text,
        modifier = modifier,
        fontSize = 11.sp,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        textAlign = align,
        maxLines = 2
    )
}

