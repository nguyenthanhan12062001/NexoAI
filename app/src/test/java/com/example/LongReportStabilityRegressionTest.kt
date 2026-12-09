package com.example

import com.example.data.AppSettings
import com.example.data.FallbackRule
import com.example.data.FileVersionRepository
import com.example.llm.FailoverStreamEvent
import com.example.llm.FallbackManager
import com.example.llm.LlmMessage
import com.example.llm.OpenAiCompatClient
import com.example.llm.ProviderType
import com.example.llm.StreamEvent
import com.example.office.DocxProEngine
import com.example.office.KotlinOoxmlEngine
import com.example.office.OfficeCliExecutor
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicInteger

class LongReportStabilityRegressionTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `sse stream safely ignores JsonNull fields and preserves clean tool call json and finishReason`() = runBlocking {
        val sseBody = buildString {
            appendLine("""data: {"choices": null}""")
            appendLine("""data: {"choices": [{"delta": null}]}""")
            appendLine("""data: {"choices": [{"delta": {"reasoning_content": null, "content": null, "tool_calls": null}}]}""")
            appendLine("""data: {"choices": [{"delta": {"tool_calls": [{"index": 0, "id": "call_word_1", "function": {"name": "word_document_tool", "arguments": "{\"action\":\"create\","}}]}}]}""")
            appendLine("""data: {"choices": [{"delta": {"tool_calls": [{"index": 0, "id": null, "function": {"name": null, "arguments": "\"file\":\"bao_cao.docx\"}"}}]}}]}""")
            appendLine("""data: {"choices": [{"delta": {"tool_calls": [{"index": 0, "id": null, "function": {"name": null, "arguments": null}}]}, "finish_reason": "length"}]}""")
            appendLine("""data: {"choices": [], "usage": {"prompt_tokens_details": {"cached_tokens": 512}}}""")
            appendLine("""data: [DONE]""")
        }

        val fakeClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "text/event-stream")
                    .body(sseBody.toResponseBody("text/event-stream".toMediaType()))
                    .build()
            }
            .build()

        val client = OpenAiCompatClient(fakeClient)
        val events = client.streamCompletion(
            providerId = ProviderType.KILO_FREE.id,
            modelId = "kilo-auto/free",
            messages = listOf(LlmMessage(role = "user", content = "Tao bao cao")),
            settings = AppSettings(),
            sessionId = "sess_sse_null",
            includeOfficeCliTool = false,
        ).toList()

        val completed = events.filterIsInstance<StreamEvent.Completed>().single()
        assertEquals("length", completed.finishReason)
        assertEquals(512, completed.cachedTokens)
        assertEquals(1, completed.toolCalls.size)
        val tc = completed.toolCalls.single()
        assertEquals("call_word_1", tc.id)
        assertEquals("word_document_tool", tc.name)
        assertEquals("""{"action":"create","file":"bao_cao.docx"}""", tc.argumentsJson)
        assertFalse(tc.argumentsJson.contains("null"))
    }

    @Test
    fun `fallback manager retries when transient timeout occurs after thinking delta before visible content`() = runBlocking {
        val attempts = AtomicInteger(0)
        val fakeClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val attempt = attempts.incrementAndGet()
                if (attempt == 1) {
                    val firstChunk = "data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"Analyzing structure...\"}}]}\n"
                    val failingSource = object : ForwardingSource(Buffer().writeUtf8(firstChunk)) {
                        private var emittedFirst = false
                        override fun read(sink: Buffer, byteCount: Long): Long {
                            if (!emittedFirst) {
                                emittedFirst = true
                                return super.read(sink, byteCount)
                            }
                            throw SocketTimeoutException("Simulated stream stall during thinking")
                        }
                    }.buffer()
                    val streamingBody = object : ResponseBody() {
                        override fun contentType() = "text/event-stream".toMediaType()
                        override fun contentLength() = -1L
                        override fun source(): BufferedSource = failingSource
                    }
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "text/event-stream")
                        .body(streamingBody)
                        .build()
                } else {
                    val okSse = "data: {\"choices\":[{\"delta\":{\"content\":\"Recovered report summary\"},\"finish_reason\":\"stop\"}]}\ndata: [DONE]\n"
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "text/event-stream")
                        .body(okSse.toResponseBody("text/event-stream".toMediaType()))
                        .build()
                }
            }
            .build()

        val manager = FallbackManager(OpenAiCompatClient(fakeClient))
        val settings = AppSettings(
            activeProviderId = ProviderType.KILO_FREE.id,
            activeModelId = "kilo-auto/free",
            autoFallbackEnabled = true,
            fallbackChain = listOf(FallbackRule(ProviderType.POLLINATIONS.id, "openai")),
        )
        val collected = manager.streamWithFailover(
            primaryProviderId = ProviderType.KILO_FREE.id,
            primaryModelId = "kilo-auto/free",
            messages = listOf(LlmMessage(role = "user", content = "Write report")),
            settings = settings,
            sessionId = "sess_retry",
            includeTools = false,
        ).toList()

        assertEquals(2, attempts.get())
        val completed = collected.filterIsInstance<FailoverStreamEvent.Inner>()
            .map { it.event }
            .filterIsInstance<StreamEvent.Completed>()
            .single()
        assertEquals("Recovered report summary", completed.content)
        assertTrue(collected.count { it is FailoverStreamEvent.RouteSelected } >= 2)
    }

    @Test
    fun `tool execution manager converts TimeoutCancellationException into FAILED result without cancelling caller`() = runBlocking {
        val dao = FakeToolEcosystemDao()
        val registry = ToolRegistry(dao)
        registry.register(
            object : LocalToolHandler {
                override val metadata = ToolMetadata(
                    id = "slow_doc_tool",
                    displayName = "Slow Doc Tool",
                    category = ToolCategory.OFFICE,
                    description = "Simulated slow tool",
                    parameterSchema = buildJsonObject {
                        put("type", "object")
                        putJsonObject("properties") {}
                    },
                    requiredPermissions = setOf(ToolPermission.WRITE),
                    timeoutMs = 80L,
                )

                override suspend fun execute(args: JsonObject, ctx: ToolExecutionContext): ToolExecutionResult {
                    delay(1_500L)
                    return ToolExecutionResult(toolId = metadata.id, status = ExecutionStatus.COMPLETED, output = "done")
                }
            },
        )
        val execManager = ToolExecutionManager(registry, dao)
        val wsDir = File(tempFolder.root, "ws_timeout").apply { mkdirs() }
        val result = execManager.execute(
            toolId = "slow_doc_tool",
            rawArgumentsJson = "{}",
            ctx = ToolExecutionContext("ws1", wsDir, "s1", context = null),
        )

        assertEquals(ExecutionStatus.FAILED, result.status)
        assertTrue(result.output.contains("timed out", ignoreCase = true))
    }

    @Test
    fun `docx pro creates and incrementally appends multi-chapter markdown while stripping illegal xml control chars`() {
        val wsDir = File(tempFolder.root, "ws_docx").apply { mkdirs() }
        val docxFile = File(wsDir, "long_report.docx")

        DocxProEngine.createProDocx(
            markdown = """
                [[COVER: Bao Cao Tai Chinh 2026 | Phan tich chi tiet | Phong Tai Chinh]]
                # Chuong 1: Tong quan
                Noi dung co ky tu dieu khien an${'\u0000'}${'\u000B'}${'\u000C'} se duoc loc sach.

                [[KPI: 120 Ty | Doanh thu || +18% | Tang truong]]
            """.trimIndent(),
            outFile = docxFile,
            presetId = "report",
            workspaceDir = wsDir,
        )

        DocxProEngine.appendMarkdownToDocx(
            docxFile = docxFile,
            markdown = """
                [pagebreak]
                # Chuong 2: Bang so lieu & Danh gia
                > [!NOTE] Muc nay duoc noi them bang che do incremental append.

                | Chi tieu | Q1 | Q2 |
                |---|---:|---:|
                | Doanh thu | 55.0 | 65.0 |
                | Tong cong | 55.0 | 65.0 |
            """.trimIndent(),
            presetId = "report",
            workspaceDir = wsDir,
        )

        val dao = FakeToolEcosystemDao()
        val versionRepo = FileVersionRepository(null, dao)
        val cli = OfficeCliExecutor(TestStubs.stubContext(), versionRepo)
        val appendCliRes = cli.execute(
            commandLine = """office docx append long_report.docx --md "## Chuong 3: Ket luan \"Cuoi cung\"\n- Hoan tat bao cao." --preset report""",
            workspaceDir = wsDir,
            workspaceId = "ws_docx",
        )
        assertEquals(0, appendCliRes.exitCode)

        val validation = ValidationEngine.validateFileReadableAndValid(null, docxFile)
        assertTrue("Expected valid DOCX after incremental appends, got errors=${validation.errors}", validation.isValid)

        val mdOut = KotlinOoxmlEngine.readDocxMarkdown(docxFile)
        assertTrue(mdOut.contains("Chuong 1: Tong quan"))
        assertTrue(mdOut.contains("Chuong 2: Bang so lieu"))
        assertTrue(mdOut.contains("""Ket luan "Cuoi cung""""))
        assertTrue(mdOut.contains("Hoan tat bao cao"))
    }
}
