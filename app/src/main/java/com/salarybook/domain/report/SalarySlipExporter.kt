package com.salarybook.domain.report

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.salarybook.data.local.PersonalFixedItemCodec
import com.salarybook.data.local.PersonalProfileEntity
import com.salarybook.data.local.WorkRecordEntity
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.time.YearMonth
import java.time.format.DateTimeFormatter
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

    // 工资条表头（与纸质工资明细单对应）
    val HEADERS: List<String> = listOf(
        "岗位", "基本工资", "绩效工资", "奖金", "补贴", "加班工资", "其他", "应发合计",
        "社保", "公积金", "年金", "其他扣款", "应扣合计", "实发工资", "签名"
    )

    // ---------------- 数据构建 ----------------

    fun buildMonthlySlips(
        profileName: String,
        personalProfile: PersonalProfileEntity?,
        months: List<YearMonth>,
        records: List<WorkRecordEntity>
    ): List<SalarySlipData> {
        return months.sorted().map { month ->
            val monthKey = month.toString() // yyyy-MM
            val monthRecords = records.filter { it.workDate.startsWith(monthKey) }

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

    private fun recordValues(slip: SalarySlipData): List<String> {
        return listOf(
            slip.jobTitle.ifBlank { "-" },
            money(slip.basicPay),
            money(slip.performancePay),
            money(slip.bonus),
            money(slip.allowance),
            money(slip.overtimePay),
            money(slip.otherIncome),
            money(slip.grossPay),
            money(slip.socialSecurity),
            money(slip.housingFund),
            money(slip.annuity),
            money(slip.otherDeduction),
            money(slip.totalDeduction),
            money(slip.netPay),
            ""
        )
    }

    // ---------------- CSV ----------------

fun buildCsv(slips: List<SalarySlipData>): ByteArray {
        val lines = ArrayList<String>()
        slips.forEachIndexed { slipIndex, slip ->
            if (slipIndex > 0) lines.add("")
            if (slip.company.isNotBlank()) lines.add(csvCell(slip.company))
            lines.add(csvCell("工资明细单（${slip.monthLabel}）"))
            lines.add(csvCell("姓名") + "," + csvCell(slip.name.ifBlank { "-" }))
            lines.add(csvCell("岗位") + "," + csvCell(slip.jobTitle.ifBlank { "-" }))
            lines.add("")
            lines.add(csvCell("应发项目") + "," + csvCell("金额（元）"))
            displayIncomeRows(slip).forEach { (label, amount) ->
                lines.add(csvCell(label) + "," + csvCell(money(amount)))
            }
            lines.add(csvCell("应发工资合计") + "," + csvCell(money(slip.grossPay)))
            lines.add("")
            lines.add(csvCell("应扣项目") + "," + csvCell("金额（元）"))
            displayDeductionRows(slip).forEach { (label, amount) ->
                lines.add(csvCell(label) + "," + csvCell(money(amount)))
            }
            lines.add(csvCell("应扣工资合计") + "," + csvCell(money(slip.totalDeduction)))
            lines.add("")
            lines.add(csvCell("实发工资") + "," + csvCell(money(slip.netPay)))
            if (slip.notes.isNotBlank()) lines.add(csvCell("备注") + "," + csvCell(slip.notes))
            lines.add(csvCell("员工签名") + ",")
        }
        val content = lines.joinToString("\r\n")
        return byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
                content.toByteArray(Charsets.UTF_8)
    }

    private fun displayIncomeRows(slip: SalarySlipData): List<Pair<String, Double>> {
        val rows = ArrayList<Pair<String, Double>>()
        rows.add("基本工资" to slip.basicPay)
        if (slip.performancePay != 0.0) rows.add("绩效工资" to slip.performancePay)
        if (slip.bonus != 0.0) rows.add("奖金" to slip.bonus)
        if (slip.allowance != 0.0) rows.add("补贴" to slip.allowance)
        if (slip.overtimePay != 0.0) rows.add("加班工资" to slip.overtimePay)
        if (slip.otherIncome != 0.0) rows.add("其他应发" to slip.otherIncome)
        slip.extraIncomeItems.forEach { (name, amount) ->
            if (amount != 0.0) rows.add("  其中：$name" to amount)
        }
        return rows
    }

    private fun displayDeductionRows(slip: SalarySlipData): List<Pair<String, Double>> {
        val rows = ArrayList<Pair<String, Double>>()
        if (slip.socialSecurity != 0.0) rows.add("社保" to slip.socialSecurity)
        if (slip.housingFund != 0.0) rows.add("公积金" to slip.housingFund)
        if (slip.annuity != 0.0) rows.add("年金" to slip.annuity)
        if (slip.otherDeduction != 0.0) rows.add("其他扣款" to slip.otherDeduction)
        slip.extraDeductionItems.forEach { (name, amount) ->
            if (amount != 0.0) rows.add("  其中：$name" to amount)
        }
        return rows
    }

    fun buildXlsx(slips: List<SalarySlipData>): ByteArray {
        val sheetNames = slips.mapIndexed { index, slip ->
            safeSheetName("工资条_${index + 1}_${slip.month}")
        }
        val contentTypes = StringBuilder()
        contentTypes.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        contentTypes.append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
        contentTypes.append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
        contentTypes.append("""<Default Extension="xml" ContentType="application/xml"/>""")
        contentTypes.append("""<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""")
        slips.indices.forEach { i ->
            contentTypes.append("""<Override PartName="/xl/worksheets/sheet${i + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""")
        }
        contentTypes.append("""<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""")
        contentTypes.append("</Types>")

        val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

        val workbook = StringBuilder()
        workbook.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        workbook.append("""<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>""")
        sheetNames.forEachIndexed { i, name ->
            workbook.append("""<sheet name="${xmlEscape(name)}" sheetId="${i + 1}" r:id="rId${i + 1}"/>""")
        }
        workbook.append("</sheets></workbook>")

        val workbookRels = StringBuilder()
        workbookRels.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        workbookRels.append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
        slips.indices.forEach { i ->
            workbookRels.append("""<Relationship Id="rId${i + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${i + 1}.xml"/>""")
        }
        workbookRels.append("""<Relationship Id="rId${slips.size + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""")
        workbookRels.append("</Relationships>")

        val styles = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<numFmts count="1"><numFmt numFmtId="164" formatCode="#,##0.00"/></numFmts>
<fonts count="3"><font><sz val="11"/><name val="宋体"/></font><font><b/><sz val="11"/><name val="宋体"/></font><font><b/><sz val="16"/><name val="宋体"/></font></fonts>
<fills count="3"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill><fill><patternFill patternType="solid"><fgColor rgb="FFEDF2F7"/><bgColor indexed="64"/></patternFill></fill></fills>
<borders count="2"><border><left/><right/><top/><bottom/><diagonal/></border><border><left style="thin"><color rgb="FF999999"/></left><right style="thin"><color rgb="FF999999"/></right><top style="thin"><color rgb="FF999999"/></top><bottom style="thin"><color rgb="FF999999"/></bottom><diagonal/></border></borders>
<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
<cellXfs count="9">
<xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
<xf numFmtId="0" fontId="2" fillId="0" borderId="0" xfId="0" applyFont="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
<xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/>
<xf numFmtId="0" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
<xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1"><alignment horizontal="left" vertical="center"/></xf>
<xf numFmtId="164" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
<xf numFmtId="0" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="left" vertical="center"/></xf>
<xf numFmtId="164" fontId="1" fillId="2" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
<xf numFmtId="0" fontId="1" fillId="0" borderId="1" xfId="0" applyFont="1" applyBorder="1" applyAlignment="1"><alignment horizontal="left" vertical="center"/></xf>
</cellXfs>
<cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>
</styleSheet>"""

        val entries = ArrayList<Pair<String, String>>()
        entries.add("[Content_Types].xml" to contentTypes.toString())
        entries.add("_rels/.rels" to rootRels)
        entries.add("xl/workbook.xml" to workbook.toString())
        entries.add("xl/_rels/workbook.xml.rels" to workbookRels.toString())
        entries.add("xl/styles.xml" to styles)
        slips.forEachIndexed { i, slip ->
            entries.add("xl/worksheets/sheet${i + 1}.xml" to buildXlsxSheet(i + 1, slip))
        }
        return zipOf(*entries.toTypedArray())
    }

    private fun buildXlsxSheet(sheetNo: Int, slip: SalarySlipData): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><cols>""")
        sb.append("""<col min="1" max="1" width="28" customWidth="1"/>""")
        sb.append("""<col min="2" max="2" width="18" customWidth="1"/>""")
        sb.append("""</cols><sheetData>""")
        var r = 1
        if (slip.company.isNotBlank()) {
            sb.append(xlsxStringRow(r++, slip.company, style = 1))
        }
        sb.append(xlsxStringRow(r++, "工资明细单（${slip.monthLabel}）", style = if (slip.company.isBlank()) 1 else 0))
        sb.append(xlsxStringRow(r++, "姓名：${slip.name.ifBlank { "-" }}    岗位：${slip.jobTitle.ifBlank { "-" }}"))
        r++

        fun row(label: String, amount: Double, labelStyle: Int, amountStyle: Int) {
            sb.append("<row r=\"$r\">")
            sb.append(xlsxStrCell(1, r, label, style = labelStyle))
            sb.append(xlsxNumCell(2, r, amount, style = amountStyle))
            sb.append("</row>")
            r++
        }

        sb.append("<row r=\"$r\">")
        sb.append(xlsxStrCell(1, r, "应发项目", style = 3))
        sb.append(xlsxStrCell(2, r, "金额（元）", style = 3))
        sb.append("</row>")
        r++
        displayIncomeRows(slip).forEach { (label, amount) -> row(label, amount, 4, 5) }
        row("应发工资合计", slip.grossPay, 6, 7)
        r++

        sb.append("<row r=\"$r\">")
        sb.append(xlsxStrCell(1, r, "应扣项目", style = 3))
        sb.append(xlsxStrCell(2, r, "金额（元）", style = 3))
        sb.append("</row>")
        r++
        displayDeductionRows(slip).forEach { (label, amount) -> row(label, amount, 4, 5) }
        row("应扣工资合计", slip.totalDeduction, 6, 7)

        r++
        row("实发工资", slip.netPay, 6, 7)
        if (slip.notes.isNotBlank()) {
            sb.append(xlsxStringRow(r++, "备注：${slip.notes}"))
        }
        sb.append(xlsxStringRow(r, "员工签名：____________"))
        sb.append("</sheetData></worksheet>")
        return sb.toString()
    }

    private fun xlsxStringRow(row: Int, value: String, style: Int = 0): String {
        val s = if (style != 0) " s=\"$style\"" else ""
        return "<row r=\"$row\"><c r=\"A$row\" t=\"inlineStr\"$s><is><t xml:space=\"preserve\">${xmlEscape(value)}</t></is></c></row>"
    }

    private fun xlsxStrCell(column: Int, row: Int, value: String, style: Int = 0): String {
        val ref = columnLetter(column) + row
        val s = if (style != 0) " s=\"$style\"" else ""
        return "<c r=\"$ref\" t=\"inlineStr\"$s><is><t xml:space=\"preserve\">${xmlEscape(value)}</t></is></c>"
    }

    private fun xlsxNumCell(column: Int, row: Int, value: Double, style: Int = 0): String {
        val ref = columnLetter(column) + row
        val s = if (style != 0) " s=\"$style\"" else ""
        return "<c r=\"$ref\"$s><v>$value</v></c>"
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

    private fun safeSheetName(raw: String): String {
        val cleaned = raw.replace(Regex("[\\\\/?*\\[\\]:]"), "_")
        return if (cleaned.length <= 31) cleaned else cleaned.substring(0, 31)
    }

    fun buildDocx(slips: List<SalarySlipData>): ByteArray {
        val body = StringBuilder()
        val tableWidths = listOf(10600, 4798)

        fun appendRow(label: String, amount: String, bold: Boolean = false, shaded: Boolean = false, right: Boolean = true) {
            body.append(
                docxTableRow(
                    listOf(label, amount),
                    tableWidths,
                    bold = bold,
                    fontSize = if (bold) 19 else 18,
                    alignRight = right,
                    shaded = shaded
                )
            )
        }

        slips.forEachIndexed { slipIndex, slip ->
            if (slipIndex > 0) body.append(pageBreak())

            if (slip.company.isNotBlank()) {
                body.append(centeredParagraph(slip.company, bold = true, sizeHalfPt = 30))
            }
            body.append(centeredParagraph("工资明细单（${slip.monthLabel}）", bold = true, sizeHalfPt = 26))
            body.append(centeredParagraph("姓名：${slip.name.ifBlank { "-" }}    岗位：${slip.jobTitle.ifBlank { "-" }}", sizeHalfPt = 19))
            body.append(paragraph(" "))

            body.append("<w:tbl>")
            body.append(slipTableProps)
            body.append("<w:tblGrid>")
            tableWidths.forEach { body.append("<w:gridCol w:w=\"$it\"/>") }
            body.append("</w:tblGrid>")
            appendRow("应发项目", "金额（元）", bold = true, shaded = true, right = false)
            displayIncomeRows(slip).forEach { (label, amount) -> appendRow(label, money(amount)) }
            appendRow("应发工资合计", money(slip.grossPay), bold = true, shaded = true)

            appendRow("应扣项目", "金额（元）", bold = true, shaded = true, right = false)
            displayDeductionRows(slip).forEach { (label, amount) -> appendRow(label, money(amount)) }
            appendRow("应扣工资合计", money(slip.totalDeduction), bold = true, shaded = true)

            appendRow("实发工资", money(slip.netPay), bold = true, shaded = true)
            body.append("</w:tbl>")

            if (slip.notes.isNotBlank()) {
                body.append(paragraph("备注：${slip.notes}", sizeHalfPt = 18))
            }
            body.append(paragraph("员工签名：________________        日期：________________"))
        }

        val documentXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>$body<w:sectPr><w:pgSz w:w="16838" w:h="11906" w:orient="landscape"/><w:pgMar w:top="1134" w:right="720" w:bottom="1134" w:left="720" w:header="720" w:footer="720" w:gutter="0"/></w:sectPr></w:body></w:document>"""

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

    private val slipTableProps =
        """<w:tblPr><w:tblW w:w="0" w:type="auto"/><w:tblLayout w:type="fixed"/><w:tblBorders>""" +
                """<w:top w:val="single" w:sz="4" w:color="999999"/>""" +
                """<w:left w:val="single" w:sz="4" w:color="999999"/>""" +
                """<w:bottom w:val="single" w:sz="4" w:color="999999"/>""" +
                """<w:right w:val="single" w:sz="4" w:color="999999"/>""" +
                """<w:insideH w:val="single" w:sz="4" w:color="999999"/>""" +
                """<w:insideV w:val="single" w:sz="4" w:color="999999"/>""" +
                """</w:tblBorders></w:tblPr>"""

    private fun centeredParagraph(text: String, bold: Boolean = false, sizeHalfPt: Int = 20): String {
        val runProps = if (bold) "<w:b/><w:sz w:val=\"$sizeHalfPt\"/>" else "<w:sz w:val=\"$sizeHalfPt\"/>"
        return "<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr>$runProps</w:rPr><w:t xml:space=\"preserve\">${xmlEscape(text)}</w:t></w:r></w:p>"
    }

    private fun pageBreak(): String {
        return "<w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>"
    }

    private fun paragraph(
        text: String,
        bold: Boolean = false,
        sizeHalfPt: Int = 20
    ): String {
        val runProps = if (bold) "<w:b/><w:sz w:val=\"$sizeHalfPt\"/>" else "<w:sz w:val=\"$sizeHalfPt\"/>"
        return "<w:p><w:pPr><w:jc w:val=\"left\"/></w:pPr><w:r><w:rPr>$runProps</w:rPr><w:t xml:space=\"preserve\">${xmlEscape(text)}</w:t></w:r></w:p>"
    }

    private fun docxTableRow(
        cells: List<String>,
        widths: List<Int>,
        bold: Boolean = false,
        fontSize: Int = 18,
        alignRight: Boolean = true,
        shaded: Boolean = false
    ): String {
        val builder = StringBuilder("<w:tr>")
        cells.forEachIndexed { index, cell ->
            builder.append("<w:tc><w:tcPr>")
            widths.getOrNull(index)?.let {
                builder.append("<w:tcW w:w=\"$it\" w:type=\"dxa\"/>")
            }
            if (shaded) {
                builder.append("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"EDF2F7\"/>")
            }
            builder.append("<w:vAlign w:val=\"center\"/></w:tcPr>")
            val align = if (index == 1 && alignRight) "right" else "left"
            builder.append("<w:p><w:pPr><w:jc w:val=\"$align\"/></w:pPr><w:r><w:rPr>")
            if (bold) builder.append("<w:b/>")
            builder.append("<w:sz w:val=\"$fontSize\"/></w:rPr>")
            builder.append("<w:t xml:space=\"preserve\">${xmlEscape(cell)}</w:t>")
            builder.append("</w:r></w:p></w:tc>")
        }
        builder.append("</w:tr>")
        return builder.toString()
    }

    fun buildPdf(slips: List<SalarySlipData>): ByteArray {
        val document = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val margin = 42f
        val tableWidth = pageWidth - margin * 2
        val labelWidth = 360f

        val titlePaint = Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.BLACK
            textSize = 16f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val subtitlePaint = Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.BLACK
            textSize = 13f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val infoPaint = Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.rgb(70, 70, 70)
            textSize = 10f
            textAlign = Paint.Align.CENTER
        }
        val cellPaint = Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.rgb(40, 40, 40)
            textSize = 10.5f
        }
        val boldPaint = Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.BLACK
            textSize = 10.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val borderPaint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.STROKE
            strokeWidth = 0.7f
            color = android.graphics.Color.rgb(150, 150, 150)
        }
        val headerFill = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.FILL
            color = android.graphics.Color.rgb(237, 242, 247)
        }
        val netFill = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.FILL
            color = android.graphics.Color.rgb(226, 236, 248)
        }

        var page = document.startPage(
            PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create()
        )
        var canvas = page.canvas
        var y = margin + 10f
        val rowH = 21f
        val bottomLimit = pageHeight - 36f
        val firstOnPage = true

        fun ensureSpace(needed: Float = rowH + 8f) {
            if (y + needed > bottomLimit) {
                document.finishPage(page)
                page = document.startPage(
                    PdfDocument.PageInfo.Builder(pageWidth, pageHeight, document.pages.size + 2).create()
                )
                canvas = page.canvas
                y = margin + 10f
            }
        }

        fun drawRow(
            label: String,
            value: String,
            bold: Boolean = false,
            shaded: Boolean = false,
            highlight: Boolean = false
        ) {
            ensureSpace()
            val right = margin + tableWidth
            if (shaded) {
                canvas.drawRect(margin, y, right, y + rowH, headerFill)
            } else if (highlight) {
                canvas.drawRect(margin, y, right, y + rowH, netFill)
            }
            val paint = if (bold || shaded) boldPaint else cellPaint
            val p = Paint(paint)
            p.textAlign = Paint.Align.LEFT
            canvas.drawText(fitText(p, label, labelWidth - 10f), margin + 6f, y + rowH - 6f, p)
            if (value.isNotBlank()) {
                val pr = Paint(paint)
                pr.textAlign = Paint.Align.RIGHT
                canvas.drawText(
                    fitText(pr, value, tableWidth - labelWidth - 10f),
                    right - 6f,
                    y + rowH - 6f,
                    pr
                )
            }
            canvas.drawRect(margin, y, right, y + rowH, borderPaint)
            canvas.drawLine(margin + labelWidth, y, margin + labelWidth, y + rowH, borderPaint)
            y += rowH
        }

        slips.forEachIndexed { slipIndex, slip ->
            if (slipIndex > 0) {
                ensureSpace(rowH * 12)
            }
            if (slip.company.isNotBlank()) {
                canvas.drawText(slip.company, pageWidth / 2f, y, titlePaint)
                y += 21f
            }
            canvas.drawText("工资明细单（${slip.monthLabel}）", pageWidth / 2f, y, subtitlePaint)
            y += 18f
            canvas.drawText(
                "姓名：${slip.name.ifBlank { "-" }}    岗位：${slip.jobTitle.ifBlank { "-" }}",
                pageWidth / 2f, y, infoPaint
            )
            y += 14f

            drawRow("应发项目", "金额（元）", shaded = true)
            displayIncomeRows(slip).forEach { (label, amount) ->
                drawRow(label, "¥${money(amount)}")
            }
            drawRow("应发工资合计", "¥${money(slip.grossPay)}", bold = true, highlight = true)

            y += 8f
            drawRow("应扣项目", "金额（元）", shaded = true)
            displayDeductionRows(slip).forEach { (label, amount) ->
                drawRow(label, "¥${money(amount)}")
            }
            drawRow("应扣工资合计", "¥${money(slip.totalDeduction)}", bold = true, highlight = true)

            y += 10f
            drawRow("实发工资", "¥${money(slip.netPay)}", bold = true, highlight = true)

            y += 16f
            if (slip.notes.isNotBlank()) {
                canvas.drawText("备注：${slip.notes}", margin, y, cellPaint)
                y += 15f
            }
            canvas.drawText("员工签名：________________", margin, y, cellPaint)
            canvas.drawText("日期：________________", margin + 280f, y, cellPaint)
            y += 24f
        }

        document.finishPage(page)
        val output = ByteArrayOutputStream()
        document.writeTo(output)
        document.close()
        return output.toByteArray()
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

    private fun fitText(paint: Paint, text: String, maxWidth: Float): String {
        if (text.isEmpty() || paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxWidth) {
            end--
        }
        return text.substring(0, end) + "…"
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
