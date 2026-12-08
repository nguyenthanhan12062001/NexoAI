package com.example.llm

object ContextManager {
    private const val KEEP_RECENT_TOOL_OUTPUTS = 6
    private const val OLD_TOOL_MAX_CHARS = 800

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
     * When history exceeds ~80% of target context window, fold older turns into a
     * structured summary block while preserving the last 8 conversational messages.
     */
    fun trimOrSummarizeForBudget(
        messages: List<LlmMessage>,
        compactedSummary: String?,
        contextWindowTokens: Int,
        thresholdRatio: Float = 0.80f,
    ): Pair<List<LlmMessage>, String?> {
        val hygiene = applyHygiene(messages)
        val limit = (contextWindowTokens * thresholdRatio).toInt().coerceAtLeast(8_000)
        val system = hygiene.filter { it.role == "system" }
        val conv = hygiene.filter { it.role != "system" }

        val prefixSummary = if (!compactedSummary.isNullOrBlank()) {
            listOf(
                LlmMessage(
                    role = "system",
                    content = "Tóm tắt ngữ cảnh các lượt hội thoại trước:\n$compactedSummary",
                ),
            )
        } else {
            emptyList()
        }

        val combined = system + prefixSummary + conv
        if (estimateTokens(combined) <= limit || conv.size <= 8) {
            return combined to compactedSummary
        }

        val older = conv.dropLast(8)
        val recent = conv.takeLast(8)
        val condensed = buildString {
            if (!compactedSummary.isNullOrBlank()) {
                appendLine(compactedSummary)
                appendLine("---")
            }
            for (m in older) {
                val roleLabel = when (m.role) {
                    "user" -> "Người dùng"
                    "assistant" -> "AI"
                    "tool" -> "Tool(${m.toolName ?: "office_cli"})"
                    else -> m.role
                }
                appendLine("- $roleLabel: ${m.content.replace("\n", " ").take(240)}")
            }
        }.trim().take(4_000)

        val compactedList = system + listOf(
            LlmMessage(
                role = "system",
                content = "Tóm tắt ngữ cảnh các lượt hội thoại trước:\n$condensed",
            ),
        ) + recent
        return compactedList to condensed
    }
}
