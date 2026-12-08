package com.example.llm

data class CompactionOutcome(
    val messages: List<LlmMessage>,
    val summary: String?,
    val didCompact: Boolean,
    val estimatedTokens: Int,
)

object ContextManager {
    private const val KEEP_RECENT_TOOL_OUTPUTS = 6
    private const val OLD_TOOL_MAX_CHARS = 800
    private val FILE_MENTION_REGEX = Regex("""[A-Za-z0-9_\-\.]+\.(?:pdf|docx|xlsx|xlsm|pptx|csv|txt|md|png|jpg|jpeg|webp|bas)""", RegexOption.IGNORE_CASE)

    fun recommendedWindowTokens(modelId: String): Int {
        val lower = modelId.lowercase()
        return when {
            lower.contains("gemini") -> 128_000
            lower.contains("claude") -> 128_000
            lower.contains("gpt-4o") || lower.contains("gpt-5") || lower.contains("o3") || lower.contains("o4") -> 128_000
            lower.contains("deepseek") || lower.contains("qwen") -> 64_000
            lower.contains("llama") || lower.contains("mistral") || lower.contains("gemma") -> 48_000
            else -> 64_000
        }
    }

    /**
     * ContextHygiene: keep the most recent tool outputs verbatim for accurate multi-step
     * reasoning, while compacting older bulky CLI dumps so switching between models or
     * running long document sessions doesn't overflow context windows.
     */
    fun applyHygiene(messages: List<LlmMessage>): List<LlmMessage> {
        val toolIndices = messages.mapIndexedNotNull { index, msg ->
            if (msg.role == "tool") index else null
        }
        if (toolIndices.size <= KEEP_RECENT_TOOL_OUTPUTS) return messages
        val oldToolSet = toolIndices.dropLast(KEEP_RECENT_TOOL_OUTPUTS).toSet()
        return messages.mapIndexed { idx, msg ->
            if (idx in oldToolSet && msg.content.length > OLD_TOOL_MAX_CHARS) {
                msg.copy(
                    content = msg.content.take(OLD_TOOL_MAX_CHARS) +
                        "\n... [Lược bớt kết quả tool cũ (${msg.content.length} ký tự) để tối ưu ngữ cảnh]",
                )
            } else {
                msg
            }
        }
    }

    fun estimateTokens(messages: List<LlmMessage>): Int {
        val totalChars = messages.sumOf {
            it.content.length + (it.thinking?.length ?: 0) + it.toolCalls.sumOf { tc -> tc.argumentsJson.length }
        }
        return (totalChars / 3.5).toInt()
    }

    /**
     * Backward-compatible wrapper returning (preparedMessages, updatedSummary).
     */
    fun trimOrSummarizeForBudget(
        messages: List<LlmMessage>,
        compactedSummary: String?,
        contextWindowTokens: Int,
        thresholdRatio: Float = 0.80f,
    ): Pair<List<LlmMessage>, String?> {
        val outcome = compactForBudget(messages, compactedSummary, contextWindowTokens, thresholdRatio)
        return outcome.messages to outcome.summary
    }

    /**
     * Compacts older turns when history exceeds budget OR turns grow long, WITHOUT mutating
     * `messages[0]` (STATIC_SYSTEM_PROMPT) so LLM Prompt Prefix Caching achieves maximum cache hits.
     */
    fun compactForBudget(
        messages: List<LlmMessage>,
        compactedSummary: String?,
        contextWindowTokens: Int,
        thresholdRatio: Float = 0.78f,
    ): CompactionOutcome {
        val hygiene = applyHygiene(messages)
        val limit = (contextWindowTokens * thresholdRatio).toInt().coerceAtLeast(8_000)
        val system = hygiene.filter { it.role == "system" }
        val conv = hygiene.filter { it.role != "system" }

        fun buildSummaryTurns(summaryText: String?): List<LlmMessage> {
            if (summaryText.isNullOrBlank()) return emptyList()
            return listOf(
                LlmMessage(
                    role = "user",
                    content = "[TÓM TẮT NGỮ CẢNH CÁC LƯỢT TRƯỚC]\n$summaryText",
                ),
                LlmMessage(
                    role = "assistant",
                    content = "Đã ghi nhận ngữ cảnh các lượt trước và tiếp tục xử lý chính xác.",
                ),
            )
        }

        val combined = system + buildSummaryTurns(compactedSummary) + conv
        val currentEst = estimateTokens(combined)
        val needsTurnCompact = conv.size > 20 && currentEst > 18_000
        if ((currentEst <= limit && !needsTurnCompact) || conv.size <= 8) {
            return CompactionOutcome(
                messages = combined,
                summary = compactedSummary,
                didCompact = false,
                estimatedTokens = currentEst,
            )
        }

        // Keep at least last 8 messages and ensure we don't split an assistant(toolCalls)->tool pair
        var splitAt = (conv.size - 8).coerceAtLeast(1)
        while (splitAt > 0 && conv[splitAt].role == "tool") {
            splitAt--
        }
        val older = conv.take(splitAt)
        val recent = conv.drop(splitAt)
        if (older.isEmpty()) {
            return CompactionOutcome(
                messages = combined,
                summary = compactedSummary,
                didCompact = false,
                estimatedTokens = currentEst,
            )
        }

        val touchedFiles = LinkedHashSet<String>()
        val goalNotes = mutableListOf<String>()
        val decisionNotes = mutableListOf<String>()
        val toolNotes = mutableListOf<String>()

        older.forEach { m ->
            FILE_MENTION_REGEX.findAll(m.content).forEach { match ->
                if (touchedFiles.size < 16) touchedFiles.add(match.value)
            }
            val compactLine = m.content.replace(Regex("""\s+"""), " ").trim()
            when (m.role) {
                "user" -> if (compactLine.isNotBlank()) goalNotes.add(compactLine.take(180))
                "assistant" -> if (compactLine.isNotBlank()) decisionNotes.add(compactLine.take(180))
                "tool" -> {
                    val head = compactLine.take(140)
                    if (head.isNotBlank()) toolNotes.add("${m.toolName ?: "tool"}: $head")
                }
            }
        }

        val condensed = buildString {
            if (!compactedSummary.isNullOrBlank()) {
                appendLine(compactedSummary.take(1_600))
                appendLine("---")
            }
            if (touchedFiles.isNotEmpty()) {
                appendLine("Tệp liên quan: ${touchedFiles.joinToString(", ")}")
            }
            if (goalNotes.isNotEmpty()) {
                appendLine("Yêu cầu người dùng:")
                goalNotes.takeLast(5).forEach { appendLine("- $it") }
            }
            if (decisionNotes.isNotEmpty()) {
                appendLine("Kết quả/quyết định AI:")
                decisionNotes.takeLast(5).forEach { appendLine("- $it") }
            }
            if (toolNotes.isNotEmpty()) {
                appendLine("Công cụ đã chạy:")
                toolNotes.takeLast(6).forEach { appendLine("- $it") }
            }
        }.trim().take(3_600)

        val compactedList = system + buildSummaryTurns(condensed) + recent
        return CompactionOutcome(
            messages = compactedList,
            summary = condensed,
            didCompact = true,
            estimatedTokens = estimateTokens(compactedList),
        )
    }
}
