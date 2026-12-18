package com.salarybook.domain.report

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.salarybook.data.local.PersonalProfileEntity
import com.salarybook.data.local.WorkRecordEntity
import com.salarybook.domain.salary.WorkSegmentJson
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class ReportRow(
    val workDate: String,
    val weekday: String,
    val normalMinutes: Int,
    val weekdayOvertimeMinutes: Int,
    val restDayOvertimeMinutes: Int,
    val holidayOvertimeMinutes: Int,
    val normalPay: Double,
    val overtimePay: Double,
    val pieceAndCommission: Double,
    val bonusAndAllowance: Double,
    val deduction: Double,
    val totalPay: Double,
    val notes: String
)

data class ReportTotals(
    val normalMinutes: Int,
    val weekdayOvertimeMinutes: Int,
    val restDayOvertimeMinutes: Int,
    val holidayOvertimeMinutes: Int,
    val normalPay: Double,
    val overtimePay: Double,
    val pieceAndCommission: Double,
    val bonusAndAllowance: Double,
    val deduction: Double,
    val totalPay: Double,
    // 个人档案固定项目（按期间覆盖的月份数累计）
    val fixedMonths: Int = 0,
    val fixedBonus: Double = 0.0,
    val fixedAllowance: Double = 0.0,
    val socialSecurity: Double = 0.0,
    val housingFund: Double = 0.0,
    val annuity: Double = 0.0,
    val otherFixedDeduction: Double = 0.0,
    val fixedIncomeTotal: Double = 0.0,
    val fixedDeductionTotal: Double = 0.0,
    val recordGrossPay: Double = 0.0,
    val grossPay: Double = 0.0,
    val netPay: Double = 0.0
)

data class ReportExportData(
    val profileName: String,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val rows: List<ReportRow>,
    val totals: ReportTotals,
    val personalName: String = "",
    val jobTitle: String = "",
    val company: String = ""
)

object ReportExporter {

    // ---------------- 数据准备 ----------------

    fun buildData(
        profileName: String,
        startDate: LocalDate,
        endDate: LocalDate,
        records: List<WorkRecordEntity>,
        personalProfile: PersonalProfileEntity? = null
    ): ReportExportData {
        val rows = buildRows(records)
        val baseTotals = buildTotals(rows)
        val months = if (personalProfile == null) 0 else recordMonthCount(records, startDate, endDate)

        val fixedBonus = (personalProfile?.fixedBonus ?: 0.0) * months
        val fixedAllowance = (personalProfile?.fixedAllowance ?: 0.0) * months
        val socialSecurity = (personalProfile?.socialSecurity ?: 0.0) * months
        val housingFund = (personalProfile?.housingFund ?: 0.0) * months
        val annuity = (personalProfile?.annuity ?: 0.0) * months
        val otherFixedDeduction = (personalProfile?.otherDeduction ?: 0.0) * months
        val fixedIncomeTotal = fixedBonus + fixedAllowance
        val fixedDeductionTotal = socialSecurity + housingFund + annuity + otherFixedDeduction
        val recordGrossPay = baseTotals.normalPay + baseTotals.overtimePay +
                baseTotals.pieceAndCommission + baseTotals.bonusAndAllowance
        val grossPay = recordGrossPay + fixedIncomeTotal
        val netPay = grossPay - baseTotals.deduction - fixedDeductionTotal

        val totals = baseTotals.copy(
            fixedMonths = months,
            fixedBonus = fixedBonus,
            fixedAllowance = fixedAllowance,
            socialSecurity = socialSecurity,
            housingFund = housingFund,
            annuity = annuity,
            otherFixedDeduction = otherFixedDeduction,
            fixedIncomeTotal = fixedIncomeTotal,
            fixedDeductionTotal = fixedDeductionTotal,
            recordGrossPay = recordGrossPay,
            grossPay = grossPay,
            netPay = netPay
        )
        return ReportExportData(
            profileName = profileName,
            startDate = startDate,
            endDate = endDate,
            rows = rows,
            totals = totals,
            personalName = personalProfile?.name.orEmpty(),
            jobTitle = personalProfile?.jobTitle.orEmpty(),
            company = personalProfile?.company.orEmpty()
        )
    }

    /**
     * 只统计期间内确实有工时记录的月份：没有工作记录的月份不计入个人档案固定项目。
     */
    private fun recordMonthCount(
        records: List<WorkRecordEntity>,
        startDate: LocalDate,
        endDate: LocalDate
    ): Int {
        if (endDate.isBefore(startDate)) return 0
        return records.mapNotNull { record ->
            val date = runCatching { LocalDate.parse(record.workDate) }.getOrNull()
                ?: return@mapNotNull null
            if (date.isBefore(startDate) || date.isAfter(endDate)) null
            else YearMonth.from(date)
        }.distinct().size
    }

    /** 个人档案固定项目汇总行，供各导出格式统一展示。 */
    fun fixedSummaryRows(data: ReportExportData): List<Pair<String, Double>> {
        val t = data.totals
        val suffix = if (t.fixedMonths > 0) "（${t.fixedMonths}个月）" else ""
        return listOf(
            "固定奖金$suffix" to t.fixedBonus,
            "固定补贴$suffix" to t.fixedAllowance,
            "社保$suffix" to t.socialSecurity,
            "公积金$suffix" to t.housingFund,
            "年金$suffix" to t.annuity,
            "其他固定扣款$suffix" to t.otherFixedDeduction,
            "固定收入小计" to t.fixedIncomeTotal,
            "固定扣款小计" to t.fixedDeductionTotal,
            "实发工资合计" to t.netPay
        )
    }

    fun buildRows(records: List<WorkRecordEntity>): List<ReportRow> {
        return records.sortedBy { it.workDate }.map { record ->
            val date = runCatching { LocalDate.parse(record.workDate) }.getOrNull()
            val weekday = date?.dayOfWeek
                ?.getDisplayName(TextStyle.SHORT, Locale.CHINA)
                ?: ""

            val segments = WorkSegmentJson.decode(record.workSegmentsJson)

            val (weekdayOt, restDayOt, holidayOt) = if (segments.isNotEmpty()) {
                Triple(
                    segments.filter {
                        it.isOvertime &&
                                it.actualOvertimeType() == "WEEKDAY"
                    }.sumOf { it.durationMinutes() },
                    segments.filter {
                        it.isOvertime &&
                                it.actualOvertimeType() == "REST_DAY"
                    }.sumOf { it.durationMinutes() },
                    segments.filter {
                        it.isOvertime &&
                                it.actualOvertimeType() == "HOLIDAY"
                    }.sumOf { it.durationMinutes() }
                )
            } else {
                when (record.overtimeType) {
                    "WEEKDAY" -> Triple(record.overtimeMinutes, 0, 0)
                    "REST_DAY" -> Triple(0, record.overtimeMinutes, 0)
                    "HOLIDAY" -> Triple(0, 0, record.overtimeMinutes)
                    else -> Triple(0, 0, 0)
                }
            }

            val nightPay = record.nightAllowance +
                    record.nightHours * nightAllowancePerHour(record)

            val bonusAndAllowance = record.bonus +
                    record.allowance +
                    nightPay +
                    sumJsonValues(record.customIncomeValues)

            val totalDeduction = record.deduction +
                    sumJsonValues(record.customDeductionValues)

            ReportRow(
                workDate = record.workDate,
                weekday = weekday,
                normalMinutes = record.normalMinutes,
                weekdayOvertimeMinutes = weekdayOt,
                restDayOvertimeMinutes = restDayOt,
                holidayOvertimeMinutes = holidayOt,
                normalPay = record.normalPay,
                overtimePay = record.overtimePay,
                pieceAndCommission = record.piecePay + record.commissionPay,
                bonusAndAllowance = bonusAndAllowance,
                deduction = totalDeduction,
                totalPay = record.totalPay,
                notes = record.notes
            )
        }
    }

    fun buildTotals(rows: List<ReportRow>): ReportTotals {
        return ReportTotals(
            normalMinutes = rows.sumOf { it.normalMinutes },
            weekdayOvertimeMinutes = rows.sumOf { it.weekdayOvertimeMinutes },
            restDayOvertimeMinutes = rows.sumOf { it.restDayOvertimeMinutes },
            holidayOvertimeMinutes = rows.sumOf { it.holidayOvertimeMinutes },
            normalPay = rows.sumOf { it.normalPay },
            overtimePay = rows.sumOf { it.overtimePay },
            pieceAndCommission = rows.sumOf { it.pieceAndCommission },
            bonusAndAllowance = rows.sumOf { it.bonusAndAllowance },
            deduction = rows.sumOf { it.deduction },
            totalPay = rows.sumOf { it.totalPay }
        )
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

    // ---------------- 摘要文本 ----------------

    fun buildSummary(data: ReportExportData): String {
        val totalMinutes = data.totals.normalMinutes +
                data.totals.weekdayOvertimeMinutes +
                data.totals.restDayOvertimeMinutes +
                data.totals.holidayOvertimeMinutes

        return buildString {
            appendLine("【工资报表】")
            appendLine("薪资模式：${data.profileName}")
            val party = partyInfo(data)
            if (party.isNotBlank()) appendLine(party)
            appendLine("统计期间：${data.startDate} 至 ${data.endDate}")
            appendLine("工作天数：${data.rows.size} 天")
            appendLine("总工时：${hours(totalMinutes)} 小时")
            appendLine("基本工资：¥${money(data.totals.normalPay)}")
            appendLine("加班费：¥${money(data.totals.overtimePay)}")
            appendLine("绩效及提成：¥${money(data.totals.pieceAndCommission)}")
            appendLine("奖金补贴：¥${money(data.totals.bonusAndAllowance)}")
            appendLine("工时扣款：-¥${money(data.totals.deduction)}")
            if (data.totals.fixedMonths > 0) {
                appendLine("—— 个人档案固定项目（${data.totals.fixedMonths}个月）——")
                appendLine("固定奖金：¥${money(data.totals.fixedBonus)}")
                appendLine("固定补贴：¥${money(data.totals.fixedAllowance)}")
                appendLine("社保：-¥${money(data.totals.socialSecurity)}")
                appendLine("公积金：-¥${money(data.totals.housingFund)}")
                appendLine("年金：-¥${money(data.totals.annuity)}")
                appendLine("其他固定扣款：-¥${money(data.totals.otherFixedDeduction)}")
            }
            appendLine("应发合计：¥${money(data.totals.grossPay)}")
            appendLine("扣款合计：-¥${money(data.totals.deduction + data.totals.fixedDeductionTotal)}")
            append("实发工资：¥${money(data.totals.netPay)}")
        }
    }

    // ---------------- CSV ----------------

    fun buildCsv(data: ReportExportData): ByteArray {
        val header = listOf(
            "日期", "星期",
            "正常工时(小时)", "平时加班(小时)", "休息日加班(小时)", "节假日加班(小时)",
            "基本工资", "加班费", "绩效及提成", "奖金补贴", "扣款",
            "实发工资", "备注"
        )

        val builder = StringBuilder()
        builder.append(header.joinToString(",") { csvCell(it) }).append("\n")

        data.rows.forEach { row ->
            val values = listOf(
                row.workDate,
                row.weekday,
                hours2(row.normalMinutes),
                hours2(row.weekdayOvertimeMinutes),
                hours2(row.restDayOvertimeMinutes),
                hours2(row.holidayOvertimeMinutes),
                money(row.normalPay),
                money(row.overtimePay),
                money(row.pieceAndCommission),
                money(row.bonusAndAllowance),
                money(row.deduction),
                money(row.totalPay),
                row.notes
            )
            builder.append(values.joinToString(",") { csvCell(it) }).append("\n")
        }

        val t = data.totals
        val totalRow = listOf(
            "合计", "",
            hours2(t.normalMinutes),
            hours2(t.weekdayOvertimeMinutes),
            hours2(t.restDayOvertimeMinutes),
            hours2(t.holidayOvertimeMinutes),
            money(t.normalPay),
            money(t.overtimePay),
            money(t.pieceAndCommission),
            money(t.bonusAndAllowance),
            money(t.deduction),
            money(t.totalPay),
            ""
        )
        builder.append(totalRow.joinToString(",") { csvCell(it) }).append("\n")

        fixedSummaryRows(data).forEach { (label, value) ->
            builder.append(
                listOf(label, money(value)).joinToString(",") { csvCell(it) }
            ).append("\n")
        }

        val bytes = ByteArrayOutputStream()
        // UTF-8 BOM，便于 Excel 正确识别中文
        bytes.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
        bytes.write(builder.toString().toByteArray(Charsets.UTF_8))
        return bytes.toByteArray()
    }

    // ---------------- Excel (.xlsx) ----------------

    fun buildXlsx(data: ReportExportData): ByteArray {
        val headers = listOf(
            "日期", "星期",
            "正常工时(小时)", "平时加班(小时)", "休息日加班(小时)", "节假日加班(小时)",
            "基本工资", "加班费", "绩效及提成", "奖金补贴", "扣款",
            "实发工资", "备注"
        )

        val sheet = StringBuilder()
        sheet.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sheet.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sheet.append("""<cols>""")
        sheet.append("""<col min="1" max="2" width="13" customWidth="1"/>""")
        sheet.append("""<col min="3" max="6" width="16" customWidth="1"/>""")
        sheet.append("""<col min="7" max="12" width="14" customWidth="1"/>""")
        sheet.append("""<col min="13" max="13" width="28" customWidth="1"/>""")
        sheet.append("""</cols><sheetData>""")

        var rowIndex = 1
        sheet.append(stringRow(rowIndex++, "SalaryBook 工资报表", style = 1))
        sheet.append(stringRow(rowIndex++, "薪资模式：${data.profileName}"))
        if (partyInfo(data).isNotBlank()) {
            sheet.append(stringRow(rowIndex++, partyInfo(data)))
        }
        sheet.append(
            stringRow(
                rowIndex++,
                "统计期间：${data.startDate} 至 ${data.endDate}"
            )
        )
        rowIndex++ // 空行
        sheet.append(headerRow(rowIndex++, headers))

        data.rows.forEach { row ->
            sheet.append("<row r=\"$rowIndex\">")
            sheet.append(strCell(1, rowIndex, row.workDate))
            sheet.append(strCell(2, rowIndex, row.weekday))
            sheet.append(numCell(3, rowIndex, row.normalMinutes / 60.0))
            sheet.append(numCell(4, rowIndex, row.weekdayOvertimeMinutes / 60.0))
            sheet.append(numCell(5, rowIndex, row.restDayOvertimeMinutes / 60.0))
            sheet.append(numCell(6, rowIndex, row.holidayOvertimeMinutes / 60.0))
            sheet.append(numCell(7, rowIndex, row.normalPay))
            sheet.append(numCell(8, rowIndex, row.overtimePay))
            sheet.append(numCell(9, rowIndex, row.pieceAndCommission))
            sheet.append(numCell(10, rowIndex, row.bonusAndAllowance))
            sheet.append(numCell(11, rowIndex, row.deduction))
            sheet.append(numCell(12, rowIndex, row.totalPay))
            sheet.append(strCell(13, rowIndex, row.notes))
            sheet.append("</row>")
            rowIndex++
        }

        val t = data.totals
        sheet.append("<row r=\"$rowIndex\">")
        sheet.append(strCell(1, rowIndex, "合计", style = 1))
        sheet.append(strCell(2, rowIndex, ""))
        sheet.append(numCell(3, rowIndex, t.normalMinutes / 60.0, style = 1))
        sheet.append(numCell(4, rowIndex, t.weekdayOvertimeMinutes / 60.0, style = 1))
        sheet.append(numCell(5, rowIndex, t.restDayOvertimeMinutes / 60.0, style = 1))
        sheet.append(numCell(6, rowIndex, t.holidayOvertimeMinutes / 60.0, style = 1))
        sheet.append(numCell(7, rowIndex, t.normalPay, style = 1))
        sheet.append(numCell(8, rowIndex, t.overtimePay, style = 1))
        sheet.append(numCell(9, rowIndex, t.pieceAndCommission, style = 1))
        sheet.append(numCell(10, rowIndex, t.bonusAndAllowance, style = 1))
        sheet.append(numCell(11, rowIndex, t.deduction, style = 1))
        sheet.append(numCell(12, rowIndex, t.totalPay, style = 1))
        sheet.append(strCell(13, rowIndex, "", style = 1))
        sheet.append("</row>")
        rowIndex++

        fixedSummaryRows(data).forEach { (label, value) ->
            sheet.append("<row r=\"$rowIndex\">")
            sheet.append(strCell(1, rowIndex, label, style = 1))
            sheet.append(numCell(2, rowIndex, value, style = 1))
            sheet.append(strCell(3, rowIndex, ""))
            sheet.append("</row>")
            rowIndex++
        }

        sheet.append("</sheetData></worksheet>")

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
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
<sheets><sheet name="工资报表" sheetId="1" r:id="rId1"/></sheets>
</workbook>"""

        val workbookRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""

        val styles = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<fonts count="2"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><name val="Calibri"/></font></fonts>
<fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills>
<borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>
<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
<cellXfs count="2"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/><xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/></cellXfs>
<cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>
</styleSheet>"""

        return zipOf(
            "[Content_Types].xml" to contentTypes,
            "_rels/.rels" to rootRels,
            "xl/workbook.xml" to workbook,
            "xl/_rels/workbook.xml.rels" to workbookRels,
            "xl/styles.xml" to styles,
            "xl/worksheets/sheet1.xml" to sheet.toString()
        )
    }

    private fun stringRow(row: Int, value: String, style: Int = 0): String {
        val s = if (style != 0) " s=\"$style\"" else ""
        return "<row r=\"$row\"><c r=\"A$row\" t=\"inlineStr\"$s><is><t xml:space=\"preserve\">${xmlEscape(value)}</t></is></c></row>"
    }

    private fun headerRow(row: Int, headers: List<String>): String {
        val builder = StringBuilder("<row r=\"$row\">")
        headers.forEachIndexed { index, value ->
            builder.append(strCell(index + 1, row, value, style = 1))
        }
        builder.append("</row>")
        return builder.toString()
    }

    private fun strCell(column: Int, row: Int, value: String, style: Int = 0): String {
        val s = if (style != 0) " s=\"$style\"" else ""
        return "<c r=\"${columnLetter(column)}$row\" t=\"inlineStr\"$s><is><t xml:space=\"preserve\">${xmlEscape(value)}</t></is></c>"
    }

    private fun numCell(column: Int, row: Int, value: Double, style: Int = 0): String {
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

    // ---------------- Word (.docx) ----------------

    fun buildDocx(data: ReportExportData): ByteArray {
        val headers = listOf(
            "日期", "星期", "正常工时", "加班工时",
            "基本工资", "加班费", "绩效及提成", "奖金补贴", "扣款", "实发工资", "备注"
        )

        val body = StringBuilder()

        body.append(paragraph("工资报表", bold = true, sizeHalfPt = 32))
        body.append(paragraph("薪资模式：${data.profileName}"))
        if (partyInfo(data).isNotBlank()) {
            body.append(paragraph(partyInfo(data)))
        }
        body.append(paragraph("统计期间：${data.startDate} 至 ${data.endDate}"))

        body.append("<w:tbl>")
        body.append(
            """<w:tblPr><w:tblW w:w="0" w:type="auto"/><w:tblBorders>""" +
                    """<w:top w:val="single" w:sz="4" w:space="0" w:color="999999"/>""" +
                    """<w:left w:val="single" w:sz="4" w:space="0" w:color="999999"/>""" +
                    """<w:bottom w:val="single" w:sz="4" w:space="0" w:color="999999"/>""" +
                    """<w:right w:val="single" w:sz="4" w:space="0" w:color="999999"/>""" +
                    """<w:insideH w:val="single" w:sz="4" w:space="0" w:color="999999"/>""" +
                    """<w:insideV w:val="single" w:sz="4" w:space="0" w:color="999999"/>""" +
                    """</w:tblBorders></w:tblPr>"""
        )

        body.append("<w:tblGrid>")
        repeat(11) {
            body.append("<w:gridCol w:w=\"1000\"/>")
        }
        body.append("</w:tblGrid>")

        body.append(tableRow(headers, bold = true, fontSize = 16))

        data.rows.forEach { row ->
            val overtimeMinutes = row.weekdayOvertimeMinutes +
                    row.restDayOvertimeMinutes +
                    row.holidayOvertimeMinutes
            body.append(
                tableRow(
                    listOf(
                        row.workDate,
                        row.weekday,
                        hours2(row.normalMinutes),
                        hours2(overtimeMinutes),
                        money(row.normalPay),
                        money(row.overtimePay),
                        money(row.pieceAndCommission),
                        money(row.bonusAndAllowance),
                        money(row.deduction),
                        money(row.totalPay),
                        row.notes
                    )
                )
            )
        }

        val t = data.totals
        val overtimeMinutes = t.weekdayOvertimeMinutes +
                t.restDayOvertimeMinutes +
                t.holidayOvertimeMinutes

        body.append(
            tableRow(
                listOf(
                    "合计", "",
                    hours2(t.normalMinutes),
                    hours2(overtimeMinutes),
                    money(t.normalPay),
                    money(t.overtimePay),
                    money(t.pieceAndCommission),
                    money(t.bonusAndAllowance),
                    money(t.deduction),
                    money(t.totalPay),
                    ""
                ),
                bold = true
            )
        )

        body.append("</w:tbl>")

        fixedSummaryRows(data).forEach { (label, value) ->
            body.append(paragraph("$label：${money(value)}"))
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

    private fun paragraph(text: String, bold: Boolean = false, sizeHalfPt: Int = 20): String {
        val rPr = buildString {
            append("<w:rPr>")
            if (bold) append("<w:b/>")
            append("<w:sz w:val=\"$sizeHalfPt\"/>")
            append("</w:rPr>")
        }
        return "<w:p><w:r>$rPr<w:t xml:space=\"preserve\">${xmlEscape(text)}</w:t></w:r></w:p>"
    }

    private fun tableRow(
        cells: List<String>,
        bold: Boolean = false,
        fontSize: Int = 16
    ): String {
        val builder = StringBuilder("<w:tr>")
        cells.forEach { cell ->
            builder.append("<w:tc><w:p><w:r><w:rPr>")
            if (bold) builder.append("<w:b/>")
            builder.append("<w:sz w:val=\"$fontSize\"/></w:rPr>")
            builder.append("<w:t xml:space=\"preserve\">${xmlEscape(cell)}</w:t>")
            builder.append("</w:r></w:p></w:tc>")
        }
        builder.append("</w:tr>")
        return builder.toString()
    }

    // ---------------- PDF ----------------

    fun buildPdf(data: ReportExportData): ByteArray {
        val pageWidth = 842
        val pageHeight = 595
        val margin = 24f
        val document = PdfDocument()

        val titlePaint = Paint().apply {
            isAntiAlias = true
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            color = android.graphics.Color.rgb(25, 59, 104)
        }
        val textPaint = Paint().apply {
            isAntiAlias = true
            textSize = 10f
            color = android.graphics.Color.rgb(40, 52, 68)
        }
        val smallPaint = Paint().apply {
            isAntiAlias = true
            textSize = 8.5f
            color = android.graphics.Color.rgb(40, 52, 68)
        }
        val boldSmallPaint = Paint().apply {
            isAntiAlias = true
            textSize = 8.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            color = android.graphics.Color.rgb(40, 52, 68)
        }
        val linePaint = Paint().apply {
            isAntiAlias = true
            strokeWidth = 0.5f
            color = android.graphics.Color.rgb(210, 216, 224)
        }

        val headers = listOf(
            "日期", "星期", "正常工时", "加班工时",
            "基本工资", "加班费", "绩效提成", "奖金补贴",
            "扣款", "实发工资", "备注"
        )
        val widths = listOf(62f, 34f, 48f, 48f, 56f, 56f, 56f, 56f, 54f, 60f, 200f)

        fun drawHeader(canvas: Canvas, y: Float) {
            var x = margin
            headers.forEachIndexed { index, header ->
                canvas.drawText(header, x, y, boldSmallPaint)
                x += widths[index]
            }
            canvas.drawLine(margin, y + 4f, pageWidth - margin, y + 4f, linePaint)
        }

        fun newPage(first: Boolean): Triple<PdfDocument.Page, Canvas, Float> {
            val page = document.startPage(
                PdfDocument.PageInfo.Builder(pageWidth, pageHeight, document.pages.size + 1).create()
            )
            val canvas = page.canvas
            var y = margin + 18f

            if (first) {
                canvas.drawText("工资报表", margin, y, titlePaint)
                y += 18f
                val party = partyInfo(data)
                if (party.isNotBlank()) {
                    canvas.drawText(party, margin, y, textPaint)
                    y += 14f
                }
                canvas.drawText(
                    "统计期间：${data.startDate} 至 ${data.endDate}",
                    margin, y, textPaint
                )
                y += 16f
            }

            drawHeader(canvas, y)
            return Triple(page, canvas, y + 16f)
        }

        var firstPageInfo = newPage(true)
        var currentPage = firstPageInfo.first
        var canvas = firstPageInfo.second
        var y = firstPageInfo.third

        val lineHeight = 14f
        val bottomLimit = pageHeight - 28f

        fun ensureSpace() {
            if (y + lineHeight > bottomLimit) {
                document.finishPage(currentPage)
                val nextPageInfo = newPage(false)
                currentPage = nextPageInfo.first
                canvas = nextPageInfo.second
                y = nextPageInfo.third
            }
        }

        data.rows.forEach { row ->
            ensureSpace()
            val overtimeMinutes = row.weekdayOvertimeMinutes +
                    row.restDayOvertimeMinutes +
                    row.holidayOvertimeMinutes
            val cells = listOf(
                row.workDate,
                row.weekday,
                hours2(row.normalMinutes),
                hours2(overtimeMinutes),
                money(row.normalPay),
                money(row.overtimePay),
                money(row.pieceAndCommission),
                money(row.bonusAndAllowance),
                money(row.deduction),
                money(row.totalPay),
                row.notes
            )
            var x = margin
            cells.forEachIndexed { index, cell ->
                canvas.drawText(
                    fitText(smallPaint, cell, widths[index] - 4f),
                    x,
                    y,
                    smallPaint
                )
                x += widths[index]
            }
            y += lineHeight
        }

        ensureSpace()
        canvas.drawLine(margin, y - 10f, pageWidth - margin, y - 10f, linePaint)

        val t = data.totals
        val overtimeMinutes = t.weekdayOvertimeMinutes +
                t.restDayOvertimeMinutes +
                t.holidayOvertimeMinutes
        val totalCells = listOf(
            "合计", "",
            hours2(t.normalMinutes),
            hours2(overtimeMinutes),
            money(t.normalPay),
            money(t.overtimePay),
            money(t.pieceAndCommission),
            money(t.bonusAndAllowance),
            money(t.deduction),
            money(t.totalPay),
            ""
        )
        var x = margin
        totalCells.forEachIndexed { index, cell ->
            canvas.drawText(
                fitText(boldSmallPaint, cell, widths[index] - 4f),
                x,
                y,
                boldSmallPaint
            )
            x += widths[index]
        }
        y += 16f

        fixedSummaryRows(data).forEach { (label, value) ->
            if (y + lineHeight > bottomLimit) {
                document.finishPage(currentPage)
                val nextPageInfo = newPage(false)
                currentPage = nextPageInfo.first
                canvas = nextPageInfo.second
                y = nextPageInfo.third
            }
            canvas.drawText("$label：${money(value)}", margin, y, textPaint)
            y += lineHeight
        }

        document.finishPage(currentPage)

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

    // ---------------- 通用工具 ----------------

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

    private fun partyInfo(data: ReportExportData): String {
        return listOf(
            data.company.takeIf { it.isNotBlank() }?.let { "公司：$it" },
            data.personalName.takeIf { it.isNotBlank() }?.let { "姓名：$it" },
            data.jobTitle.takeIf { it.isNotBlank() }?.let { "岗位：$it" }
        ).filterNotNull().joinToString("    ")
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

    private fun hours2(minutes: Int): String {
        return String.format(Locale.CHINA, "%.2f", minutes / 60.0)
    }

    private fun hours(minutes: Int): String {
        return String.format(Locale.CHINA, "%.1f", minutes / 60.0)
    }
}