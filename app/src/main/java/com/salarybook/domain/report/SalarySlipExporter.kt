package com.salarybook.domain.report

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.salarybook.data.local.PersonalFixedItemCodec
import com.salarybook.data.local.PersonalProfileEntity
import com.salarybook.data.local.WorkRecordEntity
import com.salarybook.domain.salary.BaseSalaryAdjuster
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 月度工资条数据。
 *
 * 实发工资 = 应发工资合计 - 应扣工资合计；
 * 其中「社保 / 公积金 / 年金 / 固定补贴 / 固定奖金 / 其他固定扣款」来自个人档案，
 * 其余项目按所选月份实际工时记录汇总。
 */
data class SalarySlipData(
    val month: String,                 // yyyy-MM
    val name: String,
    val company: String,
    val jobTitle: String,
    val basicPay: Double,              // 基本工资
    val performancePay: Double,        // 绩效工资（计件 + 提成）
    val bonus: Double,                 // 奖金（含个人档案固定奖金）
    val allowance: Double,             // 补贴（含个人档案固定补贴）
    val overtimePay: Double,           // 加班工资
    val otherIncome: Double,           // 其他应发（夜班补贴 + 自定义收入）
    val grossPay: Double,              // 应发工资合计
    val socialSecurity: Double,        // 社保
    val housingFund: Double,           // 公积金
    val annuity: Double,               // 年金
    val otherDeduction: Double,        // 其他扣款（记录扣款 + 个人档案其他扣款）
    val totalDeduction: Double,        // 应扣工资合计
    val netPay: Double,                // 实发工资
    val notes: String,
    val extraIncomeItems: List<Pair<String, Double>> = emptyList(),
    val extraDeductionItems: List<Pair<String, Double>> = emptyList()
) {
    val monthLabel: String
        get() {
            val parsed = runCatching { YearMonth.parse(month) }.getOrNull()
            return parsed?.let { "${it.year}年${String.format(Locale.CHINA, "%02d", it.monthValue)}月" }
                ?: month
        }
}

object SalarySlipExporter {

    // 兼容旧调用：横向表头字段
    val HEADERS: List<String> = listOf(
        "岗位", "基本工资", "绩效工资", "奖金", "补贴", "加班工资", "其他", "应发合计",
        "社保", "公积金", "年金", "其他扣款", "应扣合计", "实发工资", "签名"
    )

    // ---------------- 数据构建 ----------------

    fun buildMonthlySlips(
        profileName: String,
        personalProfile: PersonalProfileEntity?,
        months: List<YearMonth>,
        records: List<WorkRecordEntity>,
        restDays: Set<LocalDate> = emptySet(),
        absentDays: Set<LocalDate> = emptySet()
    ): List<SalarySlipData> {
        val adjustedRecords = BaseSalaryAdjuster.adjustAll(records, restDays = restDays, absentDays = absentDays)
        return months.sorted().map { month ->
            val monthKey = month.toString() // yyyy-MM
            val monthRecords = adjustedRecords.filter { it.workDate.startsWith(monthKey) }

            var basic = 0.0
            var performance = 0.0
            var recordBonus = 0.0
            var recordAllowance = 0.0
            var overtime = 0.0
            var otherIncome = 0.0
            var recordDeduction = 0.0

            monthRecords.forEach { record ->
                basic += record.normalPay
                performance += record.piecePay + record.commissionPay
                recordBonus += record.bonus
                recordAllowance += record.allowance
                overtime += record.overtimePay
                otherIncome += record.nightAllowance +
                        record.nightHours * nightAllowancePerHour(record) +
                        sumJsonValues(record.customIncomeValues)
                recordDeduction += record.deduction +
                        sumJsonValues(record.customDeductionValues)
            }

            // 个人档案固定项目只在当月确实有工时记录时计入
            val personal = personalProfile?.takeIf { monthRecords.isNotEmpty() }
            val extraIncomeItems = PersonalFixedItemCodec.decode(personal?.customIncomeJson)
                .filter { it.amount != 0.0 }
                .map { it.name to it.amount }
            val extraDeductionItems = PersonalFixedItemCodec.decode(personal?.customDeductionJson)
                .filter { it.amount != 0.0 }
                .map { it.name to it.amount }

            val bonus = recordBonus + (personal?.fixedBonus ?: 0.0)
            val allowance = recordAllowance + (personal?.fixedAllowance ?: 0.0)
            val otherIncomeTotal = otherIncome + extraIncomeItems.sumOf { it.second }
            val gross = basic + performance + bonus + allowance + overtime + otherIncomeTotal

            val socialSecurity = personal?.socialSecurity ?: 0.0
            val housingFund = personal?.housingFund ?: 0.0
            val annuity = personal?.annuity ?: 0.0
            val otherDeduction = recordDeduction + (personal?.otherDeduction ?: 0.0) +
                    extraDeductionItems.sumOf { it.second }
            val totalDeduction = socialSecurity + housingFund + annuity + otherDeduction
            val netPay = gross - totalDeduction

            val name = personalProfile?.name?.takeIf { it.isNotBlank() } ?: profileName
            val company = personalProfile?.company.orEmpty()
            val jobTitle = personalProfile?.jobTitle?.takeIf { it.isNotBlank() } ?: profileName

            SalarySlipData(
                month = monthKey,
                name = name,
                company = company,
                jobTitle = jobTitle,
                basicPay = basic,
                performancePay = performance,
                bonus = bonus,
                allowance = allowance,
                overtimePay = overtime,
                otherIncome = otherIncomeTotal,
                grossPay = gross,
                socialSecurity = socialSecurity,
                housingFund = housingFund,
                annuity = annuity,
                otherDeduction = otherDeduction,
                totalDeduction = totalDeduction,
                netPay = netPay,
                notes = personalProfile?.notes.orEmpty(),
                extraIncomeItems = extraIncomeItems,
                extraDeductionItems = extraDeductionItems
            )
        }
    }

    // ---------------- 横向工资明细单列定义 ----------------

    data class SlipExportColumn(
        val group: String,
        val label: String,
        val numeric: Boolean = false,
        val total: Boolean = false,
        val numericValue: (SalarySlipData) -> Double = { 0.0 },
        val textValue: (SalarySlipData) -> String = { "" }
    ) {
        fun display(slip: SalarySlipData): String =
            if (numeric) money(numericValue(slip)) else textValue(slip)
    }

    fun exportColumns(slips: List<SalarySlipData>): List<SlipExportColumn> {
        val columns = ArrayList<SlipExportColumn>()
        val incomeNames = slips.flatMap { slip -> slip.extraIncomeItems.map { it.first } }
            .filter { it.isNotBlank() }.distinct()
        val deductionNames = slips.flatMap { slip -> slip.extraDeductionItems.map { it.first } }
            .filter { it.isNotBlank() }.distinct()

        columns.add(SlipExportColumn("基本信息", "月份", textValue = { slip -> slip.monthLabel }))
        columns.add(SlipExportColumn("基本信息", "姓名", textValue = { it.name.ifBlank { "-" } }))
        columns.add(SlipExportColumn("基本信息", "岗位", textValue = { it.jobTitle.ifBlank { "-" } }))

        columns.add(SlipExportColumn("应发项目", "基本工资", numeric = true, numericValue = { it.basicPay }))
        columns.add(SlipExportColumn("应发项目", "绩效工资", numeric = true, numericValue = { it.performancePay }))
        columns.add(SlipExportColumn("应发项目", "奖金", numeric = true, numericValue = { it.bonus }))
        columns.add(SlipExportColumn("应发项目", "补贴", numeric = true, numericValue = { it.allowance }))
        columns.add(SlipExportColumn("应发项目", "加班工资", numeric = true, numericValue = { it.overtimePay }))
        columns.add(SlipExportColumn("应发项目", "其他应发", numeric = true, numericValue = { slip ->
            slip.otherIncome - slip.extraIncomeItems.sumOf { it.second }
        }))
        incomeNames.forEach { name ->
            columns.add(SlipExportColumn("应发项目", name, numeric = true, numericValue = { slip ->
                slip.extraIncomeItems.firstOrNull { it.first == name }?.second ?: 0.0
            }))
        }
        columns.add(SlipExportColumn("应发项目", "应发合计", numeric = true, total = true,
            numericValue = { it.grossPay }))

        columns.add(SlipExportColumn("应扣项目", "社保", numeric = true, numericValue = { it.socialSecurity }))
        columns.add(SlipExportColumn("应扣项目", "公积金", numeric = true, numericValue = { it.housingFund }))
        columns.add(SlipExportColumn("应扣项目", "年金", numeric = true, numericValue = { it.annuity }))
        columns.add(SlipExportColumn("应扣项目", "其他扣款", numeric = true, numericValue = { slip ->
            slip.otherDeduction - slip.extraDeductionItems.sumOf { it.second }
        }))
        deductionNames.forEach { name ->
            columns.add(SlipExportColumn("应扣项目", name, numeric = true, numericValue = { slip ->
                slip.extraDeductionItems.firstOrNull { it.first == name }?.second ?: 0.0
            }))
        }
        columns.add(SlipExportColumn("应扣项目", "应扣合计", numeric = true, total = true,
            numericValue = { it.totalDeduction }))

        columns.add(SlipExportColumn("实发工资", "实发工资", numeric = true, total = true,
            numericValue = { it.netPay }))

        if (slips.any { it.notes.isNotBlank() }) {
            columns.add(SlipExportColumn("备注", "备注", textValue = { it.notes.ifBlank { "-" } }))
        }
        return columns
    }

    private fun periodLabel(slips: List<SalarySlipData>): String {
        if (slips.isEmpty()) return ""
        return if (slips.size == 1) slips.first().monthLabel
        else "${slips.first().monthLabel} 至 ${slips.last().monthLabel}"
    }

    // ---------------- CSV ----------------

    fun buildCsv(slips: List<SalarySlipData>): ByteArray {
        val cols = exportColumns(slips)
        val lines = ArrayList<String>()
        val company = slips.firstOrNull()?.company.orEmpty()
        if (company.isNotBlank()) lines.add(csvCell(company))
        lines.add(csvCell("工资明细单（${periodLabel(slips)}）"))
        slips.firstOrNull()?.let { first ->
            lines.add(
                csvCell("姓名") + "," + csvCell(first.name.ifBlank { "-" }) +
                        "," + csvCell("岗位") + "," + csvCell(first.jobTitle.ifBlank { "-" })
            )
        }
        lines.add("")
        lines.add(cols.joinToString(",") { csvCell(it.label) })
        slips.forEach { slip ->
            lines.add(cols.joinToString(",") { csvCell(it.display(slip)) })
        }
        lines.add("")
        lines.add(csvCell("员工签名") + ",," + csvCell("日期") + ",")
        val content = lines.joinToString("\r\n")
        return byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
                content.toByteArray(Charsets.UTF_8)
    }

    // ---------------- XLSX ----------------

    fun buildXlsx(slips: List<SalarySlipData>): ByteArray {
        val cols = exportColumns(slips)
        val colCount = cols.size
        val widths = columnWidths(cols, slips)
        val lastCol = columnLetter(colCount)
        val merges = ArrayList<String>()
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><cols>""")
        widths.forEachIndexed { index, width ->
            sb.append("""<col min="${index + 1}" max="${index + 1}" width="${"%.1f".format(Locale.US, width)}" customWidth="1"/>""")
        }
        sb.append("""</cols><sheetData>""")

        var r = 1
        val company = slips.firstOrNull()?.company.orEmpty()
        if (company.isNotBlank()) {
            sb.append(xlsxMergedTextRow(r, lastCol, company, style = 1, merges = merges))
            r++
        }
        sb.append(xlsxMergedTextRow(r, lastCol, "工资明细单（${periodLabel(slips)}）", style = 2, merges = merges))
        r++
        slips.firstOrNull()?.let { first ->
            val info = "姓名：${first.name.ifBlank { "-" }}    岗位：${first.jobTitle.ifBlank { "-" }}"
            sb.append(xlsxMergedTextRow(r, lastCol, info, style = 3, merges = merges))
            r++
        }
        r++

        // 分组行
        sb.append("<row r=\"$r\">")
        var start = 0
        while (start < cols.size) {
            var end = start
            while (end + 1 < cols.size && cols[end + 1].group == cols[start].group) end++
            sb.append(xlsxStrCell(start + 1, r, cols[start].group, style = 4))
            for (k in start + 1..end) {
                sb.append(xlsxEmptyCell(k + 1, r, style = 4))
            }
            if (end > start) {
                merges.add("${columnLetter(start + 1)}$r:${columnLetter(end + 1)}$r")
            }
            start = end + 1
        }
        sb.append("</row>")
        r++

        // 表头行
        sb.append("<row r=\"$r\">")
        cols.forEachIndexed { index, col ->
            sb.append(xlsxStrCell(index + 1, r, col.label, style = 5))
        }
        sb.append("</row>")
        r++

        // 数据行
        slips.forEach { slip ->
            sb.append("<row r=\"$r\">")
            cols.forEachIndexed { index, col ->
                if (col.numeric) {
                    val style = if (col.total) 7 else 6
                    sb.append(xlsxNumCell(index + 1, r, col.numericValue(slip), style = style))
                } else {
                    val style = if (col.total) 9 else 8
                    sb.append(xlsxStrCell(index + 1, r, col.display(slip), style = style))
                }
            }
            sb.append("</row>")
            r++
        }
        sb.append("</sheetData>")
        if (merges.isNotEmpty()) {
            sb.append("<mergeCells count=\"${merges.size}\">")
            merges.forEach { sb.append("<mergeCell ref=\"$it\"/>") }
            sb.append("</mergeCells>")
        }
        sb.append("</worksheet>")

        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
</Types>"""

        val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

        val workbook = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="工资明细单" sheetId="1" r:id="rId1"/></sheets></workbook>"""

        val workbookRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""

        val styles = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<numFmts count="1"><numFmt numFmtId="164" formatCode="#,##0.00"/></numFmts>
<fonts count="5">
<font><sz val="10"/><name val="微软雅黑"/></font>
<font><b/><sz val="16"/><color rgb="FF1F4E79"/><name val="微软雅黑"/></font>
<font><b/><sz val="12"/><color rgb="FF1F4E79"/><name val="微软雅黑"/></font>
<font><sz val="10"/><color rgb="FF595959"/><name val="微软雅黑"/></font>
<font><b/><sz val="10"/><color rgb="FFFFFFFF"/><name val="微软雅黑"/></font>
</fonts>
<fills count="5">
<fill><patternFill patternType="none"/></fill>
<fill><patternFill patternType="gray125"/></fill>
<fill><patternFill patternType="solid"><fgColor rgb="FF2F5597"/><bgColor indexed="64"/></patternFill></fill>
<fill><patternFill patternType="solid"><fgColor rgb="FFD9E2F3"/><bgColor indexed="64"/></patternFill></fill>
<fill><patternFill patternType="solid"><fgColor rgb="FFFFFFFF"/><bgColor indexed="64"/></patternFill></fill>
</fills>
<borders count="2"><border><left/><right/><top/><bottom/><diagonal/></border><border><left style="thin"><color rgb="FF8EA9DB"/></left><right style="thin"><color rgb="FF8EA9DB"/></right><top style="thin"><color rgb="FF8EA9DB"/></top><bottom style="thin"><color rgb="FF8EA9DB"/></bottom><diagonal/></border></borders>
<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
<cellXfs count="10">
<xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
<xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
<xf numFmtId="0" fontId="2" fillId="0" borderId="0" xfId="0" applyFont="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
<xf numFmtId="0" fontId="3" fillId="0" borderId="0" xfId="0" applyFont="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
<xf numFmtId="0" fontId="2" fillId="3" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
<xf numFmtId="0" fontId="4" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
<xf numFmtId="164" fontId="0" fillId="4" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
<xf numFmtId="164" fontId="0" fillId="3" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
<xf numFmtId="0" fontId="0" fillId="4" borderId="1" xfId="0" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
<xf numFmtId="0" fontId="2" fillId="3" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
</cellXfs>
<cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>
</styleSheet>"""

        return zipOf(
            "[Content_Types].xml" to contentTypes,
            "_rels/.rels" to rootRels,
            "xl/workbook.xml" to workbook,
            "xl/_rels/workbook.xml.rels" to workbookRels,
            "xl/styles.xml" to styles,
            "xl/worksheets/sheet1.xml" to sb.toString()
        )
    }

    private fun xlsxMergedTextRow(
        row: Int,
        lastCol: String,
        value: String,
        style: Int,
        merges: MutableList<String>
    ): String {
        merges.add("A$row:${lastCol}$row")
        return "<row r=\"$row\">${xlsxStrCell(1, row, value, style = style)}</row>"
    }

    private fun xlsxStrCell(column: Int, row: Int, value: String, style: Int = 0): String {
        val ref = columnLetter(column) + row
        val s = if (style != 0) " s=\"$style\"" else ""
        return "<c r=\"$ref\" t=\"inlineStr\"$s><is><t xml:space=\"preserve\">${xmlEscape(value)}</t></is></c>"
    }

    private fun xlsxEmptyCell(column: Int, row: Int, style: Int = 0): String {
        val ref = columnLetter(column) + row
        val s = if (style != 0) " s=\"$style\"" else ""
        return "<c r=\"$ref\"$s/>"
    }

    private fun xlsxNumCell(column: Int, row: Int, value: Double, style: Int = 0): String {
        val ref = columnLetter(column) + row
        val s = if (style != 0) " s=\"$style\"" else ""
        val normalized = BigDecimal.valueOf(value)
            .setScale(2, RoundingMode.HALF_UP)
            .toPlainString()
        return "<c r=\"$ref\"$s><v>$normalized</v></c>"
    }

    private fun columnLetter(column: Int): String {
        var n = column
        val sb = StringBuilder()
        while (n > 0) {
            val rem = (n - 1) % 26
            sb.insert(0, ('A' + rem))
            n = (n - 1) / 26
        }
        return sb.toString()
    }

    private fun columnWidths(cols: List<SlipExportColumn>, slips: List<SalarySlipData>): List<Double> {
        return cols.map { col ->
            val maxLen = maxOf(
                col.label.length,
                slips.maxOfOrNull { col.display(it).length } ?: 4,
                4
            )
            (maxLen * 1.9 + 4.0).coerceIn(10.0, 26.0)
        }
    }

    // ---------------- DOCX ----------------

    fun buildDocx(slips: List<SalarySlipData>): ByteArray {
        val cols = exportColumns(slips)
        val weights = cols.map { col ->
            val maxLen = maxOf(col.label.length, slips.maxOfOrNull { col.display(it).length } ?: 4, 4)
            maxLen * 2f + 8f
        }
        val totalWeight = weights.sum().coerceAtLeast(1f)
        val totalWidth = 15398
        val widths = weights.map { ((it / totalWeight) * totalWidth).toInt().coerceAtLeast(520) }
        val body = StringBuilder()

        val company = slips.firstOrNull()?.company.orEmpty()
        if (company.isNotBlank()) {
            body.append(centeredDocxParagraph(company, bold = true, color = "1F4E79", sizeHalfPt = 32))
        }
        body.append(centeredDocxParagraph("工资明细单（${periodLabel(slips)}）", bold = true, color = "1F4E79", sizeHalfPt = 26))
        slips.firstOrNull()?.let { first ->
            body.append(
                centeredDocxParagraph(
                    "姓名：${first.name.ifBlank { "-" }}    岗位：${first.jobTitle.ifBlank { "-" }}",
                    sizeHalfPt = 19
                )
            )
        }
        body.append(docxSpacer())

        body.append("<w:tbl>")
        body.append(docxTableProps())
        body.append("<w:tblGrid>")
        widths.forEach { body.append("<w:gridCol w:w=\"$it\"/>") }
        body.append("</w:tblGrid>")

        // 分组行
        body.append("<w:tr><w:trPr><w:tblHeader/></w:trPr>")
        var start = 0
        while (start < cols.size) {
            var end = start
            while (end + 1 < cols.size && cols[end + 1].group == cols[start].group) end++
            val groupWidth = widths.subList(start, end + 1).sum()
            body.append(docxCell(
                text = cols[start].group,
                width = groupWidth,
                bold = true,
                color = "1F4E79",
                fill = "D9E2F3",
                align = "center",
                gridSpan = end - start + 1,
                fontSize = 18
            ))
            start = end + 1
        }
        body.append("</w:tr>")

        // 表头行
        body.append("<w:tr><w:trPr><w:tblHeader/></w:trPr>")
        cols.forEachIndexed { index, col ->
            body.append(docxCell(
                text = col.label,
                width = widths[index],
                bold = true,
                color = "FFFFFF",
                fill = "2F5597",
                align = "center",
                fontSize = 17
            ))
        }
        body.append("</w:tr>")

        // 数据行
        slips.forEach { slip ->
            body.append("<w:tr>")
            cols.forEachIndexed { index, col ->
                body.append(docxCell(
                    text = col.display(slip),
                    width = widths[index],
                    bold = col.total,
                    color = if (col.total) "1F4E79" else "262626",
                    fill = if (col.total) "D9E2F3" else null,
                    align = if (col.numeric) "right" else "center",
                    fontSize = 17
                ))
            }
            body.append("</w:tr>")
        }
        body.append("</w:tbl>")
        body.append(docxSpacer())
        body.append(leftDocxParagraph("员工签名：________________        日期：________________", sizeHalfPt = 19))

        val documentXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>$body<w:sectPr><w:pgSz w:w="16838" w:h="11906" w:orient="landscape"/><w:pgMar w:top="720" w:right="720" w:bottom="720" w:left="720" w:header="720" w:footer="720" w:gutter="0"/></w:sectPr></w:body></w:document>"""

        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
</Types>"""

        val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""

        return zipOf(
            "[Content_Types].xml" to contentTypes,
            "_rels/.rels" to rootRels,
            "word/document.xml" to documentXml
        )
    }

    private fun docxTableProps(): String =
        "<w:tblPr><w:tblW w:w=\"0\" w:type=\"auto\"/><w:tblLayout w:type=\"fixed\"/>" +
                "<w:tblBorders>" +
                "<w:top w:val=\"single\" w:sz=\"4\" w:color=\"8EA9DB\"/>" +
                "<w:left w:val=\"single\" w:sz=\"4\" w:color=\"8EA9DB\"/>" +
                "<w:bottom w:val=\"single\" w:sz=\"4\" w:color=\"8EA9DB\"/>" +
                "<w:right w:val=\"single\" w:sz=\"4\" w:color=\"8EA9DB\"/>" +
                "<w:insideH w:val=\"single\" w:sz=\"4\" w:color=\"8EA9DB\"/>" +
                "<w:insideV w:val=\"single\" w:sz=\"4\" w:color=\"8EA9DB\"/>" +
                "</w:tblBorders></w:tblPr>"

    private fun docxCell(
        text: String,
        width: Int,
        bold: Boolean = false,
        color: String = "262626",
        fill: String? = null,
        align: String = "left",
        gridSpan: Int = 1,
        fontSize: Int = 18
    ): String {
        val sb = StringBuilder("<w:tc><w:tcPr>")
        sb.append("<w:tcW w:w=\"$width\" w:type=\"dxa\"/>")
        if (gridSpan > 1) sb.append("<w:gridSpan w:val=\"$gridSpan\"/>")
        if (fill != null) sb.append("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"$fill\"/>")
        sb.append("<w:vAlign w:val=\"center\"/></w:tcPr>")
        sb.append("<w:p><w:pPr><w:jc w:val=\"$align\"/></w:pPr><w:r><w:rPr>")
        if (bold) sb.append("<w:b/>")
        sb.append("<w:color w:val=\"$color\"/><w:sz w:val=\"$fontSize\"/></w:rPr>")
        sb.append("<w:t xml:space=\"preserve\">${xmlEscape(text)}</w:t></w:r></w:p></w:tc>")
        return sb.toString()
    }

    private fun centeredDocxParagraph(
        text: String,
        bold: Boolean = false,
        color: String = "262626",
        sizeHalfPt: Int = 20
    ): String {
        val runProps = (if (bold) "<w:b/>" else "") +
                "<w:color w:val=\"$color\"/><w:sz w:val=\"$sizeHalfPt\"/>"
        return "<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr>$runProps</w:rPr>" +
                "<w:t xml:space=\"preserve\">${xmlEscape(text)}</w:t></w:r></w:p>"
    }

    private fun leftDocxParagraph(text: String, sizeHalfPt: Int = 20): String {
        return "<w:p><w:pPr><w:jc w:val=\"left\"/></w:pPr><w:r><w:rPr>" +
                "<w:sz w:val=\"$sizeHalfPt\"/></w:rPr>" +
                "<w:t xml:space=\"preserve\">${xmlEscape(text)}</w:t></w:r></w:p>"
    }

    private fun docxSpacer(): String = "<w:p><w:r><w:t xml:space=\"preserve\"> </w:t></w:r></w:p>"

    // ---------------- PDF ----------------

    fun buildPdf(slips: List<SalarySlipData>): ByteArray {
        val document = PdfDocument()
        val pageWidth = 842
        val pageHeight = 595
        val margin = 22f
        val tableWidth = pageWidth - margin * 2
        val cols = exportColumns(slips)

        val titlePaint = Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.rgb(31, 78, 121)
            textSize = 16f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val infoPaint = Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.rgb(80, 80, 80)
            textSize = 9.5f
            textAlign = Paint.Align.CENTER
        }
        val borderPaint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.STROKE
            strokeWidth = 0.7f
            color = android.graphics.Color.rgb(142, 169, 219)
        }
        val headerFill = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.FILL
            color = android.graphics.Color.rgb(47, 85, 151)
        }
        val groupFill = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.FILL
            color = android.graphics.Color.rgb(217, 226, 243)
        }
        val totalFill = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.FILL
            color = android.graphics.Color.rgb(217, 226, 243)
        }
        val valueFill = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.FILL
            color = android.graphics.Color.WHITE
        }

        val page = document.startPage(
            PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create()
        )
        val canvas = page.canvas
        var y = margin + 16f

        val company = slips.firstOrNull()?.company.orEmpty()
        if (company.isNotBlank()) {
            canvas.drawText(company, pageWidth / 2f, y, titlePaint)
            y += 18f
        }
        canvas.drawText("工资明细单", pageWidth / 2f, y, Paint(titlePaint).apply { textSize = 17f })
        y += 15f
        val first = slips.firstOrNull()
        val infoText = buildString {
            if (first != null) {
                append("姓名：${first.name.ifBlank { "-" }}        ")
                append("岗位：${first.jobTitle.ifBlank { "-" }}        ")
            }
            append("期间：${periodLabel(slips)}")
        }
        canvas.drawText(infoText, pageWidth / 2f, y, infoPaint)
        y += 14f

        val weights = cols.map { col ->
            val maxLen = maxOf(col.label.length, slips.maxOfOrNull { col.display(it).length } ?: 4, 4)
            maxLen * 2.0f + 6f
        }
        val sum = weights.sum().coerceAtLeast(1f)
        val widths = weights.map { ((it / sum) * tableWidth).coerceAtLeast(24f) }.toMutableList()
        val diff = tableWidth - widths.sum()
        if (widths.isNotEmpty()) {
            widths[widths.lastIndex] = (widths.lastIndex.let { widths[it] } + diff).coerceAtLeast(24f)
        }
        val fontSize = when {
            cols.size > 20 -> 6.2f
            cols.size > 15 -> 7.0f
            cols.size > 11 -> 7.8f
            else -> 8.8f
        }

        fun drawTextInCell(
            text: String,
            x: Float,
            top: Float,
            width: Float,
            height: Float,
            paint: Paint,
            align: String
        ) {
            val p = Paint(paint)
            p.textAlign = when (align) {
                "right" -> Paint.Align.RIGHT
                "center" -> Paint.Align.CENTER
                else -> Paint.Align.LEFT
            }
            val pad = 3f
            val tx = when (align) {
                "right" -> x + width - pad
                "center" -> x + width / 2f
                else -> x + pad
            }
            canvas.drawText(
                fitText(p, text, width - pad * 2),
                tx,
                top + height / 2f + fontSize * 0.36f,
                p
            )
        }

        val groupH = 18f
        val headerH = 26f
        val rowH = if (slips.size > 8) 21f else 24f
        val left = margin
        val right = margin + tableWidth

        // 分组行
        var groupX = left
        var gStart = 0
        while (gStart < cols.size) {
            var gEnd = gStart
            while (gEnd + 1 < cols.size && cols[gEnd + 1].group == cols[gStart].group) gEnd++
            val gWidth = widths.subList(gStart, gEnd + 1).sum()
            canvas.drawRect(groupX, y, groupX + gWidth, y + groupH, groupFill)
            canvas.drawRect(groupX, y, groupX + gWidth, y + groupH, borderPaint)
            val gp = Paint().apply {
                isAntiAlias = true
                color = android.graphics.Color.rgb(31, 78, 121)
                textSize = 9f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(cols[gStart].group, groupX + gWidth / 2f, y + groupH - 5f, gp)
            groupX += gWidth
            gStart = gEnd + 1
        }
        y += groupH

        // 表头行
        val headerPaint = Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.WHITE
            textSize = fontSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawRect(left, y, right, y + headerH, headerFill)
        var x = left
        cols.forEachIndexed { i, col ->
            drawTextInCell(col.label, x, y, widths[i], headerH, headerPaint, "center")
            x += widths[i]
            if (i < cols.size - 1) canvas.drawLine(x, y, x, y + headerH, borderPaint)
        }
        canvas.drawRect(left, y, right, y + headerH, borderPaint)
        y += headerH

        // 数据行
        val valuePaint = Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.rgb(40, 40, 40)
            textSize = fontSize
        }
        val totalPaint = Paint(valuePaint).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            color = android.graphics.Color.rgb(31, 78, 121)
        }
        slips.forEach { slip ->
            x = left
            cols.forEachIndexed { i, col ->
                canvas.drawRect(x, y, x + widths[i], y + rowH, if (col.total) totalFill else valueFill)
                val paint = if (col.total) totalPaint else valuePaint
                val text = col.display(slip)
                val align = if (col.numeric) "right" else "center"
                drawTextInCell(text, x, y, widths[i], rowH, paint, align)
                x += widths[i]
            }
            canvas.drawRect(left, y, right, y + rowH, borderPaint)
            x = left
            for (i in 0 until widths.size - 1) {
                x += widths[i]
                canvas.drawLine(x, y, x, y + rowH, borderPaint)
            }
            y += rowH
        }

        y += 20f
        val footerPaint = Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.rgb(70, 70, 70)
            textSize = 9.5f
        }
        canvas.drawText("员工签名：________________", left, y, footerPaint)
        canvas.drawText("日期：________________", left + 280f, y, footerPaint)

        document.finishPage(page)
        val output = ByteArrayOutputStream()
        document.writeTo(output)
        document.close()
        return output.toByteArray()
    }

    private fun fitText(paint: Paint, text: String, maxWidth: Float): String {
        if (text.isEmpty() || paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxWidth) {
            end--
        }
        return text.substring(0, end) + "…"
    }

    private fun sumJsonValues(json: String): Double {
        if (json.isBlank()) return 0.0
        return try {
            val obj = JSONObject(json)
            var sum = 0.0
            val keys = obj.keys()
            while (keys.hasNext()) {
                sum += obj.optDouble(keys.next(), 0.0)
            }
            sum
        } catch (_: Exception) {
            0.0
        }
    }

    private fun nightAllowancePerHour(record: WorkRecordEntity): Double {
        if (record.salaryRuleSnapshot.isBlank()) return 0.0
        return try {
            JSONObject(record.salaryRuleSnapshot)
                .optDouble("nightAllowancePerHour", 0.0)
        } catch (_: Exception) {
            0.0
        }
    }

    private fun zipOf(vararg entries: Pair<String, String>): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }

    private fun csvCell(value: String): String {
        return if (value.contains(',') || value.contains('"') ||
            value.contains('\n') || value.contains('\r')
        ) {
            "\"" + value.replace("\"", "\"\"") + "\""
        } else {
            value
        }
    }

    private fun xmlEscape(value: String): String {
        return value
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }

    private fun money(value: Double): String {
        return if (value < 0) {
            "-" + String.format(Locale.CHINA, "%.2f", -value)
        } else {
            String.format(Locale.CHINA, "%.2f", value)
        }
    }
}