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
        val builder = StringBuilder()
        builder.append(listOf("工资报表").joinToString(",") { csvCell(it) }).append("\n")
        builder.append(listOf("薪资模式", data.profileName).joinToString(",") { csvCell(it) }).append("\n")
        val party = partyInfo(data)
        if (party.isNotBlank()) {
            builder.append(listOf("公司/姓名/岗位", party).joinToString(",") { csvCell(it) }).append("\n")
        }
        builder.append(
            listOf("统计期间", "${data.startDate} 至 ${data.endDate}").joinToString(",") { csvCell(it) }
        ).append("\n\n")

        val t = data.totals
        val income = incomeBreakdown(data)
        val deduction = deductionBreakdown(data)

        // 一、工资汇总表
        builder.append(listOf("一、工资汇总表").joinToString(",") { csvCell(it) }).append("\n")
        builder.append(
            listOf("收入项目", "金额（元）", "扣款项目", "金额（元）")
                .joinToString(",") { csvCell(it) }
        ).append("\n")
        val rowCount = maxOf(income.size, deduction.size, 1)
        for (i in 0 until rowCount) {
            val inc = income.getOrNull(i) ?: ("" to null)
            val ded = deduction.getOrNull(i) ?: ("" to null)
            builder.append(
                listOf(
                    inc.first,
                    inc.second?.let { money(it) } ?: "",
                    ded.first,
                    ded.second?.let { money(it) } ?: ""
                ).joinToString(",") { csvCell(it) }
            ).append("\n")
        }
        builder.append(
            listOf("应发合计", money(t.grossPay), "扣款合计", money(t.deduction + t.fixedDeductionTotal))
                .joinToString(",") { csvCell(it) }
        ).append("\n")
        builder.append(
            listOf("实发工资", money(t.netPay), "", "").joinToString(",") { csvCell(it) }
        ).append("\n\n")

        // 二、每日工时明细
        builder.append(listOf("二、每日工时明细").joinToString(",") { csvCell(it) }).append("\n")
        val header = listOf(
            "日期", "星期",
            "正常工时(小时)", "平时加班(小时)", "休息日加班(小时)", "节假日加班(小时)",
            "基本工资", "加班费", "绩效及提成", "奖金补贴", "扣款",
            "当日工资", "备注"
        )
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
            "当日工资", "备注"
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
        sheet.append(stringRow(rowIndex++, "工资报表", style = 1))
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

        // 一、工资汇总表
        val t = data.totals
        val income = incomeBreakdown(data)
        val deduction = deductionBreakdown(data)
        sheet.append(stringRow(rowIndex++, "一、工资汇总表", style = 1))
        sheet.append(headerRow(rowIndex++, listOf("收入项目", "金额（元）", "扣款项目", "金额（元）")))
        val summaryCount = maxOf(income.size, deduction.size, 1)
        for (i in 0 until summaryCount) {
            val inc = income.getOrNull(i)
            val ded = deduction.getOrNull(i)
            sheet.append("<row r=\"$rowIndex\">")
            sheet.append(strCell(1, rowIndex, inc?.first ?: ""))
            if (inc != null) sheet.append(numCell(2, rowIndex, inc.second)) else sheet.append(strCell(2, rowIndex, ""))
            sheet.append(strCell(3, rowIndex, ded?.first ?: ""))
            if (ded != null) sheet.append(numCell(4, rowIndex, ded.second)) else sheet.append(strCell(4, rowIndex, ""))
            sheet.append("</row>")
            rowIndex++
        }
        sheet.append("<row r=\"$rowIndex\">")
        sheet.append(strCell(1, rowIndex, "应发合计", style = 1))
        sheet.append(numCell(2, rowIndex, t.grossPay, style = 1))
        sheet.append(strCell(3, rowIndex, "扣款合计", style = 1))
        sheet.append(numCell(4, rowIndex, t.deduction + t.fixedDeductionTotal, style = 1))
        sheet.append("</row>")
        rowIndex++
        sheet.append("<row r=\"$rowIndex\">")
        sheet.append(strCell(1, rowIndex, "实发工资", style = 1))
        sheet.append(numCell(2, rowIndex, t.netPay, style = 1))
        sheet.append(strCell(3, rowIndex, "", style = 1))
        sheet.append(strCell(4, rowIndex, "", style = 1))
        sheet.append("</row>")
        rowIndex++
        rowIndex++ // 空行

        // 二、每日工时明细
        sheet.append(stringRow(rowIndex++, "二、每日工时明细", style = 1))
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

        val tableProps =
            """<w:tblPr><w:tblW w:w="0" w:type="auto"/><w:tblBorders>""" +
                    """<w:top w:val="single" w:sz="4" w:space="0" w:color="999999"/>""" +
                    """<w:left w:val="single" w:sz="4" w:space="0" w:color="999999"/>""" +
                    """<w:bottom w:val="single" w:sz="4" w:space="0" w:color="999999"/>""" +
                    """<w:right w:val="single" w:sz="4" w:space="0" w:color="999999"/>""" +
                    """<w:insideH w:val="single" w:sz="4" w:space="0" w:color="999999"/>""" +
                    """<w:insideV w:val="single" w:sz="4" w:space="0" w:color="999999"/>""" +
                    """</w:tblBorders></w:tblPr>"""

        val t = data.totals
        val income = incomeBreakdown(data)
        val deduction = deductionBreakdown(data)

        // 一、工资汇总表（收入项目 / 金额 / 扣款项目 / 金额）
        body.append(paragraph("一、工资汇总表", bold = true, sizeHalfPt = 22))
        body.append("<w:tbl>")
        body.append(tableProps)
        body.append("<w:tblGrid>")
        repeat(4) { body.append("<w:gridCol w:w=\"3000\"/>") }
        body.append("</w:tblGrid>")
        body.append(tableRow(listOf("收入项目", "金额（元）", "扣款项目", "金额（元）"), bold = true, fontSize = 16))
        val summaryCount = maxOf(income.size, deduction.size, 1)
        for (i in 0 until summaryCount) {
            val inc = income.getOrNull(i)
            val ded = deduction.getOrNull(i)
            body.append(
                tableRow(
                    listOf(
                        inc?.first ?: "",
                        inc?.let { money(it.second) } ?: "",
                        ded?.first ?: "",
                        ded?.let { money(it.second) } ?: ""
                    )
                )
            )
        }
        body.append(
            tableRow(
                listOf(
                    "应发合计", money(t.grossPay),
                    "扣款合计", money(t.deduction + t.fixedDeductionTotal)
                ),
                bold = true
            )
        )
        body.append(tableRow(listOf("实发工资", money(t.netPay), "", ""), bold = true))
        body.append("</w:tbl>")
        body.append(paragraph(" "))

        // 二、每日工时明细
        body.append(paragraph("二、每日工时明细", bold = true, sizeHalfPt = 22))
        body.append("<w:tbl>")
        body.append(tableProps)
        body.append("<w:tblGrid>")
        repeat(11) { body.append("<w:gridCol w:w=\"1000\"/>") }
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
            "扣款", "当日工资", "备注"
        )
        val widths = listOf(62f, 34f, 48f, 48f, 56f, 56f, 56f, 56f, 54f, 60f, 264f)

        val borderPaint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.STROKE
            strokeWidth = 0.7f
            color = android.graphics.Color.rgb(120, 130, 140)
        }
        val fillPaint = Paint().apply {
            isAntiAlias = true
            style = Paint.Style.FILL
            color = android.graphics.Color.rgb(237, 242, 247)
        }

        fun drawHeader(canvas: Canvas, y: Float) {
            var x = margin
            headers.forEachIndexed { index, header ->
                canvas.drawText(header, x, y, boldSmallPaint)
                x += widths[index]
            }
            canvas.drawLine(margin, y + 4f, pageWidth - margin, y + 4f, linePaint)
        }

        fun drawSummaryTable(canvas: Canvas, startY: Float): Float {
            val t = data.totals
            val income = incomeBreakdown(data)
            val deduction = deductionBreakdown(data)
            val colWidths = listOf(270f, 125f, 274f, 125f)
            val tableLeft = margin
            val rowH = 16f
            var y = startY

            canvas.drawText("一、工资汇总表", margin, y, boldSmallPaint)
            y += 8f

            fun drawRow(cells: List<String>, isHeader: Boolean, bold: Boolean) {
                val right = tableLeft + colWidths.sum()
                if (isHeader) {
                    canvas.drawRect(tableLeft, y, right, y + rowH, fillPaint)
                }
                var x = tableLeft
                cells.forEachIndexed { index, cell ->
                    val paint = if (isHeader || bold) boldSmallPaint else smallPaint
                    canvas.drawText(
                        fitText(paint, cell, colWidths[index] - 6f),
                        x + 3f,
                        y + rowH - 4.5f,
                        paint
                    )
                    x += colWidths[index]
                }
                canvas.drawRect(tableLeft, y, right, y + rowH, borderPaint)
                x = tableLeft
                for (i in 0 until colWidths.size - 1) {
                    x += colWidths[i]
                    canvas.drawLine(x, y, x, y + rowH, borderPaint)
                }
                y += rowH
            }

            drawRow(listOf("收入项目", "金额（元）", "扣款项目", "金额（元）"), true, true)
            val count = maxOf(income.size, deduction.size, 1)
            for (i in 0 until count) {
                val inc = income.getOrNull(i)
                val ded = deduction.getOrNull(i)
                drawRow(
                    listOf(
                        inc?.first ?: "",
                        inc?.let { money(it.second) } ?: "",
                        ded?.first ?: "",
                        ded?.let { money(it.second) } ?: ""
                    ),
                    false,
                    false
                )
            }
            drawRow(
                listOf(
                    "应发合计", money(t.grossPay),
                    "扣款合计", money(t.deduction + t.fixedDeductionTotal)
                ),
                false,
                true
            )
            drawRow(listOf("实发工资", money(t.netPay), "", ""), false, true)
            return y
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
                y += 18f
                y = drawSummaryTable(canvas, y)
                y += 18f
                canvas.drawText("二、每日工时明细", margin, y, boldSmallPaint)
                y += 10f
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