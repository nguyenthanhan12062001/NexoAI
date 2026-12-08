package com.example

import com.example.office.KotlinOoxmlEngine
import com.example.office.XlsxFormulaEngine
import com.example.office.XlsxProEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class XlsxFormulaAndProEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `create multi-sheet workbook with validations charts conditional rules and named ranges`() {
        val outFile = File(tempFolder.root, "finance_report.xlsx")
        val spec = """
            {
              "namedRanges": {
                "TaxRate": "Config!${'$'}B${'$'}2"
              },
              "sheets": [
                {
                  "name": "Config",
                  "columns": ["Key", "Value"],
                  "formats": ["text", "percent"],
                  "rows": [
                    ["Tax", 0.1]
                  ]
                },
                {
                  "name": "Sales",
                  "titleBanner": "Q1 Sales Report",
                  "columns": ["SKU", "Category", "Qty", "Price", "Gross", "Tax", "Status"],
                  "formats": ["text", "text", "integer", "decimal", "decimal", "decimal", "text"],
                  "freezeHeader": true,
                  "autoFilter": true,
                  "rows": [
                    ["A1", "Hardware", 10, 100, "=C3*D3", "=E3*TaxRate", "=IF(E3>=500,\"OK\",\"LOW\")"],
                    ["B2", "Software", 5, 50, "=C4*D4", "=E4*TaxRate", "=IF(E4>=500,\"OK\",\"LOW\")"],
                    ["C3", "Hardware", 2, 300, "=C5*D5", "=E5*TaxRate", "=IF(E5>=500,\"OK\",\"LOW\")"]
                  ],
                  "validations": [
                    { "range": "B3:B5", "list": ["Hardware", "Software", "Services"] }
                  ],
                  "conditionalRules": [
                    { "range": "E3:E5", "operator": "lessThan", "formula": "500" }
                  ],
                  "chart": {
                    "type": "bar",
                    "title": "Sales by SKU",
                    "catRange": "A3:A5",
                    "valRange": "E3:E5",
                    "series": "Gross"
                  }
                },
                {
                  "name": "Summary",
                  "columns": ["Metric", "Value"],
                  "formats": ["text", "decimal"],
                  "rows": [
                    ["HardwareTotal", "=SUMIF(Sales!B3:B5,\"Hardware\",Sales!E3:E5)"],
                    ["HardwareBigTotal", "=SUMIFS(Sales!E3:E5,Sales!B3:B5,\"Hardware\",Sales!C3:C5,\">=5\")"],
                    ["HardwareAvg", "=AVERAGEIFS(Sales!E3:E5,Sales!B3:B5,\"Hardware\")"],
                    ["HardwareCount", "=COUNTIFS(Sales!B3:B5,\"Hardware\")"],
                    ["LookupB2", "=VLOOKUP(\"B2\",Sales!A3:E5,5,FALSE)"],
                    ["XLookupC3", "=XLOOKUP(\"C3\",Sales!A3:A5,Sales!D3:D5,\"NONE\")"],
                    ["IndexMatch", "=INDEX(Sales!B3:B5,MATCH(\"B2\",Sales!A3:A5,0))"],
                    ["AndOr", "=IF(AND(TRUE,OR(FALSE,1=1)),\"PASS\",\"FAIL\")"]
                  ]
                }
              ]
            }
        """.trimIndent()

        val createAudit = XlsxProEngine.createWorkbookFromJsonSpec(spec, outFile)
        assertTrue(outFile.exists())
        assertTrue("Expected zero audit errors on creation, got ${createAudit.issues}", createAudit.issues.isEmpty())

        val inspection = XlsxProEngine.inspectWorkbookStructure(outFile)
        assertEquals(3, inspection.sheets.size)
        assertEquals(1, inspection.chartCount)
        assertEquals("Config!\$B\$2", inspection.namedRanges["TaxRate"])

        val salesInspect = inspection.sheets.first { it.name == "Sales" }
        assertTrue(salesInspect.hasAutoFilter)
        assertTrue(salesInspect.hasFrozenHeader)
        assertEquals(1, salesInspect.dataValidationCount)
        assertEquals(1, salesInspect.conditionalFormattingCount)

        // Verify evaluated formula values across sheets & named ranges
        assertEquals("1000", XlsxFormulaEngine.evaluateCell(outFile, "Sales", "E3"))
        assertEquals("100", XlsxFormulaEngine.evaluateCell(outFile, "Sales", "F3"))
        assertEquals("OK", XlsxFormulaEngine.evaluateCell(outFile, "Sales", "G3"))
        assertEquals("LOW", XlsxFormulaEngine.evaluateCell(outFile, "Sales", "G4"))

        // Summary is titleBanner-less so row 1 = header, rows 2..9 = metrics
        assertEquals("1600", XlsxFormulaEngine.evaluateCell(outFile, "Summary", "B2")) // HardwareTotal = 1000 + 600
        assertEquals("1000", XlsxFormulaEngine.evaluateCell(outFile, "Summary", "B3")) // HardwareBigTotal (Qty >= 5)
        assertEquals("800", XlsxFormulaEngine.evaluateCell(outFile, "Summary", "B4"))  // HardwareAvg = (1000+600)/2
        assertEquals("2", XlsxFormulaEngine.evaluateCell(outFile, "Summary", "B5"))    // HardwareCount = 2
        assertEquals("250", XlsxFormulaEngine.evaluateCell(outFile, "Summary", "B6"))  // VLOOKUP("B2", ..., FALSE)
        assertEquals("300", XlsxFormulaEngine.evaluateCell(outFile, "Summary", "B7"))  // XLOOKUP("C3")
        assertEquals("Software", XlsxFormulaEngine.evaluateCell(outFile, "Summary", "B8")) // INDEX/MATCH
        assertEquals("PASS", XlsxFormulaEngine.evaluateCell(outFile, "Summary", "B9"))

        // Update cell, recalculate & re-read
        KotlinOoxmlEngine.setXlsxCell(outFile, sheetIndex = 1, cellRef = "C4", value = "20", kind = "number")
        val updatedAudit = XlsxFormulaEngine.auditWorkbook(outFile, recalculate = true)
        assertTrue(updatedAudit.issues.isEmpty())
        assertEquals("1000", XlsxFormulaEngine.evaluateCell(outFile, "Sales", "E4"))
        assertEquals("1000", XlsxFormulaEngine.evaluateCell(outFile, "Summary", "B6"))
        assertEquals("OK", XlsxFormulaEngine.evaluateCell(outFile, "Sales", "G4"))

        val grid = XlsxProEngine.readSheetAsGrid(outFile, "Summary")
        assertTrue(grid.isNotEmpty())
        val charts = XlsxProEngine.parseChartsForPreview(outFile)
        assertEquals(1, charts.size)
        assertEquals("Sales by SKU", charts.first().title)
    }

    @Test
    fun `unsupported formula function reports NAME error cleanly instead of faking success`() {
        val outFile = File(tempFolder.root, "unsupported.xlsx")
        KotlinOoxmlEngine.createXlsxFromRows(
            rows = listOf(
                listOf("Input", "Result"),
                listOf("10", "=WEBSERVICE(\"https://example.com\")"),
            ),
            outFile = outFile,
            sheetName = "Test",
        )
        val audit = XlsxFormulaEngine.auditWorkbook(outFile, recalculate = true)
        assertFalse(audit.issues.isEmpty())
        assertTrue("Expected WEBSERVICE in unsupportedFunctions", "WEBSERVICE" in audit.unsupportedFunctions)
        assertTrue(audit.issues.first().contains("#NAME?"))
        assertTrue(XlsxFormulaEngine.getSupportedFunctions().containsAll(listOf("SUM", "SUMIFS", "VLOOKUP", "XLOOKUP", "AVERAGEIFS")))
    }
}
