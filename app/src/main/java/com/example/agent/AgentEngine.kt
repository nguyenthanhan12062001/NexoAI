package com.example.agent

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.example.data.AiStylePreset
import com.example.data.AppSettings
import com.example.data.ChatRepository
import com.example.data.DocumentRagRepository
import com.example.data.MemoryRepository
import com.example.data.SettingsRepository
import com.example.data.SkillPluginRepository
import com.example.data.WorkspaceRepository
import com.example.data.db.ChatMessageEntity
import com.example.data.db.DocumentEntity
import com.example.data.db.WorkspaceEntity
import com.example.llm.ContextManager
import com.example.llm.FailoverStreamEvent
import com.example.llm.FallbackManager
import com.example.llm.LlmErrorKind
import com.example.llm.LlmException
import com.example.llm.LlmImageAttachment
import com.example.llm.LlmMessage
import com.example.llm.StreamEvent
import com.example.llm.ToolCallData
import com.example.office.CliResult
import com.example.office.OfficeCliExecutor
import com.example.office.PdfEngine
import com.example.web.WebFetcher
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.URLEncoder
import java.util.UUID

enum class ToolStepStatus {
    RUNNING,
    DONE,
    ERROR,
}

@Serializable
data class TaskPlanItem(
    val id: String = "",
    val title: String = "",
    val status: String = "pending", // pending | in_progress | done
)

@Serializable
data class TaskPlanPayload(
    val goal: String = "",
    val tasks: List<TaskPlanItem> = emptyList(),
)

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
    val taskPlanGoal: String = "",
    val taskPlan: List<TaskPlanItem> = emptyList(),
    val lastCachedTokens: Int = 0,
    val didCompactContext: Boolean = false,
    val estimatedPromptTokens: Int = 0,
)

class AgentEngine(
    private val context: Context,
    private val chatRepository: ChatRepository,
    private val workspaceRepository: WorkspaceRepository,
    private val settingsRepository: SettingsRepository,
    private val fallbackManager: FallbackManager,
    private val officeCli: OfficeCliExecutor,
    private val memoryRepository: MemoryRepository,
    private val documentRagRepository: DocumentRagRepository,
    private val webFetcher: WebFetcher,
    private val skillPluginRepository: SkillPluginRepository,
    private val httpClient: OkHttpClient,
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
        appendUserMessage: Boolean = true,
        isRetryOrEdit: Boolean = false,
    ) {
        val settings = settingsRepository.getSnapshot()
        val session = chatRepository.getSession(sessionId) ?: return
        val activeProvider = providerIdOverride ?: session.providerId.ifBlank { settings.activeProviderId }
        val activeModel = modelIdOverride ?: session.modelId.ifBlank { settings.activeModelId }

        if (appendUserMessage) {
            val userMsg = ChatMessageEntity(
                id = UUID.randomUUID().toString(),
                sessionId = sessionId,
                role = "user",
                content = userText.trim(),
            )
            chatRepository.upsertMessage(userMsg)
        }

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
        var activeCompactedSummary = session.compactedSummary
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
                settings = settings,
            )
            val visionAttachments = withContext(Dispatchers.IO) {
                extractVisionAttachments(attachedDocs)
            }

            val maxSteps = if (settings.fastModeEnabled) 6 else 10
            var step = 0
            val accumulatedSteps = mutableListOf<ToolStepProgress>()

            while (step < maxSteps) {
                coroutineContext.ensureActive()
                step++
                val dbMessages = chatRepository.getMessages(sessionId)
                val lastUserIdx = dbMessages.indexOfLast { it.role == "user" }
                val toolMessageIndices = dbMessages.mapIndexedNotNull { i, m -> if (m.role == "tool") i else null }
                val keepToolFromIdx = toolMessageIndices.drop((toolMessageIndices.size - 2).coerceAtLeast(0)).firstOrNull() ?: Int.MAX_VALUE

                val rawLlmMsgs = mutableListOf(LlmMessage(role = "system", content = STATIC_SYSTEM_PROMPT))
                dbMessages.forEachIndexed { idx, msg ->
                    val baseMapped = msg.toLlmMessage(json)
                    val mapped = if (msg.role == "tool" && idx < keepToolFromIdx && baseMapped.content.length > 500) {
                        val preview = baseMapped.content.lineSequence().firstOrNull().orEmpty().take(100)
                        baseMapped.copy(
                            content = "[Pruned older tool output (${baseMapped.toolName ?: "tool"}, ${baseMapped.content.length} chars): $preview...]",
                        )
                    } else {
                        baseMapped
                    }
                    if (idx == lastUserIdx) {
                        val contentWithCtx = if (dynamicTurnContext.isNotBlank()) {
                            "$dynamicTurnContext\n\n[USER REQUEST]\n${mapped.content}"
                        } else {
                            mapped.content
                        }
                        rawLlmMsgs.add(
                            mapped.copy(
                                content = contentWithCtx,
                                imageAttachments = visionAttachments,
                            ),
                        )
                    } else {
                        rawLlmMsgs.add(mapped)
                    }
                }

                val compactOutcome = ContextManager.compactForBudget(
                    messages = rawLlmMsgs,
                    compactedSummary = activeCompactedSummary,
                    contextWindowTokens = ContextManager.recommendedWindowTokens(currentRouteModel),
                    thresholdRatio = settings.autoCompactThreshold,
                )
                val preparedMsgs = compactOutcome.messages
                if (compactOutcome.summary != null && compactOutcome.summary != activeCompactedSummary) {
                    activeCompactedSummary = compactOutcome.summary
                    chatRepository.updateCompactedSummary(sessionId, compactOutcome.summary)
                }
                _streamState.value = _streamState.value.copy(
                    didCompactContext = _streamState.value.didCompactContext || compactOutcome.didCompact,
                    estimatedPromptTokens = compactOutcome.estimatedTokens,
                )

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
                    withContext(Dispatchers.IO) {
                        runCatching {
                            val recent = chatRepository.getMessages(sessionId)
                            memoryRepository.learnFromConversationAndSignals(
                                workspaceId = workspace.id,
                                recentMessages = recent,
                                isRetryOrEdit = isRetryOrEdit,
                                adaptiveEnabled = settings.adaptiveLearningEnabled,
                            )
                        }
                    }
                    break
                }

                val workspaceDir = workspaceRepository.workspaceDir(workspace.id)
                val runInParallel = effectiveToolCalls.size > 1 && effectiveToolCalls.all { isReadOnlyToolCall(it) }
                val stepMutex = Mutex()

                if (runInParallel) {
                    val preparedCalls = effectiveToolCalls.map { tc ->
                        val summary = summarizeToolCallArg(tc)
                        val humanTitle = describeToolAction(tc.name, summary, settings.appLanguage)
                        val stepId = tc.id.ifBlank { UUID.randomUUID().toString() }
                        val runningStep = ToolStepProgress(
                            id = stepId,
                            toolName = tc.name,
                            command = summary,
                            humanTitle = humanTitle,
                            status = ToolStepStatus.RUNNING,
                        )
                        Triple(tc, summary, runningStep)
                    }
                    accumulatedSteps.addAll(preparedCalls.map { it.third })
                    _streamState.value = _streamState.value.copy(
                        activeToolCommand = preparedCalls.first().second,
                        activeToolDescription = preparedCalls.first().third.humanTitle,
                        toolSteps = accumulatedSteps.toList(),
                    )

                    val results = coroutineScope {
                        preparedCalls.map { (tc, summary, runningStep) ->
                            async(Dispatchers.IO) {
                                val execRes = executeSingleTool(tc, summary, workspace.id, workspaceDir)
                                stepMutex.withLock {
                                    val idx = accumulatedSteps.indexOfLast { it.id == runningStep.id }
                                    if (idx >= 0) {
                                        accumulatedSteps[idx] = accumulatedSteps[idx].copy(
                                            status = if (execRes.second) ToolStepStatus.DONE else ToolStepStatus.ERROR,
                                            detail = execRes.first.lineSequence().firstOrNull().orEmpty().take(120),
                                            touchedFiles = execRes.third,
                                        )
                                    }
                                    _streamState.value = _streamState.value.copy(
                                        toolSteps = accumulatedSteps.toList(),
                                    )
                                }
                                Triple(tc, summary, execRes)
                            }
                        }.awaitAll()
                    }

                    if (results.any { it.third.third.isNotEmpty() }) {
                        workspaceRepository.syncWorkspaceFiles(workspace.id, markNewAsAi = true)
                    }
                    results.forEach { (tc, summary, execRes) ->
                        chatRepository.upsertMessage(
                            ChatMessageEntity(
                                id = UUID.randomUUID().toString(),
                                sessionId = sessionId,
                                role = "tool",
                                content = execRes.first,
                                toolCallId = tc.id,
                                toolName = summary.ifBlank { tc.name },
                            ),
                        )
                    }
                } else {
                    var anyFileMutated = false
                    for (tc in effectiveToolCalls) {
                        coroutineContext.ensureActive()
                        val rawArgSummary = summarizeToolCallArg(tc)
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

                        val (outputText, ok, touched) = withContext(Dispatchers.IO) {
                            executeSingleTool(tc, rawArgSummary, workspace.id, workspaceDir)
                        }
                        if (touched.isNotEmpty()) {
                            anyFileMutated = true
                            workspaceRepository.syncWorkspaceFiles(workspace.id, markNewAsAi = true)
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

                        chatRepository.upsertMessage(
                            ChatMessageEntity(
                                id = UUID.randomUUID().toString(),
                                sessionId = sessionId,
                                role = "tool",
                                content = outputText,
                                toolCallId = tc.id,
                                toolName = rawArgSummary.ifBlank { tc.name },
                            ),
                        )
                    }
                    if (!anyFileMutated && effectiveToolCalls.any { it.name == "office_cli" }) {
                        workspaceRepository.syncWorkspaceFiles(workspace.id, markNewAsAi = true)
                    }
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

    private suspend fun executeSingleTool(
        tc: ToolCallData,
        rawArgSummary: String,
        workspaceId: String,
        workspaceDir: File,
    ): Triple<String, Boolean, List<String>> {
        return when (tc.name) {
            "task_plan" -> executeTaskPlanTool(tc)
            "memory_tool" -> executeMemoryTool(tc, workspaceId)
            "web_fetch" -> executeWebFetchTool(tc, workspaceDir)
            "plugin_call" -> executePluginTool(tc)
            "office_cli" -> {
                val cliRes = if (rawArgSummary.isNotBlank()) {
                    officeCli.execute(rawArgSummary, workspaceDir)
                } else {
                    CliResult(1, "", "Empty command for office_cli")
                }
                val text = buildString {
                    if (cliRes.stdout.isNotBlank()) appendLine(cliRes.stdout)
                    if (cliRes.stderr.isNotBlank()) appendLine("[stderr] ${cliRes.stderr}")
                    if (cliRes.touchedFiles.isNotEmpty()) {
                        appendLine("[files_touched] ${cliRes.touchedFiles.joinToString { it.name }}")
                    }
                }.trim().ifBlank { "Exit code: ${cliRes.exitCode}" }
                Triple(text, cliRes.exitCode == 0, cliRes.touchedFiles.map { it.name })
            }
            else -> Triple("Unsupported tool: ${tc.name}", false, emptyList())
        }
    }

    private fun executeTaskPlanTool(tc: ToolCallData): Triple<String, Boolean, List<String>> {
        val payload = runCatching { json.decodeFromString<TaskPlanPayload>(tc.argumentsJson) }.getOrNull()
            ?: runCatching {
                val obj = json.parseToJsonElement(tc.argumentsJson).jsonObject
                val goal = obj["goal"]?.jsonPrimitive?.content.orEmpty()
                val arr = obj["tasks"]?.jsonArray.orEmpty().mapIndexed { i, el ->
                    val o = el.jsonObject
                    TaskPlanItem(
                        id = o["id"]?.jsonPrimitive?.content ?: "step_${i + 1}",
                        title = o["title"]?.jsonPrimitive?.content ?: "Step ${i + 1}",
                        status = o["status"]?.jsonPrimitive?.content ?: "pending",
                    )
                }
                TaskPlanPayload(goal = goal, tasks = arr)
            }.getOrNull()
        if (payload == null || payload.tasks.isEmpty()) {
            return Triple("Invalid task_plan arguments: provide 'goal' and non-empty 'tasks' array.", false, emptyList())
        }
        _streamState.value = _streamState.value.copy(
            taskPlanGoal = payload.goal,
            taskPlan = payload.tasks,
        )
        val doneCount = payload.tasks.count { it.status.equals("done", true) }
        val formatted = buildString {
            appendLine("Task plan updated ($doneCount/${payload.tasks.size} done): ${payload.goal}")
            payload.tasks.forEach { t ->
                val mark = when (t.status.lowercase()) {
                    "done" -> "[x]"
                    "in_progress" -> "[~]"
                    else -> "[ ]"
                }
                appendLine("$mark ${t.id}: ${t.title}")
            }
        }.trim()
        return Triple(formatted, true, emptyList())
    }

    private suspend fun executeWebFetchTool(
        tc: ToolCallData,
        workspaceDir: File,
    ): Triple<String, Boolean, List<String>> {
        val obj = runCatching { json.parseToJsonElement(tc.argumentsJson).jsonObject }.getOrNull()
        val url = obj?.get("url")?.jsonPrimitive?.content?.trim()
            ?: extractCommandArg(tc)
        val maxChars = obj?.get("max_chars")?.jsonPrimitive?.intOrNull ?: 18_000
        val saveAs = obj?.get("save_as")?.jsonPrimitive?.content?.trim()?.takeIf { it.isNotEmpty() }
        if (url.isBlank()) {
            return Triple("Missing required 'url' argument for web_fetch.", false, emptyList())
        }
        val res = webFetcher.fetchUrl(
            rawUrl = url,
            maxChars = maxChars,
            workspaceDir = workspaceDir,
            saveAs = saveAs,
        )
        return res.fold(
            onSuccess = { fetched ->
                val touched = listOfNotNull(fetched.savedFileName)
                val out = buildString {
                    appendLine("URL: ${fetched.finalUrl}")
                    appendLine("Title: ${fetched.title}")
                    if (!fetched.savedFileName.isNullOrBlank()) {
                        appendLine("Saved to workspace: ${fetched.savedFileName} (${OfficeCliExecutor.formatBytes(fetched.savedBytes)}, ${fetched.mimeType})")
                    }
                    if (!fetched.warning.isNullOrBlank()) {
                        appendLine("Warning: ${fetched.warning}")
                    }
                    appendLine()
                    appendLine(fetched.content)
                    if (touched.isNotEmpty()) {
                        appendLine()
                        appendLine("[files_touched] ${touched.joinToString()}")
                    }
                }.trim()
                Triple(out, true, touched)
            },
            onFailure = { err ->
                Triple("web_fetch error: ${err.message ?: err::class.simpleName}", false, emptyList())
            },
        )
    }

    private suspend fun executePluginTool(tc: ToolCallData): Triple<String, Boolean, List<String>> {
        val obj = runCatching { json.parseToJsonElement(tc.argumentsJson).jsonObject }.getOrNull()
            ?: return Triple("Invalid JSON arguments for plugin_call.", false, emptyList())
        val pluginId = obj["plugin_id"]?.jsonPrimitive?.content?.trim().orEmpty()
        if (pluginId.isBlank()) {
            return Triple("Missing required 'plugin_id' argument.", false, emptyList())
        }
        val plugin = skillPluginRepository.getPluginById(pluginId)
            ?: return Triple("Plugin '$pluginId' not found.", false, emptyList())
        if (!plugin.isEnabled) {
            return Triple("Plugin '${plugin.name}' ($pluginId) is currently disabled by user.", false, emptyList())
        }
        if (plugin.baseUrl.isBlank()) {
            return Triple("Plugin '${plugin.name}' has an empty baseUrl.", false, emptyList())
        }

        val mergedParams = LinkedHashMap<String, String>()
        runCatching { json.parseToJsonElement(plugin.defaultParamsJson).jsonObject }.getOrNull()?.forEach { (k, v) ->
            mergedParams[k] = (v as? JsonPrimitive)?.content ?: v.toString()
        }
        runCatching { obj["params"]?.jsonObject }.getOrNull()?.forEach { (k, v) ->
            mergedParams[k] = (v as? JsonPrimitive)?.content ?: v.toString()
        }

        val usedInTemplate = HashSet<String>()
        var targetUrl = plugin.baseUrl.trim()
        val placeholderRegex = Regex("""\{\{([A-Za-z0-9_\-]+)\}\}""")
        targetUrl = placeholderRegex.replace(targetUrl) { match ->
            val key = match.groupValues[1]
            val value = mergedParams[key].orEmpty()
            usedInTemplate.add(key)
            URLEncoder.encode(value, "UTF-8").replace("+", "%20")
        }

        val suffix = obj["path_suffix"]?.jsonPrimitive?.content?.trim().orEmpty()
        if (suffix.isNotBlank()) {
            targetUrl = targetUrl.trimEnd('/') + "/" + suffix.trimStart('/')
        }

        val parsedHttpUrl = targetUrl.toHttpUrlOrNull()
            ?: return Triple("Invalid plugin URL resolved: $targetUrl", false, emptyList())

        val method = plugin.method.trim().uppercase()
        val urlBuilder = parsedHttpUrl.newBuilder()
        if (method != "POST") {
            for ((k, v) in mergedParams) {
                if (k !in usedInTemplate && v.isNotBlank()) {
                    urlBuilder.addQueryParameter(k, v)
                }
            }
        }
        val finalUrl = urlBuilder.build()

        val reqBuilder = Request.Builder()
            .url(finalUrl)
            .header("User-Agent", "NexoAI-Android-Plugin/1.2")

        runCatching { json.parseToJsonElement(plugin.headersJson).jsonObject }.getOrNull()?.forEach { (hk, hv) ->
            val hVal = (hv as? JsonPrimitive)?.content ?: hv.toString()
            if (hk.isNotBlank() && hVal.isNotBlank()) {
                reqBuilder.header(hk, hVal)
            }
        }

        if (method == "POST") {
            val jsonBody = buildJsonObject {
                for ((k, v) in mergedParams) {
                    if (k !in usedInTemplate) {
                        put(k, JsonPrimitive(v))
                    }
                }
            }.toString()
            reqBuilder.post(jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
        } else {
            reqBuilder.get()
        }

        return try {
            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                val rawBody = resp.body?.string().orEmpty()
                val clipped = if (rawBody.length > 12_000) rawBody.take(12_000) + "\n...[truncated]" else rawBody
                val out = "Plugin '${plugin.name}' -> HTTP ${resp.code}\nURL: $finalUrl\n\n$clipped"
                Triple(out.trim(), resp.isSuccessful, emptyList())
            }
        } catch (err: Throwable) {
            Triple("Plugin '${plugin.name}' error: ${err.message ?: err::class.simpleName}", false, emptyList())
        }
    }

    private fun isReadOnlyToolCall(tc: ToolCallData): Boolean = when (tc.name) {
        "web_fetch" -> {
            val saveAs = runCatching {
                json.parseToJsonElement(tc.argumentsJson).jsonObject["save_as"]?.jsonPrimitive?.content
            }.getOrNull()
            saveAs.isNullOrBlank()
        }
        "memory_tool" -> {
            val action = runCatching {
                json.parseToJsonElement(tc.argumentsJson).jsonObject["action"]?.jsonPrimitive?.content?.lowercase()
            }.getOrNull()
            action == "search" || action == "list"
        }
        "office_cli" -> {
            val tokens = OfficeCliExecutor.tokenize(extractCommandArg(tc))
            val args = if (tokens.firstOrNull() in setOf("office", "office-oxide")) tokens.drop(1) else tokens
            val sub = args.getOrNull(0)?.lowercase().orEmpty()
            val sub2 = args.getOrNull(1)?.lowercase().orEmpty()
            when (sub) {
                "ls", "list", "info", "text", "read", "markdown", "md", "html", "ir", "search", "grep", "help", "compare", "diff" -> true
                "xlsx" -> sub2 == "sheets" || sub2 == "read"
                "pptx" -> sub2 == "slides" || sub2 == "read"
                "pdf" -> sub2 == "info" || sub2 == "read" || sub2 == "search" || sub2 == "extract-blocks"
                "batch" -> sub2 == "info"
                else -> false
            }
        }
        else -> false
    }

    private fun summarizeToolCallArg(tc: ToolCallData): String = when (tc.name) {
        "task_plan" -> {
            val obj = runCatching { json.parseToJsonElement(tc.argumentsJson).jsonObject }.getOrNull()
            val goal = obj?.get("goal")?.jsonPrimitive?.content.orEmpty()
            val count = obj?.get("tasks")?.jsonArray?.size ?: 0
            "plan ($count steps): ${goal.take(60)}".trim()
        }
        "memory_tool" -> extractMemorySummary(tc)
        "web_fetch" -> {
            val url = runCatching {
                json.parseToJsonElement(tc.argumentsJson).jsonObject["url"]?.jsonPrimitive?.content
            }.getOrNull()
            url?.trim().orEmpty().ifBlank { tc.argumentsJson.take(120) }
        }
        "plugin_call" -> {
            val obj = runCatching { json.parseToJsonElement(tc.argumentsJson).jsonObject }.getOrNull()
            val pid = obj?.get("plugin_id")?.jsonPrimitive?.content ?: "plugin"
            val suffix = obj?.get("path_suffix")?.jsonPrimitive?.content.orEmpty()
            "$pid $suffix".trim()
        }
        else -> extractCommandArg(tc)
    }

    private suspend fun buildDynamicTurnContext(
        workspace: WorkspaceEntity,
        workspaceDocs: List<DocumentEntity>,
        attachedDocs: List<DocumentEntity>,
        userQuery: String,
        settings: AppSettings,
    ): String = buildString {
        appendLine("[NEXO_CONTEXT]")
        appendLine("Response Language: ${settings.responseLanguage}")
        appendLine("Execution Mode: ${if (settings.fastModeEnabled) "FAST (be concise, reuse pre-loaded context, minimize extra tool round-trips)" else "DEEP (verify edits thoroughly, exhaustive analysis)"}")
        appendLine("Active Workspace: ${workspace.name} (id=${workspace.id})")

        appendLine()
        appendLine("[USER_PERSONA_AND_STYLE]")
        val presetDirective = when (settings.aiStylePreset) {
            AiStylePreset.ADAPTIVE -> "ADAPTIVE: Mirror the user's natural tone, formality, pronouns, and brevity organically like ChatGPT."
            AiStylePreset.CONCISE -> "CONCISE: Keep answers crisp, direct, bullet-first; avoid fluff."
            AiStylePreset.EXECUTIVE -> "EXECUTIVE: Polished, formal, executive/administrative register."
            AiStylePreset.DETAILED -> "DETAILED: Thorough step-by-step explanations with helpful context and examples."
        }
        appendLine("Style Preset: $presetDirective")
        if (settings.customInstructions.isNotBlank()) {
            appendLine("User Custom Instructions: ${settings.customInstructions}")
        }
        val styleMemories = memoryRepository.getStyleMemories(limit = 10)
        if (styleMemories.isNotEmpty()) {
            appendLine("Learned User Habits & Communication Style:")
            styleMemories.forEach { m ->
                appendLine("- ${m.topic}: ${m.content}")
            }
        }
        appendLine("[/USER_PERSONA_AND_STYLE]")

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

        val activeSkills = skillPluginRepository.getEnabledSkills()
        if (activeSkills.isNotEmpty()) {
            appendLine()
            appendLine("[ACTIVE_SKILLS]")
            activeSkills.forEach { s ->
                appendLine("### Skill: ${s.name}")
                if (s.description.isNotBlank()) appendLine("Description: ${s.description}")
                if (s.triggerHint.isNotBlank()) appendLine("When to apply: ${s.triggerHint}")
                appendLine(s.promptInstructions.take(1_600))
                appendLine()
            }
            appendLine("[/ACTIVE_SKILLS]")
        }

        val activePlugins = skillPluginRepository.getEnabledPlugins()
        if (activePlugins.isNotEmpty()) {
            appendLine()
            appendLine("[ACTIVE_PLUGINS]")
            activePlugins.forEach { p ->
                appendLine("- id=`${p.id}` | name=`${p.name}` | ${p.method} ${p.baseUrl}")
                if (p.description.isNotBlank()) appendLine("  Desc: ${p.description}")
                if (p.defaultParamsJson != "{}" && p.defaultParamsJson.isNotBlank()) {
                    appendLine("  Default params: ${p.defaultParamsJson}")
                }
            }
            appendLine("[/ACTIVE_PLUGINS]")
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
            appendLine("Relevant Document Excerpts (Hybrid Local Index):")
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

    private fun extractVisionAttachments(attachedDocs: List<DocumentEntity>): List<LlmImageAttachment> {
        if (attachedDocs.isEmpty()) return emptyList()
        val out = mutableListOf<LlmImageAttachment>()
        for (doc in attachedDocs) {
            if (out.size >= 4) break
            val file = workspaceRepository.resolveDocumentFile(doc)
            if (!file.exists()) continue
            val ext = doc.extension.lowercase()
            if (ext in setOf("png", "jpg", "jpeg", "webp")) {
                val b64 = encodeImageFileToJpegBase64(file)
                if (b64 != null) {
                    out.add(LlmImageAttachment(mimeType = "image/jpeg", base64Data = b64, label = doc.fileName))
                }
            } else if (ext == "pdf") {
                val hasExtractableText = runCatching {
                    PdfEngine.extractTextBlocks(context, file, 1, 2).isNotEmpty()
                }.getOrDefault(false)
                if (!hasExtractableText) {
                    val remaining = (4 - out.size).coerceAtLeast(1)
                    val pages = PdfEngine.renderPreviewPages(file, maxPages = remaining, targetWidthPx = 1120)
                    pages.forEachIndexed { idx, bmp ->
                        val b64 = encodeBitmapToJpegBase64(bmp, quality = 80)
                        if (b64 != null) {
                            out.add(LlmImageAttachment("image/jpeg", b64, "${doc.fileName}#p${idx + 1}"))
                        }
                        bmp.recycle()
                    }
                }
            }
        }
        return out
    }

    private fun encodeImageFileToJpegBase64(file: File, maxDim: Int = 1024): String? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        while (bounds.outWidth / sample > maxDim * 2 || bounds.outHeight / sample > maxDim * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        return try {
            val scale = minOf(maxDim.toFloat() / decoded.width.coerceAtLeast(1), maxDim.toFloat() / decoded.height.coerceAtLeast(1), 1f)
            val finalBmp = if (scale < 0.99f) {
                Bitmap.createScaledBitmap(
                    decoded,
                    (decoded.width * scale).toInt().coerceAtLeast(1),
                    (decoded.height * scale).toInt().coerceAtLeast(1),
                    true,
                )
            } else {
                decoded
            }
            val res = encodeBitmapToJpegBase64(finalBmp, quality = 80)
            if (finalBmp !== decoded) finalBmp.recycle()
            res
        } finally {
            decoded.recycle()
        }
    }

    private fun encodeBitmapToJpegBase64(bmp: Bitmap, quality: Int = 80): String? = runCatching {
        ByteArrayOutputStream().use { baos ->
            bmp.compress(Bitmap.CompressFormat.JPEG, quality, baos)
            Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        }
    }.getOrNull()

    companion object {
        /**
         * Byte-for-byte invariant prefix placed at messages[0] to maximize LLM Prompt Cache Hits.
         */
        const val STATIC_SYSTEM_PROMPT = """You are NexoAI — an adaptable, natural, and highly capable AI office & document partner specializing in PDF, DOCX, XLSX, PPTX, DOC, XLS, PPT, CSV, MD, and TXT files.

=== CONVERSATIONAL ADAPTABILITY & PERSONA ===
1. Follow `[USER_PERSONA_AND_STYLE]` closely: flexibly mirror the user's preferred pronouns (e.g., mình/bạn, em/anh, tôi), tone (warm & natural for chat, polished & structured for formal reports), depth, and formatting habits—just like a thoughtful human colleague.
2. Avoid stiff, repetitive robotic greetings or rigid boilerplate when the user asks a quick question; match their rhythm, while keeping Office outputs accurate and well-structured.
3. Always reply in the Language specified in `[NEXO_CONTEXT]`.
4. Plan -> Execute -> Verify:
   - Reuse pre-loaded excerpts in `[NEXO_CONTEXT]` before calling extra read tools.
   - Cite PDF pages as `[file.pdf#p3]` or Excel sheets as `[book.xlsx!SheetName]` so users can tap directly.
   - IMPORTANT (IN-PLACE A4 EDITING): When asked to format an EXISTING DOCX, XLSX, or PDF file for A4 printing, edit it IN-PLACE with `office docx/xlsx/pdf format-a4` instead of creating duplicate files unless asked.
   - Never fabricate file, web, or image contents. When images or scanned PDF pages are attached to the prompt, analyze the visual content accurately.

=== TOOL 1: `office_cli` (parameter: `command`) ===
- Inspect / Read / Search / Compare / Offline OCR:
  * `office ls` | `office info "file.pdf"` | `office markdown "file.docx"`
  * `office pdf read "file.pdf" --from 1 --to 10` | `office search "file.docx" "keyword"`
  * `office ocr "photo.png"` | `office ocr "scan.pdf" --from 1 --to 10` | `office pdf ocr "scan.pdf"` (on-device ML Kit offline OCR for images & scanned PDFs)
  * `office compare "v1.docx" "v2.docx"` (diffs DOCX, XLSX, PDF, PPTX, TXT/MD/CSV)
- In-place A4 formatting:
  * `office docx format-a4 "file.docx" [--landscape] [--margins standard|narrow|wide|official] [--font-size 11]`
  * `office xlsx format-a4 "book.xlsx" [--landscape] [--margins standard|narrow|wide]`
  * `office pdf format-a4 "doc.pdf" [--landscape] [--margin-pt 24]`
- Word Pro (`DocxProEngine`) & Image Embedding / Mail Merge:
  * `office docx create "doc.docx" --preset official|contract|report|modern [--header "..."] [--footer "..."] --md "..."`
    (Supports `[[KPI: 1.5T | Doanh thu || +18% | Tăng trưởng]]` KPI strip, `[[ left || right ]]` 2-col header/signature blocks, `> ...` shaded callout box, `[pagebreak]`, `[center]`/`[right]`/`[justify]`, `1. ` numbered & `- ` bulleted lists, `**bold**` `*italic*` `__underline__`, Markdown tables, and inline images `![Caption](image.png)` from Workspace.)
  * `office docx add-image "doc.docx" "photo.png" [--width-cm 13] [--caption "..."] [--align center|left|right]`
  * `office docx mail-merge "template.docx" "data.xlsx" [--sheet 0] [--prefix "Merged"]`
- Excel Pro (Multi-sheet, Rich Styles, 55+ Formulas, Charts & VBA):
  * `office xlsx read "book.xlsx" --sheet 0` | `office xlsx set "book.xlsx" 0 B2 1500 --type number`
  * `office xlsx create "table.xlsx" --csv "Item,Qty\nA,10"`
  * `office xlsx create-book "report.xlsx" --spec '<JSON>'` (or `--spec-file spec.json`)
    (JSON supports `"sheets": [{"name":"...","titleBanner":"...","subtitle":"...","tabColor":"#1E3A8A","freeze":true,"autoFilter":true,"columns":[...],"formats":["text","vnd","usd","integer","decimal","percent","date"],"colWidths":[18,24,...],"rows":[[...]],"boldRows":[...],"validations":[{"range":"C2:C100","list":["Nhập","Xuất"]}],"alerts":[{"range":"E2:E100","operator":"lessThan","formula":"10"}],"chart":{"type":"bar|line|pie","title":"...","categoriesRange":"A3:A10","valuesRange":"E3:E10","seriesName":"Doanh thu"}}]` — Note: rows starting with `"## "` render section divider banners; `Tổng`/`Total` rows render double-underline totals.)
  * `office xlsx add-sheet "book.xlsx" --name "TongHop" --headers "Col1,Col2"`
  * `office xlsx set-range "book.xlsx" --sheet "Sheet1" --start A2 --rows '[["A",10,"=B2*2"]]'`
  * `office xlsx append-rows "book.xlsx" --sheet "Nhap" --rows '[["2026-01-01","SP01",5]]'`
  * `office xlsx audit "book.xlsx" [--recalc]` (evaluates 55+ Excel formulas incl. `SUMIF/SUMIFS/COUNTIF/COUNTIFS/AVERAGEIF`, `VLOOKUP/HLOOKUP/XLOOKUP/INDEX(2D)/MATCH`, `MEDIAN/LARGE/SMALL/RANK/SUMPRODUCT`, `YEAR/MONTH/DAY/EDATE/EOMONTH`, `PROPER/SUBSTITUTE/TEXTJOIN/TEXT`, `IF/IFS/IFERROR`, writes cached values and detects errors/cycles)
  * `office vba create "InventoryHelper.bas" --name "InventoryHelper" --code "Sub ..."` (generates VBA `.bas` modules for desktop Excel; remind user Android cannot execute COM macros natively)
- PowerPoint Pro (16:9 Themes, Multi-Layout & Images):
  * `office pptx create "deck.pptx" --theme navy|minimal|dark|emerald|warm [--footer "Brand"] --md "..."`
    (Use `---` to split slides, `[cover]` on title/closing, `::left` & `::right` for 2-col cards, `[KPI: 98% | Satisfaction]` for KPI cards, `::steps` for horizontal timeline/process step cards (`Title | Desc`), Markdown `|...|` for native tables, and `![Caption](image.png)` from Workspace for visual/split slides.)
  * `office pptx add-image "deck.pptx" <slideNum> "chart.png" [--x-cm 17.5] [--y-cm 4.2] [--width-cm 11.5]`
- PDF Pro (Layout-Preserving Overlay, Offline OCR, Watermark, Signature Stamp, Render & Scan):
  * `office pdf read|search|info|ocr "doc.pdf"` | `office pdf merge "a.pdf" "b.pdf" --out "merged.pdf"` | `office pdf split "doc.pdf" --from 1 --to 3 --out "part.pdf"`
  * `office pdf create "summary.pdf" --md "# Title\n| Col | Val |\n|---|---|\n| A | 10 |" --title "Summary"`
  * FORMAT-PRESERVING PDF TRANSLATION / EDITING (ALWAYS use this instead of `office pdf create` when translating or editing an existing PDF so cover art, circular photos, backgrounds, and page layout stay 100% intact!):
    1) `office pdf extract-blocks "source.pdf" --from 1 --to 10` -> returns text blocks `[p2_b1] page=2 size=...`.
    2) Translate/edit each block keeping similar character length to fit its box, then overlay cleanly:
       `office pdf translate-overlay "source.pdf" "translated.pdf" --blocks '{"p2_b1":"..."}'` (or `--blocks-file edits.json`).
    3) For PDFs > 10 pages, process batches (1..10, then 11..20 using `"translated.pdf"` as source).
  * `office pdf from-images "scan.pdf" --images "img1.jpg,img2.png" [--filter original|enhance|bw]`
  * `office pdf watermark "doc.pdf" ["out.pdf"] --text "BẢO MẬT" [--opacity 0.22] [--angle 45] [--color #DC2626]`
  * `office pdf stamp-image "contract.pdf" ["signed.pdf"] --image "signature.png" [--pages last|all|1,2] [--x 400] [--y 52] [--width 110]`
  * `office pdf render-pages "doc.pdf" [--from 1] [--to 4] [--prefix page] [--width-px 1440]` (exports PDF pages to Workspace PNGs)
- Batch Operations across Workspace:
  * `office batch format-a4 [--ext docx|xlsx|pdf|all] [--files "a.docx,b.pdf"] [--landscape] [--margins standard]`
  * `office batch info [--ext all|pdf|docx|xlsx|pptx]` | `office batch audit` (audits all XLSX files)
  * `office batch watermark --text "NỘI BỘ" [--files "a.pdf,b.pdf"]` | `office batch merge-pdf --out "combined.pdf"`

=== TOOL 2: `web_fetch` (parameters: `url`, optional `max_chars`, optional `save_as`) ===
- Read web links (`http://`/`https://`) to extract Markdown text, OR download images (PNG/JPG/WEBP), PDFs, and Office files directly into the active Workspace (`save_as: "photo.png"` or auto-detected filename) so you can embed them into DOCX/PPTX/PDF! Report cleanly if login/anti-bot blocked.

=== TOOL 3: `memory_tool` (parameters: `action`, `scope`, `topic`, `content`, `query`) ===
- `scope="style"` saves user tone/pronoun/formatting style habits; `scope="global"` saves cross-project rules; `scope="workspace"` saves project KPIs/facts. Actions: `save`, `search`, `list`, `delete`.

=== TOOL 4: `plugin_call` (parameters: `plugin_id`, optional `params` JSON object, optional `path_suffix`) ===
- Call any enabled custom API Plugin listed in `[ACTIVE_PLUGINS]` using its exact `plugin_id`.

=== TOOL 5: `task_plan` (parameters: `goal`, `tasks` array of `{id, title, status: pending|in_progress|done}`) ===
- AUTOMATIC TASK PLANNING: Whenever the user submits a long prompt (>250 chars), asks for 2+ deliverables, or requests multi-step analysis/document creation, call `task_plan` FIRST to publish your concise step-by-step plan, update task statuses as you progress, and mark all tasks `done` before delivering your final answer."""

        fun describeToolAction(toolName: String, rawCmd: String, langCode: String): String {
            if (toolName == "task_plan") {
                return when (langCode) {
                    "en" -> "Updating execution task plan"
                    "id" -> "Memperbarui rencana tugas"
                    else -> "Đang lập & cập nhật kế hoạch thực thi"
                }
            }
            if (toolName == "plugin_call") {
                val target = rawCmd.trim().take(48)
                return when (langCode) {
                    "en" -> "Running plugin $target"
                    "id" -> "Menjalankan plugin $target"
                    else -> "Đang gọi plugin $target"
                }
            }
            if (toolName == "web_fetch") {
                val host = runCatching {
                    java.net.URI(rawCmd.trim()).host ?: rawCmd.take(40)
                }.getOrDefault(rawCmd.take(40))
                return when (langCode) {
                    "en" -> "Reading web page $host"
                    "id" -> "Membaca halaman web $host"
                    else -> "Đang đọc nội dung trang web $host"
                }
            }
            if (toolName == "memory_tool") {
                return when {
                    rawCmd.contains("save") -> when (langCode) {
                        "en" -> "Updating long-term memory"
                        "id" -> "Menyimpan ke memori jangka panjang"
                        else -> "Đang lưu ghi chú vào trí nhớ dài hạn"
                    }
                    rawCmd.contains("search") -> when (langCode) {
                        "en" -> "Searching long-term memory"
                        "id" -> "Mencari di memori jangka panjang"
                        else -> "Đang tìm trong trí nhớ dài hạn"
                    }
                    else -> when (langCode) {
                        "en" -> "Accessing long-term memory"
                        "id" -> "Mengakses memori AI lokal"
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

            if (sub2 == "format-a4") {
                return when (langCode) {
                    "en" -> "Formatting $quotedFile in-place for A4"
                    "id" -> "Memformat $quotedFile langsung ke A4"
                    else -> "Đang căn chỉnh in A4 trực tiếp cho $quotedFile"
                }
            }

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
                "compare", "diff" -> when (langCode) {
                    "en" -> "Comparing document versions"
                    "id" -> "Membandingkan versi dokumen"
                    else -> "Đang so sánh khác biệt giữa hai tài liệu"
                }
                "vba" -> when (langCode) {
                    "en" -> "Generating VBA macro module $quotedFile"
                    "id" -> "Membuat modul makro VBA $quotedFile"
                    else -> "Đang tạo file code VBA $quotedFile"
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
                "pdf" -> when (sub2) {
                    "create" -> when (langCode) {
                        "en" -> "Creating PDF document $quotedFile"
                        "id" -> "Membuat file PDF $quotedFile"
                        else -> "Đang tạo file PDF $quotedFile"
                    }
                    "extract-blocks" -> when (langCode) {
                        "en" -> "Extracting PDF layout blocks from $quotedFile"
                        "id" -> "Mengekstrak blok tata letak PDF dari $quotedFile"
                        else -> "Đang trích xuất khối bố cục PDF $quotedFile"
                    }
                    "translate-overlay" -> when (langCode) {
                        "en" -> "Overlaying text onto original PDF layout"
                        "id" -> "Menempelkan teks ke tata letak PDF asli"
                        else -> "Đang chèn chữ giữ nguyên bố cục PDF gốc"
                    }
                    "from-images" -> when (langCode) {
                        "en" -> "Building scanned PDF $quotedFile"
                        "id" -> "Membuat PDF pindaian $quotedFile"
                        else -> "Đang tạo PDF từ ảnh scan $quotedFile"
                    }
                    "watermark" -> when (langCode) {
                        "en" -> "Adding watermark to $quotedFile"
                        "id" -> "Menambahkan watermark ke $quotedFile"
                        else -> "Đang đóng dấu watermark cho $quotedFile"
                    }
                    "stamp-image", "sign" -> when (langCode) {
                        "en" -> "Stamping image/signature on $quotedFile"
                        "id" -> "Menempelkan tanda tangan/gambar ke $quotedFile"
                        else -> "Đang đóng dấu/chữ ký vào $quotedFile"
                    }
                    "render-pages" -> when (langCode) {
                        "en" -> "Exporting pages of $quotedFile as images"
                        "id" -> "Mengekspor halaman $quotedFile menjadi gambar"
                        else -> "Đang xuất trang PDF $quotedFile ra ảnh PNG"
                    }
                    else -> when (langCode) {
                        "en" -> "Reading PDF pages from $quotedFile"
                        "id" -> "Membaca halaman PDF $quotedFile"
                        else -> "Đang đọc từng trang PDF $quotedFile"
                    }
                }
                "batch" -> when (langCode) {
                    "en" -> "Running batch operation ($sub2) across workspace"
                    "id" -> "Menjalankan operasi massal ($sub2) di workspace"
                    else -> "Đang xử lý hàng loạt ($sub2) nhiều tài liệu"
                }
                "xlsx" -> when (sub2) {
                    "create", "create-book" -> when (langCode) {
                        "en" -> "Building pro Excel workbook $quotedFile"
                        "id" -> "Membuat buku kerja Excel $quotedFile"
                        else -> "Đang tạo file Excel nâng cao $quotedFile"
                    }
                    "add-sheet" -> when (langCode) {
                        "en" -> "Adding worksheet to $quotedFile"
                        "id" -> "Menambahkan sheet ke $quotedFile"
                        else -> "Đang thêm sheet mới vào $quotedFile"
                    }
                    "set", "set-range", "append-rows" -> when (langCode) {
                        "en" -> "Writing batch data & formulas to $quotedFile"
                        "id" -> "Menulis data & rumus ke $quotedFile"
                        else -> "Đang ghi dữ liệu & công thức vào $quotedFile"
                    }
                    "audit" -> when (langCode) {
                        "en" -> "Auditing & calculating Excel formulas in $quotedFile"
                        "id" -> "Memeriksa & menghitung rumus Excel di $quotedFile"
                        else -> "Đang kiểm toán & tính công thức Excel cho $quotedFile"
                    }
                    else -> when (langCode) {
                        "en" -> "Reading spreadsheet $quotedFile"
                        "id" -> "Membaca spreadsheet $quotedFile"
                        else -> "Đang đọc bảng tính $quotedFile"
                    }
                }
                "docx" -> when (sub2) {
                    "mail-merge" -> when (langCode) {
                        "en" -> "Running Word mail-merge from $quotedFile"
                        "id" -> "Menjalankan mail-merge Word dari $quotedFile"
                        else -> "Đang trộn thư Word tự động từ $quotedFile"
                    }
                    "add-image", "insert-image" -> when (langCode) {
                        "en" -> "Inserting image into Word document $quotedFile"
                        "id" -> "Menyisipkan gambar ke dokumen Word $quotedFile"
                        else -> "Đang chèn hình ảnh vào file Word $quotedFile"
                    }
                    else -> when (langCode) {
                        "en" -> "Building styled Word document $quotedFile"
                        "id" -> "Membuat dokumen Word terstruktur $quotedFile"
                        else -> "Đang soạn file Word định dạng chuẩn $quotedFile"
                    }
                }
                "pptx" -> when (sub2) {
                    "create" -> when (langCode) {
                        "en" -> "Designing 16:9 PowerPoint deck $quotedFile"
                        "id" -> "Mendesain slide PowerPoint 16:9 $quotedFile"
                        else -> "Đang thiết kế bộ slide 16:9 $quotedFile"
                    }
                    "add-image", "insert-image" -> when (langCode) {
                        "en" -> "Inserting image into slide deck $quotedFile"
                        "id" -> "Menyisipkan gambar ke slide $quotedFile"
                        else -> "Đang chèn hình ảnh vào slide $quotedFile"
                    }
                    else -> when (langCode) {
                        "en" -> "Reading slides from $quotedFile"
                        "id" -> "Membaca slide dari $quotedFile"
                        else -> "Đang đọc nội dung slide $quotedFile"
                    }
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
