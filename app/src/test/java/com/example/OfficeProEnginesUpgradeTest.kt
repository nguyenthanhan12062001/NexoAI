package com.example

import com.example.office.DocxProEngine
import com.example.office.KotlinOoxmlEngine
import com.example.office.PptxProEngine
import com.example.office.XlsxFormulaEngine
import com.example.office.XlsxProEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipInputStream

class OfficeProEnginesUpgradeTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun readZipTextEntries(file: File): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        ZipInputStream(file.inputStream().buffered()).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                result[entry.name] = zis.readBytes().toString(Charsets.UTF_8)
            }
        }
        return result
    }

    @Test
    fun `xlsx pro builds themed kpi dashboard with multi-series charts dataBar and colorScale`() {
        val outFile = File(tempFolder.root, "executive_dashboard.xlsx")
        val spec = """
            {
              "theme": "emerald",
              "sheets": [
                {
                  "name": "Revenue",
                  "titleBanner": "Bao cao Doanh thu 2026",
                  "subtitle": "Dashboard theo doi theo quy",
                  "landscape": true,
                  "showGridLines": false,
                  "kpis": [
                    { "label": "Tong Doanh thu", "value": "=SUM(B7:C10)", "format": "vnd_symbol" },
                    { "label": "Tang truong", "value": 0.185, "format": "percent" },
                    { "label": "So quy", "value": 4, "format": "integer" }
                  ],
                  "columns": ["Quy", "Thuc te", "Ke hoach", "Vuot muc"],
                  "formats": ["text", "vnd_symbol", "vnd_symbol", "percent"],
                  "colAlignments": ["center", "right", "right", "right"],
                  "rows": [
                    ["Q1", 1200000, 1000000, "=(B7-C7)/C7"],
                    ["Q2", 1450000, 1300000, "=(B8-C8)/C8"],
                    ["Q3", 1100000, 1250000, "=(B9-C9)/C9"],
                    ["Q4", 1800000, 1600000, "=(B10-C10)/C10"]
                  ],
                  "alerts": [
                    { "range": "B7:B10", "type": "dataBar", "color": "#059669" },
                    { "range": "C7:C10", "type": "colorScale" },
                    { "range": "D7:D10", "type": "cellIs", "operator": "greaterThan", "formula": "0.1", "style": "green" },
                    { "range": "D7:D10", "type": "cellIs", "operator": "lessThan", "formula": "0", "style": "amber" }
                  ],
                  "charts": [
                    {
                      "type": "bar",
                      "title": "Thuc te vs Ke hoach",
                      "categoriesRange": "A7:A10",
                      "showDataLabels": true,
                      "series": [
                        { "name": "Thuc te", "valuesRange": "B7:B10", "color": "059669" },
                        { "name": "Ke hoach", "valuesRange": "C7:C10", "color": "2563EB" }
                      ]
                    },
                    {
                      "type": "doughnut",
                      "title": "Ty trong Doanh thu",
                      "categoriesRange": "A7:A10",
                      "valuesRange": "B7:B10",
                      "seriesName": "Thuc te"
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val audit = XlsxProEngine.createWorkbookFromJsonSpec(spec, outFile)
        assertTrue(outFile.exists())
        assertTrue("Expected zero audit errors, got ${audit.issues}", audit.issues.isEmpty())

        val entries = readZipTextEntries(outFile)
        val sheetXml = entries["xl/worksheets/sheet1.xml"] ?: error("Missing sheet1.xml")
        val stylesXml = entries["xl/styles.xml"] ?: error("Missing styles.xml")

        assertTrue(entries.containsKey("xl/charts/chart1.xml"))
        assertTrue(entries.containsKey("xl/charts/chart2.xml"))
        assertTrue(entries["xl/charts/chart2.xml"]!!.contains("<c:doughnutChart"))
        assertTrue(sheetXml.contains("""showGridLines="0""""))
        assertTrue(sheetXml.contains("""orientation="landscape""""))
        assertTrue(sheetXml.contains("<dataBar>"))
        assertTrue(sheetXml.contains("<colorScale>"))
        assertTrue(stylesXml.contains("<dxfs"))

        // KPI cell formula evaluation: B7:C10 = 1200000+1000000 + 1450000+1300000 + 1100000+1250000 + 1800000+1600000 = 10700000
        assertEquals("10700000", XlsxFormulaEngine.evaluateCell(outFile, "Revenue", "A4"))

        val charts = XlsxProEngine.parseChartsForPreview(outFile)
        assertEquals(2, charts.size)
        assertEquals("bar", charts[0].chartType)
        assertEquals("Thuc te", charts[0].seriesName)
        assertEquals(1, charts[0].extraSeries.size)
        assertEquals("Ke hoach", charts[0].extraSeries.first().name)
        assertEquals("doughnut", charts[1].chartType)
    }

    @Test
    fun `docx pro builds executive cover callouts code blocks checklists and repeating table headers`() {
        val outFile = File(tempFolder.root, "executive_proposal.docx")
        val md = """
            [[COVER: DE AN CHUYEN DOI SO 2026 | Lo trinh trien khai nen tang AI noi bo | Phong Chuyen doi so • Thang 12/2026]]

            # 1. Tong quan du an

            Du an su dung `Kotlin` va ~~he thong cu~~ cap nhat tai [Trang chu](https://example.com).

            > [!SUCCESS] Diem nhan hieu qua
            > Tiet kiem 42% thoi gian xu ly van ban hanh chinh.

            > [!WARNING] Luu y bao mat
            > Khong chia se khoa API ra ben ngoai he thong.

            - [x] Hoan thanh khao sat ha tang
            - [ ] Nghiem thu giai doan 1

            ```kotlin
            fun deployCheck(): Boolean = true
            ```

            | Hang muc | Tien do | Ngan sach |
            | :--- | :---: | ---: |
            | Ha tang | 100% | 500.000.000 d |
            | Dao tao | 80% | 120.000.000 d |
            | Tong cong | 90% | 620.000.000 d |
        """.trimIndent()

        DocxProEngine.createProDocx(
            markdown = md,
            outFile = outFile,
            presetId = "executive",
            headerText = "NexoAI Executive Brief",
            footerText = "Confidential",
            showPageNumbers = true,
            landscape = true,
        )
        assertTrue(outFile.exists())

        val entries = readZipTextEntries(outFile)
        val docXml = entries["word/document.xml"] ?: error("Missing word/document.xml")

        assertTrue(entries.containsKey("word/header_first.xml"))
        assertTrue(entries.containsKey("word/footer_first.xml"))
        assertTrue(docXml.contains("<w:titlePg/>"))
        assertTrue(docXml.contains("""w:orient="landscape""""))
        assertTrue(docXml.contains("<w:tblHeader/>"))
        assertTrue(docXml.contains("<w:cantSplit/>"))

        val extracted = KotlinOoxmlEngine.readDocxText(outFile)
        assertTrue(extracted.contains("DE AN CHUYEN DOI SO 2026"))
        assertTrue(extracted.contains("☑"))
        assertTrue(extracted.contains("☐"))
        assertTrue(extracted.contains("fun deployCheck(): Boolean = true"))
        assertTrue(extracted.contains("Diem nhan hieu qua"))
    }

    @Test
    fun `pptx pro builds midnight deck with section quote bento grid native chart and speaker notes`() {
        val outFile = File(tempFolder.root, "strategy_deck.pptx")
        val md = """
            # Chien luoc tang truong 2026
            ## Ke hoach mo rong thi truong Dong Nam A
            Ban dieu hanh • Q4/2026

            ::notes Chao mung hoi dong quan tri den voi bai trinh bay chien luoc.

            ---
            [section] 01
            # Phan tich thi truong
            Co hoi tang truong va dinh vi san pham

            ---
            [quote]
            # Chuyen doi so khong chi la cong nghe, ma la toc do phuc vu khach hang.
            -- Giam doc San pham, 2026

            ---
            # Phan tich SWOT 2x2

            ### Diem manh
            - Nen tang mobile muot ma
            - Chi phi van hanh thap

            ### Diem yeu
            - Do phu thuong hieu moi
            - Thieu nhan su ban hang

            ### Co hoi
            - Thi truong AI tang 38%
            - Nhu cau van phong so cao

            ### Thach thuc
            - Canh tranh gia gay gat
            - Thay doi hanh vi nguoi dung

            ---
            # Doanh thu theo quy

            ::chart bar | Doanh thu (Ty VND)
            - Q1 | 12.5
            - Q2 | 16.8
            - Q3 | 19.2
            - Q4 | 24.6

            ::insights
            - Q4 tang 96% so voi Q1 nho goi Enterprise
            - Bien loi nhuan rong dat 28%

            ::notes Nhan manh muc tang truong dot bien trong Quy 4.
        """.trimIndent()

        val slideCount = PptxProEngine.createProPptx(
            markdown = md,
            outFile = outFile,
            themeId = "midnight",
            footerLabel = "NexoAI Strategy Deck",
        )
        assertEquals(5, slideCount)
        assertTrue(outFile.exists())

        val entries = readZipTextEntries(outFile)
        assertTrue(entries.containsKey("ppt/charts/chart1.xml"))
        assertTrue(entries.any { it.key.startsWith("ppt/notesSlides/notesSlide") })
        assertTrue(entries["ppt/slides/slide5.xml"]!!.contains("<p:graphicFrame>"))

        val previewCards = PptxProEngine.parsePptxForPreview(outFile)
        assertEquals(5, previewCards.size)
        assertEquals("cover", previewCards[0].layoutHint)
        assertTrue(previewCards[0].speakerNotes.contains("hoi dong quan tri"))

        assertEquals("section", previewCards[1].layoutHint)
        assertEquals("quote", previewCards[2].layoutHint)

        assertEquals("bento", previewCards[3].layoutHint)
        assertEquals(4, previewCards[3].bentoCards.size)

        assertEquals("chart", previewCards[4].layoutHint)
        assertNotNull(previewCards[4].chartData)
        assertEquals("bar", previewCards[4].chartData?.chartType)
        assertEquals(4, previewCards[4].chartData?.values?.size)
        assertTrue(previewCards[4].speakerNotes.contains("Quy 4"))
    }
}
