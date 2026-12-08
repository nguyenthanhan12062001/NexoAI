package com.example

import com.example.automation.VbaInspector
import com.example.data.AggSpecInput
import com.example.data.DataProcessingEngine
import com.example.data.DataTransformationEngine
import com.example.data.FileVersionRepository
import com.example.data.SortSpecInput
import com.example.data.TransformStepSpec
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DataProcessingAndPipelineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var dao: FakeToolEcosystemDao
    private lateinit var versionRepo: FileVersionRepository
    private lateinit var transformEngine: DataTransformationEngine

    @Before
    fun setUp() {
        dao = FakeToolEcosystemDao()
        versionRepo = FileVersionRepository(null, dao)
        transformEngine = DataTransformationEngine(dao, versionRepo)
    }

    @Test
    fun `tabular data cleaning stats aggregation join append and multi-format export`() {
        val csvFile = File(tempFolder.root, "orders.csv").apply {
            writeText(
                """
                order_id,dept,qty,price
                1,Sales,2,100
                1,Sales,2,100
                2,Tech,3,200
                3,Sales,,150
                4,Tech,1,400
                """.trimIndent(),
            )
        }
        val deptFile = File(tempFolder.root, "depts.json").apply {
            writeText(
                """
                [
                  {"dept": "Sales", "region": "North"},
                  {"dept": "Tech", "region": "South"}
                ]
                """.trimIndent(),
            )
        }

        val raw = DataProcessingEngine.loadDataset(csvFile)
        val inspection = DataProcessingEngine.inspectDataset(raw)
        assertEquals(5, inspection.rowCount)
        assertEquals(1, inspection.duplicateRowCount)

        val deduped = DataProcessingEngine.deduplicate(raw)
        assertEquals(4, deduped.rows.size)

        val cleaned = DataProcessingEngine.cleanMissing(deduped, mode = "drop")
        assertEquals(3, cleaned.rows.size)

        val withTotal = DataProcessingEngine.addComputedColumn(cleaned, "total", "qty * price")
        val depts = DataProcessingEngine.loadDataset(deptFile)
        val joined = DataProcessingEngine.mergeJoin(withTotal, depts, "dept", "dept", "left")
        assertTrue("region" in joined.columns)

        val grouped = DataProcessingEngine.groupByAndAggregate(
            joined,
            groupColumns = listOf("region"),
            aggregations = listOf(AggSpecInput("total", "sum", "revenue")),
        )
        val sorted = DataProcessingEngine.sort(grouped, listOf(SortSpecInput("revenue", ascending = false)))
        assertEquals("South", sorted.rows[0][0]) // 3*200 + 1*400 = 1000
        assertEquals("1000", sorted.rows[0][1])
        assertEquals("North", sorted.rows[1][0]) // 2*100 = 200
        assertEquals("200", sorted.rows[1][1])

        val outXlsx = File(tempFolder.root, "summary.xlsx")
        val outJson = File(tempFolder.root, "summary.json")
        DataProcessingEngine.exportToXlsx(sorted, outXlsx, sheetName = "Regions")
        DataProcessingEngine.exportToJson(sorted, outJson)
        assertTrue(outXlsx.exists() && outXlsx.length() > 0)
        assertTrue(outJson.exists())
        val reloaded = DataProcessingEngine.loadDataset(outXlsx, "Regions")
        assertEquals(2, reloaded.rows.size)

        val appended = DataProcessingEngine.appendDatasets(sorted, sorted)
        assertEquals(4, appended.rows.size)
    }

    @Test
    fun `saved pipeline and local sqlite dataset table execute reproducibly`() = runBlocking {
        val wsDir = File(tempFolder.root, "ws_data").apply { mkdirs() }
        val inputCsv = File(wsDir, "raw_sales.csv").apply {
            writeText(
                """
                sku,qty,unit_price
                A1,2,50
                A1,2,50
                B2,0,100
                C3,4,25
                """.trimIndent(),
            )
        }

        val steps = listOf(
            TransformStepSpec(op = "deduplicate"),
            TransformStepSpec(op = "filter", column = "qty", operator = ">", value = "0"),
            TransformStepSpec(op = "computed_column", newColumn = "subtotal", expression = "qty * unit_price"),
            TransformStepSpec(op = "sort", sortBy = listOf(SortSpecInput("subtotal", ascending = false))),
        )
        transformEngine.savePipeline("ws1", "clean_sales", "Dedupe & revenue calc", steps)
        val savedList = transformEngine.listPipelines("ws1")
        assertEquals(1, savedList.size)

        val runRes = transformEngine.runSavedPipeline(
            workspaceId = "ws1",
            workspaceDir = wsDir,
            pipelineName = "clean_sales",
            inputFileName = inputCsv.name,
            outputFileName = "clean_sales.xlsx",
        )
        assertEquals(2, runRes.dataset.rows.size)
        assertTrue(File(wsDir, "clean_sales.xlsx").exists())

        val tableEntity = transformEngine.importFileToLocalTable(
            workspaceId = "ws1",
            workspaceDir = wsDir,
            fileName = "clean_sales.xlsx",
            tableName = "sales_tbl",
        )
        assertEquals(2, tableEntity.rowCount)

        val queried = transformEngine.queryLocalTable(
            workspaceId = "ws1",
            tableName = "sales_tbl",
            whereColumn = "sku",
            whereOp = "==",
            whereValue = "A1",
        )
        assertEquals(1, queried.rows.size)
        assertEquals(100.0, queried.rows.first().last().toDouble(), 0.001)
    }

    @Test
    fun `vba inspector flags desktop COM incompatibilities and suggests pipeline steps`() {
        val vbaCode = """
            Attribute VB_Name = "MonthlyMacro"
            Sub CleanAndExport()
                Dim ws As Worksheet
                Set ws = Worksheets("RawData")
                ws.Range("A1:D100").RemoveDuplicates Columns:=Array(1), Header:=xlYes
                Set fso = CreateObject("Scripting.FileSystemObject")
                ws.ExportAsFixedFormat Type:=xlTypePDF, Filename:="out.pdf"
            End Sub
        """.trimIndent()

        val report = VbaInspector.inspect(vbaCode)
        assertFalse(report.isDirectlyExecutableOnAndroid)
        assertEquals("MonthlyMacro", report.moduleName)
        assertTrue(report.procedures.any { it.contains("CleanAndExport") })
        assertTrue("RawData" in report.referencedSheets)
        assertTrue("A1:D100" in report.referencedRanges)
        assertTrue(report.desktopOnlyApis.any { it.contains("CreateObject") })
        assertTrue(report.desktopOnlyApis.any { it.contains("ExportAsFixedFormat") })
        assertTrue(report.suggestedSteps.any { it.op == "deduplicate" })
    }
}
