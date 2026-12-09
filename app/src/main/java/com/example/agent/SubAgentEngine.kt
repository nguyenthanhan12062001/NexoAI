package com.example.agent

import com.example.data.AppSettings
import com.example.data.SettingsRepository
import com.example.llm.ContextManager
import com.example.llm.FailoverStreamEvent
import com.example.llm.FallbackManager
import com.example.llm.LlmMessage
import com.example.llm.ProviderType
import com.example.llm.StreamEvent
import com.example.tools.ExecutionStatus
import com.example.tools.ToolExecutionContext
import com.example.tools.ToolExecutionManager
import kotlinx.coroutines.ensureActive
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.coroutineContext

enum class SubAgentRole(val id: String, val directive: String) {
    RESEARCHER(
        id = "researcher",
        directive = "Read, search, and extract exact facts, quotes, tables, page numbers [file#pN], and key figures from workspace files or URLs. Be strictly factual and concise.",
    ),
    ANALYST(
        id = "analyst",
        directive = "Inspect spreadsheets, CSV/JSON datasets, formulas, and financial numbers. Compute accurate metrics, flag anomalies, and cite exact sheet/cell references [book.xlsx!Sheet!A1].",
    ),
    WRITER(
        id = "writer",
        directive = "Draft structured Office deliverables (DOCX/XLSX/PPTX/PDF) cleanly in the workspace when write access is enabled, following concise professional formatting.",
    ),
    REVIEWER(
        id = "reviewer",
        directive = "Audit existing or newly created documents, verify formula results, check missing sections/errors, and report concrete actionable findings.",
    ),
    ;

    companion object {
        fun fromId(raw: String?): SubAgentRole =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: RESEARCHER
    }
}

enum class SubAgentTier(val id: String) {
    FAST("fast"),
    BALANCED("balanced"),
    SMART("smart"),
    ;

    companion object {
        fun fromId(raw: String?, defaultRole: SubAgentRole): SubAgentTier {
            val cleaned = raw?.trim()?.lowercase(Locale.ROOT)
            if (!cleaned.isNullOrBlank()) {
                entries.firstOrNull { it.id == cleaned }?.let { return it }
            }
            return when (defaultRole) {
                SubAgentRole.RESEARCHER, SubAgentRole.REVIEWER -> FAST
                SubAgentRole.ANALYST, SubAgentRole.WRITER -> BALANCED
            }
        }
    }
}

data class SubAgentResult(
    val success: Boolean,
    val role: SubAgentRole,
    val modelRoute: String,
    val summary: String,
    val touchedFiles: List<String> = emptyList(),
    val stepsUsed: Int = 0,
    val error: String? = null,
)

/**
 * Runs isolated, short-lived LLM worker sub-agents with narrow prompts, scoped tools,
 * and automatic Model Tiering so large multi-file analysis does not bloat the main
 * conversation's token budget.
 */
class SubAgentEngine(
    private val settingsRepository: SettingsRepository,
    private val fallbackManager: FallbackManager,
    private val executionManager: ToolExecutionManager,
) {
    fun selectRouteForTier(tier: SubAgentTier, settings: AppSettings): Pair<String, String> =
        Companion.selectRouteForTier(tier, settings)

    suspend fun runSubAgent(
        role: SubAgentRole,
        task: String,
        targetFiles: List<String>,
        tier: SubAgentTier,
        allowWrite: Boolean,
        ctx: ToolExecutionContext,
    ): SubAgentResult {
        val settings = settingsRepository.getSnapshot()
        val (providerId, modelId) = selectRouteForTier(tier, settings)
        val routeLabel = "$providerId/$modelId"

        val scopedTools = if (allowWrite) {
            READ_TOOLS + WRITE_TOOLS
        } else {
            READ_TOOLS
        }

        val workspaceFiles = ctx.workspaceDir.listFiles()
            ?.filter { it.isFile && !it.name.startsWith(".") }
            ?.sortedBy { it.name }
            ?.take(30)
            ?.joinToString(", ") { it.name }
            .orEmpty()

        val sysPrompt = buildString {
            appendLine("You are a specialized NexoAI Sub-Agent (${role.id.uppercase(Locale.US)}).")
            appendLine(role.directive)
            appendLine("Rules:")
            appendLine("- Reply in ${settings.responseLanguage}.")
            appendLine("- Stay strictly focused on the delegated task; return a dense, well-structured summary (under 700 words) with exact numbers, file citations, or created filenames.")
            if (!allowWrite) {
                appendLine("- READ-ONLY mode: do not attempt to create or modify files. You may call memory_tool only with action='search' or 'list'.")
            }
            if (workspaceFiles.isNotBlank()) {
                appendLine("- Available workspace files: $workspaceFiles")
            }
        }.trim()

        val userPrompt = buildString {
            appendLine("[SUBAGENT_TASK]")
            appendLine(task.trim())
            if (targetFiles.isNotEmpty()) {
                appendLine()
                appendLine("Focus files: ${targetFiles.joinToString(", ")}")
            }
        }.trim()

        val history = mutableListOf(
            LlmMessage(role = "system", content = sysPrompt),
            LlmMessage(role = "user", content = userPrompt),
        )
        val touchedFiles = linkedSetOf<String>()
        val subSessionId = "${ctx.sessionId}_sub_${UUID.randomUUID().toString().take(8)}"
        val maxSteps = 5
        var stepsUsed = 0

        for (step in 1..maxSteps) {
            coroutineContext.ensureActive()
            stepsUsed = step

            val compact = ContextManager.compactForBudget(
                messages = history,
                compactedSummary = null,
                contextWindowTokens = ContextManager.recommendedWindowTokens(modelId).coerceAtMost(48_000),
                thresholdRatio = 0.72f,
            )

            var completed: StreamEvent.Completed? = null
            val contentAcc = StringBuilder()

            fallbackManager.streamWithFailover(
                primaryProviderId = providerId,
                primaryModelId = modelId,
                messages = compact.messages,
                settings = settings,
                sessionId = subSessionId,
                includeTools = true,
                allowedToolIds = scopedTools,
            ).collect { ev ->
                if (ev is FailoverStreamEvent.Inner) {
                    when (val inner = ev.event) {
                        is StreamEvent.ContentDelta -> contentAcc.append(inner.text)
                        is StreamEvent.Completed -> completed = inner
                        is StreamEvent.ThinkingDelta -> Unit
                    }
                }
            }

            val res = completed ?: StreamEvent.Completed(
                content = contentAcc.toString(),
                thinking = null,
                toolCalls = emptyList(),
            )

            history.add(
                LlmMessage(
                    role = "assistant",
                    content = res.content.ifBlank { if (res.toolCalls.isNotEmpty()) "" else "(Done)" },
                    providerId = providerId,
                    modelId = modelId,
                    toolCalls = res.toolCalls,
                    reasoningDetailsJson = res.reasoningDetailsJson,
                ),
            )

            if (res.toolCalls.isEmpty()) {
                val finalOut = res.content.trim().take(3_600)
                return SubAgentResult(
                    success = finalOut.isNotBlank(),
                    role = role,
                    modelRoute = routeLabel,
                    summary = finalOut.ifBlank { "Sub-agent finished with empty output." },
                    touchedFiles = touchedFiles.toList(),
                    stepsUsed = stepsUsed,
                )
            }

            for (tc in res.toolCalls) {
                coroutineContext.ensureActive()
                if (tc.name == "spawn_subagent") {
                    history.add(
                        LlmMessage(
                            role = "tool",
                            content = "Sub-agents cannot recursively spawn another sub-agent.",
                            toolCallId = tc.id,
                            toolName = tc.name,
                        ),
                    )
                    continue
                }
                if (tc.name !in scopedTools) {
                    history.add(
                        LlmMessage(
                            role = "tool",
                            content = "Tool '${tc.name}' is not permitted for this sub-agent.",
                            toolCallId = tc.id,
                            toolName = tc.name,
                        ),
                    )
                    continue
                }
                if (!allowWrite && !executionManager.isReadOnlyCall(tc.name, tc.argumentsJson)) {
                    history.add(
                        LlmMessage(
                            role = "tool",
                            content = "Blocked write operation '${tc.name}' because sub-agent is running in read-only mode.",
                            toolCallId = tc.id,
                            toolName = tc.name,
                        ),
                    )
                    continue
                }

                val execRes = executionManager.execute(
                    toolId = tc.name,
                    rawArgumentsJson = tc.argumentsJson,
                    ctx = ctx.copy(sessionId = subSessionId),
                )
                touchedFiles.addAll(execRes.touchedFiles)
                val obsText = if (execRes.status == ExecutionStatus.WAITING_FOR_APPROVAL) {
                    "Action requires user approval in main chat: ${execRes.requiresApprovalReason}"
                } else {
                    ContextManager.compressToolObservation(execRes.output, maxChars = 4_500)
                }
                history.add(
                    LlmMessage(
                        role = "tool",
                        content = obsText,
                        toolCallId = tc.id,
                        toolName = tc.name,
                    ),
                )
            }
        }

        val lastAssistantText = history.lastOrNull { it.role == "assistant" && it.content.isNotBlank() }?.content.orEmpty()
        return SubAgentResult(
            success = lastAssistantText.isNotBlank(),
            role = role,
            modelRoute = routeLabel,
            summary = lastAssistantText.ifBlank { "Sub-agent reached step limit ($maxSteps) without a final summary." }.take(3_600),
            touchedFiles = touchedFiles.toList(),
            stepsUsed = stepsUsed,
        )
    }

    companion object {
        private val READ_TOOLS = setOf(
            "office_cli",
            "memory_tool",
            "file_search_tool",
            "file_metadata_tool",
            "data_csv_json_tool",
            "local_sql_tool",
            "validation_tool",
            "office_compare_tool",
            "web_fetch",
        )

        private val WRITE_TOOLS = setOf(
            "excel_workbook_tool",
            "word_document_tool",
            "pdf_document_tool",
            "powerpoint_deck_tool",
            "data_transform_tool",
            "file_manage_tool",
        )

        private val FAST_MODEL_REGEX = Regex("""(^|[-_/.:\s])(flash-lite|lite|mini|nano|fast|haiku|flash)($|[-_/.:\s])""")

        private fun isFastModelName(modelId: String): Boolean =
            FAST_MODEL_REGEX.containsMatchIn(modelId.lowercase(Locale.ROOT))

        fun selectRouteForTier(tier: SubAgentTier, settings: AppSettings): Pair<String, String> {
            val primary = settings.activeProviderId to settings.activeModelId
            if (tier == SubAgentTier.SMART) return primary
            if (tier == SubAgentTier.BALANCED && !settings.fastModeEnabled) return primary

            if (isFastModelName(settings.activeModelId)) return primary

            if (settings.activeProviderId == ProviderType.GEMINI.id && settings.geminiApiKey.isNotBlank()) {
                return ProviderType.GEMINI.id to "gemini-2.5-flash-lite"
            }

            for (rule in settings.fallbackChain) {
                if (isFastModelName(rule.modelId)) {
                    val p = ProviderType.fromId(rule.providerId)
                    val ready = when (p) {
                        ProviderType.KILO_FREE, ProviderType.POLLINATIONS -> true
                        ProviderType.OPENCODE_ZEN -> settings.openCodeZenApiKey.isNotBlank()
                        ProviderType.GEMINI -> settings.geminiApiKey.isNotBlank()
                        ProviderType.OPENAI_COMPAT -> settings.customBaseUrl.isNotBlank() && settings.customModelId.isNotBlank()
                    }
                    if (ready) return rule.providerId to rule.modelId
                }
            }

            return primary
        }
    }
}
