package com.salarybook

import com.salarybook.data.local.PersonalProfileEntity
import com.salarybook.data.local.WorkRecordEntity
import com.salarybook.domain.report.SalarySlipExporter
import com.salarybook.domain.salary.SalaryItemConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.time.YearMonth
import java.util.zip.ZipInputStream

class SalarySlipExporterTest {

    private val personal = PersonalProfileEntity(
        id = 1L,
        name = "曾宇",
        jobTitle = "技术员",
        company = "测试公司",
        socialSecurity = 454.85,
        housingFund = 238.0,
        annuity = 100.0,
        otherDeduction = 10.0,
        fixedAllowance = 200.0,
        fixedBonus = 300.0,
        notes = "测试备注"
    )

    private val records = listOf(
        WorkRecordEntity(
            profileId = 1L,
            workDate = "2026-01-05",
            normalPay = 3000.0,
            overtimePay = 500.0,
            piecePay = 100.0,
            commissionPay = 50.0,
            bonus = 200.0,
            allowance = 100.0,
            nightAllowance = 60.0,
            deduction = 40.0,
            customIncomeValues = "",
            customDeductionValues = "",
            salaryRuleSnapshot = """{"nightAllowancePerHour":10}""",
            nightHours = 2.0,
            totalPay = 3840.0
        ),
        WorkRecordEntity(
            profileId = 1L,
            workDate = "2026-02-10",
            normalPay = 1000.0,
            overtimePay = 0.0,
            deduction = 0.0,
            totalPay = 1000.0
        )
    )

    @Test
    fun buildMonthlySlips_aggregatesRecordsAndPersonalProfile() {
        val slips = SalarySlipExporter.buildMonthlySlips(
            profileName = "默认档案",
            personalProfile = personal,
            months = listOf(YearMonth.of(2026, 1), YearMonth.of(2026, 2)),
            records = records
        )

        assertEquals(2, slips.size)

        val jan = slips[0]
        assertEquals("2026-01", jan.month)
        assertEquals("曾宇", jan.name)
        assertEquals("测试公司", jan.company)
        assertEquals("技术员", jan.jobTitle)

        assertEquals(3000.0, jan.basicPay, 0.001)
        assertEquals(150.0, jan.performancePay, 0.001)
        assertEquals(500.0, jan.bonus, 0.001)       // 记录 200 + 固定 300
        assertEquals(300.0, jan.allowance, 0.001)   // 记录 100 + 固定 200
        assertEquals(500.0, jan.overtimePay, 0.001)
        assertEquals(60.0, jan.otherIncome, 0.001)  // 夜班补贴 60

        val expectedGross = 3000.0 + 150.0 + 500.0 + 300.0 + 500.0 + 60.0
        assertEquals(expectedGross, jan.grossPay, 0.001)

        assertEquals(454.85, jan.socialSecurity, 0.001)
        assertEquals(238.0, jan.housingFund, 0.001)
        assertEquals(100.0, jan.annuity, 0.001)
        assertEquals(50.0, jan.otherDeduction, 0.001) // 记录扣款 40 + 固定 10

        val expectedDeduction = 454.85 + 238.0 + 100.0 + 50.0
        assertEquals(expectedDeduction, jan.totalDeduction, 0.001)
        assertEquals(expectedGross - expectedDeduction, jan.netPay, 0.001)

        val feb = slips[1]
        assertEquals(1000.0, feb.basicPay, 0.001)
        assertEquals(300.0, feb.bonus, 0.001)
        assertEquals(200.0, feb.allowance, 0.001)
        assertEquals(1500.0, feb.grossPay, 0.001)
        // 2 月没有记录扣款，只有个人档案固定其他扣款 10
        val febDeduction = 454.85 + 238.0 + 100.0 + 10.0
        assertEquals(febDeduction, feb.totalDeduction, 0.001)
        assertEquals(1500.0 - febDeduction, feb.netPay, 0.001)
    }

    @Test
    fun buildMonthlySlips_includesCustomFixedItems() {
        val customPersonal = personal.copy(
            customIncomeJson = "高温补贴|50",
            customDeductionJson = "工服费|120"
        )
        val slips = SalarySlipExporter.buildMonthlySlips(
            profileName = "默认档案",
            personalProfile = customPersonal,
            months = listOf(YearMonth.of(2026, 1)),
            records = records
        )
        val jan = slips.single()
        assertTrue(jan.extraIncomeItems.any { it.first == "高温补贴" && it.second == 50.0 })
        assertTrue(jan.extraDeductionItems.any { it.first == "工服费" && it.second == 120.0 })
        // 其他收入含自定义收入 50；其他扣款含记录扣款 40 + 固定其他扣款 10 + 自定义扣款 120
        assertEquals(110.0, jan.otherIncome, 0.001)
        assertEquals(170.0, jan.otherDeduction, 0.001)
        assertEquals(jan.grossPay - jan.totalDeduction, jan.netPay, 0.001)

        val csv = String(SalarySlipExporter.buildCsv(slips), Charsets.UTF_8)
        assertTrue(csv.contains("工服费"))
        assertTrue(csv.contains("高温补贴"))

        val docx = zipEntries(SalarySlipExporter.buildDocx(slips))["word/document.xml"]!!
        assertTrue(docx.contains("工服费"))
        assertTrue(docx.contains("120.00"))
    }

    @Test
    fun buildCsv_hasBomAndChineseHeaders() {
        val slips = SalarySlipExporter.buildMonthlySlips(
            "默认档案", personal, listOf(YearMonth.of(2026, 1)), records
        )
        val bytes = SalarySlipExporter.buildCsv(slips)
        assertEquals(0xEF.toByte(), bytes[0])
        assertEquals(0xBB.toByte(), bytes[1])
        assertEquals(0xBF.toByte(), bytes[2])
        val text = String(bytes, Charsets.UTF_8)
        assertTrue(text.contains("基本工资"))
        assertTrue(text.contains("实发工资"))
        assertTrue(text.contains("2026年01月"))
        assertTrue(text.contains("测试公司"))
    }

    @Test
    fun buildXlsx_andDocx_areValidZipWithExpectedEntries() {
        val slips = SalarySlipExporter.buildMonthlySlips(
            "默认档案", personal,
            listOf(YearMonth.of(2026, 1), YearMonth.of(2026, 2)),
            records
        )

        val xlsx = SalarySlipExporter.buildXlsx(slips)
        val xlsxEntries = zipEntries(xlsx)
        assertTrue(xlsxEntries.containsKey("[Content_Types].xml"))
        assertTrue(xlsxEntries.containsKey("xl/workbook.xml"))
        assertTrue(xlsxEntries.containsKey("xl/worksheets/sheet1.xml"))
        assertTrue(xlsxEntries["xl/workbook.xml"]!!.contains("工资明细单"))
        val sheetXml = xlsxEntries["xl/worksheets/sheet1.xml"]!!
        assertTrue(sheetXml.contains("工资明细单"))
        assertTrue(sheetXml.contains("2026年01月"))
        assertTrue(sheetXml.contains("2026年02月"))
        assertTrue(sheetXml.contains("基本工资"))
        assertTrue(sheetXml.contains("实发工资"))

        val docx = SalarySlipExporter.buildDocx(slips)
        val docxEntries = zipEntries(docx)
        assertTrue(docxEntries.containsKey("word/document.xml"))
        val documentXml = docxEntries["word/document.xml"]!!
        assertTrue(documentXml.contains("工资明细单"))
        assertTrue(documentXml.contains("实发工资"))
        assertTrue(documentXml.contains("测试公司"))
        assertTrue(documentXml.contains("2F5597"))
        assertTrue(documentXml.contains("2026年02月"))
    }

    private fun zipEntries(bytes: ByteArray): Map<String, String> {
        val result = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                result[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
                entry = zip.nextEntry
            }
        }
        return result
    }
}

class SalaryItemConfigTest {
    @Test
    fun blankMeansAllEnabled() {
        val keys = SalaryItemConfig.parseEnabled("")
        assertEquals(SalaryItemConfig.BUILT_IN.size, keys.size)
        assertEquals("", SalaryItemConfig.serializeEnabled(keys))
    }

    @Test
    fun disabledSentinelAndRoundTrip() {
        assertEquals(emptySet<String>(), SalaryItemConfig.parseEnabled("-"))
        assertEquals("-", SalaryItemConfig.serializeEnabled(emptySet()))

        val subset = setOf("bonus", "deduction")
        val serialized = SalaryItemConfig.serializeEnabled(subset)
        assertEquals(subset, SalaryItemConfig.parseEnabled(serialized))
    }
}