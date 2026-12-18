package com.salarybook

import com.salarybook.data.local.PersonalProfileEntity
import com.salarybook.data.local.WorkRecordEntity
import com.salarybook.domain.report.ReportExportData
import com.salarybook.domain.report.ReportExporter
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import java.io.ByteArrayInputStream
import java.time.LocalDate
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

class ReportExporterTest {

    private fun sampleData(): ReportExportData {
        val record = WorkRecordEntity(
            id = 1,
            profileId = 1,
            workDate = "2026-12-01",
            normalMinutes = 480,
            overtimeMinutes = 60,
            overtimeType = "WEEKDAY",
            normalPay = 100.0,
            overtimePay = 20.0,
            deduction = 200.0,
            totalPay = -80.0,
            notes = "测试,备注"
        )

        return ReportExporter.buildData(
            profileName = "测试档案",
            startDate = LocalDate.of(2026, 12, 1),
            endDate = LocalDate.of(2026, 12, 31),
            records = listOf(record)
        )
    }

    @Test
    fun exportCsv_containsBomAndNegativePay() {
        val bytes = ReportExporter.buildCsv(sampleData())

        assertTrue(bytes[0] == 0xEF.toByte())
        assertTrue(bytes[1] == 0xBB.toByte())
        assertTrue(bytes[2] == 0xBF.toByte())

        val text = String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        assertTrue(text.contains("2026-12-01"))
        assertTrue(text.contains("-80.00"))
        assertTrue(text.contains("一、工资构成表"))
        assertTrue(text.contains("二、工时统计表"))
        assertTrue(text.contains("工作天数"))
        assertTrue(!text.contains("每日工时明细"))
    }

    @Test
    fun exportXlsx_isValidZipWithWellFormedXml() {
        val entries = readAndValidateZip(ReportExporter.buildXlsx(sampleData()))

        assertTrue(entries.contains("[Content_Types].xml"))
        assertTrue(entries.contains("_rels/.rels"))
        assertTrue(entries.contains("xl/workbook.xml"))
        assertTrue(entries.contains("xl/worksheets/sheet1.xml"))
    }

    @Test
    fun exportDocx_isValidZipWithWellFormedXml() {
        val entries = readAndValidateZip(ReportExporter.buildDocx(sampleData()))

        assertTrue(entries.contains("[Content_Types].xml"))
        assertTrue(entries.contains("_rels/.rels"))
        assertTrue(entries.contains("word/document.xml"))
    }

    @Test
    fun reportData_linksPersonalProfileByMonthCount() {
        val record = WorkRecordEntity(
            id = 1,
            profileId = 1,
            workDate = "2026-12-01",
            normalPay = 100.0,
            overtimePay = 20.0,
            deduction = 200.0,
            totalPay = -80.0
        )
        val personal = PersonalProfileEntity(
            socialSecurity = 400.0,
            housingFund = 200.0,
            annuity = 100.0,
            otherDeduction = 10.0,
            fixedAllowance = 50.0,
            fixedBonus = 80.0,
            customIncomeJson = "高温补贴|30",
            customDeductionJson = "工服费|20"
        )

        val monthData = ReportExporter.buildData(
            profileName = "测试档案",
            startDate = LocalDate.of(2026, 12, 1),
            endDate = LocalDate.of(2026, 12, 31),
            records = listOf(record),
            personalProfile = personal
        )
        // 1 个月：固定收入 130 + 自定义收入 30，固定扣款 710 + 自定义扣款 20，记录实得 -80
        assertTrue(kotlin.math.abs(monthData.totals.fixedIncomeTotal - 160.0) < 0.001)
        assertTrue(kotlin.math.abs(monthData.totals.fixedDeductionTotal - 730.0) < 0.001)
        assertTrue(kotlin.math.abs(monthData.totals.netPay - (-80.0 + 160.0 - 730.0)) < 0.001)

        val quarterData = ReportExporter.buildData(
            profileName = "测试档案",
            startDate = LocalDate.of(2026, 10, 1),
            endDate = LocalDate.of(2026, 12, 31),
            records = listOf(record),
            personalProfile = personal
        )
        // 季度期间只有 12 月有工时记录，固定项目只按有记录的 1 个月计入
        assertTrue(kotlin.math.abs(quarterData.totals.fixedMonths - 1) < 0.001)
        assertTrue(kotlin.math.abs(quarterData.totals.fixedBonus - 80.0) < 0.001)
        assertTrue(kotlin.math.abs(quarterData.totals.socialSecurity - 400.0) < 0.001)
        assertTrue(kotlin.math.abs(quarterData.totals.netPay - (-80.0 + 160.0 - 730.0)) < 0.001)
        assertTrue(quarterData.totals.extraIncomeItems.any { it.first == "高温补贴" })
        assertTrue(quarterData.totals.extraDeductionItems.any { it.first == "工服费" })

        val csv = String(ReportExporter.buildCsv(quarterData), Charsets.UTF_8)
        assertTrue(csv.contains("一、工资构成表"))
        assertTrue(csv.contains("社保"))
        assertTrue(csv.contains("工服费"))
        assertTrue(csv.contains("高温补贴"))
        assertTrue(csv.contains("应发合计"))
        assertTrue(csv.contains("实发合计"))
        assertTrue(csv.contains("二、工时统计表"))

        // 季度内 10 月、12 月都有工时记录，固定项目按 2 个月计入
        val secondRecord = record.copy(
            id = 2,
            workDate = "2026-10-15"
        )
        val multiMonth = ReportExporter.buildData(
            profileName = "测试档案",
            startDate = LocalDate.of(2026, 10, 1),
            endDate = LocalDate.of(2026, 12, 31),
            records = listOf(record, secondRecord),
            personalProfile = personal
        )
        assertTrue(kotlin.math.abs(multiMonth.totals.fixedMonths - 2) < 0.001)
        assertTrue(kotlin.math.abs(multiMonth.totals.socialSecurity - 800.0) < 0.001)

        // 没有任何工时记录时，不计入个人档案固定项目
        val empty = ReportExporter.buildData(
            profileName = "测试档案",
            startDate = LocalDate.of(2026, 12, 1),
            endDate = LocalDate.of(2026, 12, 31),
            records = emptyList(),
            personalProfile = personal
        )
        assertTrue(empty.totals.fixedMonths == 0)
        assertTrue(empty.totals.socialSecurity == 0.0)
        assertTrue(empty.totals.netPay == 0.0)
    }

    private fun readAndValidateZip(bytes: ByteArray): Set<String> {
        val names = mutableSetOf<String>()
        val zip = ZipInputStream(ByteArrayInputStream(bytes))

        var entry = zip.nextEntry
        while (entry != null) {
            names += entry.name
            val content = zip.readBytes()
            if (entry.name.endsWith(".xml") || entry.name.endsWith(".rels")) {
                val document: Document = DocumentBuilderFactory.newInstance()
                    .newDocumentBuilder()
                    .parse(ByteArrayInputStream(content))
                assertTrue(document.documentElement != null)
            }
            entry = zip.nextEntry
        }
        zip.close()
        return names
    }
}