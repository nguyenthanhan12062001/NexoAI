package com.example.agent

import com.example.data.ChatRepository
import com.example.data.DocumentRagRepository
import com.example.data.MemoryRepository
import com.example.data.SettingsRepository
import com.example.data.WorkspaceRepository
import com.example.data.db.ChatMessageEntity
import com.example.data.db.DocumentEntity
import com.example.data.db.WorkspaceEntity
import com.example.llm.ContextManager
import com.example.llm.FailoverStreamEvent
import com.example.llm.FallbackManager
import com.example.llm.LlmErrorKind
import com.example.llm.LlmException
import com.example.llm.LlmMessage
import com.example.llm.StreamEvent
import com.example.llm.ToolCallData
import com.example.office.CliResult
import com.example.office.OfficeCliExecutor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID

enum class ToolStepStatus {
    RUNNING,
    DONE,
    ERROR,
}

data class ToolStepProgress(
    val id: String,
    val toolName: String,
    val command: String,
    val humanTitle: String,
    val status: ToolStepStatus,
    val detail: String = "",
    val touchedFiles: List<String> = emptyList(),
)

data class StreamingTurnState(
    val turnToken: String = "",
    val sessionId: String? = null,
    val isRunning: Boolean = false,
    val activeProviderId: String = "",
    val activeModelId: String = "",
    val failoverBanner: String? = null,
    val liveThinking: String = "",
    val liveContent: String = "",
    val activeToolCommand: String? = null,
    val activeToolDescription: String? = null,
    val toolSteps: List<ToolStepProgress> = emptyList(),
    val lastCachedTokens: Int = 0,
)

class AgentEngine(
    private val chatRepository: ChatRepository,
    private val workspaceRepository: WorkspaceRepository,
    private val settingsRepository: SettingsRepository,
    private val fallbackManager: FallbackManager,
    private val officeCli: OfficeCliExecutor,
    private val memoryRepository: MemoryRepository,
    private val documentRagRepository: DocumentRagRepository,
) {
    private val json = Json { ignoreUnknownKeys = true }

    private val _streamState = MutableStateFlow(StreamingTurnState())
    val streamState: StateFlow<StreamingTurnState> = _streamState.asStateFlow()

    fun cancelImmediately() {
        _streamState.value = StreamingTurnState()
    }

    suspend fun runTurn(
        sessionId: String,
        userText: String,
        workspace: WorkspaceEntity,
        attachedDocs: List<DocumentEntity>,
        providerIdOverride: String? = null,
        modelIdOverride: String? = null,
    ) {
        val settings = settingsRepository.getSnapshot()
        val session = chatRepository.getSession(sessionId) ?: return
        val activeProvider = providerIdOverride ?: session.providerId.ifBlank { settings.activeProviderId }
        val activeModel = modelIdOverride ?: session.modelId.ifBlank { settings.activeModelId }

        val userMsg = ChatMessageEntity(
            id = UUID.randomUUID().toString(),
            sessionId = sessionId,
            role = "user",
            content = userText.trim(),
        )
        chatRepository.upsertMessage(userMsg)

        // Auto-title first message cleanly
        val currentMsgs = chatRepository.getMessages(sessionId)
        if (currentMsgs.count { it.role == "user" } == 1 &&
            (session.title.startsWith("Đoạn chat") || session.title.startsWith("New chat") || session.title.startsWith("Obrolan"))
        ) {
            chatRepository.updateTitleSafe(sessionId, userText.trim().take(48))
        }

        val turnToken = UUID.randomUUID().toString()
        _streamState.value = StreamingTurnState(
            turnToken = turnToken,
            sessionId = sessionId,
            isRunning = true,
            activeProviderId = activeProvider,
            activeModelId = activeModel,
        )

        var currentRouteProvider = activeProvider
        var currentRouteModel = activeModel
        var highestCachedTokens = 0
        var activeContentAcc = StringBuilder()
        var activeThinkingAcc = StringBuilder()

        try {
            // Prepare dynamic turn context ONCE before the tool loop so the prompt prefix stays
            // byte-for-byte identical across tool-calling steps (maximizing Prompt Cache Hits).
            val workspaceDocs = workspaceRepository.syncAndListDocuments(workspace.id)
            val docsToWarm = (attachedDocs + workspaceDocs.filter { it.isTemplate }).distinctBy { it.id }.take(3)
            for (d in docsToWarm) {
                runCatching { documentRagRepository.ensureIndexed(d) }
            }
            val dynamicTurnContext = buildDynamicTurnContext(
                workspace = workspace,
                workspaceDocs = workspaceDocs,
                attachedDocs = attachedDocs,
                userQuery = userText,
                responseLanguage = settings.responseLanguage,
                fastMode = settings.fastModeEnabled,
            )

            val maxSteps = if (settings.fastModeEnabled) 6 else 10
            var step = 0
            val accumulatedSteps = mutableListOf<ToolStepProgress>()

            while (step < maxSteps) {
                coroutineContext.ensureActive()
                step++
                val dbMessages = chatRepository.getMessages(sessionId)
                val lastUserIdx = dbMessages.indexOfLast { it.role == "user" }
                val rawLlmMsgs = mutableListOf(LlmMessage(role = "system", content = STATIC_SYSTEM_PROMPT))
                dbMessages.forEachIndexed { idx, msg ->
                    val mapped = msg.toLlmMessage(json)
                    if (idx == lastUserIdx && dynamicTurnContext.isNotBlank()) {
                        rawLlmMsgs.add(
                            mapped.copy(
                                content = "$dynamicTurnContext\n\n[USER REQUEST]\n${mapped.content}",
                            ),
                        )
                    } else {
                        rawLlmMsgs.add(mapped)
                    }
                }

                val (preparedMsgs, newSummary) = ContextManager.trimOrSummarizeForBudget(
                    messages = rawLlmMsgs,
                    compactedSummary = session.compactedSummary,
                    contextWindowTokens = 128_000,
                    thresholdRatio = settings.autoCompactThreshold,
                )
                if (newSummary != null && newSummary != session.compactedSummary) {
                    chatRepository.updateCompactedSummary(sessionId, newSummary)
                }

                var completed: StreamEvent.Completed? = null
                val contentAcc = StringBuilder().also { activeContentAcc = it }
                val thinkingAcc = StringBuilder().also { activeThinkingAcc = it }

                fallbackManager.streamWithFailover(
                    primaryProviderId = currentRouteProvider,
                    primaryModelId = currentRouteModel,
                    messages = preparedMsgs,
                    settings = settings,
                    sessionId = sessionId,
                ).collect { ev ->
                    when (ev) {
                        is FailoverStreamEvent.RouteSelected -> {
                            currentRouteProvider = ev.attempt.providerId
                            currentRouteModel = ev.attempt.modelId
                            if (currentRouteProvider != session.providerId || currentRouteModel != session.modelId) {
                                chatRepository.updateSessionModel(sessionId, currentRouteProvider, currentRouteModel)
                                settingsRepository.setActiveModel(currentRouteProvider, currentRouteModel)
                            }
                            val banner = if (ev.attempt.switchedFrom != null) {
                                "Auto-switched from ${ev.attempt.switchedFrom} to ${ev.attempt.modelId}"
                            } else {
                                _streamState.value.failoverBanner
                            }
                            _streamState.value = _streamState.value.copy(
                                activeProviderId = currentRouteProvider,
                                activeModelId = currentRouteModel,
                                failoverBanner = banner,
                            )
                        }
                        is FailoverStreamEvent.Inner -> when (val inner = ev.event) {
                            is StreamEvent.ThinkingDelta -> {
                                thinkingAcc.append(inner.text)
                                _streamState.value = _streamState.value.copy(liveThinking = thinkingAcc.toString())
                            }
                            is StreamEvent.ContentDelta -> {
                                contentAcc.append(inner.text)
                                _streamState.value = _streamState.value.copy(liveContent = contentAcc.toString())
                            }
                            is StreamEvent.Completed -> completed = inner
                        }
                    }
                }

                val result = completed ?: StreamEvent.Completed(
                    content = contentAcc.toString(),
                    thinking = thinkingAcc.toString().takeIf { it.isNotBlank() },
                    toolCalls = emptyList(),
                )
                if (result.cachedTokens > highestCachedTokens) {
                    highestCachedTokens = result.cachedTokens
                }

                val effectiveToolCalls = if (result.toolCalls.isNotEmpty()) {
                    result.toolCalls
                } else {
                    extractInlineOfficeCliCall(result.content)?.let { listOf(it) } ?: emptyList()
                }

                val assistantMsg = ChatMessageEntity(
                    id = UUID.randomUUID().toString(),
                    sessionId = sessionId,
                    role = "assistant",
                    content = result.content.ifBlank {
                        if (effectiveToolCalls.isNotEmpty()) "" else "(No content)"
                    },
                    thinking = result.thinking,
                    providerId = currentRouteProvider,
                    modelId = currentRouteModel,
                    toolCallsJson = if (effectiveToolCalls.isNotEmpty()) json.encodeToString(effectiveToolCalls) else null,
                    reasoningDetailsJson = result.reasoningDetailsJson,
                    cachedTokens = if (effectiveToolCalls.isEmpty()) maxOf(result.cachedTokens, highestCachedTokens) else result.cachedTokens,
                )
                chatRepository.upsertMessage(assistantMsg)

                _streamState.value = _streamState.value.copy(
                    liveContent = "",
                    liveThinking = "",
                    lastCachedTokens = highestCachedTokens,
                )

                if (effectiveToolCalls.isEmpty()) {
                    break
                }

                val workspaceDir = workspaceRepository.workspaceDir(workspace.id)
                for (tc in effectiveToolCalls) {
                    coroutineContext.ensureActive()
                    val rawArgSummary = if (tc.name == "memory_tool") {
                        extractMemorySummary(tc)
                    } else {
                        extractCommandArg(tc)
                    }
                    val humanTitle = describeToolAction(tc.name, rawArgSummary, settings.appLanguage)
                    val stepId = tc.id.ifBlank { UUID.randomUUID().toString() }

                    val runningStep = ToolStepProgress(
                        id = stepId,
                        toolName = tc.name,
                        command = rawArgSummary,
                        humanTitle = humanTitle,
                        status = ToolStepStatus.RUNNING,
                    )
                    accumulatedSteps.add(runningStep)
                    _streamState.value = _streamState.value.copy(
                        activeToolCommand = rawArgSummary,
                        activeToolDescription = humanTitle,
                        toolSteps = accumulatedSteps.toList(),
                    )

                    val (outputText, ok, touched) = if (tc.name == "memory_tool") {
                        executeMemoryTool(tc, workspace.id)
                    } else {
                        val cliRes = if (tc.name == "office_cli" && rawArgSummary.isNotBlank()) {
                            officeCli.execute(rawArgSummary, workspaceDir)
                        } else {
                            CliResult(1, "", "Unsupported tool or empty command: ${tc.name}")
                        }
                        workspaceRepository.syncWorkspaceFiles(workspace.id, markNewAsAi = true)
                        val text = buildString {
                            if (cliRes.stdout.isNotBlank()) appendLine(cliRes.stdout)
                            if (cliRes.stderr.isNotBlank()) appendLine("[stderr] ${cliRes.stderr}")
                            if (cliRes.touchedFiles.isNotEmpty()) {
                                appendLine("[files_touched] ${cliRes.touchedFiles.joinToString { it.name }}")
                            }
                        }.trim().ifBlank { "Exit code: ${cliRes.exitCode}" }
                        Triple(text, cliRes.exitCode == 0, cliRes.touchedFiles.map { it.name })
                    }

                    val idx = accumulatedSteps.indexOfLast { it.id == stepId }
                    if (idx >= 0) {
                        accumulatedSteps[idx] = accumulatedSteps[idx].copy(
                            status = if (ok) ToolStepStatus.DONE else ToolStepStatus.ERROR,
                            detail = outputText.lineSequence().firstOrNull().orEmpty().take(120),
                            touchedFiles = touched,
                        )
                    }
                    _streamState.value = _streamState.value.copy(
                        toolSteps = accumulatedSteps.toList(),
                    )

                    val toolMsg = ChatMessageEntity(
                        id = UUID.randomUUID().toString(),
                        sessionId = sessionId,
                        role = "tool",
                        content = outputText,
                        toolCallId = tc.id,
                        toolName = rawArgSummary.ifBlank { tc.name },
                    )
                    chatRepository.upsertMessage(toolMsg)
                }
                _streamState.value = _streamState.value.copy(
                    activeToolCommand = null,
                    activeToolDescription = null,
                )
            }
        } catch (ce: CancellationException) {
            val partialText = activeContentAcc.toString().trim()
            val partialThinking = activeThinkingAcc.toString().trim()
            if (partialText.isNotBlank() || partialThinking.isNotBlank()) {
                withContext(NonCancellable) {
                    chatRepository.upsertMessage(
                        ChatMessageEntity(
                            id = UUID.randomUUID().toString(),
                            sessionId = sessionId,
                            role = "assistant",
                            content = if (partialText.isNotBlank()) partialText else "*(Stopped)*",
                            thinking = partialThinking.takeIf { it.isNotBlank() },
                            providerId = currentRouteProvider,
                            modelId = currentRouteModel,
                            cachedTokens = highestCachedTokens,
                        ),
                    )
                }
            }
            throw ce
        } catch (e: LlmException) {
            if (e.kind != LlmErrorKind.CANCELLED) {
                chatRepository.upsertMessage(
                    ChatMessageEntity(
                        id = UUID.randomUUID().toString(),
                        sessionId = sessionId,
                        role = "assistant",
                        content = "Request error (${e.httpCode}): ${e.message}",
                        providerId = activeProvider,
                        modelId = activeModel,
                        isError = true,
                    ),
                )
            }
        } catch (t: Throwable) {
            chatRepository.upsertMessage(
                ChatMessageEntity(
                    id = UUID.randomUUID().toString(),
                    sessionId = sessionId,
                    role = "assistant",
                    content = "Unexpected error: ${t.message ?: t::class.simpleName}",
                    providerId = activeProvider,
                    modelId = activeModel,
                    isError = true,
                ),
            )
        } finally {
            if (_streamState.value.turnToken == turnToken) {
                _streamState.value = StreamingTurnState()
            }
        }
    }

    private suspend fun buildDynamicTurnContext(
        workspace: WorkspaceEntity,
        workspaceDocs: List<DocumentEntity>,
        attachedDocs: List<DocumentEntity>,
        userQuery: String,
        responseLanguage: String,
        fastMode: Boolean,
    ): String = buildString {
        appendLine("[NEXO_CONTEXT]")
        appendLine("Response Language: $responseLanguage")
        appendLine("Execution Mode: ${if (fastMode) "FAST (be concise, reuse pre-loaded context, minimize extra tool round-trips)" else "DEEP (verify edits thoroughly, exhaustive analysis)"}")
        appendLine("Active Workspace: ${workspace.name} (id=${workspace.id})")

        val templates = workspaceDocs.filter { it.isTemplate }
        if (templates.isNotEmpty()) {
            appendLine("Pinned Standard Templates (follow structure/style when generating matching docs):")
            templates.forEach { appendLine("- ${it.fileName}") }
        }

        if (workspaceDocs.isEmpty()) {
            appendLine("Workspace Files: (empty)")
        } else {
            appendLine("Workspace Files:")
            workspaceDocs.forEach { d ->
                appendLine("- ${d.fileName} (${d.extension.uppercase()}, ${OfficeCliExecutor.formatBytes(d.sizeBytes)})")
            }
        }

        val memories = memoryRepository.getPromptMemories(workspace.id, limit = 10)
        if (memories.isNotEmpty()) {
            appendLine()
            appendLine("Long-Term Local Memory:")
            memories.forEach { m ->
                appendLine("- [${m.scope}:${m.topic}] ${m.content}")
            }
        }

        if (attachedDocs.isNotEmpty()) {
            appendLine()
            appendLine("Attached Documents:")
            attachedDocs.forEach { appendLine("- ${it.fileName}") }
            if (attachedDocs.size <= 2) {
                for (doc in attachedDocs) {
                    val preview = documentRagRepository.getCachedContentOrParse(doc, maxChars = 4_500)
                    if (preview.isNotBlank()) {
                        appendLine()
                        appendLine("--- Pre-loaded Cached Content (${doc.fileName}) ---")
                        appendLine(preview)
                    }
                }
            }
        }

        val ragHits = documentRagRepository.searchTopChunks(
            workspaceId = workspace.id,
            query = userQuery,
            preferredDocIds = attachedDocs.map { it.id },
            topK = 4,
        )
        if (ragHits.isNotEmpty() && attachedDocs.size > 2) {
            appendLine()
            appendLine("Relevant Document Excerpts (BM25 Local Index):")
            ragHits.forEach { (chunk, _) ->
                appendLine("* ${chunk.fileName} [${chunk.sectionLabel}]:")
                appendLine(chunk.content.take(900))
            }
        } else if (attachedDocs.isEmpty() && ragHits.isNotEmpty()) {
            appendLine()
            appendLine("Relevant Workspace Matches:")
            ragHits.take(3).forEach { (chunk, _) ->
                appendLine("* ${chunk.fileName} [${chunk.sectionLabel}]: ${chunk.content.take(650)}")
            }
        }
        append("[/NEXO_CONTEXT]")
    }

    private suspend fun executeMemoryTool(tc: ToolCallData, workspaceId: String): Triple<String, Boolean, List<String>> {
        val obj = runCatching { json.parseToJsonElement(tc.argumentsJson).jsonObject }.getOrNull()
            ?: return Triple("Invalid JSON arguments for memory_tool", false, emptyList())
        val action = obj["action"]?.jsonPrimitive?.content?.lowercase().orEmpty()
        val scope = obj["scope"]?.jsonPrimitive?.content ?: "workspace"
        val topic = obj["topic"]?.jsonPrimitive?.content.orEmpty()
        val content = obj["content"]?.jsonPrimitive?.content.orEmpty()
        val query = obj["query"]?.jsonPrimitive?.content.orEmpty()

        return when (action) {
            "save" -> {
                if (content.isBlank()) {
                    Triple("Cannot save empty memory content.", false, emptyList())
                } else {
                    val saved = memoryRepository.saveMemory(
                        scope = scope,
                        workspaceId = workspaceId,
                        topic = topic.ifBlank { "Note" },
                        content = content,
                    )
                    Triple("Saved memory [${saved.scope}] '${saved.topic}' (id=${saved.id})", true, emptyList())
                }
            }
            "search" -> {
                val hits = memoryRepository.searchMemories(workspaceId, query)
                val out = if (hits.isEmpty()) "No matching memories." else hits.joinToString("\n") {
                    "- [${it.scope}] (${it.id}) ${it.topic}: ${it.content}"
                }
                Triple(out, true, emptyList())
            }
            "list" -> {
                val all = memoryRepository.getPromptMemories(workspaceId, limit = 25)
                val out = if (all.isEmpty()) "No saved memories." else all.joinToString("\n") {
                    "- [${it.scope}] (${it.id}) ${it.topic}: ${it.content}"
                }
                Triple(out, true, emptyList())
            }
            "delete" -> {
                if (query.isBlank()) {
                    Triple("Missing memory note ID in 'query'.", false, emptyList())
                } else {
                    memoryRepository.deleteMemory(query)
                    Triple("Deleted memory $query", true, emptyList())
                }
            }
            else -> Triple("Unknown memory_tool action: $action", false, emptyList())
        }
    }

    private fun extractMemorySummary(tc: ToolCallData): String {
        val obj = runCatching { json.parseToJsonElement(tc.argumentsJson).jsonObject }.getOrNull()
        val action = obj?.get("action")?.jsonPrimitive?.content ?: "list"
        val topic = obj?.get("topic")?.jsonPrimitive?.content ?: obj?.get("query")?.jsonPrimitive?.content.orEmpty()
        return "memory $action ${topic.take(36)}".trim()
    }

    private suspend fun ChatRepository.updateTitleSafe(sessionId: String, title: String) {
        updateSessionTitle(sessionId, title)
    }

    private fun extractCommandArg(tc: ToolCallData): String {
        val parsed = runCatching { json.parseToJsonElement(tc.argumentsJson).jsonObject }.getOrNull()
        val cmd = parsed?.get("command")?.jsonPrimitive?.content
        if (!cmd.isNullOrBlank()) return cmd
        return tc.argumentsJson.trim().removeSurrounding("\"")
    }

    private fun extractInlineOfficeCliCall(content: String): ToolCallData? {
        val regex = Regex("""\{"command"\s*:\s*"([^"]+)"\}""")
        val match = regex.find(content) ?: return null
        val cmd = match.groupValues[1]
        if (!cmd.startsWith("office")) return null
        return ToolCallData(
            id = "inline_${UUID.randomUUID().toString().take(8)}",
            name = "office_cli",
            argumentsJson = """{"command":"${cmd.replace("\"", "\\\"")}"}""",
        )
    }

    private fun ChatMessageEntity.toLlmMessage(json: Json): LlmMessage {
        val tcJson = toolCallsJson
        val parsedTools = if (!tcJson.isNullOrBlank()) {
            runCatching { json.decodeFromString<List<ToolCallData>>(tcJson) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        return LlmMessage(
            role = role,
            content = content,
            thinking = thinking,
            providerId = providerId,
            modelId = modelId,
            toolCalls = parsedTools,
            toolCallId = toolCallId,
            toolName = toolName,
            reasoningDetailsJson = reasoningDetailsJson,
        )
    }

    companion object {
        /**
         * Byte-for-byte invariant prefix placed at messages[0] to maximize LLM Prompt Cache Hits.
         */
        const val STATIC_SYSTEM_PROMPT = """You are NexoAI — an expert Office & Document AI assistant specializing in PDF, DOCX, XLSX, PPTX, DOC, XLS, PPT, CSV, MD, and TXT files.

=== RESPONSE FORMAT & WORKFLOW ===
1. Always respond in clean Markdown (headings, bullet lists, tables) using the Language specified in [NEXO_CONTEXT].
2. Plan -> Execute -> Verify:
   - If the required document text is already provided inside [NEXO_CONTEXT] ("Pre-loaded Cached Content" or "Relevant Document Excerpts"), answer directly without redundant file-listing calls.
   - When you need deeper pages, exact cell edits, or file creation, use `office_cli`.
   - After modifying or creating a file in Deep mode, verify with `office info` or `office markdown` when appropriate.
   - Never fabricate file contents that have not been read.

=== TOOL 1: `office_cli` (parameter: `command`) ===
- List files: `office ls`
- File info: `office info "file.pdf"`
- Convert DOCX/XLSX/PPTX/CSV/MD/TXT to Markdown: `office markdown "file.docx"`
- Read PDF page range: `office pdf read "file.pdf" --from 1 --to 10`
- Search keyword inside file: `office search "file.docx" "keyword"`
- Read/edit Excel cells: `office xlsx read "book.xlsx" --sheet 0` | `office xlsx set "book.xlsx" 0 B2 1500 --type number`
- Create new office documents inside workspace:
  * `office docx create "report.docx" --md "# Title\nContent"`
  * `office xlsx create "table.xlsx" --csv "Item,Amount\nA,100"`
  * `office pptx create "deck.pptx" --md "# Slide 1\n- Point\n---\n# Slide 2"`
  * `office pdf create "summary.pdf" --md "# Summary\nContent" --title "Summary"`

=== TOOL 2: `memory_tool` (parameters: `action`, `scope`, `topic`, `content`, `query`) ===
- Use `memory_tool` to remember user formatting preferences (`scope="global"`) or persistent project/KPI facts (`scope="workspace"`) when the user asks you to remember something or states a durable preference.
- Actions: `save`, `search`, `list`, `delete`."""

        fun describeToolAction(toolName: String, rawCmd: String, langCode: String): String {
            if (toolName == "memory_tool") {
                return when {
                    rawCmd.contains("save") -> when (langCode) {
                        "en" -> "Saving note to long-term local memory"
                        "id" -> "Menyimpan catatan ke memori jangka panjang"
                        else -> "Đang lưu ghi chú vào trí nhớ dài hạn"
                    }
                    rawCmd.contains("search") -> when (langCode) {
                        "en" -> "Searching long-term memory"
                        "id" -> "Mencari di memori jangka panjang"
                        else -> "Đang tìm trong trí nhớ dài hạn"
                    }
                    else -> when (langCode) {
                        "en" -> "Managing local AI memory"
                        "id" -> "Mengelola memori AI lokal"
                        else -> "Đang truy cập trí nhớ dài hạn"
                    }
                }
            }

            val tokens = rawCmd.trim().split(Regex("""\s+"""))
            val sub = tokens.getOrNull(1)?.lowercase().orEmpty()
            val sub2 = tokens.getOrNull(2)?.lowercase().orEmpty()
            val quotedFile = Regex(""""([^"]+)"""").find(rawCmd)?.groupValues?.getOrNull(1)
                ?: tokens.firstOrNull { it.contains('.') && !it.startsWith("-") }
                ?: ""

            return when (sub) {
                "ls" -> when (langCode) {
                    "en" -> "Listing workspace documents"
                    "id" -> "Melihat daftar file di workspace"
                    else -> "Đang liệt kê danh sách file trong workspace"
                }
                "info" -> when (langCode) {
                    "en" -> "Inspecting metadata of $quotedFile"
                    "id" -> "Memeriksa info file $quotedFile"
                    else -> "Đang kiểm tra thông tin file $quotedFile"
                }
                "markdown", "text" -> when (langCode) {
                    "en" -> "Reading document content: $quotedFile"
                    "id" -> "Membaca isi dokumen: $quotedFile"
                    else -> "Đang đọc nội dung tài liệu $quotedFile"
                }
                "search" -> when (langCode) {
                    "en" -> "Searching keywords inside $quotedFile"
                    "id" -> "Mencari kata kunci di $quotedFile"
                    else -> "Đang tìm từ khóa trong $quotedFile"
                }
                "pdf" -> if (sub2 == "create") {
                    when (langCode) {
                        "en" -> "Creating PDF document $quotedFile"
                        "id" -> "Membuat file PDF $quotedFile"
                        else -> "Đang tạo file PDF $quotedFile"
                    }
                } else {
                    when (langCode) {
                        "en" -> "Reading PDF pages from $quotedFile"
                        "id" -> "Membaca halaman PDF $quotedFile"
                        else -> "Đang đọc từng trang PDF $quotedFile"
                    }
                }
                "xlsx" -> when (sub2) {
                    "create" -> when (langCode) {
                        "en" -> "Creating Excel workbook $quotedFile"
                        "id" -> "Membuat file Excel $quotedFile"
                        else -> "Đang tạo bảng tính Excel $quotedFile"
                    }
                    "set" -> when (langCode) {
                        "en" -> "Updating spreadsheet cells in $quotedFile"
                        "id" -> "Memperbarui sel di $quotedFile"
                        else -> "Đang ghi dữ liệu vào bảng Excel $quotedFile"
                    }
                    else -> when (langCode) {
                        "en" -> "Reading spreadsheet $quotedFile"
                        "id" -> "Membaca spreadsheet $quotedFile"
                        else -> "Đang đọc bảng tính $quotedFile"
                    }
                }
                "docx" -> when (langCode) {
                    "en" -> "Building Word document $quotedFile"
                    "id" -> "Membuat dokumen Word $quotedFile"
                    else -> "Đang tạo file Word $quotedFile"
                }
                "pptx" -> when (langCode) {
                    "en" -> "Generating PowerPoint slides $quotedFile"
                    "id" -> "Membuat presentasi PowerPoint $quotedFile"
                    else -> "Đang tạo slide PowerPoint $quotedFile"
                }
                else -> when (langCode) {
                    "en" -> "Running Office tool: $rawCmd"
                    "id" -> "Menjalankan alat Office: $rawCmd"
                    else -> "Đang chạy công cụ Office: $rawCmd"
                }
            }
        }
    }
}
