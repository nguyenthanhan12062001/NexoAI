package com.example.llm

import kotlinx.serialization.Serializable

enum class ProviderType(val id: String, val displayName: String, val requiresKey: Boolean) {
    KILO_FREE("kilo_free", "Kilo Free Gateway", false),
    POLLINATIONS("pollinations", "Pollinations AI", false),
    OPENCODE_ZEN("opencode_zen", "OpenCode Zen", true),
    GEMINI("gemini", "Google Gemini API", true),
    OPENAI_COMPAT("openai_compat", "Custom OpenAI-Compatible", true),
    ;

    companion object {
        fun fromId(id: String): ProviderType =
            entries.firstOrNull { it.id == id } ?: KILO_FREE
    }
}

data class CatalogModel(
    val providerId: String,
    val modelId: String,
    val displayName: String,
    val description: String = "",
    val contextLength: Int = 128_000,
    val supportsTools: Boolean = true,
    val isFree: Boolean = true,
) {
    val compositeKey: String get() = "$providerId::$modelId"
}

@Serializable
data class ToolCallData(
    val id: String,
    val name: String,
    val argumentsJson: String,
)

data class LlmImageAttachment(
    val mimeType: String,
    val base64Data: String,
    val label: String = "",
)

data class LlmMessage(
    val role: String, // "system", "user", "assistant", "tool"
    val content: String,
    val thinking: String? = null,
    val providerId: String? = null,
    val modelId: String? = null,
    val toolCalls: List<ToolCallData> = emptyList(),
    val toolCallId: String? = null,
    val toolName: String? = null,
    val reasoningDetailsJson: String? = null,
    val imageAttachments: List<LlmImageAttachment> = emptyList(),
)

enum class LlmErrorKind {
    QUOTA,      // Switch to fallback model immediately
    TRANSIENT,  // Retry or failover
    TERMINAL,   // Bad key / 401 / 403 / 400
    CANCELLED,
}

class LlmException(
    val kind: LlmErrorKind,
    val httpCode: Int = 0,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

sealed interface StreamEvent {
    data class ThinkingDelta(val text: String) : StreamEvent
    data class ContentDelta(val text: String) : StreamEvent
    data class Completed(
        val content: String,
        val thinking: String?,
        val toolCalls: List<ToolCallData>,
        val reasoningDetailsJson: String? = null,
        val cachedTokens: Int = 0,
        val finishReason: String? = null,
    ) : StreamEvent
}
