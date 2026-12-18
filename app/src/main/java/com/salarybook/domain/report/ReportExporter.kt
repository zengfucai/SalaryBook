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
        val t = data.totals
        val income = incomeBreakdown(data)
        val deduction = deductionBreakdown(data)

        // ---------- Sheet 1：工资汇总 ----------
        val summary = StringBuilder()
        summary.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        summary.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><cols>""")
        summary.append("""<col min="1" max="1" width="24" customWidth="1"/>""")
        summary.append("""<col min="2" max="2" width="16" customWidth="1"/>""")
        summary.append("""<col min="3" max="3" width="24" customWidth="1"/>""")
        summary.append("""<col min="4" max="4" width="16" customWidth="1"/>""")
        summary.append("""</cols><sheetData>""")

        var r = 1
        summary.append(stringRow(r++, "职工工资报表", style = 1))
        val party = partyInfo(data)
        if (party.isNotBlank()) summary.append(stringRow(r++, party))
        summary.append(stringRow(r++, "统计期间：${data.startDate} 至 ${data.endDate}"))
        r++
        summary.append(stringRow(r++, "一、工资汇总表", style = 2))
        summary.append("<row r=\"$r\">")
        summary.append(strCell(1, r, "收入项目", style = 3))
        summary.append(strCell(2, r, "金额（元）", style = 3))
        summary.append(strCell(3, r, "扣款项目", style = 3))
        summary.append(strCell(4, r, "金额（元）", style = 3))
        summary.append("</row>")
        r++

        val count = maxOf(income.size, deduction.size, 1)
        for (i in 0 until count) {
            val inc = income.getOrNull(i)
            val ded = deduction.getOrNull(i)
            summary.append("<row r=\"$r\">")
            summary.append(strCell(1, r, inc?.first ?: "", style = 4))
            if (inc != null) summary.append(numCell(2, r, inc.second, style = 5))
            else summary.append(strCell(2, r, "", style = 4))
            summary.append(strCell(3, r, ded?.first ?: "", style = 4))
            if (ded != null) summary.append(numCell(4, r, ded.second, style = 5))
            else summary.append(strCell(4, r, "", style = 4))
            summary.append("</row>")
            r++
        }
        summary.append("<row r=\"$r\">")
        summary.append(strCell(1, r, "应发合计", style = 6))
        summary.append(numCell(2, r, t.grossPay, style = 7))
        summary.append(strCell(3, r, "扣款合计", style = 6))
        summary.append(numCell(4, r, t.deduction + t.fixedDeductionTotal, style = 7))
        summary.append("</row>")
        r++
        summary.append("<row r=\"$r\">")
        summary.append(strCell(1, r, "实发工资", style = 6))
        summary.append(numCell(2, r, t.netPay, style = 7))
        summary.append(strCell(3, r, "", style = 6))
        summary.append(strCell(4, r, "", style = 6))
        summary.append("</row>")
        summary.append("</sheetData></worksheet>")

        // ---------- Sheet 2：每日工时明细 ----------
        val detailHeaders = listOf(
            "日期", "星期", "正常工时", "加班工时",
            "基本工资", "加班费", "绩效提成", "奖金补贴",
            "扣款", "当日工资", "备注"
        )
        val detail = StringBuilder()
        detail.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        detail.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><cols>""")
        detail.append("""<col min="1" max="1" width="14" customWidth="1"/>""")
        detail.append("""<col min="2" max="2" width="8" customWidth="1"/>""")
        detail.append("""<col min="3" max="4" width="11" customWidth="1"/>""")
        detail.append("""<col min="5" max="10" width="13" customWidth="1"/>""")
        detail.append("""<col min="11" max="11" width="30" customWidth="1"/>""")
        detail.append("""</cols><sheetData>""")

        var dr = 1
        detail.append(stringRow(dr++, "二、每日工时明细", style = 2))
        detail.append("<row r=\"$dr\">")
        detailHeaders.forEachIndexed { idx, h ->
            detail.append(strCell(idx + 1, dr, h, style = 3))
        }
        detail.append("</row>")
        dr++

        data.rows.forEach { row ->
            val ot = row.weekdayOvertimeMinutes + row.restDayOvertimeMinutes + row.holidayOvertimeMinutes
            detail.append("<row r=\"$dr\">")
            detail.append(strCell(1, dr, row.workDate, style = 8))
            detail.append(strCell(2, dr, row.weekday, style = 8))
            detail.append(numCell(3, dr, row.normalMinutes / 60.0, style = 5))
            detail.append(numCell(4, dr, ot / 60.0, style = 5))
            detail.append(numCell(5, dr, row.normalPay, style = 5))
            detail.append(numCell(6, dr, row.overtimePay, style = 5))
            detail.append(numCell(7, dr, row.pieceAndCommission, style = 5))
            detail.append(numCell(8, dr, row.bonusAndAllowance, style = 5))
            detail.append(numCell(9, dr, row.deduction, style = 5))
            detail.append(numCell(10, dr, row.totalPay, style = 5))
            detail.append(strCell(11, dr, row.notes, style = 4))
            detail.append("</row>")
            dr++
        }

        val totalOt = t.weekdayOvertimeMinutes + t.restDayOvertimeMinutes + t.holidayOvertimeMinutes
        detail.append("<row r=\"$dr\">")
        detail.append(strCell(1, dr, "合计", style = 6))
        detail.append(strCell(2, dr, "", style = 6))
        detail.append(numCell(3, dr, t.normalMinutes / 60.0, style = 7))
        detail.append(numCell(4, dr, totalOt / 60.0, style = 7))
        detail.append(numCell(5, dr, t.normalPay, style = 7))
        detail.append(numCell(6, dr, t.overtimePay, style = 7))
        detail.append(numCell(7, dr, t.pieceAndCommission, style = 7))
        detail.append(numCell(8, dr, t.bonusAndAllowance, style = 7))
        detail.append(numCell(9, dr, t.deduction, style = 7))
        detail.append(numCell(10, dr, t.totalPay, style = 7))
        detail.append(strCell(11, dr, "", style = 6))
        detail.append("</row>")
        detail.append("</sheetData></worksheet>")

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
<sheets><sheet name="工资汇总" sheetId="1" r:id="rId1"/><sheet name="每日工时明细" sheetId="2" r:id="rId2"/></sheets>
</workbook>"""

        val workbookRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/>
<Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""

        // 样式：0 默认；1 标题；2 章节标题；3 表头；4 文本边框；5 金额边框；6 合计文本；7 合计金额；8 居中边框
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
            "xl/worksheets/sheet1.xml" to summary.toString(),
            "xl/worksheets/sheet2.xml" to detail.toString()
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
            """<w:tblPr><w:tblW w:w="0" w:type="auto"/><w:tblLayout w:type="fixed"/><w:tblBorders>""" +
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
        val summaryWidths = listOf(5000, 2700, 5000, 2698)
        body.append("<w:tbl>")
        body.append(tableProps)
        body.append("<w:tblGrid>")
        summaryWidths.forEach { body.append("<w:gridCol w:w=\"$it\"/>") }
        body.append("</w:tblGrid>")
        body.append(
            tableRowSized(
                listOf("收入项目", "金额（元）", "扣款项目", "金额（元）"),
                summaryWidths,
                bold = true,
                fontSize = 16,
                aligns = listOf("left", "right", "left", "right"),
                shaded = true
            )
        )
        val summaryCount = maxOf(income.size, deduction.size, 1)
        for (i in 0 until summaryCount) {
            val inc = income.getOrNull(i)
            val ded = deduction.getOrNull(i)
            body.append(
                tableRowSized(
                    listOf(
                        inc?.first ?: "",
                        inc?.let { money(it.second) } ?: "",
                        ded?.first ?: "",
                        ded?.let { money(it.second) } ?: ""
                    ),
                    summaryWidths,
                    aligns = listOf("left", "right", "left", "right")
                )
            )
        }
        body.append(
            tableRowSized(
                listOf(
                    "应发合计", money(t.grossPay),
                    "扣款合计", money(t.deduction + t.fixedDeductionTotal)
                ),
                summaryWidths,
                bold = true,
                aligns = listOf("left", "right", "left", "right"),
                shaded = true
            )
        )
        body.append(
            tableRowSized(
                listOf("实发工资", money(t.netPay), "", ""),
                summaryWidths,
                bold = true,
                aligns = listOf("left", "right", "left", "right"),
                shaded = true
            )
        )
        body.append("</w:tbl>")
        body.append(paragraph(" "))

        // 二、每日工时明细
        body.append(paragraph("二、每日工时明细", bold = true, sizeHalfPt = 22))
        val detailWidths = listOf(1300, 650, 900, 900, 1300, 1300, 1350, 1350, 1150, 1350, 3848)
        val detailAligns = listOf(
            "center", "center", "right", "right", "right", "right",
            "right", "right", "right", "right", "left"
        )
        body.append("<w:tbl>")
        body.append(tableProps)
        body.append("<w:tblGrid>")
        detailWidths.forEach { body.append("<w:gridCol w:w=\"$it\"/>") }
        body.append("</w:tblGrid>")
        body.append(
            tableRowSized(
                headers,
                detailWidths,
                bold = true,
                fontSize = 16,
                aligns = listOf("center") + List(9) { "right" } + listOf("left"),
                shaded = true
            )
        )

        data.rows.forEach { row ->
            val overtimeMinutes = row.weekdayOvertimeMinutes +
                    row.restDayOvertimeMinutes +
                    row.holidayOvertimeMinutes
            body.append(
                tableRowSized(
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
                    ),
                    detailWidths,
                    aligns = detailAligns
                )
            )
        }

        val overtimeMinutes = t.weekdayOvertimeMinutes +
                t.restDayOvertimeMinutes +
                t.holidayOvertimeMinutes
        body.append(
            tableRowSized(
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
                detailWidths,
                bold = true,
                aligns = detailAligns,
                shaded = true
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

    private fun tableRowSized(
        cells: List<String>,
        widths: List<Int>,
        bold: Boolean = false,
        fontSize: Int = 16,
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
            "日期", "正常工时", "加班工时",
            "基本工资", "加班费", "绩效提成", "奖金补贴",
            "扣款", "当日工资", "备注"
        )
        val widths = listOf(88f, 46f, 46f, 58f, 56f, 58f, 58f, 52f, 64f, 268f)
        val aligns = listOf("left", "right", "right", "right", "right", "right", "right", "right", "right", "left")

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

        val netFillPaint = Paint().apply {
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
            val cellPaint = Paint(paint)
            cellPaint.textAlign = when (align) {
                "right" -> Paint.Align.RIGHT
                "center" -> Paint.Align.CENTER
                else -> Paint.Align.LEFT
            }
            val padding = 4f
            val maxWidth = width - padding * 2
            val tx = when (align) {
                "right" -> x + width - padding
                "center" -> x + width / 2f
                else -> x + padding
            }
            canvas.drawText(
                fitText(cellPaint, text, maxWidth),
                tx,
                rowTop + rowHeight - 4.5f,
                cellPaint
            )
        }

        fun drawGridRow(
            canvas: Canvas,
            top: Float,
            cells: List<String>,
            isHeader: Boolean,
            bold: Boolean,
            fieldAligns: List<String> = aligns,
            rowHeight: Float = 15f,
            highlight: Boolean = false
        ): Float {
            val left = margin
            val right = pageWidth - margin
            if (isHeader) {
                canvas.drawRect(left, top, right, top + rowHeight, fillPaint)
            } else if (highlight) {
                canvas.drawRect(left, top, right, top + rowHeight, netFillPaint)
            }
            var x = left
            cells.forEachIndexed { index, cell ->
                val paint = if (isHeader || bold) boldSmallPaint else smallPaint
                drawCell(
                    canvas,
                    cell,
                    x,
                    top,
                    widths[index],
                    rowHeight,
                    paint,
                    fieldAligns.getOrElse(index) { "left" }
                )
                x += widths[index]
            }
            canvas.drawRect(left, top, right, top + rowHeight, borderPaint)
            x = left
            for (i in 0 until widths.size - 1) {
                x += widths[i]
                canvas.drawLine(x, top, x, top + rowHeight, borderPaint)
            }
            return top + rowHeight
        }

        fun drawHeader(canvas: Canvas, y: Float) {
            drawGridRow(
                canvas,
                y,
                headers,
                isHeader = true,
                bold = true,
                rowHeight = 17f
            )
        }

        fun drawSummaryTable(canvas: Canvas, startY: Float): Float {
            val t = data.totals
            val income = incomeBreakdown(data)
            val deduction = deductionBreakdown(data)
            val colWidths = listOf(270f, 125f, 274f, 125f)
            val summaryAligns = listOf("left", "right", "left", "right")
            val tableLeft = margin
            val rowH = 16f
            var y = startY

            canvas.drawText("一、工资汇总表", margin, y, boldSmallPaint)
            y += 8f

            fun drawRow(
                cells: List<String>,
                isHeader: Boolean,
                bold: Boolean,
                highlight: Boolean = false
            ) {
                val right = tableLeft + colWidths.sum()
                if (isHeader) {
                    canvas.drawRect(tableLeft, y, right, y + rowH, fillPaint)
                } else if (highlight) {
                    canvas.drawRect(tableLeft, y, right, y + rowH, netFillPaint)
                }
                var x = tableLeft
                cells.forEachIndexed { index, cell ->
                    val paint = if (isHeader || bold) boldSmallPaint else smallPaint
                    drawCell(
                        canvas,
                        cell,
                        x,
                        y,
                        colWidths[index],
                        rowH,
                        paint,
                        summaryAligns[index]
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
            drawRow(
                listOf("实发工资", money(t.netPay), "", ""),
                false,
                true,
                highlight = true
            )
            return y
        }

        fun newPage(first: Boolean): Triple<PdfDocument.Page, Canvas, Float> {
            val page = document.startPage(
                PdfDocument.PageInfo.Builder(pageWidth, pageHeight, document.pages.size + 1).create()
            )
            val canvas = page.canvas
            var y = margin + 18f

            if (first) {
                titlePaint.textAlign = Paint.Align.CENTER
                val centerX = pageWidth / 2f
                if (data.company.isNotBlank()) {
                    canvas.drawText(data.company, centerX, y, titlePaint)
                    y += 18f
                }
                canvas.drawText("职工工资报表", centerX, y, titlePaint)
                y += 16f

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
            return Triple(page, canvas, y + 17f)
        }

        var firstPageInfo = newPage(true)
        var currentPage = firstPageInfo.first
        var canvas = firstPageInfo.second
        var y = firstPageInfo.third

        val lineHeight = 15f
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
                "${row.workDate} ${row.weekday}",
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
            y = drawGridRow(
                canvas,
                y,
                cells,
                isHeader = false,
                bold = false
            )
        }

        ensureSpace()

        val t = data.totals
        val overtimeMinutes = t.weekdayOvertimeMinutes +
                t.restDayOvertimeMinutes +
                t.holidayOvertimeMinutes
        val totalCells = listOf(
            "合计",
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
        y = drawGridRow(
            canvas,
            y,
            totalCells,
            isHeader = false,
            bold = true,
            highlight = true
        )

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


