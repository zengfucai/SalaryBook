package com.salarybook.domain.report

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.salarybook.data.local.PersonalFixedItemCodec
import com.salarybook.data.local.PersonalProfileEntity
import com.salarybook.data.local.WorkRecordEntity
import com.salarybook.domain.salary.BaseSalaryAdjuster
import com.salarybook.domain.salary.WorkSegmentJson
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.math.RoundingMode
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
        personalProfile: PersonalProfileEntity? = null,
        today: LocalDate = LocalDate.now(),
        restDays: Set<LocalDate> = emptySet(),
        absentDays: Set<LocalDate> = emptySet()
    ): ReportExportData {
        val adjustedRecords = BaseSalaryAdjuster.adjustAll(records, today, restDays, absentDays)
        val rows = buildRows(adjustedRecords)
        val baseTotals = buildTotals(rows)
        val months = if (personalProfile == null) 0 else recordMonthCount(adjustedRecords, startDate, endDate)

        val fixedBonus = (personalProfile?.fixedBonus ?: 0.0) * months
        val fixedAllowance = (personalProfile?.fixedAllowance ?: 0.0) * months
        val socialSecurity = (personalProfile?.socialSecurity ?: 0.0) * months
        val housingFund = (personalProfile?.housingFund ?: 0.0) * months
        val annuity = (personalProfile?.annuity ?: 0.0) * months
        val otherFixedDeduction = (personalProfile?.otherDeduction ?: 0.0) * months
        val extraIncomeItems = if (personalProfile == null) emptyList() else {
            PersonalFixedItemCodec.decode(personalProfile.customIncomeJson)
                .filter { it.amount != 0.0 }
                .map { it.name to it.amount * months }
        }
        val extraDeductionItems = if (personalProfile == null) emptyList() else {
            PersonalFixedItemCodec.decode(personalProfile.customDeductionJson)
                .filter { it.amount != 0.0 }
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
        if (data.company.isNotBlank()) lines.add(csvCell(data.company))
        lines.add(csvCell("职工工资报表"))
        lines.add(csvCell("姓名") + "," + csvCell(data.personalName.ifBlank { data.profileName }))
        if (data.jobTitle.isNotBlank()) lines.add(csvCell("岗位") + "," + csvCell(data.jobTitle))
        lines.add(csvCell("统计期间") + "," + csvCell("${data.startDate} 至 ${data.endDate}"))
        lines.add("")
        lines.add(csvCell("一、工资构成表"))
        val composition = compositionColumns(data)
        lines.add(composition.joinToString(",") { csvCell(it.label) })
        lines.add(composition.joinToString(",") { csvCell(it.display) })
        lines.add("")
        lines.add(csvCell("二、工时统计表"))
        val stats = workStatColumns(data)
        lines.add(stats.joinToString(",") { csvCell(it.label) })
        lines.add(stats.joinToString(",") { csvCell(it.display) })
        val content = lines.joinToString("\r\n")
        return byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
                content.toByteArray(Charsets.UTF_8)
    }

    fun buildXlsx(data: ReportExportData): ByteArray {
        // ---------- Sheet 1：工资构成 ----------
        val composition = ArrayList<ReportExportColumn>()
        composition.addAll(compositionColumns(data))
        val compSheet = StringBuilder()
        compSheet.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        compSheet.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><cols>""")
        composition.indices.forEach { i ->
            compSheet.append("""<col min="${i + 1}" max="${i + 1}" width="16" customWidth="1"/>""")
        }
        compSheet.append("""</cols><sheetData>""")
        val lastColLetter = columnLetter(composition.size.coerceAtLeast(1))
        var r = 1
        compSheet.append("<row r=\"$r\">")
        compSheet.append(strCell(1, r, "职工工资报表", style = 1))
        compSheet.append("</row>")
        val merges = ArrayList<String>()
        merges.add("A$r:${lastColLetter}$r")
        r++
        if (data.company.isNotBlank()) {
            compSheet.append("<row r=\"$r\">")
            compSheet.append(strCell(1, r, data.company, style = 12))
            compSheet.append("</row>")
            merges.add("A$r:${lastColLetter}$r")
            r++
        }
        compSheet.append("<row r=\"$r\">")
        val info = "姓名：${data.personalName.ifBlank { data.profileName }}" +
                (if (data.jobTitle.isNotBlank()) "    岗位：${data.jobTitle}" else "") +
                "    统计期间：${data.startDate} 至 ${data.endDate}"
        compSheet.append(strCell(1, r, info, style = 9))
        compSheet.append("</row>")
        merges.add("A$r:${lastColLetter}$r")
        r++
        compSheet.append(stringRow(r++, "一、工资构成表", style = 2))

        // 分组行
        compSheet.append("<row r=\"$r\">")
        var groupStart = 0
        while (groupStart < composition.size) {
            var groupEnd = groupStart
            while (groupEnd + 1 < composition.size &&
                composition[groupEnd + 1].group == composition[groupStart].group
            ) {
                groupEnd++
            }
            compSheet.append(strCell(groupStart + 1, r, composition[groupStart].group, style = 3))
            for (k in groupStart + 1..groupEnd) {
                compSheet.append("<c r=\"${columnLetter(k + 1)}$r\" s=\"3\"/>")
            }
            if (groupEnd > groupStart) {
                merges.add("${columnLetter(groupStart + 1)}$r:${columnLetter(groupEnd + 1)}$r")
            }
            groupStart = groupEnd + 1
        }
        compSheet.append("</row>")
        val groupRowIndex = r
        r++

        // 项目表头行
        compSheet.append("<row r=\"$r\">")
        composition.forEachIndexed { i, col ->
            compSheet.append(strCell(i + 1, r, col.label, style = 15))
        }
        compSheet.append("</row>")
        r++

        // 数值行
        compSheet.append("<row r=\"$r\">")
        composition.forEachIndexed { i, col ->
            if (col.value != null) {
                compSheet.append(
                    numCell(
                        i + 1, r, col.value,
                        style = if (col.total) 7 else 5
                    )
                )
            } else {
                compSheet.append(
                    strCell(
                        i + 1, r, col.valueText,
                        style = if (col.total) 11 else 14
                    )
                )
            }
        }
        compSheet.append("</row>")
        compSheet.append("</sheetData>")
        if (merges.isNotEmpty()) {
            compSheet.append("<mergeCells count=\"${merges.size}\">")
            merges.forEach { compSheet.append("<mergeCell ref=\"$it\"/>") }
            compSheet.append("</mergeCells>")
        }
        compSheet.append("</worksheet>")

        // ---------- Sheet 2：工时统计 ----------
        val stats = workStatColumns(data)
        val statSheet = StringBuilder()
        statSheet.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        statSheet.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><cols>""")
        stats.indices.forEach { i ->
            statSheet.append("""<col min="${i + 1}" max="${i + 1}" width="20" customWidth="1"/>""")
        }
        statSheet.append("""</cols><sheetData>""")
        val statLast = columnLetter(stats.size.coerceAtLeast(1))
        var sr = 1
        statSheet.append("<row r=\"$sr\">")
        statSheet.append(strCell(1, sr, "二、工时统计表", style = 2))
        statSheet.append("</row>")
        sr++
        statSheet.append("<row r=\"$sr\">")
        stats.forEachIndexed { i, col ->
            statSheet.append(strCell(i + 1, sr, col.label, style = 15))
        }
        statSheet.append("</row>")
        sr++
        statSheet.append("<row r=\"$sr\">")
        stats.forEachIndexed { i, col ->
            statSheet.append(strCell(i + 1, sr, col.valueText, style = 14))
        }
        statSheet.append("</row>")
        statSheet.append("</sheetData></worksheet>")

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

        // 0 默认；1 标题；2 章节标题；3 分组浅蓝；4 普通文本；5 金额；6 合计文本；
        // 7 合计金额；8 居中文本；9 信息说明；10 备用；11 合计居中；12 副标题；13 备用；
        // 14 工时数值；15 深蓝白字表头
        val styles = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<numFmts count="1"><numFmt numFmtId="164" formatCode="#,##0.00"/></numFmts>
<fonts count="5">
<font><sz val="11"/><name val="微软雅黑"/></font>
<font><b/><sz val="11"/><name val="微软雅黑"/></font>
<font><b/><sz val="16"/><color rgb="FF1F4E79"/><name val="微软雅黑"/></font>
<font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="微软雅黑"/></font>
<font><b/><sz val="11"/><color rgb="FF1F4E79"/><name val="微软雅黑"/></font>
</fonts>
<fills count="5">
<fill><patternFill patternType="none"/></fill>
<fill><patternFill patternType="gray125"/></fill>
<fill><patternFill patternType="solid"><fgColor rgb="FF2F5597"/><bgColor indexed="64"/></patternFill></fill>
<fill><patternFill patternType="solid"><fgColor rgb="FFD9E2F3"/><bgColor indexed="64"/></patternFill></fill>
<fill><patternFill patternType="solid"><fgColor rgb="FFF2F6FC"/><bgColor indexed="64"/></patternFill></fill>
</fills>
<borders count="2"><border><left/><right/><top/><bottom/><diagonal/></border>
<border><left style="thin"><color rgb="FF8EA9DB"/></left><right style="thin"><color rgb="FF8EA9DB"/></right><top style="thin"><color rgb="FF8EA9DB"/></top><bottom style="thin"><color rgb="FF8EA9DB"/></bottom><diagonal/></border></borders>
<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
<cellXfs count="16">
<xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
<xf numFmtId="0" fontId="2" fillId="0" borderId="0" xfId="0" applyFont="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
<xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/>
<xf numFmtId="0" fontId="4" fillId="3" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
<xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
<xf numFmtId="164" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
<xf numFmtId="0" fontId="1" fillId="3" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
<xf numFmtId="164" fontId="1" fillId="3" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
<xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
<xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0" applyAlignment="1"><alignment horizontal="left" vertical="center"/></xf>
<xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
<xf numFmtId="0" fontId="1" fillId="3" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
<xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
<xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
<xf numFmtId="0" fontId="0" fillId="4" borderId="1" xfId="0" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
<xf numFmtId="0" fontId="3" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
</cellXfs>
<cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>
</styleSheet>"""

        return zipOf(
            "[Content_Types].xml" to contentTypes,
            "_rels/.rels" to rootRels,
            "xl/workbook.xml" to workbook,
            "xl/_rels/workbook.xml.rels" to workbookRels,
            "xl/styles.xml" to styles,
            "xl/worksheets/sheet1.xml" to compSheet.toString(),
            "xl/worksheets/sheet2.xml" to statSheet.toString()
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

    fun buildDocx(data: ReportExportData): ByteArray {
        val body = StringBuilder()
        val composition = compositionColumns(data)
        val stats = workStatColumns(data)

        body.append(
            "<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr>" +
                    "<w:b/><w:color w:val=\"1F4E79\"/><w:sz w:val=\"32\"/></w:rPr>" +
                    "<w:t>${xmlEscape(data.company.ifBlank { "职工工资报表" })}</w:t></w:r></w:p>"
        )
        if (data.company.isNotBlank()) {
            body.append(centeredDocxParagraph("职工工资报表", bold = true, color = "1F4E79", sizeHalfPt = 26))
        }
        body.append(centeredDocxParagraph(partyInfo(data), sizeHalfPt = 18))
        body.append(centeredDocxParagraph("统计期间：${data.startDate} 至 ${data.endDate}", sizeHalfPt = 18))
        body.append(paragraph(" "))

        body.append(docxSectionTitle("一、工资构成表"))
        val compWidths = computeDocxWidths(composition)
        body.append("<w:tbl>")
        body.append(tableProps)
        body.append("<w:tblGrid>")
        compWidths.forEach { body.append("<w:gridCol w:w=\"$it\"/>") }
        body.append("</w:tblGrid>")
        // 分组行
        body.append(docxGroupRow(composition, compWidths))
        // 项目表头行（深蓝底白字）
        body.append(docxStyledRow(composition.map { it.label }, compWidths, bold = true, fontColor = "FFFFFF", fill = "2F5597", fontSize = 16, align = "center"))
        // 数值行
        body.append(docxStyledRow(composition.map { it.display }, compWidths, bold = false, fontSize = 16, align = "center", totalFlags = composition.map { it.total }))
        body.append("</w:tbl>")
        body.append(paragraph(" "))

        body.append(docxSectionTitle("二、工时统计表"))
        val statWidths = computeDocxWidths(stats)
        body.append("<w:tbl>")
        body.append(tableProps)
        body.append("<w:tblGrid>")
        statWidths.forEach { body.append("<w:gridCol w:w=\"$it\"/>") }
        body.append("</w:tblGrid>")
        body.append(docxStyledRow(stats.map { it.label }, statWidths, bold = true, fontColor = "FFFFFF", fill = "2F5597", fontSize = 18, align = "center"))
        body.append(docxStyledRow(stats.map { it.display }, statWidths, bold = false, fontSize = 18, align = "center"))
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

    private fun docxSectionTitle(text: String): String {
        return "<w:p><w:pPr><w:spacing w:before=\"120\" w:after=\"80\"/></w:pPr><w:r><w:rPr><w:b/><w:color w:val=\"1F4E79\"/><w:sz w:val=\"22\"/></w:rPr><w:t>${xmlEscape(text)}</w:t></w:r></w:p>"
    }

    private fun centeredDocxParagraph(
        text: String,
        bold: Boolean = false,
        color: String? = null,
        sizeHalfPt: Int = 20
    ): String {
        val colorXml = color?.let { "<w:color w:val=\"$it\"/>" } ?: ""
        val boldXml = if (bold) "<w:b/>" else ""
        return "<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr>$boldXml$colorXml<w:sz w:val=\"$sizeHalfPt\"/></w:rPr><w:t xml:space=\"preserve\">${xmlEscape(text)}</w:t></w:r></w:p>"
    }

    private fun paragraph(text: String, bold: Boolean = false, sizeHalfPt: Int = 20): String {
        val runProps = if (bold) "<w:b/><w:sz w:val=\"$sizeHalfPt\"/>" else "<w:sz w:val=\"$sizeHalfPt\"/>"
        return "<w:p><w:pPr><w:jc w:val=\"left\"/></w:pPr><w:r><w:rPr>$runProps</w:rPr><w:t xml:space=\"preserve\">${xmlEscape(text)}</w:t></w:r></w:p>"
    }

    private val tableProps =
        """<w:tblPr><w:tblW w:w="0" w:type="auto"/><w:tblLayout w:type="fixed"/><w:tblBorders>""" +
                """<w:top w:val="single" w:sz="6" w:color="8EA9DB"/>""" +
                """<w:left w:val="single" w:sz="6" w:color="8EA9DB"/>""" +
                """<w:bottom w:val="single" w:sz="6" w:color="8EA9DB"/>""" +
                """<w:right w:val="single" w:sz="6" w:color="8EA9DB"/>""" +
                """<w:insideH w:val="single" w:sz="6" w:color="8EA9DB"/>""" +
                """<w:insideV w:val="single" w:sz="6" w:color="8EA9DB"/>""" +
                """</w:tblBorders></w:tblPr>"""

    private fun computeDocxWidths(cols: List<ReportExportColumn>): List<Int> {
        val total = 15398
        val weights = cols.map { col ->
            val maxLen = maxOf(col.label.length, col.display.length, 4)
            (maxLen * 2 + 4).toFloat()
        }
        val sum = weights.sum().coerceAtLeast(1f)
        val widths = weights.map { ((it / sum) * total).toInt().coerceAtLeast(600) }.toMutableList()
        val diff = total - widths.sum()
        if (widths.isNotEmpty()) widths[widths.lastIndex] += diff
        return widths
    }

    private fun docxGroupRow(cols: List<ReportExportColumn>, widths: List<Int>): String {
        val builder = StringBuilder("<w:tr>")
        var start = 0
        while (start < cols.size) {
            var end = start
            while (end + 1 < cols.size && cols[end + 1].group == cols[start].group) end++
            val span = end - start + 1
            val width = widths.subList(start, end + 1).sum()
            builder.append("<w:tc><w:tcPr>")
            builder.append("<w:tcW w:w=\"$width\" w:type=\"dxa\"/>")
            if (span > 1) builder.append("<w:gridSpan w:val=\"$span\"/>")
            builder.append("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"D9E2F3\"/>")
            builder.append("<w:vAlign w:val=\"center\"/></w:tcPr>")
            builder.append("<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:rPr>")
            builder.append("<w:b/><w:color w:val=\"1F4E79\"/><w:sz w:val=\"18\"/></w:rPr>")
            builder.append("<w:t>${xmlEscape(cols[start].group)}</w:t></w:r></w:p></w:tc>")
            start = end + 1
        }
        builder.append("</w:tr>")
        return builder.toString()
    }

    private fun docxStyledRow(
        cells: List<String>,
        widths: List<Int>,
        bold: Boolean = false,
        fontColor: String? = null,
        fill: String? = null,
        fontSize: Int = 16,
        align: String = "center",
        totalFlags: List<Boolean> = emptyList()
    ): String {
        val builder = StringBuilder("<w:tr>")
        cells.forEachIndexed { index, cell ->
            val isTotal = totalFlags.getOrElse(index) { false }
            val cellFill = fill ?: if (isTotal) "D9E2F3" else null
            builder.append("<w:tc><w:tcPr>")
            widths.getOrNull(index)?.let {
                builder.append("<w:tcW w:w=\"$it\" w:type=\"dxa\"/>")
            }
            if (cellFill != null) {
                builder.append("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"$cellFill\"/>")
            }
            builder.append("<w:vAlign w:val=\"center\"/></w:tcPr>")
            builder.append("<w:p><w:pPr><w:jc w:val=\"$align\"/></w:pPr><w:r><w:rPr>")
            if (bold || isTotal) builder.append("<w:b/>")
            if (fontColor != null) builder.append("<w:color w:val=\"$fontColor\"/>")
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
        val margin = 22f
        val tableWidth = pageWidth - margin * 2
        val composition = compositionColumns(data)
        val stats = workStatColumns(data)

        val titlePaint = Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.rgb(31, 78, 121)
            textSize = 17f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val infoPaint = Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.rgb(80, 80, 80)
            textSize = 9.5f
            textAlign = Paint.Align.CENTER
        }
        val sectionPaint = Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.rgb(31, 78, 121)
            textSize = 11.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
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
        var y = margin + 18f

        if (data.company.isNotBlank()) {
            canvas.drawText(data.company, pageWidth / 2f, y, titlePaint)
            y += 18f
        }
        canvas.drawText("职工工资报表", pageWidth / 2f, y, titlePaint)
        y += 15f
        val info = listOfNotNull(
            partyInfo(data).takeIf { it.isNotBlank() },
            "统计期间：${data.startDate} 至 ${data.endDate}"
        ).joinToString("        ")
        canvas.drawText(info, pageWidth / 2f, y, infoPaint)
        y += 18f

        fun drawHorizontalTable(
            startY: Float,
            cols: List<ReportExportColumn>,
            headerFontSize: Float
        ): Float {
            val weights = cols.map { col ->
                val maxLen = maxOf(col.label.length, col.display.length, 4)
                maxLen * 2.0f + 6f
            }
            val sum = weights.sum().coerceAtLeast(1f)
            val widths = weights.map { ((it / sum) * tableWidth).coerceAtLeast(26f) }
            // 校正总宽度，使表格铺满
            var diff = tableWidth - widths.sum()
            val adjusted = widths.toMutableList()
            if (adjusted.isNotEmpty()) {
                adjusted[adjusted.lastIndex] = (adjusted[adjusted.lastIndex] + diff).coerceAtLeast(26f)
            }

            val headerH = 30f
            val valueH = 24f
            val groupH = 18f
            var ty = startY
            val left = margin
            val right = margin + tableWidth

            fun alignFor(text: String): String {
                return if (text.contains("¥") || text.matches(Regex("^-?[0-9,]+\\.\\d{2}$"))) "right" else "center"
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
                    top + height / 2f + headerFontSize * 0.36f,
                    p
                )
            }

            // 分组行
            val groupStartX = left
            var groupX = left
            var gStart = 0
            while (gStart < cols.size) {
                var gEnd = gStart
                while (gEnd + 1 < cols.size && cols[gEnd + 1].group == cols[gStart].group) gEnd++
                val gWidth = adjusted.subList(gStart, gEnd + 1).sum()
                canvas.drawRect(groupX, ty, groupX + gWidth, ty + groupH, groupFill)
                canvas.drawRect(groupX, ty, groupX + gWidth, ty + groupH, borderPaint)
                val gp = Paint().apply {
                    isAntiAlias = true
                    color = android.graphics.Color.rgb(31, 78, 121)
                    textSize = 9f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText(cols[gStart].group, groupX + gWidth / 2f, ty + groupH - 5f, gp)
                groupX += gWidth
                gStart = gEnd + 1
            }
            ty += groupH

            // 表头行
            val headerPaint = Paint().apply {
                isAntiAlias = true
                color = android.graphics.Color.WHITE
                textSize = headerFontSize
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            canvas.drawRect(left, ty, right, ty + headerH, headerFill)
            var x = left
            cols.forEachIndexed { i, col ->
                drawTextInCell(col.label, x, ty, adjusted[i], headerH, headerPaint, "center")
                x += adjusted[i]
                if (i < cols.size - 1) {
                    canvas.drawLine(x, ty, x, ty + headerH, borderPaint)
                }
            }
            canvas.drawRect(left, ty, right, ty + headerH, borderPaint)
            ty += headerH

            // 数值行
            val valuePaint = Paint().apply {
                isAntiAlias = true
                color = android.graphics.Color.rgb(40, 40, 40)
                textSize = headerFontSize
            }
            val boldPaint = Paint(valuePaint).apply {
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                color = android.graphics.Color.rgb(31, 78, 121)
            }
            x = left
            cols.forEachIndexed { i, col ->
                if (col.total) {
                    canvas.drawRect(x, ty, x + adjusted[i], ty + valueH, totalFill)
                } else {
                    canvas.drawRect(x, ty, x + adjusted[i], ty + valueH, valueFill)
                }
                drawTextInCell(
                    col.display,
                    x,
                    ty,
                    adjusted[i],
                    valueH,
                    if (col.total) boldPaint else valuePaint,
                    alignFor(col.display)
                )
                x += adjusted[i]
            }
            // 网格线
            canvas.drawRect(left, ty, right, ty + valueH, borderPaint)
            x = left
            for (i in 0 until adjusted.size - 1) {
                x += adjusted[i]
                canvas.drawLine(x, ty, x, ty + valueH, borderPaint)
            }
            ty += valueH
            return ty
        }

        canvas.drawText("一、工资构成表", margin, y, sectionPaint)
        y += 7f
        val compFontSize = when {
            composition.size > 16 -> 6.8f
            composition.size > 12 -> 7.5f
            composition.size > 8 -> 8.3f
            else -> 9.2f
        }
        y = drawHorizontalTable(y, composition, compFontSize)

        y += 20f
        canvas.drawText("二、工时统计表", margin, y, sectionPaint)
        y += 7f
        y = drawHorizontalTable(y, stats, 10f)

        document.finishPage(page)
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

    data class ReportExportColumn(
        val group: String,
        val label: String,
        val value: Double? = null,
        val valueText: String = "",
        val total: Boolean = false
    ) {
        val display: String
            get() = if (value != null) money(value) else valueText
    }

    fun compositionColumns(data: ReportExportData): List<ReportExportColumn> {
        val t = data.totals
        fun show(value: Double): Boolean = kotlin.math.abs(value) > 0.0001
        val cols = ArrayList<ReportExportColumn>()

        // 收入项目
        if (show(t.normalPay)) cols.add(ReportExportColumn("收入项目", "基本工资", value = t.normalPay))
        if (show(t.overtimePay)) cols.add(ReportExportColumn("收入项目", "加班工资", value = t.overtimePay))
        if (show(t.pieceAndCommission)) {
            cols.add(ReportExportColumn("收入项目", "计件及提成", value = t.pieceAndCommission))
        }
        if (show(t.bonusAndAllowance)) {
            cols.add(ReportExportColumn("收入项目", "奖金及补贴", value = t.bonusAndAllowance))
        }
        val recordItemCount = listOf(
            t.normalPay, t.overtimePay, t.pieceAndCommission, t.bonusAndAllowance, t.deduction
        ).count { show(it) }
        if (recordItemCount > 1) {
            cols.add(ReportExportColumn("收入项目", "收入小计", value = t.recordGrossPay, total = true))
        }

        // 固定收入
        if (show(t.fixedBonus)) cols.add(ReportExportColumn("固定收入", "固定奖金", value = t.fixedBonus))
        if (show(t.fixedAllowance)) cols.add(ReportExportColumn("固定收入", "固定补贴", value = t.fixedAllowance))
        t.extraIncomeItems.forEach { (name, amount) ->
            if (show(amount)) cols.add(ReportExportColumn("固定收入", name, value = amount))
        }

        // 扣款项目
        if (show(t.deduction)) cols.add(ReportExportColumn("扣款项目", "扣款", value = -t.deduction))
        if (show(t.socialSecurity)) cols.add(ReportExportColumn("扣款项目", "社保", value = -t.socialSecurity))
        if (show(t.housingFund)) cols.add(ReportExportColumn("扣款项目", "公积金", value = -t.housingFund))
        if (show(t.annuity)) cols.add(ReportExportColumn("扣款项目", "年金", value = -t.annuity))
        if (show(t.otherFixedDeduction)) {
            cols.add(ReportExportColumn("扣款项目", "其他固定扣款", value = -t.otherFixedDeduction))
        }
        t.extraDeductionItems.forEach { (name, amount) ->
            if (show(amount)) cols.add(ReportExportColumn("扣款项目", name, value = -amount))
        }

        // 合计
        cols.add(ReportExportColumn("合计", "应发合计", value = t.grossPay, total = true))
        val totalDeduction = t.deduction + t.fixedDeductionTotal
        if (show(totalDeduction)) {
            cols.add(ReportExportColumn("合计", "扣款合计", value = -totalDeduction, total = true))
        }
        cols.add(ReportExportColumn("合计", "实发合计", value = t.netPay, total = true))

        if (cols.isEmpty()) {
            cols.add(ReportExportColumn("收入项目", "基本工资", value = 0.0))
        }
        return cols
    }

    fun workStatColumns(data: ReportExportData): List<ReportExportColumn> {
        val t = data.totals
        val overtimeMinutes = t.weekdayOvertimeMinutes +
                t.restDayOvertimeMinutes +
                t.holidayOvertimeMinutes
        val workDays = data.rows.map { it.workDate }.distinct().size
        return listOf(
            ReportExportColumn("工时统计", "正常工时", valueText = "${hours2(t.normalMinutes)} 小时"),
            ReportExportColumn("工时统计", "加班工时", valueText = "${hours2(overtimeMinutes)} 小时"),
            ReportExportColumn("工时统计", "工作天数", valueText = "$workDays 天")
        )
    }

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
        return workStatColumns(data).map { it.label to it.valueText }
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




