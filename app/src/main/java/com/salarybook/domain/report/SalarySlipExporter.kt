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
        val builder = StringBuilder()
        val header = listOf("月份", "姓名", "公司") + HEADERS +
                listOf("其他固定收入明细", "其他固定扣款明细")
        builder.append(header.joinToString(",") { csvCell(it) }).append("\n")
        slips.forEach { slip ->
            val row = mutableListOf<String>()
            row += "月份：${slip.monthLabel}"
            row += "姓名：${slip.name}"
            row += "公司：${slip.company}"
            row += recordValues(slip)
            row += slip.extraIncomeItems.joinToString("；") { "${it.first} ¥${money(it.second)}" }
            row += slip.extraDeductionItems.joinToString("；") { "${it.first} ¥${money(it.second)}" }
            builder.append(row.joinToString(",") { csvCell(it) }).append("\n")
            appendSlipDetailCsv(builder, slip)
        }
        val bytes = ByteArrayOutputStream()
        // UTF-8 BOM，便于 Excel 正确识别中文
        bytes.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
        bytes.write(builder.toString().toByteArray(Charsets.UTF_8))
        return bytes.toByteArray()
    }

    // ---------------- Excel (.xlsx) ----------------

    fun buildXlsx(slips: List<SalarySlipData>): ByteArray {
        val sheetXmls = slips.mapIndexed { index, slip ->
            buildXlsxSheet(index + 1, slip)
        }

        val sheets = slips.mapIndexed { index, slip ->
            "<sheet name=\"${xmlEscape(safeSheetName(slip.month))}\" sheetId=\"${index + 1}\" r:id=\"rId${index + 1}\"/>"
        }.joinToString("")

        val contentTypes = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
            append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
            append("""<Default Extension="xml" ContentType="application/xml"/>""")
            append("""<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""")
            sheets.forEachIndexed { index, _ ->
                append("""<Override PartName="/xl/worksheets/sheet${index + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""")
            }
            append("""<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""")
            append("</Types>")
        }

        val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

        val workbook = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
<sheets>$sheets</sheets>
</workbook>"""

        val workbookRels = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
            slips.indices.forEach { index ->
                append("""<Relationship Id="rId${index + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${index + 1}.xml"/>""")
            }
            append("""<Relationship Id="rId${slips.size + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""")
            append("</Relationships>")
        }

        val styles = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<fonts count="2"><font><sz val="11"/><name val="宋体"/></font><font><b/><sz val="11"/><name val="宋体"/></font></fonts>
<fills count="3"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill><fill><patternFill patternType="solid"><fgColor rgb="FFEDF2F7"/><bgColor indexed="64"/></patternFill></fill></fills>
<borders count="2"><border><left/><right/><top/><bottom/><diagonal/></border><border><left style="thin"><color rgb="FF999999"/></left><right style="thin"><color rgb="FF999999"/></right><top style="thin"><color rgb="FF999999"/></top><bottom style="thin"><color rgb="FF999999"/></bottom><diagonal/></border></borders>
<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
<cellXfs count="3"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/><xf numFmtId="0" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf><xf numFmtId="2" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1"/></cellXfs>
<cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>
</styleSheet>"""

        val entries = mutableListOf<Pair<String, String>>()
        entries += "[Content_Types].xml" to contentTypes
        entries += "_rels/.rels" to rootRels
        entries += "xl/workbook.xml" to workbook
        entries += "xl/_rels/workbook.xml.rels" to workbookRels
        entries += "xl/styles.xml" to styles
        sheetXmls.forEachIndexed { index, xml ->
            entries += "xl/worksheets/sheet${index + 1}.xml" to xml
        }
        return zipOf(*entries.toTypedArray())
    }

    private fun buildXlsxSheet(sheetNo: Int, slip: SalarySlipData): String {
        val sheet = StringBuilder()
        sheet.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sheet.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sheet.append("""<cols>""")
        sheet.append("""<col min="1" max="1" width="14" customWidth="1"/>""")
        sheet.append("""<col min="2" max="14" width="12" customWidth="1"/>""")
        sheet.append("""<col min="15" max="15" width="14" customWidth="1"/>""")
        sheet.append("""</cols><sheetData>""")

        var row = 1
        sheet.append(xlsxStringRow(row++, "工资明细单", style = 1))
        val info = buildString {
            append("月份：${slip.monthLabel}")
            if (slip.name.isNotBlank()) append("    姓名：${slip.name}")
            if (slip.company.isNotBlank()) append("    公司：${slip.company}")
        }
        sheet.append(xlsxStringRow(row++, info))
        row++ // 空行

        sheet.append("<row r=\"$row\">")
        HEADERS.forEachIndexed { index, header ->
            sheet.append(xlsxStrCell(index + 1, row, header, style = 1))
        }
        sheet.append("</row>")
        row++

        sheet.append("<row r=\"$row\">")
        sheet.append(xlsxStrCell(1, row, slip.jobTitle.ifBlank { "-" }, style = 2))
        val nums = listOf(
            slip.basicPay, slip.performancePay, slip.bonus, slip.allowance,
            slip.overtimePay, slip.otherIncome, slip.grossPay,
            slip.socialSecurity, slip.housingFund, slip.annuity,
            slip.otherDeduction, slip.totalDeduction, slip.netPay
        )
        nums.forEachIndexed { index, value ->
            sheet.append(xlsxNumCell(index + 2, row, value, style = 2))
        }
        sheet.append(xlsxStrCell(15, row, "", style = 2))
        sheet.append("</row>")
        row++

        row++ // 空行
        if (slip.extraIncomeItems.isNotEmpty()) {
            sheet.append(xlsxStringRow(row++, "个人档案自定义固定收入明细"))
            slip.extraIncomeItems.forEach { (name, amount) ->
                sheet.append("<row r=\"$row\">")
                sheet.append(xlsxStrCell(1, row, name, style = 2))
                sheet.append(xlsxNumCell(2, row, amount, style = 2))
                sheet.append("</row>")
                row++
            }
        }
        if (slip.extraDeductionItems.isNotEmpty()) {
            sheet.append(xlsxStringRow(row++, "个人档案自定义固定扣款明细"))
            slip.extraDeductionItems.forEach { (name, amount) ->
                sheet.append("<row r=\"$row\">")
                sheet.append(xlsxStrCell(1, row, name, style = 2))
                sheet.append(xlsxNumCell(2, row, amount, style = 2))
                sheet.append("</row>")
                row++
            }
        }
        if (slip.notes.isNotBlank()) {
            sheet.append(xlsxStringRow(row++, "备注：${slip.notes}"))
        }
        sheet.append(xlsxStringRow(row, "实发工资（小写）：¥${money(slip.netPay)}"))

        sheet.append("</sheetData></worksheet>")
        return sheet.toString()
    }

    private fun xlsxStringRow(row: Int, value: String, style: Int = 0): String {
        val s = if (style != 0) " s=\"$style\"" else ""
        return "<row r=\"$row\"><c r=\"A$row\" t=\"inlineStr\"$s><is><t xml:space=\"preserve\">${xmlEscape(value)}</t></is></c></row>"
    }

    private fun xlsxStrCell(column: Int, row: Int, value: String, style: Int = 0): String {
        val s = if (style != 0) " s=\"$style\"" else ""
        return "<c r=\"${columnLetter(column)}$row\" t=\"inlineStr\"$s><is><t xml:space=\"preserve\">${xmlEscape(value)}</t></is></c>"
    }

    private fun xlsxNumCell(column: Int, row: Int, value: Double, style: Int = 0): String {
        val s = if (style != 0) " s=\"$style\"" else ""
        return "<c r=\"${columnLetter(column)}$row\"$s><v>$value</v></c>"
    }

    private fun columnLetter(column: Int): String {
        var n = column
        val builder = StringBuilder()
        while (n > 0) {
            val remainder = (n - 1) % 26
            builder.insert(0, ('A'.code + remainder).toChar())
            n = (n - 1) / 26
        }
        return builder.toString()
    }

    private fun safeSheetName(raw: String): String {
        val cleaned = raw.replace(Regex("[:\\\\/?*\\[\\]]"), "-")
        return cleaned.take(31).ifBlank { "工资条" }
    }

    // ---------------- Word (.docx) ----------------

    fun buildDocx(slips: List<SalarySlipData>): ByteArray {
        val body = StringBuilder()

        slips.forEachIndexed { index, slip ->
            if (index > 0) {
                body.append(pageBreak())
            }

            body.append(paragraph("工资明细单", bold = true, sizeHalfPt = 36, center = true))
            val info = buildString {
                append("月份：${slip.monthLabel}")
                if (slip.name.isNotBlank()) append("        姓名：${slip.name}")
                if (slip.company.isNotBlank()) append("        公司：${slip.company}")
            }
            body.append(paragraph(info, sizeHalfPt = 20))

            body.append("<w:tbl>")
            body.append(
                """<w:tblPr><w:tblW w:w="0" w:type="auto"/><w:jc w:val="center"/><w:tblBorders>""" +
                        """<w:top w:val="single" w:sz="6" w:space="0" w:color="666666"/>""" +
                        """<w:left w:val="single" w:sz="6" w:space="0" w:color="666666"/>""" +
                        """<w:bottom w:val="single" w:sz="6" w:space="0" w:color="666666"/>""" +
                        """<w:right w:val="single" w:sz="6" w:space="0" w:color="666666"/>""" +
                        """<w:insideH w:val="single" w:sz="4" w:space="0" w:color="666666"/>""" +
                        """<w:insideV w:val="single" w:sz="4" w:space="0" w:color="666666"/>""" +
                        """</w:tblBorders></w:tblPr>"""
            )

            body.append("<w:tblGrid>")
            repeat(HEADERS.size) {
                body.append("<w:gridCol w:w=\"1026\"/>")
            }
            body.append("</w:tblGrid>")

            body.append(tableRow(HEADERS, bold = true, fontSize = 15))
            body.append(tableRow(recordValues(slip), bold = false, fontSize = 16))

            body.append("</w:tbl>")
            body.append(paragraph(" "))
            slip.extraIncomeItems.forEach { (name, amount) ->
                body.append(paragraph("固定收入明细 - $name：¥${money(amount)}", sizeHalfPt = 18))
            }
            slip.extraDeductionItems.forEach { (name, amount) ->
                body.append(paragraph("固定扣款明细 - $name：-¥${money(amount)}", sizeHalfPt = 18))
            }
            if (slip.notes.isNotBlank()) {
                body.append(paragraph("备注：${slip.notes}", sizeHalfPt = 18))
            }
            body.append(
                paragraph(
                    "实发工资（小写）：¥${money(slip.netPay)}        员工签名：________________",
                    bold = true,
                    sizeHalfPt = 20
                )
            )
        }

        val document = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
<w:body>$body<w:sectPr><w:pgSz w:w="16838" w:h="11906" w:orient="landscape"/><w:pgMar w:top="720" w:right="720" w:bottom="720" w:left="720" w:header="0" w:footer="0" w:gutter="0"/></w:sectPr></w:body>
</w:document>"""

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
            "word/document.xml" to document
        )
    }

    private fun pageBreak(): String {
        return """<w:p><w:r><w:br w:type="page"/></w:r></w:p>"""
    }

    private fun paragraph(
        text: String,
        bold: Boolean = false,
        sizeHalfPt: Int = 20,
        center: Boolean = false
    ): String {
        val rPr = buildString {
            append("<w:rPr>")
            if (bold) append("<w:b/>")
            append("<w:sz w:val=\"$sizeHalfPt\"/>")
            append("</w:rPr>")
        }
        val pPr = if (center) """<w:pPr><w:jc w:val="center"/></w:pPr>""" else ""
        return "<w:p>$pPr<w:r>$rPr<w:t xml:space=\"preserve\">${xmlEscape(text)}</w:t></w:r></w:p>"
    }

    private fun tableRow(
        cells: List<String>,
        bold: Boolean = false,
        fontSize: Int = 16
    ): String {
        val builder = StringBuilder("<w:tr>")
        cells.forEach { cell ->
            builder.append("<w:tc><w:tcPr><w:vAlign w:val=\"center\"/></w:tcPr><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr>")
            if (bold) builder.append("<w:b/>")
            builder.append("<w:sz w:val=\"$fontSize\"/></w:rPr>")
            builder.append("<w:t xml:space=\"preserve\">${xmlEscape(cell)}</w:t>")
            builder.append("</w:r></w:p></w:tc>")
        }
        builder.append("</w:tr>")
        return builder.toString()
    }

    // ---------------- PDF ----------------

    fun buildPdf(slips: List<SalarySlipData>): ByteArray {
        val pageWidth = 842
        val pageHeight = 595
        val margin = 24f
        val document = PdfDocument()

        val titlePaint = Paint().apply {
            isAntiAlias = true
            textSize = 20f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            color = android.graphics.Color.rgb(30, 30, 30)
            textAlign = Paint.Align.CENTER
        }
        val infoPaint = Paint().apply {
            isAntiAlias = true
            textSize = 10.5f
            color = android.graphics.Color.rgb(40, 52, 68)
        }
        val headerPaint = Paint().apply {
            isAntiAlias = true
            textSize = 9.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            color = android.graphics.Color.rgb(25, 59, 104)
            textAlign = Paint.Align.CENTER
        }
        val cellPaint = Paint().apply {
            isAntiAlias = true
            textSize = 9.5f
            color = android.graphics.Color.rgb(30, 30, 30)
            textAlign = Paint.Align.CENTER
        }
        val netPaint = Paint().apply {
            isAntiAlias = true
            textSize = 9.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            color = android.graphics.Color.rgb(180, 40, 40)
            textAlign = Paint.Align.CENTER
        }
        val borderPaint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
            color = android.graphics.Color.rgb(70, 70, 70)
        }
        val fillPaint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.FILL
            color = android.graphics.Color.rgb(237, 242, 247)
        }

        // 列宽合计 794，对应 A4 横向去掉左右边距
        val widths = listOf(48f, 56f, 56f, 50f, 50f, 54f, 50f, 60f, 50f, 50f, 46f, 54f, 60f, 64f, 46f)

        slips.forEachIndexed { index, slip ->
            val page = document.startPage(
                PdfDocument.PageInfo.Builder(pageWidth, pageHeight, index + 1).create()
            )
            val canvas = page.canvas

            var y = margin + 24f
            canvas.drawText("工资明细单", pageWidth / 2f, y, titlePaint)
            y += 24f

            val info = buildString {
                append("月份：${slip.monthLabel}")
                if (slip.name.isNotBlank()) append("        姓名：${slip.name}")
                if (slip.company.isNotBlank()) append("        公司：${slip.company}")
            }
            canvas.drawText(info, margin, y, infoPaint)
            y += 12f

            val headerHeight = 26f
            val dataHeight = 34f
            val tableLeft = margin
            val tableRight = pageWidth - margin
            val tableBottom = y + headerHeight + dataHeight

            // 表头底色
            canvas.drawRect(tableLeft, y, tableRight, y + headerHeight, fillPaint)

            var x = tableLeft
            HEADERS.forEachIndexed { col, header ->
                val cellCenter = x + widths[col] / 2f
                canvas.drawText(
                    fitText(headerPaint, header, widths[col] - 4f),
                    cellCenter,
                    y + headerHeight / 2f + 3.5f,
                    headerPaint
                )
                x += widths[col]
            }

            // 数据行
            val values = recordValues(slip)
            x = tableLeft
            val dataY = y + headerHeight
            values.forEachIndexed { col, value ->
                val paint = if (col == 13) netPaint else cellPaint
                val display = if (col == 13 && value.isNotBlank() && !value.startsWith("-")) "¥$value" else value
                canvas.drawText(
                    fitText(paint, display, widths[col] - 4f),
                    x + widths[col] / 2f,
                    dataY + dataHeight / 2f + 3.5f,
                    paint
                )
                x += widths[col]
            }

            // 表格边框
            canvas.drawRect(tableLeft, y, tableRight, y + headerHeight, borderPaint)
            canvas.drawRect(tableLeft, dataY, tableRight, tableBottom, borderPaint)
            x = tableLeft
            widths.forEach { width ->
                x += width
                if (x < tableRight - 0.5f) {
                    canvas.drawLine(x, y, x, y + headerHeight, borderPaint)
                    canvas.drawLine(x, dataY, x, tableBottom, borderPaint)
                }
            }

            y = tableBottom + 18f

            slip.extraIncomeItems.forEach { (extraName, extraAmount) ->
                canvas.drawText("固定收入明细 - $extraName：¥${money(extraAmount)}", margin, y, infoPaint)
                y += 13f
            }
            slip.extraDeductionItems.forEach { (extraName, extraAmount) ->
                canvas.drawText("固定扣款明细 - $extraName：-¥${money(extraAmount)}", margin, y, infoPaint)
                y += 13f
            }
            y += 4f

            if (slip.notes.isNotBlank()) {
                canvas.drawText("备注：${slip.notes}", margin, y, infoPaint)
                y += 16f
            }

            val netText = if (slip.netPay < 0) "-¥${money(-slip.netPay)}" else "¥${money(slip.netPay)}"
            canvas.drawText("实发工资（小写）：$netText", margin, y, infoPaint)
            canvas.drawText("员工签名：________________", pageWidth - margin - 170f, y, infoPaint)

            document.finishPage(page)
        }

        val output = ByteArrayOutputStream()
        document.writeTo(output)
        document.close()
        return output.toByteArray()
    }

    // ---------------- 通用工具 ----------------

    private fun appendSlipDetailCsv(builder: StringBuilder, slip: SalarySlipData) {
        slip.extraIncomeItems.forEach { (name, amount) ->
            builder.append(
                listOf("固定收入明细", name, money(amount)).joinToString(",") { csvCell(it) }
            ).append("\n")
        }
        slip.extraDeductionItems.forEach { (name, amount) ->
            builder.append(
                listOf("固定扣款明细", name, money(amount)).joinToString(",") { csvCell(it) }
            ).append("\n")
        }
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