package com.example

import com.example.agent.WorkflowOrchestrator
import com.example.agent.WorkflowTaskInput
import com.example.automation.AutomationEngine
import com.example.data.DataTransformationEngine
import com.example.data.FileVersionRepository
import com.example.data.MemoryRepository
import com.example.data.SkillPluginRepository
import com.example.data.db.WorkflowTaskEntity
import com.example.office.KotlinOoxmlEngine
import com.example.office.OfficeCliExecutor
import com.example.tools.BuiltinToolRegistrar
import com.example.tools.ExecutionStatus
import com.example.tools.LocalToolHandler
import com.example.tools.ToolCategory
import com.example.tools.ToolExecutionContext
import com.example.tools.ToolExecutionManager
import com.example.tools.ToolExecutionResult
import com.example.tools.ToolMetadata
import com.example.tools.ToolPermission
import com.example.tools.ToolRegistry
import com.example.validation.ValidationEngine
import com.example.web.WebFetcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class ToolEcosystemAndWorkflowTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var dao: FakeToolEcosystemDao
    private lateinit var versionRepo: FileVersionRepository
    private lateinit var registry: ToolRegistry
    private lateinit var executionManager: ToolExecutionManager
    private lateinit var orchestrator: WorkflowOrchestrator
    private lateinit var wsDir: File

    @Before
    fun setUp() {
        val stubCtx = TestStubs.stubContext()
        dao = FakeToolEcosystemDao()
        wsDir = File(tempFolder.root, "workspace_1").apply { mkdirs() }
        versionRepo = FileVersionRepository(null, dao)
        val officeCli = OfficeCliExecutor(stubCtx, versionRepo)
        val okHttp = OkHttpClient()
        val dataTransform = DataTransformationEngine(dao, versionRepo)
        val automation = AutomationEngine(stubCtx, dataTransform, versionRepo)

        registry = ToolRegistry(dao)
        executionManager = ToolExecutionManager(registry, dao)
        orchestrator = WorkflowOrchestrator(dao, executionManager)

        BuiltinToolRegistrar.registerAll(
            registry = registry,
            appContext = stubCtx,
            officeCli = officeCli,
            memoryRepository = MemoryRepository(TestStubs.stubMemoryDao()),
            webFetcher = WebFetcher(okHttp),
            skillPluginRepository = SkillPluginRepository(TestStubs.stubSkillDao(), TestStubs.stubPluginDao()),
            httpClient = okHttp,
            fileVersionRepository = versionRepo,
            dataTransformationEngine = dataTransform,
            automationEngine = automation,
            workflowOrchestratorProvider = { orchestrator },
        )
    }

    @Test
    fun `registry discovers builtin tools enforces toggle and generates clean Gemini and OpenAI schemas`() = runBlocking {
        val registered = registry.listRegisteredTools()
        assertTrue(registered.size >= 18)
        assertNotNull(registry.getHandler("excel_workbook_tool"))
        assertNotNull(registry.getHandler("data_transform_tool"))
        assertNotNull(registry.getHandler("workflow_run_tool"))
        assertNotNull(registry.getHandler("validation_tool"))

        val geminiDecls = registry.buildGeminiFunctionDeclarations()
        val serializedGemini = geminiDecls.toString()
        assertFalse("Gemini declarations must strip additionalProperties", serializedGemini.contains("additionalProperties"))

        registry.setToolEnabled("web_fetch", false)
        assertFalse(registry.isToolEnabled("web_fetch"))
        val openAiNames = registry.buildOpenAiToolsJson()
            .map { it.jsonObject["function"]!!.jsonObject["name"]!!.jsonPrimitive.content }
        assertFalse(openAiNames.contains("web_fetch"))
    }

    @Test
    fun `execution manager validates schema enforces approval gate redacts secrets and logs runs`() = runBlocking {
        val targetFile = File(wsDir, "notes.txt").apply { writeText("v1 secret=sk-1234567890abcdef12345") }
        val ctx = ToolExecutionContext(
            workspaceId = "ws_test",
            workspaceDir = wsDir,
            sessionId = "sess_1",
            context = null,
        )

        // Schema validation error for missing required parameter
        val badSchemaRes = executionManager.execute("file_manage_tool", "{}", ctx)
        assertEquals(ExecutionStatus.FAILED, badSchemaRes.status)
        assertTrue(badSchemaRes.output.contains("Parameter validation failed"))

        // Approval gate blocks unapproved delete
        val unapprovedDelete = executionManager.execute(
            toolId = "file_manage_tool",
            rawArgumentsJson = """{"action":"delete","source":"notes.txt"}""",
            ctx = ctx.copy(approvalGranted = false),
        )
        assertEquals(ExecutionStatus.WAITING_FOR_APPROVAL, unapprovedDelete.status)
        assertTrue(targetFile.exists())

        // Approved delete proceeds and snapshots before delete
        val approvedDelete = executionManager.execute(
            toolId = "file_manage_tool",
            rawArgumentsJson = """{"action":"delete","source":"notes.txt"}""",
            ctx = ctx.copy(approvalGranted = true),
        )
        assertEquals(ExecutionStatus.COMPLETED, approvedDelete.status)
        assertFalse(targetFile.exists())

        // Rollback restores deleted file
        val rollbackRes = versionRepo.rollbackFile("ws_test", wsDir, "notes.txt")
        assertTrue(rollbackRes.isSuccess)
        assertTrue(targetFile.exists())

        // Secret redactor scrubs bearer/sk tokens in outputs
        registry.register(
            object : LocalToolHandler {
                override val metadata = ToolMetadata(
                    id = "secret_echo_test",
                    displayName = "Secret Echo",
                    category = ToolCategory.VALIDATION,
                    description = "Test secret redaction",
                    parameterSchema = buildJsonObject { put("type", "object"); putJsonObject("properties") {} },
                    requiredPermissions = setOf(ToolPermission.READ),
                )

                override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolExecutionResult =
                    ToolExecutionResult(
                        toolId = metadata.id,
                        status = ExecutionStatus.COMPLETED,
                        output = "Token Bearer abcdefghij1234567890 and key sk-abcdefghijklmnop1234",
                    )
            },
        )
        val echoRes = executionManager.execute("secret_echo_test", "{}", ctx)
        assertEquals(ExecutionStatus.COMPLETED, echoRes.status)
        assertFalse(echoRes.output.contains("abcdefghij1234567890"))
        assertTrue(echoRes.output.contains("[REDACTED_SECRET]"))

        val logs = dao.observeRecentLogs(20).first()
        assertTrue(logs.any { it.toolId == "file_manage_tool" && it.status == "WAITING_FOR_APPROVAL" })
        assertTrue(logs.any { it.toolId == "secret_echo_test" && !it.outputSummary.contains("abcdefghij1234567890") })
    }

    @Test
    fun `safe edit rejects invalid post-edit file without corrupting original`() = runBlocking {
        val book = File(wsDir, "safe.xlsx")
        KotlinOoxmlEngine.createXlsxFromRows(
            rows = listOf(listOf("Item", "Amount"), listOf("Pen", "10")),
            outFile = book,
        )
        val originalBytes = book.readBytes()

        var threw = false
        try {
            versionRepo.executeSafeEdit("ws_test", wsDir, book, "corrupt_attempt") { tempFile ->
                tempFile.writeText("NOT_A_VALID_ZIP_XLSX")
            }
        } catch (_: IllegalStateException) {
            threw = true
        }
        assertTrue("Expected executeSafeEdit to throw on invalid temp output", threw)
        assertTrue("Original file bytes must stay untouched", book.readBytes().contentEquals(originalBytes))
    }

    @Test
    fun `workflow orchestrator executes DAG with substitution retries and rejects cycles`() = runBlocking {
        // 1. Cycle detection
        val cyclic = ValidationEngine.validateWorkflowDag(
            listOf(
                WorkflowTaskEntity("r_a", "r", "a", 0, "A", "t", "{}", """["b"]"""),
                WorkflowTaskEntity("r_b", "r", "b", 1, "B", "t", "{}", """["a"]"""),
            ),
        )
        assertFalse(cyclic.isValid)

        // 2. Register flaky tool that fails once then succeeds
        val attempts = AtomicInteger(0)
        registry.register(
            object : LocalToolHandler {
                override val metadata = ToolMetadata(
                    id = "flaky_reader_test",
                    displayName = "Flaky Reader",
                    category = ToolCategory.DATA,
                    description = "Fails first attempt, succeeds second",
                    parameterSchema = buildJsonObject {
                        put("type", "object")
                        putJsonObject("properties") {
                            putJsonObject("value") { put("type", "string") }
                        }
                    },
                    requiredPermissions = setOf(ToolPermission.READ),
                    isReadOnlyByDefault = true,
                )

                override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolExecutionResult {
                    val n = attempts.incrementAndGet()
                    return if (n == 1) {
                        ToolExecutionResult(toolId = metadata.id, status = ExecutionStatus.FAILED, output = "Transient failure", error = "Transient")
                    } else {
                        val v = args["value"]?.jsonPrimitive?.content.orEmpty()
                        ToolExecutionResult(toolId = metadata.id, status = ExecutionStatus.COMPLETED, output = "VALUE=$v")
                    }
                }
            },
        )

        File(wsDir, "seed.csv").writeText("name,val\nAlpha,42")
        val ctx = ToolExecutionContext(
            workspaceId = "ws_wf",
            workspaceDir = wsDir,
            sessionId = "sess_wf",
            context = null,
        )
        val summary = orchestrator.createAndRunWorkflow(
            goal = "Verify retry and output chaining",
            tasks = listOf(
                WorkflowTaskInput(
                    taskId = "step1",
                    title = "Copy CSV via file tool",
                    toolId = "file_manage_tool",
                    argsJson = """{"action":"copy","source":"seed.csv","target":"data.csv","overwrite":false}""",
                ),
                WorkflowTaskInput(
                    taskId = "step2",
                    title = "Read with retry",
                    toolId = "flaky_reader_test",
                    argsJson = """{"value":"hello"}""",
                    dependsOn = listOf("step1"),
                    maxRetries = 1,
                ),
                WorkflowTaskInput(
                    taskId = "step3",
                    title = "Inspect CSV",
                    toolId = "data_csv_json_tool",
                    argsJson = """{"action":"inspect","file":"data.csv"}""",
                    dependsOn = listOf("step2"),
                ),
            ),
            ctx = ctx,
        )

        assertEquals(ExecutionStatus.COMPLETED.name, summary.status)
        assertEquals(3, summary.completedTasks)
        assertEquals(2, attempts.get())
        assertTrue(summary.outputsByTaskId["step3"].orEmpty().contains("Alpha"))
    }
}
