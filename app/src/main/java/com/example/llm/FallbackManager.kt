package com.example.llm

import com.example.data.AppSettings
import com.example.data.FallbackRule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow

data class ActiveRouteAttempt(
    val providerId: String,
    val modelId: String,
    val switchedFrom: String? = null,
    val switchReason: String? = null,
)

sealed interface FailoverStreamEvent {
    data class RouteSelected(val attempt: ActiveRouteAttempt) : FailoverStreamEvent
    data class Inner(val event: StreamEvent) : FailoverStreamEvent
}

class FallbackManager(private val client: OpenAiCompatClient) {

    fun streamWithFailover(
        primaryProviderId: String,
        primaryModelId: String,
        messages: List<LlmMessage>,
        settings: AppSettings,
        sessionId: String,
        includeTools: Boolean = true,
        allowedToolIds: Set<String>? = null,
    ): Flow<FailoverStreamEvent> = channelFlow {
        val candidates = buildCandidateQueue(primaryProviderId, primaryModelId, settings)
        var lastError: Throwable? = null
        var previousLabel: String? = null

        for ((idx, candidate) in candidates.withIndex()) {
            val attempt = ActiveRouteAttempt(
                providerId = candidate.providerId,
                modelId = candidate.modelId,
                switchedFrom = previousLabel,
                switchReason = if (previousLabel != null) lastError?.message else null,
            )
            send(FailoverStreamEvent.RouteSelected(attempt))

            var emittedVisibleContent = false
            var succeeded = false
            var attemptError: Throwable? = null

            // Retry on transient network blip for same model before visible tokens stream
            val maxRetries = if (idx == 0) 2 else 1
            for (tryNum in 1..maxRetries) {
                attemptError = null
                if (tryNum > 1) {
                    send(FailoverStreamEvent.RouteSelected(attempt))
                }
                try {
                    client.streamCompletion(
                        providerId = candidate.providerId,
                        modelId = candidate.modelId,
                        messages = messages,
                        settings = settings,
                        sessionId = sessionId,
                        includeOfficeCliTool = includeTools,
                        allowedToolIds = allowedToolIds,
                    ).collect { ev ->
                        if (ev is StreamEvent.ContentDelta) {
                            emittedVisibleContent = true
                        }
                        send(FailoverStreamEvent.Inner(ev))
                    }
                    succeeded = true
                    break
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: LlmException) {
                    attemptError = e
                    if (e.kind == LlmErrorKind.CANCELLED) throw CancellationException("Stopped by user", e)
                    val canRetrySame = !emittedVisibleContent && e.kind == LlmErrorKind.TRANSIENT && tryNum < maxRetries
                    if (canRetrySame) {
                        delay(800L * tryNum)
                        continue
                    }
                    break
                } catch (t: Throwable) {
                    attemptError = t
                    break
                }
            }

            if (succeeded) return@channelFlow

            lastError = attemptError
            val llmErr = attemptError as? LlmException
            val allowFailover = settings.autoFallbackEnabled &&
                !emittedVisibleContent &&
                (llmErr == null || llmErr.kind != LlmErrorKind.CANCELLED)

            if (!allowFailover || idx == candidates.lastIndex) {
                throw attemptError ?: IllegalStateException("Không thể kết nối AI model")
            }
            previousLabel = "${candidate.providerId}/${candidate.modelId}"
        }
    }

    private fun buildCandidateQueue(
        primaryProviderId: String,
        primaryModelId: String,
        settings: AppSettings,
    ): List<FallbackRule> {
        val queue = mutableListOf(FallbackRule(primaryProviderId, primaryModelId))
        if (!settings.autoFallbackEnabled) return queue

        val candidates = settings.fallbackChain + AppSettings.defaultFallbackChain()
        for (rule in candidates) {
            if (rule.providerId == primaryProviderId && rule.modelId == primaryModelId) continue
            val provider = ProviderType.fromId(rule.providerId)
            val hasCreds = when (provider) {
                ProviderType.KILO_FREE, ProviderType.POLLINATIONS -> true
                ProviderType.OPENCODE_ZEN -> settings.openCodeZenApiKey.isNotBlank()
                ProviderType.GEMINI -> settings.geminiApiKey.isNotBlank()
                ProviderType.OPENAI_COMPAT -> settings.customBaseUrl.isNotBlank() && settings.customModelId.isNotBlank()
            }
            if (hasCreds && queue.none { it.providerId == rule.providerId && it.modelId == rule.modelId }) {
                queue.add(rule)
            }
        }
        return queue
    }
}
