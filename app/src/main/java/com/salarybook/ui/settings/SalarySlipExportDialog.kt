package com.salarybook.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import com.salarybook.data.SalaryRepository
import com.salarybook.data.local.SalaryDatabase
import com.salarybook.domain.report.SalarySlipData
import com.salarybook.domain.report.SalarySlipExporter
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

    val recordsFlow = remember(activeProfile?.id) {
        activeProfile?.let { repository.getRecordsByProfile(it.id) } ?: flowOf(emptyList())
    }
    val records by recordsFlow.collectAsState(initial = emptyList())

    var year by remember { mutableStateOf(YearMonth.now().year) }
    var selectedMonths by remember { mutableStateOf(setOf<Int>()) }
    var format by remember { mutableStateOf(SlipFormat.PDF) }
    var errorMessage by remember { mutableStateOf("") }
    var exportedFile by remember { mutableStateOf<ExportedSlipFile?>(null) }

    fun buildSlips(): List<SalarySlipData> {
        val months = selectedMonths.sorted().map { YearMonth.of(year, it) }
        return SalarySlipExporter.buildMonthlySlips(
            profileName = activeProfile?.name ?: "未命名档案",
            personalProfile = personalProfile,
            months = months,
            records = records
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
            .ifBlank { activeProfile?.name ?: "工资条" }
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
                    "导出工资条",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )

                Text(
                    "按纸质「工资明细单」样式导出，可选择任意月份批量导出，也可一键选择整个季度或全年。" +
                            "工资条会自动带入个人档案中的社保、公积金、年金等扣款信息。",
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
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                        TextButton(onClick = { year += 1; selectedMonths = emptySet() }) {
                            Text("▶")
                        }
                    }
                }

                // 月份多选
                Text(
                    "选择月份（可多选）",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    (1..12).forEach { month ->
                        FilterChip(
                            selected = month in selectedMonths,
                            onClick = {
                                selectedMonths = if (month in selectedMonths) {
                                    selectedMonths - month
                                } else {
                                    selectedMonths + month
                                }
                            },
                            label = { Text("${month}月") }
                        )
                    }
                }

                // 快捷选择
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    OutlinedButton(onClick = { selectedMonths = (1..12).toSet() }) {
                        Text("全年")
                    }
                    OutlinedButton(onClick = { selectedMonths = setOf(1, 2, 3) }) {
                        Text("一季度")
                    }
                    OutlinedButton(onClick = { selectedMonths = setOf(4, 5, 6) }) {
                        Text("二季度")
                    }
                    OutlinedButton(onClick = { selectedMonths = setOf(7, 8, 9) }) {
                        Text("三季度")
                    }
                    OutlinedButton(onClick = { selectedMonths = setOf(10, 11, 12) }) {
                        Text("四季度")
                    }
                    TextButton(onClick = { selectedMonths = emptySet() }) {
                        Text("清空")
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

                // 格式选择
                Text(
                    "导出格式",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SlipFormat.entries.forEach { item ->
                        FilterChip(
                            selected = format == item,
                            onClick = { format = item },
                            label = { Text(item.label) },
                            modifier = Modifier.weight(1f)
                        )
                    }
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