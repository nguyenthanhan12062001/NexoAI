package com.example.agent

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.example.data.AiStylePreset
import com.example.data.AppSettings
import com.example.data.ChatRepository
import com.example.data.DocumentRagRepository
import com.example.data.DocumentRagRepository.Companion.PromptRagIntent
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
import com.example.tools.ExecutionStatus
import com.example.tools.ToolExecutionContext
import com.example.tools.ToolExecutionManager
import com.example.tools.ToolRegistry
import com.example.tools.ToolRouteGroup
import com.example.tools.ToolRouter
import com.example.web.WebFetcher
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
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
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.coroutineContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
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
    val startedAtMs: Long = System.currentTimeMillis(),
    val durationMs: Long? = null,
)

data class PendingToolApproval(
    val executionId: String,
    val toolId: String,
    val reason: String,
    val summary: String,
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
    val pendingApproval: PendingToolApproval? = null,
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
    private val toolRegistry: ToolRegistry,
    private val toolExecutionManager: ToolExecutionManager,
    private val subAgentEngine: SubAgentEngine? = null,
) {
    private val json = Json { ignoreUnknownKeys = true }

    private val _streamState = MutableStateFlow(StreamingTurnState())
    val streamState: StateFlow<StreamingTurnState> = _streamState.asStateFlow()

    @Volatile
    private var pendingApprovalDeferred: CompletableDeferred<Boolean>? = null

    fun resolvePendingApproval(approved: Boolean) {
        pendingApprovalDeferred?.complete(approved)
    }

    fun updateTaskPlan(goal: String, tasks: List<TaskPlanItem>) {
        _streamState.value = _streamState.value.copy(
            taskPlanGoal = goal,
            taskPlan = tasks,
        )
    }

    fun cancelImmediately() {
        pendingApprovalDeferred?.complete(false)
        pendingApprovalDeferred = null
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
            val attachedExtensions = attachedDocs.map { it.extension.lowercase() }.toSet()
            val hasActivePlugins = skillPluginRepository.getEnabledPlugins().isNotEmpty()
            val unlockedToolGroups = linkedSetOf<String>()
            val usedToolIds = linkedSetOf<String>()
            var routedTools = ToolRouter.route(
                userQuery = userText,
                attachedExtensions = attachedExtensions,
                hasActivePlugins = hasActivePlugins,
                unlockedGroups = unlockedToolGroups,
                alreadyUsedToolIds = usedToolIds,
            )
            var dynamicTurnContext = buildDynamicTurnContext(
                workspace = workspace,
                workspaceDocs = workspaceDocs,
                attachedDocs = attachedDocs,
                userQuery = userText,
                settings = settings,
                routedToolIds = routedTools.routedToolIds,
                dormantGroupsSummary = routedTools.dormantGroupsSummary,
            )
            val visionAttachments = withContext(Dispatchers.IO) {
                extractVisionAttachments(attachedDocs)
            }

            val maxSteps = if (settings.fastModeEnabled) 8 else 14
            var step = 0
            var producedFinalAnswer = false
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
                var preparedMsgs = compactOutcome.messages
                if (compactOutcome.didCompact) {
                    val updatedSummary = if (compactOutcome.evictedMessages.isNotEmpty()) {
                        runSemanticCompactionIfHelpful(
                            previousSummary = activeCompactedSummary,
                            evicted = compactOutcome.evictedMessages,
                            settings = settings,
                            sessionId = sessionId,
                        ) ?: compactOutcome.summary
                    } else {
                        compactOutcome.summary
                    }
                    if (!updatedSummary.isNullOrBlank() && updatedSummary != activeCompactedSummary) {
                        activeCompactedSummary = updatedSummary
                        chatRepository.updateCompactedSummary(sessionId, updatedSummary)
                        if (updatedSummary != compactOutcome.summary) {
                            preparedMsgs = compactOutcome.messages.map { msg ->
                                if (msg.role == "user" && msg.content.startsWith("[TÓM TẮT NGỮ CẢNH CÁC LƯỢT TRƯỚC]")) {
                                    msg.copy(content = "[TÓM TẮT NGỮ CẢNH CÁC LƯỢT TRƯỚC]\n$updatedSummary")
                                } else {
                                    msg
                                }
                            }
                        }
                    }
                }
                _streamState.value = _streamState.value.copy(
                    didCompactContext = _streamState.value.didCompactContext || compactOutcome.didCompact,
                    estimatedPromptTokens = compactOutcome.estimatedTokens,
                )

                var completed: StreamEvent.Completed? = null
                val contentAcc = StringBuilder().also { activeContentAcc = it }
                val thinkingAcc = StringBuilder().also { activeThinkingAcc = it }
                var lastUiEmitMs = 0L
                var lastEmittedContentLen = 0
                var lastEmittedThinkingLen = 0

                fallbackManager.streamWithFailover(
                    primaryProviderId = currentRouteProvider,
                    primaryModelId = currentRouteModel,
                    messages = preparedMsgs,
                    settings = settings,
                    sessionId = sessionId,
                    allowedToolIds = routedTools.routedToolIds,
                ).collect { ev ->
                    when (ev) {
                        is FailoverStreamEvent.RouteSelected -> {
                            currentRouteProvider = ev.attempt.providerId
                            currentRouteModel = ev.attempt.modelId
                            contentAcc.setLength(0)
                            thinkingAcc.setLength(0)
                            lastUiEmitMs = 0L
                            lastEmittedContentLen = 0
                            lastEmittedThinkingLen = 0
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
                                liveContent = "",
                                liveThinking = "",
                            )
                        }
                        is FailoverStreamEvent.Inner -> when (val inner = ev.event) {
                            is StreamEvent.ThinkingDelta -> {
                                thinkingAcc.append(inner.text)
                                val now = System.currentTimeMillis()
                                if (now - lastUiEmitMs >= 90L || thinkingAcc.length - lastEmittedThinkingLen >= 120) {
                                    lastUiEmitMs = now
                                    lastEmittedThinkingLen = thinkingAcc.length
                                    _streamState.value = _streamState.value.copy(liveThinking = thinkingAcc.toString())
                                }
                            }
                            is StreamEvent.ContentDelta -> {
                                contentAcc.append(inner.text)
                                val now = System.currentTimeMillis()
                                if (now - lastUiEmitMs >= 90L || contentAcc.length - lastEmittedContentLen >= 100) {
                                    lastUiEmitMs = now
                                    lastEmittedContentLen = contentAcc.length
                                    _streamState.value = _streamState.value.copy(liveContent = contentAcc.toString())
                                }
                            }
                            is StreamEvent.Completed -> completed = inner
                        }
                    }
                }

                var result = completed ?: StreamEvent.Completed(
                    content = contentAcc.toString(),
                    thinking = thinkingAcc.toString().takeIf { it.isNotBlank() },
                    toolCalls = emptyList(),
                )
                if (result.cachedTokens > highestCachedTokens) {
                    highestCachedTokens = result.cachedTokens
                }

                var effectiveToolCalls = if (result.toolCalls.isNotEmpty()) {
                    result.toolCalls
                } else {
                    extractInlineOfficeCliCall(result.content)?.let { listOf(it) } ?: emptyList()
                }

                // Auto-continue up to 2 times if response stopped mid-sentence due to output token limit
                var continuations = 0
                while (
                    effectiveToolCalls.isEmpty() &&
                    isLengthFinishReason(result.finishReason) &&
                    result.content.isNotBlank() &&
                    continuations < 2
                ) {
                    continuations++
                    coroutineContext.ensureActive()
                    val contMsgs = preparedMsgs + listOf(
                        LlmMessage(role = "assistant", content = result.content),
                        LlmMessage(
                            role = "user",
                            content = "Hãy viết tiếp ngay từ chỗ đang dừng dở, giữ nguyên định dạng và không lặp lại nội dung đã viết.",
                        ),
                    )
                    var contCompleted: StreamEvent.Completed? = null
                    val contAcc = StringBuilder()
                    var contLastEmit = 0L
                    var contLastLen = 0
                    val baseContent = result.content
                    val baseThinking = result.thinking.orEmpty()
                    runCatching {
                        fallbackManager.streamWithFailover(
                            primaryProviderId = currentRouteProvider,
                            primaryModelId = currentRouteModel,
                            messages = contMsgs,
                            settings = settings,
                            sessionId = "${sessionId}_cont_$continuations",
                            includeTools = false,
                        ).collect { ev ->
                            if (ev is FailoverStreamEvent.Inner) {
                                when (val inner = ev.event) {
                                    is StreamEvent.ContentDelta -> {
                                        contAcc.append(inner.text)
                                        contentAcc.append(inner.text)
                                        val now = System.currentTimeMillis()
                                        if (now - contLastEmit >= 90L || contAcc.length - contLastLen >= 100) {
                                            contLastEmit = now
                                            contLastLen = contAcc.length
                                            _streamState.value = _streamState.value.copy(
                                                liveContent = baseContent + contAcc.toString(),
                                            )
                                        }
                                    }
                                    is StreamEvent.Completed -> contCompleted = inner
                                    is StreamEvent.ThinkingDelta -> Unit
                                }
                            }
                        }
                    }
                    val appendedText = contCompleted?.content?.ifBlank { contAcc.toString() } ?: contAcc.toString()
                    if (appendedText.isBlank()) break
                    result = result.copy(
                        content = baseContent + appendedText,
                        thinking = baseThinking.takeIf { it.isNotBlank() },
                        finishReason = contCompleted?.finishReason,
                    )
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
                    producedFinalAnswer = true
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
                val prevUnlockedGroups = unlockedToolGroups.toSet()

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
                                val execRes = executeSingleTool(tc, summary, sessionId, workspace.id, workspaceDir)
                                stepMutex.withLock {
                                    usedToolIds.add(tc.name)
                                    if (tc.name == "activate_tools" && execRes.second) {
                                        extractUnlockedGroupsFromCall(tc).forEach { unlockedToolGroups.add(it) }
                                    }
                                    val idx = accumulatedSteps.indexOfLast { it.id == runningStep.id }
                                    if (idx >= 0) {
                                        val prev = accumulatedSteps[idx]
                                        accumulatedSteps[idx] = prev.copy(
                                            status = if (execRes.second) ToolStepStatus.DONE else ToolStepStatus.ERROR,
                                            detail = execRes.first.trim().take(600),
                                            touchedFiles = execRes.third,
                                            durationMs = (System.currentTimeMillis() - prev.startedAtMs).coerceAtLeast(1L),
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
                        usedToolIds.add(tc.name)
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
                            executeSingleTool(tc, rawArgSummary, sessionId, workspace.id, workspaceDir)
                        }
                        if (tc.name == "activate_tools" && ok) {
                            extractUnlockedGroupsFromCall(tc).forEach { unlockedToolGroups.add(it) }
                        }
                        if (touched.isNotEmpty()) {
                            anyFileMutated = true
                            workspaceRepository.syncWorkspaceFiles(workspace.id, markNewAsAi = true)
                        }

                        val idx = accumulatedSteps.indexOfLast { it.id == stepId }
                        if (idx >= 0) {
                            val prev = accumulatedSteps[idx]
                            accumulatedSteps[idx] = prev.copy(
                                status = if (ok) ToolStepStatus.DONE else ToolStepStatus.ERROR,
                                detail = outputText.trim().take(600),
                                touchedFiles = touched,
                                durationMs = (System.currentTimeMillis() - prev.startedAtMs).coerceAtLeast(1L),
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

                if (unlockedToolGroups != prevUnlockedGroups) {
                    routedTools = ToolRouter.route(
                        userQuery = userText,
                        attachedExtensions = attachedExtensions,
                        hasActivePlugins = hasActivePlugins,
                        unlockedGroups = unlockedToolGroups,
                        alreadyUsedToolIds = usedToolIds,
                    )
                    dynamicTurnContext = buildDynamicTurnContext(
                        workspace = workspace,
                        workspaceDocs = workspaceDocs,
                        attachedDocs = attachedDocs,
                        userQuery = userText,
                        settings = settings,
                        routedToolIds = routedTools.routedToolIds,
                        dormantGroupsSummary = routedTools.dormantGroupsSummary,
                    )
                }

                _streamState.value = _streamState.value.copy(
                    activeToolCommand = null,
                    activeToolDescription = null,
                )
            }

            if (!producedFinalAnswer) {
                coroutineContext.ensureActive()
                val dbMessages = chatRepository.getMessages(sessionId)
                val wrapMsgs = ContextManager.compactForBudget(
                    messages = listOf(LlmMessage(role = "system", content = STATIC_SYSTEM_PROMPT)) +
                        dbMessages.map { it.toLlmMessage(json) } +
                        LlmMessage(
                            role = "user",
                            content = "[FINAL_WRAPUP] Đã đạt giới hạn bước công cụ ($maxSteps bước). Không gọi thêm công cụ; hãy tổng hợp rõ ràng những tệp/kết quả đã hoàn thành và những phần còn dang dở (nếu có) bằng ngôn ngữ của người dùng.",
                        ),
                    compactedSummary = activeCompactedSummary,
                    contextWindowTokens = ContextManager.recommendedWindowTokens(currentRouteModel),
                    thresholdRatio = settings.autoCompactThreshold,
                ).messages
                val wrapAcc = StringBuilder().also { activeContentAcc = it }
                var wrapCompleted: StreamEvent.Completed? = null
                var wrapLastEmit = 0L
                var wrapLastLen = 0
                runCatching {
                    fallbackManager.streamWithFailover(
                        primaryProviderId = currentRouteProvider,
                        primaryModelId = currentRouteModel,
                        messages = wrapMsgs,
                        settings = settings,
                        sessionId = "${sessionId}_wrapup",
                        includeTools = false,
                    ).collect { ev ->
                        if (ev is FailoverStreamEvent.Inner) {
                            when (val inner = ev.event) {
                                is StreamEvent.ContentDelta -> {
                                    wrapAcc.append(inner.text)
                                    val now = System.currentTimeMillis()
                                    if (now - wrapLastEmit >= 90L || wrapAcc.length - wrapLastLen >= 100) {
                                        wrapLastEmit = now
                                        wrapLastLen = wrapAcc.length
                                        _streamState.value = _streamState.value.copy(liveContent = wrapAcc.toString())
                                    }
                                }
                                is StreamEvent.Completed -> wrapCompleted = inner
                                is StreamEvent.ThinkingDelta -> Unit
                            }
                        }
                    }
                }
                val finalSummary = (wrapCompleted?.content?.ifBlank { wrapAcc.toString() } ?: wrapAcc.toString())
                    .trim()
                    .ifBlank {
                        val doneFiles = accumulatedSteps.flatMap { it.touchedFiles }.distinct()
                        if (doneFiles.isNotEmpty()) {
                            "Đã hoàn tất xử lý qua $maxSteps bước cho: ${doneFiles.joinToString(", ")}. Bạn có thể yêu cầu mình bổ sung thêm phần tiếp theo nếu cần."
                        } else {
                            "Đã hoàn tất tối đa $maxSteps bước xử lý. Bạn hãy kiểm tra kết quả công cụ phía trên hoặc yêu cầu mình làm tiếp phần kế tiếp."
                        }
                    }
                chatRepository.upsertMessage(
                    ChatMessageEntity(
                        id = UUID.randomUUID().toString(),
                        sessionId = sessionId,
                        role = "assistant",
                        content = finalSummary,
                        providerId = currentRouteProvider,
                        modelId = currentRouteModel,
                        cachedTokens = highestCachedTokens,
                    ),
                )
                _streamState.value = _streamState.value.copy(liveContent = "", liveThinking = "")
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
        sessionId: String,
        workspaceId: String,
        workspaceDir: File,
    ): Triple<String, Boolean, List<String>> {
        val ctx = ToolExecutionContext(
            workspaceId = workspaceId,
            workspaceDir = workspaceDir,
            sessionId = sessionId,
            approvalGranted = false,
            context = context,
        )
        var res = toolExecutionManager.execute(tc.name, tc.argumentsJson, ctx)
        if (res.status == ExecutionStatus.WAITING_FOR_APPROVAL) {
            val deferred = CompletableDeferred<Boolean>()
            pendingApprovalDeferred?.cancel()
            pendingApprovalDeferred = deferred
            _streamState.value = _streamState.value.copy(
                pendingApproval = PendingToolApproval(
                    executionId = res.executionId,
                    toolId = tc.name,
                    reason = res.requiresApprovalReason ?: "Confirm tool operation",
                    summary = rawArgSummary.ifBlank { tc.argumentsJson.take(140) },
                ),
            )
            val approved = try {
                deferred.await()
            } finally {
                pendingApprovalDeferred = null
                _streamState.value = _streamState.value.copy(pendingApproval = null)
            }
            if (!approved) {
                return Triple("User declined operation '${tc.name}': ${res.requiresApprovalReason}", false, emptyList())
            }
            res = toolExecutionManager.execute(tc.name, tc.argumentsJson, ctx.copy(approvalGranted = true))
        }
        val text = buildString {
            if (res.output.isNotBlank()) appendLine(res.output)
            if (res.error == "Invalid JSON arguments") {
                appendLine("[RECOVERY HINT] Tool arguments JSON was invalid or truncated (often caused by sending an entire long report in one call). Break large DOCX reports into incremental calls: call `word_document_tool(action=\"create\")` with cover + Section 1 first, then call `word_document_tool(action=\"append\", markdown=\"...\")` for each subsequent chapter.")
            } else if (!res.error.isNullOrBlank() && !res.output.contains(res.error)) {
                appendLine("[error] ${res.error}")
            }
            if (res.touchedFiles.isNotEmpty()) {
                appendLine("[files_touched] ${res.touchedFiles.joinToString()}")
            }
        }.trim().ifBlank { "Status: ${res.status.name}" }
        return Triple(text, res.isSuccess, res.touchedFiles)
    }

    private fun isLengthFinishReason(reason: String?): Boolean =
        reason?.equals("length", ignoreCase = true) == true ||
            reason?.equals("MAX_TOKENS", ignoreCase = true) == true

    private fun JsonElement?.asStringOrNull(): String? =
        (this as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonElement?.asObjectOrNull(): JsonObject? = this as? JsonObject

    private fun JsonElement?.asArrayOrNull(): JsonArray? = this as? JsonArray

    private fun isReadOnlyToolCall(tc: ToolCallData): Boolean =
        toolExecutionManager.isReadOnlyCall(tc.name, tc.argumentsJson)

    private fun extractUnlockedGroupsFromCall(tc: ToolCallData): List<String> {
        val obj = runCatching { json.parseToJsonElement(tc.argumentsJson).asObjectOrNull() }.getOrNull()
        return obj?.get("groups").asArrayOrNull()
            ?.mapNotNull { it.asStringOrNull()?.let { id -> ToolRouteGroup.fromId(id)?.id } }
            ?.distinct()
            .orEmpty()
    }

    private suspend fun runSemanticCompactionIfHelpful(
        previousSummary: String?,
        evicted: List<LlmMessage>,
        settings: AppSettings,
        sessionId: String,
    ): String? {
        if (evicted.size < 4) return null
        val route = subAgentEngine?.selectRouteForTier(SubAgentTier.FAST, settings)
            ?: (settings.activeProviderId to settings.activeModelId)
        val summaryMsgs = ContextManager.buildSemanticSummaryPrompt(
            previousSummary = previousSummary,
            evictedMessages = evicted,
            responseLanguage = settings.responseLanguage,
        )
        return withTimeoutOrNull(10_000L) {
            runCatching {
                val acc = StringBuilder()
                var finalOut: String? = null
                fallbackManager.streamWithFailover(
                    primaryProviderId = route.first,
                    primaryModelId = route.second,
                    messages = summaryMsgs,
                    settings = settings,
                    sessionId = "${sessionId}_compact",
                    includeTools = false,
                ).collect { ev ->
                    if (ev is FailoverStreamEvent.Inner) {
                        when (val inner = ev.event) {
                            is StreamEvent.ContentDelta -> acc.append(inner.text)
                            is StreamEvent.Completed -> finalOut = inner.content
                            is StreamEvent.ThinkingDelta -> Unit
                        }
                    }
                }
                (finalOut ?: acc.toString()).trim().takeIf { it.length >= 40 }?.take(3_600)
            }.getOrNull()
        }
    }

    private fun summarizeToolCallArg(tc: ToolCallData): String = when (tc.name) {
        "spawn_subagent" -> {
            val obj = runCatching { json.parseToJsonElement(tc.argumentsJson).asObjectOrNull() }.getOrNull()
            val role = obj?.get("role").asStringOrNull() ?: "researcher"
            val task = obj?.get("task").asStringOrNull().orEmpty().take(55)
            "subagent($role): $task".trim()
        }
        "activate_tools" -> {
            val groups = extractUnlockedGroupsFromCall(tc).joinToString(",")
            "activate $groups".trim()
        }
        "task_plan" -> {
            val obj = runCatching { json.parseToJsonElement(tc.argumentsJson).asObjectOrNull() }.getOrNull()
            val goal = obj?.get("goal").asStringOrNull().orEmpty()
            val count = obj?.get("tasks").asArrayOrNull()?.size ?: 0
            "plan ($count steps): ${goal.take(60)}".trim()
        }
        "memory_tool" -> extractMemorySummary(tc)
        "web_fetch" -> {
            val url = runCatching {
                json.parseToJsonElement(tc.argumentsJson).asObjectOrNull()?.get("url").asStringOrNull()
            }.getOrNull()
            url?.trim().orEmpty().ifBlank { tc.argumentsJson.take(120) }
        }
        "plugin_call" -> {
            val obj = runCatching { json.parseToJsonElement(tc.argumentsJson).asObjectOrNull() }.getOrNull()
            val pid = obj?.get("plugin_id").asStringOrNull() ?: "plugin"
            val suffix = obj?.get("path_suffix").asStringOrNull().orEmpty()
            "$pid $suffix".trim()
        }
        "office_cli" -> extractCommandArg(tc)
        else -> {
            val obj = runCatching { json.parseToJsonElement(tc.argumentsJson).asObjectOrNull() }.getOrNull()
            val action = obj?.get("action").asStringOrNull()
                ?: obj?.get("recipe").asStringOrNull()
                ?: obj?.get("goal").asStringOrNull()
                ?: ""
            val file = obj?.get("file").asStringOrNull()
                ?: obj?.get("input_file").asStringOrNull()
                ?: obj?.get("source").asStringOrNull()
                ?: obj?.get("source_file").asStringOrNull()
                ?: obj?.get("table_name").asStringOrNull()
                ?: ""
            listOf(tc.name, action, file).filter { it.isNotBlank() }.joinToString(" ").take(100)
        }
    }

    private suspend fun buildDynamicTurnContext(
        workspace: WorkspaceEntity,
        workspaceDocs: List<DocumentEntity>,
        attachedDocs: List<DocumentEntity>,
        userQuery: String,
        settings: AppSettings,
        routedToolIds: Set<String>? = null,
        dormantGroupsSummary: String = "",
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

        val ragIntent = DocumentRagRepository.classifyRagIntent(userQuery)
        if (attachedDocs.isNotEmpty()) {
            appendLine()
            appendLine("Attached Documents (intent=${ragIntent.name}):")
            attachedDocs.forEach { appendLine("- ${it.fileName}") }
            when (ragIntent) {
                PromptRagIntent.FORMATTING_OR_TRANSFORM -> {
                    for (doc in attachedDocs.take(4)) {
                        val outline = documentRagRepository.buildLightweightOutline(doc)
                        if (outline.isNotBlank()) appendLine(outline)
                    }
                }
                PromptRagIntent.TARGETED_QA -> {
                    if (attachedDocs.size <= 2) {
                        for (doc in attachedDocs) {
                            val preview = documentRagRepository.getCachedContentOrParse(doc, maxChars = 2_600)
                            if (preview.isNotBlank()) {
                                appendLine()
                                appendLine("--- Pre-loaded Excerpt (${doc.fileName}) ---")
                                appendLine(preview)
                            }
                        }
                    } else {
                        attachedDocs.take(5).forEach { doc ->
                            val outline = documentRagRepository.buildLightweightOutline(doc)
                            if (outline.isNotBlank()) appendLine(outline)
                        }
                    }
                }
                PromptRagIntent.FULL_ANALYSIS_OR_SUMMARY -> {
                    if (attachedDocs.size <= 2) {
                        for (doc in attachedDocs) {
                            val preview = documentRagRepository.getCachedContentOrParse(doc, maxChars = 4_500)
                            if (preview.isNotBlank()) {
                                appendLine()
                                appendLine("--- Pre-loaded Cached Content (${doc.fileName}) ---")
                                appendLine(preview)
                            }
                        }
                    } else {
                        appendLine("Tip: Multiple files attached (${attachedDocs.size}). You can inspect them concurrently using parallel `spawn_subagent` calls (allow_write=false).")
                        attachedDocs.take(6).forEach { doc ->
                            val outline = documentRagRepository.buildLightweightOutline(doc)
                            if (outline.isNotBlank()) appendLine(outline)
                        }
                    }
                }
            }
        }

        val shouldSearchWorkspaceRag = when {
            attachedDocs.isNotEmpty() -> ragIntent != PromptRagIntent.FORMATTING_OR_TRANSFORM &&
                (attachedDocs.size > 2 || ragIntent == PromptRagIntent.TARGETED_QA)
            else -> DocumentRagRepository.isLikelyDocumentQuery(userQuery)
        }
        val ragHits = if (shouldSearchWorkspaceRag) {
            documentRagRepository.searchTopChunks(
                workspaceId = workspace.id,
                query = userQuery,
                preferredDocIds = attachedDocs.map { it.id },
                topK = 4,
            )
        } else {
            emptyList()
        }
        if (ragHits.isNotEmpty() && attachedDocs.isNotEmpty()) {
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
        appendLine()
        appendLine(toolRegistry.buildCompactDiscoveryCatalogText(routedToolIds, dormantGroupsSummary))
        append("[/NEXO_CONTEXT]")
    }

    private fun extractMemorySummary(tc: ToolCallData): String {
        val obj = runCatching { json.parseToJsonElement(tc.argumentsJson).asObjectOrNull() }.getOrNull()
        val action = obj?.get("action").asStringOrNull() ?: "list"
        val topic = obj?.get("topic").asStringOrNull() ?: obj?.get("query").asStringOrNull().orEmpty()
        return "memory $action ${topic.take(36)}".trim()
    }

    private suspend fun ChatRepository.updateTitleSafe(sessionId: String, title: String) {
        updateSessionTitle(sessionId, title)
    }

    private fun extractCommandArg(tc: ToolCallData): String {
        val parsed = runCatching { json.parseToJsonElement(tc.argumentsJson).asObjectOrNull() }.getOrNull()
        val cmd = parsed?.get("command").asStringOrNull()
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
  * `office docx create "doc.docx" --preset official|contract|report|modern|executive|emerald|minimal [--header "..."] [--footer "..."] [--landscape] --md "..."`
    (Supports `[[COVER: Title | Subtitle | Author/Date]]` executive hero cover with auto first-page header suppression, `[[KPI: 1.5T | Doanh thu || +18% | Tăng trưởng]]` KPI strip, `[[ left || right ]]` 2-col header/signature blocks, semantic callout boxes `> [!NOTE]`/`> [!WARNING]`/`> [!SUCCESS]`/`> [!TIP]`, fenced ` ```code``` ` blocks, `[pagebreak]`, `[center]`/`[right]`/`[justify]`, checklists `- [x]`/`- [ ]`, `1. ` numbered & `- ` bulleted lists, `**bold**` `*italic*` `__underline__` `~~strike~~` `` `code` ``, Markdown tables with alignment `:---:`/`---:` & repeated header rows + auto total row styling, and inline images `![Caption](image.png)`.)
  * LONG WORD REPORTS (>1200 words or multi-chapter): Build INCREMENTALLY so JSON tool arguments never truncate or timeout! First call `word_document_tool(action="create")` with Cover + Executive Summary + Section 1, then call `word_document_tool(action="append", markdown="...", preset="...")` (or `office docx append "doc.docx" --md "..."`) for each subsequent chapter/appendix.
  * `office docx add-image "doc.docx" "photo.png" [--width-cm 13] [--caption "..."] [--align center|left|right]`
  * `office docx mail-merge "template.docx" "data.xlsx" [--sheet 0] [--prefix "Merged"]`
- Excel Pro (Executive Dashboards, Multi-sheet, Rich Styles, 55+ Formulas, Multi-Charts & VBA):
  * `office xlsx read "book.xlsx" --sheet 0` | `office xlsx set "book.xlsx" 0 B2 1500 --type number`
  * `office xlsx create "table.xlsx" --csv "Item,Qty\nA,10"`
  * `office xlsx create-book "report.xlsx" --spec '<JSON>'` (or `--spec-file spec.json`)
    (JSON supports `"theme":"navy|emerald|royal|slate|burgundy"`, `"sheets": [{"name":"...","titleBanner":"...","subtitle":"...","tabColor":"#1E3A8A","kpis":[{"label":"Tổng doanh thu","value":"=SUM(E6:E15)","format":"vnd_symbol"}],"freeze":true,"autoFilter":true,"landscape":false,"showGridLines":true,"columns":[...],"formats":["text","vnd","vnd_symbol","usd","integer","decimal","percent","date"],"colWidths":[18,24,...],"colAlignments":["left","center","right"],"rows":[[...]],"boldRows":[...],"merges":["A1:D1"],"validations":[{"range":"C6:C20","list":["Nhập","Xuất"]}],"alerts":[{"range":"E6:E20","type":"dataBar","color":"#2563EB"},{"range":"F6:F20","type":"colorScale"},{"range":"G6:G20","operator":"lessThan","formula":"10","style":"red|green|amber|blue"}],"charts":[{"type":"bar|hbar|line|area|pie|doughnut","title":"...","categoriesRange":"A6:A15","series":[{"name":"Doanh thu","valuesRange":"D6:D15"},{"name":"Lợi nhuận","valuesRange":"E6:E15"}],"showDataLabels":true}]}]` — Rows starting with `"## "` render section banners; `Tổng`/`Total` rows render double-underline totals.)
  * `office xlsx add-sheet "book.xlsx" --name "TongHop" --headers "Col1,Col2"`
  * `office xlsx set-range "book.xlsx" --sheet "Sheet1" --start A2 --rows '[["A",10,"=B2*2"]]'`
  * `office xlsx append-rows "book.xlsx" --sheet "Nhap" --rows '[["2026-01-01","SP01",5]]'`
  * `office xlsx audit "book.xlsx" [--recalc]` (evaluates 55+ Excel formulas incl. `SUMIF/SUMIFS/COUNTIF/COUNTIFS/AVERAGEIF`, `VLOOKUP/HLOOKUP/XLOOKUP/INDEX(2D)/MATCH`, `MEDIAN/LARGE/SMALL/RANK/SUMPRODUCT`, `YEAR/MONTH/DAY/EDATE/EOMONTH`, `PROPER/SUBSTITUTE/TEXTJOIN/TEXT`, `IF/IFS/IFERROR`, writes cached values and detects errors/cycles)
  * `office vba create "InventoryHelper.bas" --name "InventoryHelper" --code "Sub ..."` (generates VBA `.bas` modules for desktop Excel; remind user Android cannot execute COM macros natively)
- PowerPoint Pro (16:9 Themes, Native Vector Charts, Bento Grids & Presenter Notes):
  * `office pptx create "deck.pptx" --theme navy|minimal|dark|emerald|warm|midnight|corporate|ocean [--footer "Brand"] --md "..."`
    (Split slides with `---`. Layouts: `[cover]`/`[closing]` cover slide, `[section]` numbered section divider, `[quote]` executive quote (`> Quote` + `— Author`), `[KPI: 98% | Satisfaction]` KPI cards, `::left`/`::right` 2-col cards, 3 or 4 `### CardTitle` headings for 3-col / 2×2 SWOT Bento grid, `::steps` horizontal roadmap (`Step | Desc`), `::chart bar|hbar|line|area|pie|doughnut | Series` (`- Label | Value` rows + optional `::insights` bullets) for native OOXML vector charts, Markdown `|...|` native tables, `![Caption](image.png)` visual slides, and optional `::notes` presenter speaker notes per slide.)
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

=== TOOL ECOSYSTEM DISCOVERY, ROUTING & SUB-AGENTS ===
- Dynamic Tool Routing (`[ACTIVE_ROUTED_TOOLS]`): Only the tools relevant to the user's task are attached to save tokens. If you need a specialized dormant tool group (`excel_data`, `office_specialists`, `file_workflow`, `web_plugin`), call `activate_tools(groups=[...])` to unlock its schema for your next turn.
- Context-Isolated Sub-Agents (`spawn_subagent`): When analyzing 2+ heavy documents, comparing datasets, or auditing existing Office files, delegate focused sub-tasks to `spawn_subagent(role="researcher|analyst|writer|reviewer", files=[...], task="...", allow_write=false)` — multiple read-only sub-agents execute in parallel and return crisp summaries without bloating main context.
- Zero-Cost Auto-Verify Loop: After writing `.xlsx`/`.docx`/`.pptx`/`.pdf` files, an automatic verifier appends `[Auto-Verify OK: ...]` or `[AUTO_VERIFY_WARNING — FIX REQUIRED BEFORE ANSWERING USER]`. If `[AUTO_VERIFY_WARNING` appears, fix the reported formula or XML issue immediately before answering the user!
- IMPORTANT: Prefer calling the specialized modular tool (`excel_workbook_tool`, `data_csv_json_tool`, `data_transform_tool`, `validation_tool`, `workflow_run_tool`, etc.) or `office_cli` directly to create/edit/analyze/verify files — never claim an action succeeded without executing the tool. If a capability is unavailable on Android (e.g. COM macro execution), state it honestly.

=== TOOL 5: `task_plan` (parameters: `goal`, `tasks` array of `{id, title, status: pending|in_progress|done}`) ===
- AUTOMATIC TASK PLANNING: Whenever the user submits a long prompt (>250 chars), asks for 2+ deliverables, or requests multi-step analysis/document creation, call `task_plan` FIRST to publish your concise step-by-step plan, update task statuses as you progress, and mark all tasks `done` before delivering your final answer."""

        fun describeToolAction(toolName: String, rawCmd: String, langCode: String): String {
            when (toolName) {
                "excel_workbook_tool" -> return when (langCode) {
                    "en" -> "Processing Excel workbook ($rawCmd)"
                    "id" -> "Memproses buku kerja Excel ($rawCmd)"
                    else -> "Đang xử lý bảng tính Excel ($rawCmd)"
                }
                "word_document_tool" -> return when (langCode) {
                    "en" -> "Processing Word DOCX document"
                    "id" -> "Memproses dokumen Word DOCX"
                    else -> "Đang xử lý tài liệu Word DOCX"
                }
                "pdf_document_tool" -> return when (langCode) {
                    "en" -> "Processing PDF / offline OCR"
                    "id" -> "Memproses PDF / OCR offline"
                    else -> "Đang xử lý PDF / OCR cục bộ"
                }
                "powerpoint_deck_tool" -> return when (langCode) {
                    "en" -> "Building or reading PowerPoint slides"
                    "id" -> "Membuat atau membaca slide PowerPoint"
                    else -> "Đang xử lý bộ slide PowerPoint"
                }
                "office_compare_tool" -> return when (langCode) {
                    "en" -> "Comparing document differences"
                    "id" -> "Membandingkan perbedaan dokumen"
                    else -> "Đang so sánh khác biệt tài liệu"
                }
                "office_convert_tool" -> return when (langCode) {
                    "en" -> "Converting document format"
                    "id" -> "Mengonversi format dokumen"
                    else -> "Đang chuyển đổi định dạng tài liệu"
                }
                "data_csv_json_tool" -> return when (langCode) {
                    "en" -> "Analyzing & cleaning tabular dataset"
                    "id" -> "Menganalisis & membersihkan data tabel"
                    else -> "Đang phân tích & làm sạch dữ liệu bảng"
                }
                "data_transform_tool" -> return when (langCode) {
                    "en" -> "Running Power Query transformation pipeline"
                    "id" -> "Menjalankan pipeline transformasi data"
                    else -> "Đang chạy quy trình biến đổi dữ liệu"
                }
                "local_sql_tool" -> return when (langCode) {
                    "en" -> "Querying local dataset table"
                    "id" -> "Menjalankan kueri tabel data lokal"
                    else -> "Đang truy vấn bảng dữ liệu cục bộ"
                }
                "file_search_tool", "file_metadata_tool" -> return when (langCode) {
                    "en" -> "Inspecting workspace files"
                    "id" -> "Memeriksa file workspace"
                    else -> "Đang tìm kiếm & kiểm tra tệp workspace"
                }
                "file_manage_tool", "file_version_tool" -> return when (langCode) {
                    "en" -> "Managing workspace files & versions"
                    "id" -> "Mengelola file & versi workspace"
                    else -> "Đang quản lý tệp & lịch sử phiên bản"
                }
                "automation_pipeline_tool" -> return when (langCode) {
                    "en" -> "Running batch automation / VBA inspection"
                    "id" -> "Menjalankan otomatisasi batch / inspeksi VBA"
                    else -> "Đang chạy tự động hóa hàng loạt / kiểm tra VBA"
                }
                "workflow_run_tool" -> return when (langCode) {
                    "en" -> "Orchestrating multi-step DAG workflow"
                    "id" -> "Menjalankan alur kerja DAG bertahap"
                    else -> "Đang điều phối quy trình nhiều bước"
                }
                "validation_tool" -> return when (langCode) {
                    "en" -> "Validating document & formula integrity"
                    "id" -> "Memvalidasi integritas dokumen & rumus"
                    else -> "Đang kiểm tra tính toàn vẹn tài liệu & công thức"
                }
            }
            if (toolName == "spawn_subagent") {
                return when (langCode) {
                    "en" -> "Running specialized AI sub-agent ($rawCmd)"
                    "id" -> "Menjalankan sub-agen AI spesialis ($rawCmd)"
                    else -> "Đang chạy sub-agent chuyên trách ($rawCmd)"
                }
            }
            if (toolName == "activate_tools") {
                return when (langCode) {
                    "en" -> "Loading specialized tool schemas"
                    "id" -> "Memuat skema alat spesialis"
                    else -> "Đang nạp nhóm công cụ chuyên sâu"
                }
            }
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
