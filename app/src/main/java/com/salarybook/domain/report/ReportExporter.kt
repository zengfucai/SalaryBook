package com.salarybook.domain.report

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.salarybook.data.local.PersonalFixedItemCodec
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
    val extraIncomeItems: List<Pair<String, Double>> = emptyList(),
    val extraDeductionItems: List<Pair<String, Double>> = emptyList(),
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
        val extraIncomeItems = if (personalProfile == null) emptyList() else {
            PersonalFixedItemCodec.decode(personalProfile.customIncomeJson)
                .map { it.name to it.amount * months }
        }
        val extraDeductionItems = if (personalProfile == null) emptyList() else {
            PersonalFixedItemCodec.decode(personalProfile.customDeductionJson)
                .map { it.name to it.amount * months }
        }
        val fixedIncomeTotal = fixedBonus + fixedAllowance + extraIncomeItems.sumOf { it.second }
        val fixedDeductionTotal = socialSecurity + housingFund + annuity + otherFixedDeduction +
                extraDeductionItems.sumOf { it.second }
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
            extraIncomeItems = extraIncomeItems,
            extraDeductionItems = extraDeductionItems,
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

    /** 企业工资报表用的收入项目明细（只列非零项目）。 */
    fun incomeBreakdown(data: ReportExportData): List<Pair<String, Double>> {
        val t = data.totals
        return buildList {
            add("基本工资" to t.normalPay)
            add("加班费" to t.overtimePay)
            add("绩效及提成" to t.pieceAndCommission)
            add("奖金补贴" to t.bonusAndAllowance)
            add("固定奖金" to t.fixedBonus)
            add("固定补贴" to t.fixedAllowance)
            t.extraIncomeItems.forEach { add(it.first to it.second) }
        }.filter { kotlin.math.abs(it.second) > 0.0001 }
    }

    /** 企业工资报表用的扣款项目明细（只列非零项目）。 */
    fun deductionBreakdown(data: ReportExportData): List<Pair<String, Double>> {
        val t = data.totals
        return buildList {
            add("扣款" to t.deduction)
            add("社保" to t.socialSecurity)
            add("公积金" to t.housingFund)
            add("年金" to t.annuity)
            add("其他固定扣款" to t.otherFixedDeduction)
            t.extraDeductionItems.forEach { add(it.first to it.second) }
        }.filter { kotlin.math.abs(it.second) > 0.0001 }
    }

    /** 个人档案固定项目汇总行，供各导出格式统一展示。 */
    fun fixedSummaryRows(data: ReportExportData): List<Pair<String, Double>> {
        val t = data.totals
        val suffix = if (t.fixedMonths > 0) "（${t.fixedMonths}个月）" else ""
        return buildList {
            add("固定奖金$suffix" to t.fixedBonus)
            add("固定补贴$suffix" to t.fixedAllowance)
            t.extraIncomeItems.forEach { add(it.first to it.second) }
            add("社保$suffix" to t.socialSecurity)
            add("公积金$suffix" to t.housingFund)
            add("年金$suffix" to t.annuity)
            add("其他固定扣款$suffix" to t.otherFixedDeduction)
            t.extraDeductionItems.forEach { add(it.first to it.second) }
            add("固定收入小计" to t.fixedIncomeTotal)
            add("固定扣款小计" to t.fixedDeductionTotal)
            add("实发工资合计" to t.netPay)
        }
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
            appendLine("扣款：-¥${money(data.totals.deduction)}")
            if (data.totals.fixedMonths > 0) {
                appendLine("—— 固定项目（${data.totals.fixedMonths}个月）——")
                appendLine("固定奖金：¥${money(data.totals.fixedBonus)}")
                appendLine("固定补贴：¥${money(data.totals.fixedAllowance)}")
                appendLine("社保：-¥${money(data.totals.socialSecurity)}")
                appendLine("公积金：-¥${money(data.totals.housingFund)}")
                appendLine("年金：-¥${money(data.totals.annuity)}")
                appendLine("其他固定扣款：-¥${money(data.totals.otherFixedDeduction)}")
                data.totals.extraIncomeItems.forEach {
                    appendLine("${it.first}：+¥${money(it.second)}")
                }
                data.totals.extraDeductionItems.forEach {
                    appendLine("${it.first}：-¥${money(it.second)}")
                }
            }
            appendLine("应发合计：¥${money(data.totals.grossPay)}")
            appendLine("扣款合计：-¥${money(data.totals.deduction + data.totals.fixedDeductionTotal)}")
            append("实发工资：¥${money(data.totals.netPay)}")
        }
    }

    // ---------------- CSV ----------------

fun buildCsv(data: ReportExportData): ByteArray {
        val lines = ArrayList<String>()
        lines.add(csvCell("职工工资报表"))
        if (data.company.isNotBlank()) lines.add(csvCell("单位") + "," + csvCell(data.company))
        lines.add(csvCell("姓名") + "," + csvCell(data.personalName.ifBlank { data.profileName }))
        if (data.jobTitle.isNotBlank()) lines.add(csvCell("岗位") + "," + csvCell(data.jobTitle))
        lines.add(csvCell("统计期间") + "," + csvCell("${data.startDate} 至 ${data.endDate}"))
        lines.add("")
        lines.add(csvCell("一、工资构成表"))
        lines.add(csvCell("项目") + "," + csvCell("金额（元）"))
        compositionLines(data).forEach { line ->
            lines.add(
                csvCell(line.label) + "," +
                        csvCell(if (line.amount != null) money(line.amount) else "")
            )
        }
        lines.add("")
        lines.add(csvCell("二、工时统计表"))
        lines.add(csvCell("项目") + "," + csvCell("数值"))
        workStatLines(data).forEach { (label, value) ->
            lines.add(csvCell(label) + "," + csvCell(value))
        }
        val content = lines.joinToString("\r\n")
        return byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
                content.toByteArray(Charsets.UTF_8)
    }

    fun buildXlsx(data: ReportExportData): ByteArray {
        // ---------- Sheet 1：工资构成 ----------
        val composition = StringBuilder()
        composition.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        composition.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><cols>""")
        composition.append("""<col min="1" max="1" width="28" customWidth="1"/>""")
        composition.append("""<col min="2" max="2" width="18" customWidth="1"/>""")
        composition.append("""</cols><sheetData>""")
        var r = 1
        composition.append(stringRow(r++, "职工工资报表", style = 1))
        if (data.company.isNotBlank()) composition.append(stringRow(r++, data.company))
        composition.append(
            stringRow(
                r++,
                "姓名：${data.personalName.ifBlank { data.profileName }}" +
                        (if (data.jobTitle.isNotBlank()) "    岗位：${data.jobTitle}" else "")
            )
        )
        composition.append(stringRow(r++, "统计期间：${data.startDate} 至 ${data.endDate}"))
        r++
        composition.append(stringRow(r++, "一、工资构成表", style = 2))
        composition.append("<row r=\"$r\">")
        composition.append(strCell(1, r, "项目", style = 3))
        composition.append(strCell(2, r, "金额（元）", style = 3))
        composition.append("</row>")
        r++
        compositionLines(data).forEach { line ->
            composition.append("<row r=\"$r\">")
            when {
                line.section -> {
                    composition.append(strCell(1, r, line.label, style = 2))
                    composition.append(strCell(2, r, "", style = 2))
                }
                line.bold -> {
                    composition.append(strCell(1, r, line.label, style = 6))
                    composition.append(numCell(2, r, line.amount ?: 0.0, style = 7))
                }
                else -> {
                    composition.append(strCell(1, r, line.label, style = 4))
                    composition.append(numCell(2, r, line.amount ?: 0.0, style = 5))
                }
            }
            composition.append("</row>")
            r++
        }
        composition.append("</sheetData></worksheet>")

        // ---------- Sheet 2：工时统计 ----------
        val stats = StringBuilder()
        stats.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        stats.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><cols>""")
        stats.append("""<col min="1" max="1" width="24" customWidth="1"/>""")
        stats.append("""<col min="2" max="2" width="20" customWidth="1"/>""")
        stats.append("""</cols><sheetData>""")
        var sr = 1
        stats.append(stringRow(sr++, "二、工时统计表", style = 2))
        stats.append("<row r=\"$sr\">")
        stats.append(strCell(1, sr, "项目", style = 3))
        stats.append(strCell(2, sr, "数值", style = 3))
        stats.append("</row>")
        sr++
        workStatLines(data).forEach { (label, value) ->
            stats.append("<row r=\"$sr\">")
            stats.append(strCell(1, sr, label, style = 4))
            stats.append(strCell(2, sr, value, style = 8))
            stats.append("</row>")
            sr++
        }
        stats.append("</sheetData></worksheet>")

        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
<Override PartName="/xl/worksheets/sheet2.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
</Types>"""

        val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

        val workbook = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
<sheets><sheet name="工资构成" sheetId="1" r:id="rId1"/><sheet name="工时统计" sheetId="2" r:id="rId2"/></sheets>
</workbook>"""

        val workbookRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/>
<Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""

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
<xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
</cellXfs>
<cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>
</styleSheet>"""

        return zipOf(
            "[Content_Types].xml" to contentTypes,
            "_rels/.rels" to rootRels,
            "xl/workbook.xml" to workbook,
            "xl/_rels/workbook.xml.rels" to workbookRels,
            "xl/styles.xml" to styles,
            "xl/worksheets/sheet1.xml" to composition.toString(),
            "xl/worksheets/sheet2.xml" to stats.toString()
        )
    }

    private fun stringRow(row: Int, value: String, style: Int = 0): String {
        val s = if (style != 0) " s=\"$style\"" else ""
        return "<row r=\"$row\"><c r=\"A$row\" t=\"inlineStr\"$s><is><t xml:space=\"preserve\">${xmlEscape(value)}</t></is></c></row>"
    }

    private fun strCell(column: Int, row: Int, value: String, style: Int = 0): String {
        val ref = columnLetter(column) + row
        val s = if (style != 0) " s=\"$style\"" else ""
        return "<c r=\"$ref\" t=\"inlineStr\"$s><is><t xml:space=\"preserve\">${xmlEscape(value)}</t></is></c>"
    }

    private fun numCell(column: Int, row: Int, value: Double, style: Int = 0): String {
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

    fun buildDocx(data: ReportExportData): ByteArray {
        val body = StringBuilder()
        body.append(
            paragraph(
                data.company.ifBlank { "职工工资报表" },
                bold = true,
                sizeHalfPt = 32
            ).replace("<w:jc w:val=\"left\"/>", "<w:jc w:val=\"center\"/>")
        )
        if (data.company.isNotBlank()) {
            body.append(
                paragraph("职工工资报表", bold = true, sizeHalfPt = 28)
                    .replace("<w:jc w:val=\"left\"/>", "<w:jc w:val=\"center\"/>")
            )
        }
        body.append(paragraph(partyInfo(data)))
        body.append(paragraph("统计期间：${data.startDate} 至 ${data.endDate}"))
        body.append(paragraph(" "))

        body.append(paragraph("一、工资构成表", bold = true, sizeHalfPt = 24))
        val tableWidths = listOf(10600, 4798)
        body.append("<w:tbl>")
        body.append(tableProps)
        body.append("<w:tblGrid>")
        tableWidths.forEach { body.append("<w:gridCol w:w=\"$it\"/>") }
        body.append("</w:tblGrid>")
        body.append(
            tableRowSized(
                listOf("项目", "金额（元）"),
                tableWidths,
                bold = true,
                fontSize = 18,
                aligns = listOf("left", "right"),
                shaded = true
            )
        )
        compositionLines(data).forEach { line ->
            if (line.section) {
                body.append(
                    tableRowSized(
                        listOf(line.label, ""),
                        tableWidths,
                        bold = true,
                        fontSize = 17,
                        aligns = listOf("left", "right"),
                        shaded = true
                    )
                )
            } else {
                body.append(
                    tableRowSized(
                        listOf(line.label, money(line.amount ?: 0.0)),
                        tableWidths,
                        bold = line.bold,
                        fontSize = if (line.bold) 18 else 17,
                        aligns = listOf("left", "right"),
                        shaded = line.bold
                    )
                )
            }
        }
        body.append("</w:tbl>")
        body.append(paragraph(" "))

        body.append(paragraph("二、工时统计表", bold = true, sizeHalfPt = 24))
        val statWidths = listOf(10600, 4798)
        body.append("<w:tbl>")
        body.append(tableProps)
        body.append("<w:tblGrid>")
        statWidths.forEach { body.append("<w:gridCol w:w=\"$it\"/>") }
        body.append("</w:tblGrid>")
        body.append(
            tableRowSized(
                listOf("项目", "数值"),
                statWidths,
                bold = true,
                fontSize = 18,
                aligns = listOf("left", "right"),
                shaded = true
            )
        )
        workStatLines(data).forEach { (label, value) ->
            body.append(
                tableRowSized(
                    listOf(label, value),
                    statWidths,
                    fontSize = 17,
                    aligns = listOf("left", "right")
                )
            )
        }
        body.append("</w:tbl>")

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

    private fun paragraph(text: String, bold: Boolean = false, sizeHalfPt: Int = 20): String {
        val runProps = if (bold) "<w:b/><w:sz w:val=\"$sizeHalfPt\"/>" else "<w:sz w:val=\"$sizeHalfPt\"/>"
        return "<w:p><w:pPr><w:jc w:val=\"left\"/></w:pPr><w:r><w:rPr>$runProps</w:rPr><w:t xml:space=\"preserve\">${xmlEscape(text)}</w:t></w:r></w:p>"
    }

    private val tableProps =
        """<w:tblPr><w:tblW w:w="0" w:type="auto"/><w:tblLayout w:type="fixed"/><w:tblBorders>""" +
                """<w:top w:val="single" w:sz="4" w:color="999999"/>""" +
                """<w:left w:val="single" w:sz="4" w:color="999999"/>""" +
                """<w:bottom w:val="single" w:sz="4" w:color="999999"/>""" +
                """<w:right w:val="single" w:sz="4" w:color="999999"/>""" +
                """<w:insideH w:val="single" w:sz="4" w:color="999999"/>""" +
                """<w:insideV w:val="single" w:sz="4" w:color="999999"/>""" +
                """</w:tblBorders></w:tblPr>"""

    private fun tableRowSized(
        cells: List<String>,
        widths: List<Int>,
        bold: Boolean = false,
        fontSize: Int = 17,
        aligns: List<String> = List(cells.size) { "left" },
        shaded: Boolean = false
    ): String {
        val builder = StringBuilder("<w:tr>")
        cells.forEachIndexed { index, cell ->
            val align = aligns.getOrElse(index) { "left" }
            builder.append("<w:tc><w:tcPr>")
            widths.getOrNull(index)?.let {
                builder.append("<w:tcW w:w=\"$it\" w:type=\"dxa\"/>")
            }
            if (shaded) {
                builder.append("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"EDF2F7\"/>")
            }
            builder.append("<w:vAlign w:val=\"center\"/></w:tcPr>")
            builder.append("<w:p><w:pPr><w:jc w:val=\"$align\"/></w:pPr><w:r><w:rPr>")
            if (bold) builder.append("<w:b/>")
            builder.append("<w:sz w:val=\"$fontSize\"/></w:rPr>")
            builder.append("<w:t xml:space=\"preserve\">${xmlEscape(cell)}</w:t>")
            builder.append("</w:r></w:p></w:tc>")
        }
        builder.append("</w:tr>")
        return builder.toString()
    }

    fun buildPdf(data: ReportExportData): ByteArray {
        val document = PdfDocument()
        val pageWidth = 842
        val pageHeight = 595
        val margin = 24f
        val tableLeft = margin
        val tableWidth = pageWidth - margin * 2

        val titlePaint = Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.BLACK
            textSize = 16f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val textPaint = Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.rgb(60, 60, 60)
            textSize = 9.5f
        }
        val sectionPaint = Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.BLACK
            textSize = 11f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val cellPaint = Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.rgb(40, 40, 40)
            textSize = 9.5f
        }
        val boldCellPaint = Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.BLACK
            textSize = 9.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val borderPaint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.STROKE
            strokeWidth = 0.6f
            color = android.graphics.Color.rgb(150, 150, 150)
        }
        val headerFill = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.FILL
            color = android.graphics.Color.rgb(237, 242, 247)
        }
        val highlightFill = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.FILL
            color = android.graphics.Color.rgb(226, 236, 248)
        }

        fun drawCell(
            canvas: Canvas,
            text: String,
            x: Float,
            rowTop: Float,
            width: Float,
            rowHeight: Float,
            paint: Paint,
            align: String
        ) {
            val p = Paint(paint)
            p.textAlign = when (align) {
                "right" -> Paint.Align.RIGHT
                "center" -> Paint.Align.CENTER
                else -> Paint.Align.LEFT
            }
            val pad = 5f
            val tx = when (align) {
                "right" -> x + width - pad
                "center" -> x + width / 2f
                else -> x + pad
            }
            canvas.drawText(
                fitText(p, text, width - pad * 2),
                tx,
                rowTop + rowHeight - 5f,
                p
            )
        }

        fun drawTwoColTableRow(
            canvas: Canvas,
            y: Float,
            label: String,
            amount: String,
            labelWidth: Float,
            rowHeight: Float,
            bold: Boolean,
            shaded: Boolean,
            highlight: Boolean,
            section: Boolean = false
        ): Float {
            val right = tableLeft + tableWidth
            if (shaded) {
                canvas.drawRect(tableLeft, y, right, y + rowHeight, headerFill)
            } else if (highlight) {
                canvas.drawRect(tableLeft, y, right, y + rowHeight, highlightFill)
            }
            drawCell(
                canvas, label, tableLeft, y, labelWidth, rowHeight,
                if (bold || section) boldCellPaint else cellPaint, "left"
            )
            if (amount.isNotBlank()) {
                drawCell(
                    canvas, amount, tableLeft + labelWidth, y,
                    tableWidth - labelWidth, rowHeight,
                    if (bold) boldCellPaint else cellPaint, "right"
                )
            }
            canvas.drawRect(tableLeft, y, right, y + rowHeight, borderPaint)
            canvas.drawLine(tableLeft + labelWidth, y, tableLeft + labelWidth, y + rowHeight, borderPaint)
            return y + rowHeight
        }

        data class PdfPage(val page: PdfDocument.Page, val canvas: Canvas, var y: Float)
        var pageIndex = 0

        fun startPage(first: Boolean): PdfPage {
            val page = document.startPage(
                PdfDocument.PageInfo.Builder(pageWidth, pageHeight, document.pages.size + 1).create()
            )
            val canvas = page.canvas
            var y = margin + 16f
            if (first) {
                if (data.company.isNotBlank()) {
                    canvas.drawText(data.company, pageWidth / 2f, y, titlePaint)
                    y += 18f
                }
                canvas.drawText("职工工资报表", pageWidth / 2f, y, titlePaint)
                y += 17f
                val party = partyInfo(data)
                if (party.isNotBlank()) {
                    canvas.drawText(party, margin, y, textPaint)
                    y += 13f
                }
                canvas.drawText("统计期间：${data.startDate} 至 ${data.endDate}", margin, y, textPaint)
                y += 18f
            }
            return PdfPage(page, canvas, y)
        }

        var current = startPage(true)
        val bottomLimit = pageHeight - 28f
        val rowHeight = 16f
        val labelWidth = 520f

        fun ensureSpace(needed: Float = rowHeight + 20f) {
            if (current.y + needed > bottomLimit) {
                document.finishPage(current.page)
                current = startPage(false)
            }
        }

        // 一、工资构成表
        current.canvas.drawText("一、工资构成表", margin, current.y, sectionPaint)
        current.y += 8f
        ensureSpace()
        current.y = drawTwoColTableRow(
            current.canvas, current.y, "项目", "金额（元）",
            labelWidth, rowHeight + 2f, true, true, false
        )
        compositionLines(data).forEach { line ->
            ensureSpace()
            val amountText = if (line.amount != null) money(line.amount) else ""
            current.y = drawTwoColTableRow(
                current.canvas, current.y, line.label, amountText,
                labelWidth, rowHeight,
                bold = line.bold, shaded = line.section,
                highlight = line.bold, section = line.section
            )
        }

        // 二、工时统计表
        current.y += 16f
        ensureSpace(60f)
        current.canvas.drawText("二、工时统计表", margin, current.y, sectionPaint)
        current.y += 8f
        ensureSpace()
        current.y = drawTwoColTableRow(
            current.canvas, current.y, "项目", "数值",
            labelWidth, rowHeight + 2f, true, true, false
        )
        workStatLines(data).forEach { (label, value) ->
            ensureSpace()
            current.y = drawTwoColTableRow(
                current.canvas, current.y, label, value,
                labelWidth, rowHeight, false, false, false
            )
        }

        document.finishPage(current.page)
        val output = ByteArrayOutputStream()
        document.writeTo(output)
        document.close()
        return output.toByteArray()
    }

    data class ReportExportLine(
        val label: String,
        val amount: Double? = null,
        val bold: Boolean = false,
        val section: Boolean = false
    )

    fun compositionLines(data: ReportExportData): List<ReportExportLine> {
        val t = data.totals
        fun showIfPositive(value: Double): Boolean = kotlin.math.abs(value) > 0.0001
        val lines = ArrayList<ReportExportLine>()

        if (showIfPositive(t.normalPay)) lines.add(ReportExportLine("基本工资", t.normalPay))
        if (showIfPositive(t.overtimePay)) lines.add(ReportExportLine("加班工资", t.overtimePay))
        if (showIfPositive(t.pieceAndCommission)) lines.add(ReportExportLine("计件及提成", t.pieceAndCommission))
        if (showIfPositive(t.bonusAndAllowance)) lines.add(ReportExportLine("奖金及补贴", t.bonusAndAllowance))
        val recordItemCount = listOf(
            t.normalPay, t.overtimePay, t.pieceAndCommission, t.bonusAndAllowance, t.deduction
        ).count { showIfPositive(it) }
        if (recordItemCount > 1) lines.add(ReportExportLine("收入小计", t.recordGrossPay, bold = true))
        if (showIfPositive(t.deduction)) lines.add(ReportExportLine("扣款", -t.deduction))

        val hasFixedItems = listOf(
            t.fixedBonus, t.fixedAllowance,
            t.socialSecurity, t.housingFund,
            t.annuity, t.otherFixedDeduction
        ).any { showIfPositive(it) } ||
                t.extraIncomeItems.isNotEmpty() ||
                t.extraDeductionItems.isNotEmpty()
        if (hasFixedItems) {
            lines.add(ReportExportLine("固定项目", section = true))
            if (showIfPositive(t.fixedBonus)) lines.add(ReportExportLine("固定奖金", t.fixedBonus))
            if (showIfPositive(t.fixedAllowance)) lines.add(ReportExportLine("固定补贴", t.fixedAllowance))
            if (showIfPositive(t.socialSecurity)) lines.add(ReportExportLine("社保", -t.socialSecurity))
            if (showIfPositive(t.housingFund)) lines.add(ReportExportLine("公积金", -t.housingFund))
            if (showIfPositive(t.annuity)) lines.add(ReportExportLine("年金", -t.annuity))
            if (showIfPositive(t.otherFixedDeduction)) {
                lines.add(ReportExportLine("其他固定扣款", -t.otherFixedDeduction))
            }
            t.extraIncomeItems.forEach { (name, amount) ->
                if (showIfPositive(amount)) lines.add(ReportExportLine(name, amount))
            }
            t.extraDeductionItems.forEach { (name, amount) ->
                if (showIfPositive(amount)) lines.add(ReportExportLine(name, -amount))
            }
        }

        lines.add(ReportExportLine("应发合计", t.grossPay, bold = true))
        val totalDeduction = t.deduction + t.fixedDeductionTotal
        if (showIfPositive(totalDeduction)) {
            lines.add(ReportExportLine("扣款合计", -totalDeduction, bold = true))
        }
        lines.add(ReportExportLine("实发合计", t.netPay, bold = true))
        return lines
    }

    fun workStatLines(data: ReportExportData): List<Pair<String, String>> {
        val t = data.totals
        val overtimeMinutes = t.weekdayOvertimeMinutes +
                t.restDayOvertimeMinutes +
                t.holidayOvertimeMinutes
        val workDays = data.rows.map { it.workDate }.distinct().size
        return listOf(
            "正常工时" to "${hours2(t.normalMinutes)} 小时",
            "加班工时" to "${hours2(overtimeMinutes)} 小时",
            "工作天数" to "$workDays 天"
        )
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



