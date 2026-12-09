package com.example

import com.example.agent.WorkflowOrchestrator
import com.example.automation.AutomationEngine
import com.example.data.DataProcessingEngine
import com.example.data.DataTransformationEngine
import com.example.data.FileVersionRepository
import com.example.data.MemoryRepository
import com.example.data.SkillPluginRepository
import com.example.data.TabularDataset
import com.example.data.TransformStepSpec
import com.example.data.db.PluginDao
import com.example.data.db.PluginEntity
import com.example.office.DocxProEngine
import com.example.office.KotlinOoxmlEngine
import com.example.office.OfficeCliExecutor
import com.example.office.PdfEngine
import com.example.office.PptxProEngine
import com.example.office.XlsxFormulaEngine
import com.example.office.XlsxProEngine
import com.example.tools.BuiltinToolRegistrar
import com.example.tools.ExecutionStatus
import com.example.tools.ToolExecutionContext
import com.example.tools.ToolExecutionManager
import com.example.tools.ToolRegistry
import com.example.tools.ToolRouter
import com.example.web.WebFetcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import androidx.room.Room
import com.example.data.WorkspaceRepository
import com.example.data.db.AppDatabase
import org.robolectric.Robolectric
import org.robolectric.shadows.ShadowContentResolver
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ToolUpgradesVerificationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var appCtx: android.content.Context
    private lateinit var wsDir: File
    private lateinit var dao: FakeToolEcosystemDao
    private lateinit var versionRepo: FileVersionRepository
    private lateinit var dataTransform: DataTransformationEngine
    private lateinit var registry: ToolRegistry
    private lateinit var executionManager: ToolExecutionManager
    private lateinit var pluginDao: InMemoryPluginDao
    private lateinit var skillPluginRepo: SkillPluginRepository

    private class InMemoryPluginDao : PluginDao {
        private val items = LinkedHashMap<String, PluginEntity>()
        private val flow = MutableStateFlow<List<PluginEntity>>(emptyList())

        override fun observeAll(): Flow<List<PluginEntity>> = flow
        override suspend fun getAll(): List<PluginEntity> = items.values.toList()
        override suspend fun getEnabled(): List<PluginEntity> = items.values.filter { it.isEnabled }
        override suspend fun getById(id: String): PluginEntity? = items[id]
        override suspend fun upsert(plugin: PluginEntity) {
            items[plugin.id] = plugin
            flow.value = items.values.toList()
        }
        override suspend fun insertIgnore(plugins: List<PluginEntity>) {
            plugins.forEach { if (!items.containsKey(it.id)) items[it.id] = it }
            flow.value = items.values.toList()
        }
        override suspend fun setEnabled(id: String, enabled: Boolean, updatedAt: Long) {
            items[id]?.let {
                items[id] = it.copy(isEnabled = enabled, updatedAt = updatedAt)
                flow.value = items.values.toList()
            }
        }
        override suspend fun deleteById(id: String) {
            items.remove(id)
            flow.value = items.values.toList()
        }
    }

    @Before
    fun setUp() {
        appCtx = RuntimeEnvironment.getApplication()
        wsDir = File(tempFolder.root, "ws_upgrades").apply { mkdirs() }
        dao = FakeToolEcosystemDao()
        versionRepo = FileVersionRepository(appCtx, dao)
        val officeCli = OfficeCliExecutor(appCtx, versionRepo)
        val okHttp = OkHttpClient()
        dataTransform = DataTransformationEngine(dao, versionRepo)
        val automation = AutomationEngine(appCtx, dataTransform, versionRepo)
        pluginDao = InMemoryPluginDao()
        skillPluginRepo = SkillPluginRepository(TestStubs.stubSkillDao(), pluginDao)

        registry = ToolRegistry(dao)
        executionManager = ToolExecutionManager(registry, dao)
        val orchestrator = WorkflowOrchestrator(dao, executionManager)

        BuiltinToolRegistrar.registerAll(
            registry = registry,
            appContext = appCtx,
            officeCli = officeCli,
            memoryRepository = MemoryRepository(TestStubs.stubMemoryDao()),
            webFetcher = WebFetcher(okHttp),
            skillPluginRepository = skillPluginRepo,
            httpClient = okHttp,
            fileVersionRepository = versionRepo,
            dataTransformationEngine = dataTransform,
            automationEngine = automation,
            workflowOrchestratorProvider = { orchestrator },
        )
    }

    private fun ctx() = ToolExecutionContext(
        workspaceId = "ws_upgrades",
        workspaceDir = wsDir,
        sessionId = "sess_upgrades",
        context = appCtx,
    )

    @Test
    fun `cluster 1 pdf page operations and search work via pdf_document_tool`() = runBlocking {
        val pdfFile = File(wsDir, "multi.pdf")
        val longBody = (1..140).joinToString("\n") { idx ->
            when (idx) {
                2 -> "PageOneMarker alpha content"
                65 -> "PageTwoMarker beta content"
                130 -> "PageThreeMarker gamma final keyword"
                else -> "Line $idx filler paragraph for multi page pagination verification in NexoAI PDF engine."
            }
        }
        PdfEngine.createFromText(appCtx, pdfFile, longBody, title = "MultiPage")
        val initialCount = PdfEngine.getPageCount(pdfFile)
        assertTrue("Expected at least 3 pages, got $initialCount", initialCount >= 3)

        val numRes = executionManager.execute(
            "pdf_document_tool",
            """{"action":"add_page_numbers","file":"multi.pdf","position":"bottom_right","number_format":"P{page}/{total}"}""",
            ctx(),
        )
        assertEquals(numRes.output, ExecutionStatus.COMPLETED, numRes.status)

        val rotRes = executionManager.execute(
            "pdf_document_tool",
            """{"action":"rotate_pages","file":"multi.pdf","pages":"2","degrees":90}""",
            ctx(),
        )
        assertEquals(rotRes.output, ExecutionStatus.COMPLETED, rotRes.status)

        val searchRes = executionManager.execute(
            "pdf_document_tool",
            """{"action":"search","file":"multi.pdf","query":"PageThreeMarker"}""",
            ctx(),
        )
        assertEquals(searchRes.output, ExecutionStatus.COMPLETED, searchRes.status)
        assertTrue(searchRes.output.contains("PageThreeMarker"))

        val reorderRes = executionManager.execute(
            "pdf_document_tool",
            """{"action":"reorder_pages","file":"multi.pdf","output_file":"reordered.pdf","page_order":[3,1,2]}""",
            ctx(),
        )
        assertEquals(reorderRes.output, ExecutionStatus.COMPLETED, reorderRes.status)
        assertEquals(3, PdfEngine.getPageCount(File(wsDir, "reordered.pdf")))

        val delRes = executionManager.execute(
            "pdf_document_tool",
            """{"action":"delete_pages","file":"reordered.pdf","pages":"2"}""",
            ctx(),
        )
        assertEquals(delRes.output, ExecutionStatus.COMPLETED, delRes.status)
        assertEquals(2, PdfEngine.getPageCount(File(wsDir, "reordered.pdf")))
    }

    @Test
    fun `cluster 1 docx fill_template replace across split runs and mail_merge work`() = runBlocking {
        // Construct a valid minimal DOCX with split <w:r><w:t> runs and a header placeholder
        val tplFile = File(wsDir, "contract_tpl.docx")
        ZipOutputStream(tplFile.outputStream()).use { zos ->
            fun putXml(name: String, xml: String) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(xml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            putXml(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                  <Default Extension="xml" ContentType="application/xml"/>
                  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
                  <Override PartName="/word/header1.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.header+xml"/>
                </Types>""".trimIndent(),
            )
            putXml(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
                </Relationships>""".trimIndent(),
            )
            putXml(
                "word/_rels/document.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rIdHdr" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/header" Target="header1.xml"/>
                </Relationships>""".trimIndent(),
            )
            putXml(
                "word/header1.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <w:hdr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:p><w:r><w:t>Tháng {{Month}}</w:t></w:r></w:p>
                </w:hdr>""".trimIndent(),
            )
            putXml(
                "word/document.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:body>
                    <w:p>
                      <w:r><w:t>Kính gửi </w:t></w:r>
                      <w:r><w:t>{{Cus</w:t></w:r>
                      <w:r><w:t>tomer}}</w:t></w:r>
                      <w:r><w:t> - Số tiền: [Amount]</w:t></w:r>
                    </w:p>
                    <w:p><w:r><w:t>OldTerm split </w:t></w:r><w:r><w:t>targetPhrase</w:t></w:r></w:p>
                  </w:body>
                </w:document>""".trimIndent(),
            )
        }

        val fillRes = executionManager.execute(
            "word_document_tool",
            """{"action":"fill_template","template_file":"contract_tpl.docx","file":"contract_filled.docx","data":{"Customer":"Cong ty ABC","Amount":"500 USD","Month":"12/2026"}}""",
            ctx(),
        )
        assertEquals(fillRes.output, ExecutionStatus.COMPLETED, fillRes.status)

        val filledDoc = File(wsDir, "contract_filled.docx")
        val filledMd = KotlinOoxmlEngine.readDocxMarkdown(filledDoc)
        assertTrue(filledMd.contains("Cong ty ABC"))
        assertTrue(filledMd.contains("500 USD"))
        assertFalse(filledMd.contains("{{Customer}}"))

        // Verify header placeholder was replaced as well
        val headerText = java.util.zip.ZipFile(filledDoc).use { zf ->
            zf.getEntry("word/header1.xml")?.let { zf.getInputStream(it).bufferedReader().readText() }.orEmpty()
        }
        assertTrue(headerText.contains("12/2026"))

        // Verify split-run replace
        val repRes = executionManager.execute(
            "word_document_tool",
            """{"action":"replace","file":"contract_filled.docx","find":"OldTerm split targetPhrase","replace":"NewClauseVerified"}""",
            ctx(),
        )
        assertEquals(repRes.output, ExecutionStatus.COMPLETED, repRes.status)
        assertTrue(KotlinOoxmlEngine.readDocxMarkdown(filledDoc).contains("NewClauseVerified"))

        // Verify mail_merge from XLSX
        val xlsxData = File(wsDir, "recipients.xlsx")
        XlsxProEngine.createStyledSingleSheet(
            rows = listOf(
                listOf("Customer", "Amount", "Month"),
                listOf("Minh Anh", "100 USD", "01"),
                listOf("Quoc Bao", "200 USD", "02"),
            ),
            outFile = xlsxData,
            sheetName = "List",
        )
        val mergeRes = executionManager.execute(
            "word_document_tool",
            """{"action":"mail_merge","file":"contract_tpl.docx","data_file":"recipients.xlsx","prefix":"HopDong","max_rows":10}""",
            ctx(),
        )
        assertEquals(mergeRes.output, ExecutionStatus.COMPLETED, mergeRes.status)
        assertEquals(2, mergeRes.touchedFiles.size)
        val merged1 = File(wsDir, mergeRes.touchedFiles[0])
        val merged2 = File(wsDir, mergeRes.touchedFiles[1])
        assertTrue(merged1.exists() && merged2.exists())
        assertTrue(KotlinOoxmlEngine.readDocxMarkdown(merged1).contains("Minh Anh"))
        assertTrue(KotlinOoxmlEngine.readDocxMarkdown(merged2).contains("Quoc Bao"))
    }

    @Test
    fun `cluster 2 pptx slide mutations and png rendering work`() = runBlocking {
        val createRes = executionManager.execute(
            "powerpoint_deck_tool",
            """{"action":"create","file":"deck.pptx","theme":"navy","markdown":"# Deck Title\nSubtitle\n---\n## Slide Two\n- Point A"}""",
            ctx(),
        )
        assertEquals(createRes.output, ExecutionStatus.COMPLETED, createRes.status)

        val addRes = executionManager.execute(
            "powerpoint_deck_tool",
            """{"action":"add_slide","file":"deck.pptx","insert_at":2,"markdown":"## Inserted Slide\n- Bullet X\n- Bullet Y"}""",
            ctx(),
        )
        assertEquals(addRes.output, ExecutionStatus.COMPLETED, addRes.status)
        assertEquals(3, PptxProEngine.parsePptxForPreview(File(wsDir, "deck.pptx")).size)

        val repRes = executionManager.execute(
            "powerpoint_deck_tool",
            """{"action":"replace_slide","file":"deck.pptx","slide_number":3,"markdown":"## Replaced Final Slide\n- Updated KPI 99%"}""",
            ctx(),
        )
        assertEquals(repRes.output, ExecutionStatus.COMPLETED, repRes.status)

        val delRes = executionManager.execute(
            "powerpoint_deck_tool",
            """{"action":"delete_slide","file":"deck.pptx","slide_number":1}""",
            ctx(),
        )
        assertEquals(delRes.output, ExecutionStatus.COMPLETED, delRes.status)

        val slidesAfter = PptxProEngine.parsePptxForPreview(File(wsDir, "deck.pptx"))
        assertEquals(2, slidesAfter.size)
        assertTrue(slidesAfter[0].title.contains("Inserted Slide"))
        assertTrue(slidesAfter[1].title.contains("Replaced Final Slide"))

        val renderRes = executionManager.execute(
            "powerpoint_deck_tool",
            """{"action":"render_slides","file":"deck.pptx","prefix":"deck_preview","width_px":640}""",
            ctx(),
        )
        assertEquals(renderRes.output, ExecutionStatus.COMPLETED, renderRes.status)
        val png1 = File(wsDir, "deck_preview_1.png")
        val png2 = File(wsDir, "deck_preview_2.png")
        assertTrue(png1.exists() && png1.length() > 1000L)
        assertTrue(png2.exists() && png2.length() > 1000L)
    }

    @Test
    fun `cluster 2 pivot table engine pipeline step and formula xlsx pivot workbook audit clean`() = runBlocking {
        val ds = TabularDataset(
            columns = listOf("Region", "Quarter", "Revenue"),
            rows = listOf(
                listOf("North", "Q1", "100"),
                listOf("North", "Q2", "150"),
                listOf("South", "Q1", "200"),
                listOf("South", "Q2", "250"),
            ),
            source = "sales.csv",
        )
        val pivoted = DataProcessingEngine.pivotTable(
            dataset = ds,
            rowColumns = listOf("Region"),
            pivotColumn = "Quarter",
            valueColumn = "Revenue",
            aggOp = "sum",
            includeTotals = true,
        )
        assertTrue(pivoted.columns.containsAll(listOf("Region", "Q1", "Q2", "Total")))
        assertEquals(3, pivoted.rows.size) // North, South, Total

        val (stepOut, logs) = dataTransform.applySteps(
            initial = ds,
            steps = listOf(
                TransformStepSpec(
                    op = "pivot",
                    rowColumns = listOf("Region"),
                    pivotColumn = "Quarter",
                    valueColumn = "Revenue",
                    aggOp = "sum",
                ),
            ),
            workspaceDir = wsDir,
        )
        assertEquals(3, stepOut.rows.size)
        assertTrue(logs.single().contains("pivot"))

        val csvFile = File(wsDir, "sales.csv").apply {
            writeText("Region,Quarter,Revenue\nNorth,Q1,100\nNorth,Q2,150\nSouth,Q1,200\nSouth,Q2,250\n")
        }
        assertTrue(csvFile.exists())

        val excelPivotRes = executionManager.execute(
            "excel_workbook_tool",
            """{"action":"create_pivot","source_file":"sales.csv","file":"sales_pivot.xlsx","row_column":"Region","pivot_column":"Quarter","value_column":"Revenue","agg_op":"sum","theme":"emerald"}""",
            ctx(),
        )
        assertEquals(excelPivotRes.output, ExecutionStatus.COMPLETED, excelPivotRes.status)

        val pivotFile = File(wsDir, "sales_pivot.xlsx")
        val sheets = KotlinOoxmlEngine.listXlsxSheets(pivotFile).map { it.name }
        assertTrue("Expected RawData & Pivot sheets, got $sheets", sheets.containsAll(listOf("RawData", "Pivot")))

        val audit = XlsxFormulaEngine.auditWorkbook(pivotFile, recalculate = true)
        assertTrue("Unexpected formula audit issues: ${audit.issues}", audit.issues.isEmpty())
        assertTrue(audit.totalFormulas > 0)

        val pivotGrid = XlsxProEngine.readSheetAsGrid(pivotFile, sheetSelector = "Pivot")
        val flatText = pivotGrid.flatten().joinToString(" ")
        assertTrue(flatText.contains("700"))
    }

    @Test
    fun `cluster 3 smart search subagent memory read-only gate and http plugin methods work`() = runBlocking {
        File(wsDir, "bao_cao_q3.md").writeText("# Bao cao Tai chinh\n\nBáo cáo Doanh thu Quý Ba đạt 150 tỷ đồng, vượt kế hoạch 12%.")

        val smartCallJson = """{"action":"smart_search","query":"doanh thu quy ba"}"""
        assertTrue(executionManager.isReadOnlyCall("file_search_tool", smartCallJson))

        val searchRes = executionManager.execute("file_search_tool", smartCallJson, ctx())
        assertEquals(searchRes.output, ExecutionStatus.COMPLETED, searchRes.status)
        assertTrue(searchRes.output.contains("bao_cao_q3.md"))

        // SubAgent read-only gate on memory_tool
        assertTrue(executionManager.isReadOnlyCall("memory_tool", """{"action":"search","query":"revenue"}"""))
        assertTrue(executionManager.isReadOnlyCall("memory_tool", """{"action":"list"}"""))
        assertFalse(executionManager.isReadOnlyCall("memory_tool", """{"action":"save","topic":"T","content":"C"}"""))

        // SkillPluginRepository preserves PUT/PATCH/DELETE
        val putPlugin = skillPluginRepo.savePlugin(
            id = null,
            name = "Update Record",
            description = "Update via PUT",
            baseUrl = "https://api.example.com/items/{{id}}",
            method = "put",
            headersJson = "{}",
            defaultParamsJson = "{}",
        )
        assertEquals("PUT", putPlugin.method)
        val patchPlugin = skillPluginRepo.savePlugin(null, "Patch", "", "https://api.example.com/x", "PATCH", "{}", "{}")
        assertEquals("PATCH", patchPlugin.method)
        val deletePlugin = skillPluginRepo.savePlugin(null, "Del", "", "https://api.example.com/x", "delete", "{}", "{}")
        assertEquals("DELETE", deletePlugin.method)
        assertNotNull(pluginDao.getById(putPlugin.id))

        // ToolRouter activates relevant groups for new keywords
        val pivotRoute = ToolRouter.route("Tạo bảng crosstab tổng hợp doanh thu", emptySet(), false)
        assertTrue("excel_workbook_tool" in pivotRoute.routedToolIds)

        val smartSearchRoute = ToolRouter.route("Tìm thông minh file hợp đồng", emptySet(), false)
        assertTrue("file_search_tool" in smartSearchRoute.routedToolIds)

        val pptxRoute = ToolRouter.route("Chèn thêm slide mới và xuất ảnh slide", emptySet(), false)
        assertTrue("powerpoint_deck_tool" in pptxRoute.routedToolIds)
    }

    @Test
    fun `workspace importDirectoryTree handles OpenDocumentTree tree URI subdirs and null mime safely`() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(appCtx, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val wsRepo = WorkspaceRepository(appCtx, db.workspaceDao(), db.documentDao())
            val ws = wsRepo.ensureDefaultWorkspace()

            val authority = "com.example.test.saf.provider"
            val sampleRootFile = File(tempFolder.root, "root_note.txt").apply { writeText("Hello root workspace") }
            val sampleSubFile = File(tempFolder.root, "sub_report.md").apply { writeText("# Nested report") }

            val fakeProvider = object : ContentProvider() {
                override fun onCreate(): Boolean = true
                override fun query(
                    uri: Uri,
                    projection: Array<out String>?,
                    selection: String?,
                    selectionArgs: Array<out String>?,
                    sortOrder: String?,
                ): Cursor {
                    val cols = arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE,
                    )
                    val cursor = MatrixCursor(cols)
                    val parentDocId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
                    when (parentDocId) {
                        "primary:Docs" -> {
                            cursor.addRow(arrayOf("primary:Docs/sub", "SubFolder", DocumentsContract.Document.MIME_TYPE_DIR))
                            cursor.addRow(arrayOf("primary:Docs/root_note.txt", "root_note.txt", null))
                        }
                        "primary:Docs/sub" -> {
                            cursor.addRow(arrayOf("primary:Docs/sub/sub_report.md", "sub_report.md", "text/markdown"))
                        }
                    }
                    return cursor
                }

                override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
                    val docId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull().orEmpty()
                    val target = if (docId.endsWith("sub_report.md") || uri.toString().contains("sub_report.md")) {
                        sampleSubFile
                    } else {
                        sampleRootFile
                    }
                    return ParcelFileDescriptor.open(target, ParcelFileDescriptor.MODE_READ_ONLY)
                }

                override fun openAssetFile(uri: Uri, mode: String): android.content.res.AssetFileDescriptor {
                    val pfd = openFile(uri, mode)
                    return android.content.res.AssetFileDescriptor(pfd, 0, android.content.res.AssetFileDescriptor.UNKNOWN_LENGTH)
                }

                override fun getType(uri: Uri): String? = null
                override fun insert(uri: Uri, values: ContentValues?): Uri? = null
                override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
                override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
            }
            val providerInfo = android.content.pm.ProviderInfo().apply {
                this.authority = authority
                this.exported = true
            }
            fakeProvider.attachInfo(appCtx, providerInfo)
            ShadowContentResolver.registerProviderInternal(authority, fakeProvider)

            val treeUri = DocumentsContract.buildTreeDocumentUri(authority, "primary:Docs")
            val imported = wsRepo.importDirectoryTree(ws.id, treeUri)
            val names = imported.map { it.fileName }.toSet()
            assertTrue("Expected root_note.txt in $names", "root_note.txt" in names)
            assertTrue("Expected sub_report.md in $names", "sub_report.md" in names)
            assertEquals("text/plain", imported.first { it.fileName == "root_note.txt" }.mimeType)

            val updatedWs = db.workspaceDao().getById(ws.id)
            assertNotNull(updatedWs)
            assertEquals("/storage/emulated/0/Docs", updatedWs!!.folderPath)
            assertEquals(treeUri.toString(), updatedWs.folderTreeUri)
            assertEquals("/storage/emulated/0/Docs", wsRepo.effectiveWorkspacePath(updatedWs))
            assertEquals(
                "/storage/emulated/0/Documents/Reports",
                WorkspaceRepository.formatTreeUriPath(
                    DocumentsContract.buildTreeDocumentUri(authority, "home:Reports"),
                ),
            )
            assertEquals(
                "/storage/1234-5678/Archive",
                WorkspaceRepository.formatTreeUriPath(
                    DocumentsContract.buildTreeDocumentUri(authority, "1234-5678:Archive"),
                ),
            )
        } finally {
            db.close()
        }
    }
}
