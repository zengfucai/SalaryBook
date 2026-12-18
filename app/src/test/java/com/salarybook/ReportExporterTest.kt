package com.salarybook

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
        assertTrue(text.contains("\"测试,备注\""))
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