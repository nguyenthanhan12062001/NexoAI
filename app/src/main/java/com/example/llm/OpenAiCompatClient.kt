package com.example.llm

import com.example.data.AppSettings
import com.example.tools.ToolRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.UUID

class OpenAiCompatClient(
    private val httpClient: OkHttpClient,
    private val toolRegistry: ToolRegistry? = null,
) {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val mediaType = "application/json; charset=utf-8".toMediaType()

    fun streamCompletion(
        providerId: String,
        modelId: String,
        messages: List<LlmMessage>,
        settings: AppSettings,
        sessionId: String,
        includeOfficeCliTool: Boolean = true,
        allowedToolIds: Set<String>? = null,
    ): Flow<StreamEvent> = flow {
        val provider = ProviderType.fromId(providerId)
        if (provider == ProviderType.GEMINI) {
            streamGemini(modelId, messages, settings, includeOfficeCliTool, allowedToolIds).collect { emit(it) }
            return@flow
        }

        val endpointUrl = when (provider) {
            ProviderType.KILO_FREE -> "https://api.kilo.ai/api/gateway/chat/completions"
            ProviderType.POLLINATIONS -> "https://text.pollinations.ai/openai"
            ProviderType.OPENCODE_ZEN -> "https://opencode.ai/zen/v1/chat/completions"
            ProviderType.OPENAI_COMPAT -> {
                val base = settings.customBaseUrl.trim().trimEnd('/')
                if (base.isBlank()) throw LlmException(LlmErrorKind.TERMINAL, 0, "Chưa cấu hình Custom Base URL")
                if (base.endsWith("/chat/completions")) base else "$base/chat/completions"
            }
            ProviderType.GEMINI -> error("Handled above")
        }

        val apiKey = when (provider) {
            ProviderType.KILO_FREE, ProviderType.POLLINATIONS -> ""
            ProviderType.OPENCODE_ZEN -> settings.openCodeZenApiKey
            ProviderType.OPENAI_COMPAT -> settings.customApiKey
            ProviderType.GEMINI -> settings.geminiApiKey
        }
        if (provider.requiresKey && apiKey.isBlank()) {
            throw LlmException(
                LlmErrorKind.TERMINAL,
                401,
                "Provider ${provider.displayName} cần API Key trong Cài đặt",
            )
        }

        val normalized = normalizeMessagesForTarget(messages, providerId, modelId)
        val allowCacheExtras = provider == ProviderType.KILO_FREE ||
            provider == ProviderType.OPENCODE_ZEN ||
            provider == ProviderType.OPENAI_COMPAT

        suspend fun executeStreamAttempt(useCacheExtras: Boolean, stripImages: Boolean = false): Unit {
            val payload = buildOpenAiPayload(
                modelId = modelId,
                messages = if (stripImages) normalized.map { it.copy(imageAttachments = emptyList()) } else normalized,
                includeOfficeCliTool = includeOfficeCliTool,
                allowedToolIds = allowedToolIds,
                sessionId = sessionId,
                includeCacheExtras = useCacheExtras,
            )

            val requestBuilder = Request.Builder()
                .url(endpointUrl)
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .post(payload.toString().toRequestBody(mediaType))

            if (apiKey.isNotBlank()) {
                requestBuilder.header("Authorization", "Bearer $apiKey")
            }
            if (provider == ProviderType.OPENCODE_ZEN) {
                requestBuilder.header("x-opencode-session", sessionId)
                requestBuilder.header("x-opencode-request", UUID.randomUUID().toString())
                requestBuilder.header("x-opencode-client", "cli")
                requestBuilder.header("x-opencode-project", "nexoai")
            }

            val call = httpClient.newCall(requestBuilder.build())
            val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion {
                call.cancel()
            }
            try {
                currentCoroutineContext().ensureActive()
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        val errorBody = response.body?.string().orEmpty().take(1000)
                        throw classifyHttpError(response.code, errorBody, provider.displayName)
                    }
                    val body = response.body ?: throw LlmException(LlmErrorKind.TRANSIENT, 0, "Empty response body")
                    val contentType = response.header("Content-Type").orEmpty()

                    if (!contentType.contains("text/event-stream", ignoreCase = true) && !contentType.contains("stream")) {
                        val raw = body.string()
                        val parsed = parseNonStreamingJson(raw)
                        if (!parsed.thinking.isNullOrBlank()) emit(StreamEvent.ThinkingDelta(parsed.thinking))
                        if (parsed.content.isNotBlank()) emit(StreamEvent.ContentDelta(parsed.content))
                        emit(parsed)
                        return@use
                    }

                    val source = body.source()
                    val contentAcc = StringBuilder()
                    val thinkingAcc = StringBuilder()
                    val toolAccumulators = LinkedHashMap<String, ToolAccumulator>()
                    var activeIndex = 0
                    var lastIdForZero: String? = null
                    var reasoningDetails: JsonElement? = null
                    var cachedTokens = 0
                    var finishReason: String? = null

                    while (!source.exhausted()) {
                        currentCoroutineContext().ensureActive()
                        val line = source.readUtf8Line() ?: break
                        if (!line.startsWith("data:")) continue
                        val dataStr = line.removePrefix("data:").trim()
                        if (dataStr == "[DONE]" || dataStr.isEmpty()) {
                            if (dataStr == "[DONE]") break
                            continue
                        }

                        val chunk = runCatching { json.parseToJsonElement(dataStr).asObjectOrNull() }.getOrNull() ?: continue
                        chunk["error"]?.let { errEl ->
                            val msg = errEl.asObjectOrNull()?.get("message").asStringOrNull() ?: errEl.toString()
                            throw classifyErrorMessage(429, msg)
                        }

                        // Parse prompt cache hit tokens even on trailing usage-only chunks (choices: [])
                        chunk["usage"]?.let { usageEl ->
                            val parsedCached = extractCachedTokens(usageEl)
                            if (parsedCached > cachedTokens) cachedTokens = parsedCached
                        }

                        val choices = chunk["choices"].asArrayOrNull() ?: continue
                        val first = choices.firstOrNull().asObjectOrNull() ?: continue
                        first["finish_reason"].asStringOrNull()?.takeIf { it.isNotBlank() }?.let {
                            finishReason = it
                        }
                        val delta = first["delta"].asObjectOrNull() ?: first["message"].asObjectOrNull() ?: continue

                        val reasoning = delta["reasoning_content"].asStringOrNull()
                            ?: delta["reasoning"].asStringOrNull()
                        if (!reasoning.isNullOrEmpty()) {
                            thinkingAcc.append(reasoning)
                            emit(StreamEvent.ThinkingDelta(reasoning))
                        }
                        delta["reasoning_details"]?.let { reasoningDetails = it }

                        val textDelta = delta["content"].asStringOrNull()
                        if (!textDelta.isNullOrEmpty()) {
                            contentAcc.append(textDelta)
                            emit(StreamEvent.ContentDelta(textDelta))
                        }

                        val tcArray = delta["tool_calls"].asArrayOrNull()
                        if (tcArray != null) {
                            for (tcEl in tcArray) {
                                val tc = tcEl.asObjectOrNull() ?: continue
                                val rawIndex = (tc["index"] as? JsonPrimitive)?.intOrNull ?: 0
                                val tcId = tc["id"].asStringOrNull()?.takeIf { it.isNotBlank() }
                                // Handle gateways that emit multiple tool calls with index=0
                                val key = if (tcId != null && rawIndex == 0 && lastIdForZero != null && lastIdForZero != tcId) {
                                    activeIndex++
                                    lastIdForZero = tcId
                                    "idx_$activeIndex"
                                } else {
                                    if (tcId != null && rawIndex == 0) lastIdForZero = tcId
                                    "idx_$rawIndex"
                                }
                                val acc = toolAccumulators.getOrPut(key) {
                                    ToolAccumulator(id = tcId ?: "call_${UUID.randomUUID().toString().take(8)}")
                                }
                                if (tcId != null) acc.id = tcId
                                val fn = tc["function"].asObjectOrNull()
                                fn?.get("name").asStringOrNull()?.takeIf { it.isNotBlank() }?.let {
                                    acc.name.append(it)
                                }
                                fn?.get("arguments").asStringOrNull()?.let {
                                    acc.args.append(it)
                                }
                            }
                        }
                    }

                    val tools = toolAccumulators.values
                        .mapNotNull { acc ->
                            val name = acc.name.toString().trim()
                            if (name.isEmpty()) null
                            else ToolCallData(
                                id = acc.id,
                                name = name,
                                argumentsJson = acc.args.toString().ifBlank { "{}" },
                            )
                        }

                    emit(
                        StreamEvent.Completed(
                            content = contentAcc.toString(),
                            thinking = thinkingAcc.toString().takeIf { it.isNotBlank() },
                            toolCalls = tools,
                            reasoningDetailsJson = reasoningDetails?.toString(),
                            cachedTokens = cachedTokens,
                            finishReason = finishReason,
                        ),
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: LlmException) {
                throw e
            } catch (e: SocketTimeoutException) {
                if (call.isCanceled() || !currentCoroutineContext().isActive) {
                    throw CancellationException("Stopped by user", e)
                }
                throw LlmException(LlmErrorKind.TRANSIENT, 0, "Kết nối tới AI bị timeout: ${e.message}", e)
            } catch (e: IOException) {
                if (call.isCanceled() || !currentCoroutineContext().isActive) {
                    throw CancellationException("Stopped by user", e)
                }
                throw LlmException(LlmErrorKind.TRANSIENT, 0, "Lỗi mạng: ${e.message}", e)
            } finally {
                cancelHandle?.dispose()
            }
        }

        val hasImages = normalized.any { it.imageAttachments.isNotEmpty() }
        if (allowCacheExtras) {
            try {
                executeStreamAttempt(useCacheExtras = true, stripImages = false)
            } catch (e: LlmException) {
                if (e.httpCode == 400) {
                    try {
                        executeStreamAttempt(useCacheExtras = false, stripImages = false)
                    } catch (e2: LlmException) {
                        if (hasImages && e2.httpCode == 400) {
                            executeStreamAttempt(useCacheExtras = false, stripImages = true)
                        } else {
                            throw e2
                        }
                    }
                } else {
                    throw e
                }
            }
        } else {
            try {
                executeStreamAttempt(useCacheExtras = false, stripImages = false)
            } catch (e: LlmException) {
                if (hasImages && e.httpCode == 400) {
                    executeStreamAttempt(useCacheExtras = false, stripImages = true)
                } else {
                    throw e
                }
            }
        }
    }.flowOn(Dispatchers.IO)

    private fun streamGemini(
        modelId: String,
        messages: List<LlmMessage>,
        settings: AppSettings,
        includeOfficeCliTool: Boolean,
        allowedToolIds: Set<String>? = null,
    ): Flow<StreamEvent> = flow {
        val apiKey = settings.geminiApiKey.trim()
        if (apiKey.isBlank()) {
            throw LlmException(LlmErrorKind.TERMINAL, 401, "Chưa nhập Gemini API Key")
        }
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$modelId:streamGenerateContent?alt=sse&key=$apiKey"
        val systemText = messages.filter { it.role == "system" }.joinToString("\n\n") { it.content }

        val contentsArray = buildJsonArray {
            for (msg in messages.filter { it.role != "system" }) {
                when (msg.role) {
                    "user" -> add(
                        buildJsonObject {
                            put("role", "user")
                            putJsonArray("parts") {
                                add(buildJsonObject { put("text", msg.content) })
                                for (img in msg.imageAttachments) {
                                    add(
                                        buildJsonObject {
                                            putJsonObject("inlineData") {
                                                put("mimeType", img.mimeType)
                                                put("data", img.base64Data)
                                            }
                                        },
                                    )
                                }
                            }
                        },
                    )
                    "assistant" -> add(
                        buildJsonObject {
                            put("role", "model")
                            putJsonArray("parts") {
                                if (msg.content.isNotBlank()) {
                                    add(buildJsonObject { put("text", msg.content) })
                                }
                                for (tc in msg.toolCalls) {
                                    add(
                                        buildJsonObject {
                                            putJsonObject("functionCall") {
                                                put("name", tc.name)
                                                val parsedArgs = runCatching {
                                                    json.parseToJsonElement(tc.argumentsJson).jsonObject
                                                }.getOrElse { JsonObject(emptyMap()) }
                                                put("args", parsedArgs)
                                            }
                                        },
                                    )
                                }
                            }
                        },
                    )
                    "tool" -> add(
                        buildJsonObject {
                            put("role", "user")
                            putJsonArray("parts") {
                                add(
                                    buildJsonObject {
                                        putJsonObject("functionResponse") {
                                            put("name", msg.toolName ?: "office_cli")
                                            putJsonObject("response") {
                                                put("output", msg.content)
                                            }
                                        }
                                    },
                                )
                            }
                        },
                    )
                }
            }
        }

        val payload = buildJsonObject {
            if (systemText.isNotBlank()) {
                putJsonObject("systemInstruction") {
                    putJsonArray("parts") {
                        add(buildJsonObject { put("text", systemText) })
                    }
                }
            }
            put("contents", contentsArray)
            if (includeOfficeCliTool) {
                val dynamicGeminiDecls = toolRegistry?.buildGeminiFunctionDeclarations(allowedToolIds = allowedToolIds)?.takeIf { it.isNotEmpty() }
                if (dynamicGeminiDecls != null) {
                    putJsonArray("tools") {
                        add(
                            buildJsonObject {
                                put("functionDeclarations", dynamicGeminiDecls)
                            },
                        )
                    }
                } else {
                    putJsonArray("tools") {
                        add(
                            buildJsonObject {
                                putJsonArray("functionDeclarations") {
                                    add(
                                    buildJsonObject {
                                        put("name", "office_cli")
                                        put(
                                            "description",
                                            "Execute Office CLI commands inside the active workspace to read, search, edit, or create DOCX, XLSX, PPTX, PDF, DOC, XLS, PPT, CSV, TXT, and MD files.",
                                        )
                                        putJsonObject("parameters") {
                                            put("type", "OBJECT")
                                            putJsonObject("properties") {
                                                putJsonObject("command") {
                                                    put("type", "STRING")
                                                    put("description", "Office CLI command, e.g. 'office ls' or 'office markdown report.docx'")
                                                }
                                            }
                                            putJsonArray("required") { add(JsonPrimitive("command")) }
                                        }
                                    },
                                )
                                add(
                                    buildJsonObject {
                                        put("name", "memory_tool")
                                        put(
                                            "description",
                                            "Save, search, list, or delete long-term local AI memory notes (global user preferences or workspace facts/KPIs).",
                                        )
                                        putJsonObject("parameters") {
                                            put("type", "OBJECT")
                                            putJsonObject("properties") {
                                                putJsonObject("action") {
                                                    put("type", "STRING")
                                                    put("description", "Action: save | search | list | delete")
                                                }
                                                putJsonObject("scope") {
                                                    put("type", "STRING")
                                                    put("description", "Scope for save: global or workspace")
                                                }
                                                putJsonObject("topic") {
                                                    put("type", "STRING")
                                                    put("description", "Short topic title")
                                                }
                                                putJsonObject("content") {
                                                    put("type", "STRING")
                                                    put("description", "Memory fact or rule to persist")
                                                }
                                                putJsonObject("query") {
                                                    put("type", "STRING")
                                                    put("description", "Search query or note ID for delete")
                                                }
                                            }
                                            putJsonArray("required") { add(JsonPrimitive("action")) }
                                        }
                                    },
                                )
                                add(
                                    buildJsonObject {
                                        put("name", "web_fetch")
                                        put(
                                            "description",
                                            "Fetch readable text/Markdown from a webpage OR download an image/PDF/DOCX/XLSX file directly into the active workspace.",
                                        )
                                        putJsonObject("parameters") {
                                            put("type", "OBJECT")
                                            putJsonObject("properties") {
                                                putJsonObject("url") {
                                                    put("type", "STRING")
                                                    put("description", "Full HTTP or HTTPS URL to fetch or download")
                                                }
                                                putJsonObject("max_chars") {
                                                    put("type", "INTEGER")
                                                    put("description", "Optional maximum character count to extract for text pages (default 18000)")
                                                }
                                                putJsonObject("save_as") {
                                                    put("type", "STRING")
                                                    put("description", "Optional filename inside workspace to save downloaded image/PDF/document or Markdown text (e.g. 'chart.png' or 'spec.pdf')")
                                                }
                                            }
                                            putJsonArray("required") { add(JsonPrimitive("url")) }
                                        }
                                    },
                                )
                                add(
                                    buildJsonObject {
                                        put("name", "plugin_call")
                                        put(
                                            "description",
                                            "Invoke an enabled HTTP/REST Plugin listed in [ACTIVE_PLUGINS] using its plugin_id and optional params/path_suffix.",
                                        )
                                        putJsonObject("parameters") {
                                            put("type", "OBJECT")
                                            putJsonObject("properties") {
                                                putJsonObject("plugin_id") {
                                                    put("type", "STRING")
                                                    put("description", "Exact ID of the enabled plugin from [ACTIVE_PLUGINS]")
                                                }
                                                putJsonObject("path_suffix") {
                                                    put("type", "STRING")
                                                    put("description", "Optional relative path suffix appended to plugin baseUrl")
                                                }
                                                putJsonObject("params") {
                                                    put("type", "OBJECT")
                                                    put("description", "Key-value parameters for {{placeholder}} URL substitution, query params (GET), or JSON body (POST)")
                                                }
                                            }
                                            putJsonArray("required") { add(JsonPrimitive("plugin_id")) }
                                        }
                                    },
                                )
                                add(
                                    buildJsonObject {
                                        put("name", "task_plan")
                                        put(
                                            "description",
                                            "Create or update a visible multi-step execution checklist when handling long prompts, complex multi-sheet spreadsheets, multi-document workflows, or deep analysis.",
                                        )
                                        putJsonObject("parameters") {
                                            put("type", "OBJECT")
                                            putJsonObject("properties") {
                                                putJsonObject("goal") {
                                                    put("type", "STRING")
                                                    put("description", "Short overall objective shown at top of the task card")
                                                }
                                                putJsonObject("tasks") {
                                                    put("type", "ARRAY")
                                                    put("description", "Ordered list of concise task items")
                                                    putJsonObject("items") {
                                                        put("type", "OBJECT")
                                                        putJsonObject("properties") {
                                                            putJsonObject("id") { put("type", "STRING") }
                                                            putJsonObject("title") { put("type", "STRING") }
                                                            putJsonObject("status") {
                                                                put("type", "STRING")
                                                                put("description", "pending | in_progress | done")
                                                            }
                                                        }
                                                        putJsonArray("required") {
                                                            add(JsonPrimitive("id"))
                                                            add(JsonPrimitive("title"))
                                                            add(JsonPrimitive("status"))
                                                        }
                                                    }
                                                }
                                            }
                                            putJsonArray("required") { add(JsonPrimitive("tasks")) }
                                        }
                                    },
                                )
                                }
                            },
                        )
                    }
                }
            }
        }

        val request = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(mediaType))
            .build()

        val call = httpClient.newCall(request)
        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion {
            call.cancel()
        }
        try {
            currentCoroutineContext().ensureActive()
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw classifyHttpError(resp.code, resp.body?.string().orEmpty(), "Gemini")
                }
                val source = resp.body?.source() ?: throw LlmException(LlmErrorKind.TRANSIENT, 0, "Empty Gemini stream")
                val contentAcc = StringBuilder()
                val toolCalls = mutableListOf<ToolCallData>()
                var cachedTokens = 0
                var finishReason: String? = null

                while (!source.exhausted()) {
                    currentCoroutineContext().ensureActive()
                    val line = source.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val dataStr = line.removePrefix("data:").trim()
                    if (dataStr.isEmpty() || dataStr == "[DONE]") continue
                    val obj = runCatching { json.parseToJsonElement(dataStr).asObjectOrNull() }.getOrNull() ?: continue
                    (obj["usageMetadata"].asObjectOrNull()?.get("cachedContentTokenCount") as? JsonPrimitive)?.intOrNull?.let { c ->
                        if (c > cachedTokens) cachedTokens = c
                    }
                    val candidates = obj["candidates"].asArrayOrNull() ?: continue
                    val firstCand = candidates.firstOrNull().asObjectOrNull() ?: continue
                    firstCand["finishReason"].asStringOrNull()?.takeIf { it.isNotBlank() }?.let {
                        finishReason = it
                    }
                    val parts = firstCand["content"].asObjectOrNull()
                        ?.get("parts").asArrayOrNull() ?: continue
                    for (partEl in parts) {
                        val part = partEl.asObjectOrNull() ?: continue
                        part["text"].asStringOrNull()?.let { text ->
                            contentAcc.append(text)
                            emit(StreamEvent.ContentDelta(text))
                        }
                        part["functionCall"].asObjectOrNull()?.let { fnCall ->
                            val fnName = fnCall["name"].asStringOrNull() ?: "office_cli"
                            val args = fnCall["args"]?.toString() ?: "{}"
                            toolCalls.add(
                                ToolCallData(
                                    id = "call_${UUID.randomUUID().toString().take(8)}",
                                    name = fnName,
                                    argumentsJson = args,
                                ),
                            )
                        }
                    }
                }

                emit(
                    StreamEvent.Completed(
                        content = contentAcc.toString(),
                        thinking = null,
                        toolCalls = toolCalls,
                        cachedTokens = cachedTokens,
                        finishReason = finishReason,
                    ),
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: SocketTimeoutException) {
            if (call.isCanceled() || !currentCoroutineContext().isActive) {
                throw CancellationException("Stopped by user", e)
            }
            throw LlmException(LlmErrorKind.TRANSIENT, 0, "Kết nối tới Gemini bị timeout: ${e.message}", e)
        } catch (e: IOException) {
            if (call.isCanceled() || !currentCoroutineContext().isActive) {
                throw CancellationException("Stopped by user", e)
            }
            throw LlmException(LlmErrorKind.TRANSIENT, 0, "Lỗi mạng: ${e.message}", e)
        } finally {
            cancelHandle?.dispose()
        }
    }.flowOn(Dispatchers.IO)

    private fun normalizeMessagesForTarget(
        messages: List<LlmMessage>,
        targetProviderId: String,
        targetModelId: String,
    ): List<LlmMessage> {
        val systemParts = messages.filter { it.role == "system" }.map { it.content.trim() }.filter { it.isNotEmpty() }
        val nonSystem = messages.filter { it.role != "system" }
        val out = mutableListOf<LlmMessage>()
        if (systemParts.isNotEmpty()) {
            out.add(LlmMessage(role = "system", content = systemParts.joinToString("\n\n")))
        }
        val validToolCallIds = nonSystem.flatMap { it.toolCalls }.map { it.id }.toSet()

        for (msg in nonSystem) {
            when (msg.role) {
                "assistant" -> {
                    val sameModel = msg.providerId == targetProviderId && msg.modelId == targetModelId
                    val cleanedContent = msg.content.ifBlank {
                        if (msg.toolCalls.isEmpty()) " " else ""
                    }
                    out.add(
                        msg.copy(
                            content = cleanedContent,
                            thinking = if (sameModel) msg.thinking else null,
                            reasoningDetailsJson = if (sameModel) msg.reasoningDetailsJson else null,
                        ),
                    )
                }
                "tool" -> {
                    if (msg.toolCallId != null && msg.toolCallId in validToolCallIds) {
                        out.add(msg)
                    } else {
                        out.add(
                            LlmMessage(
                                role = "user",
                                content = "[Tool output ${msg.toolName ?: "office_cli"}]:\n${msg.content}",
                            ),
                        )
                    }
                }
                else -> out.add(msg)
            }
        }
        return out
    }

    private fun buildOpenAiPayload(
        modelId: String,
        messages: List<LlmMessage>,
        includeOfficeCliTool: Boolean,
        allowedToolIds: Set<String>? = null,
        sessionId: String,
        includeCacheExtras: Boolean,
    ): JsonObject = buildJsonObject {
        put("model", modelId)
        put("stream", true)
        if (includeCacheExtras) {
            put("prompt_cache_key", sessionId)
            putJsonObject("stream_options") {
                put("include_usage", true)
            }
        }
        val isClaudeModel = modelId.contains("claude", ignoreCase = true)
        putJsonArray("messages") {
            for (msg in messages) {
                add(
                    buildJsonObject {
                        put("role", msg.role)
                        if (msg.role == "system" && includeCacheExtras && isClaudeModel) {
                            putJsonArray("content") {
                                add(
                                    buildJsonObject {
                                        put("type", "text")
                                        put("text", msg.content)
                                        putJsonObject("cache_control") {
                                            put("type", "ephemeral")
                                        }
                                    },
                                )
                            }
                        } else if (msg.role == "user" && msg.imageAttachments.isNotEmpty()) {
                            putJsonArray("content") {
                                add(
                                    buildJsonObject {
                                        put("type", "text")
                                        put("text", msg.content)
                                    },
                                )
                                for (img in msg.imageAttachments) {
                                    add(
                                        buildJsonObject {
                                            put("type", "image_url")
                                            putJsonObject("image_url") {
                                                put("url", "data:${img.mimeType};base64,${img.base64Data}")
                                            }
                                        },
                                    )
                                }
                            }
                        } else {
                            put("content", msg.content)
                        }
                        if (msg.role == "assistant" && msg.toolCalls.isNotEmpty()) {
                            putJsonArray("tool_calls") {
                                for (tc in msg.toolCalls) {
                                    add(
                                        buildJsonObject {
                                            put("id", tc.id)
                                            put("type", "function")
                                            putJsonObject("function") {
                                                put("name", tc.name)
                                                put("arguments", tc.argumentsJson)
                                            }
                                        },
                                    )
                                }
                            }
                        }
                        if (msg.role == "tool") {
                            put("tool_call_id", msg.toolCallId ?: "call_0")
                            if (!msg.toolName.isNullOrBlank()) put("name", msg.toolName)
                        }
                    },
                )
            }
        }
        if (includeOfficeCliTool) {
            val dynamicOpenAiTools = toolRegistry?.buildOpenAiToolsJson(allowedToolIds = allowedToolIds)?.takeIf { it.isNotEmpty() }
            if (dynamicOpenAiTools != null) {
                put("tools", dynamicOpenAiTools)
            } else {
                putJsonArray("tools") {
                    add(
                        buildJsonObject {
                        put("type", "function")
                        putJsonObject("function") {
                            put("name", "office_cli")
                            put(
                                "description",
                                "Run Office CLI commands inside the active workspace to inspect, search, edit, or create PDF, DOCX, XLSX, PPTX, DOC, XLS, PPT, CSV, TXT, and MD files.",
                            )
                            putJsonObject("parameters") {
                                put("type", "object")
                                putJsonObject("properties") {
                                    putJsonObject("command") {
                                        put("type", "string")
                                        put(
                                            "description",
                                            "CLI command string starting with 'office', e.g. 'office ls', 'office markdown file.docx', 'office pdf read file.pdf --from 1 --to 5', 'office xlsx set book.xlsx 0 B2 42', 'office docx create report.docx --md \"# Title\\nBody\"'",
                                        )
                                    }
                                }
                                putJsonArray("required") { add(JsonPrimitive("command")) }
                            }
                        }
                    },
                )
                add(
                    buildJsonObject {
                        put("type", "function")
                        putJsonObject("function") {
                            put("name", "memory_tool")
                            put(
                                "description",
                                "Persist or recall durable local long-term memory notes (global user preferences or workspace facts, KPIs, and templates).",
                            )
                            putJsonObject("parameters") {
                                put("type", "object")
                                putJsonObject("properties") {
                                    putJsonObject("action") {
                                        put("type", "string")
                                        put("description", "One of: save, search, list, delete")
                                    }
                                    putJsonObject("scope") {
                                        put("type", "string")
                                        put("description", "For save: global or workspace")
                                    }
                                    putJsonObject("topic") {
                                        put("type", "string")
                                        put("description", "Short topic title")
                                    }
                                    putJsonObject("content") {
                                        put("type", "string")
                                        put("description", "Detailed memory content")
                                    }
                                    putJsonObject("query") {
                                        put("type", "string")
                                        put("description", "Search keywords or memory note ID")
                                    }
                                }
                                putJsonArray("required") { add(JsonPrimitive("action")) }
                            }
                        }
                    },
                )
                add(
                    buildJsonObject {
                        put("type", "function")
                        putJsonObject("function") {
                            put("name", "web_fetch")
                            put(
                                "description",
                                "Fetch readable text/Markdown from a public HTTP/HTTPS URL OR download binary image/PDF/Office files directly into the workspace.",
                            )
                            putJsonObject("parameters") {
                                put("type", "object")
                                putJsonObject("properties") {
                                    putJsonObject("url") {
                                        put("type", "string")
                                        put("description", "Public http:// or https:// URL")
                                    }
                                    putJsonObject("max_chars") {
                                        put("type", "integer")
                                        put("description", "Optional character limit for text pages (default 18000)")
                                    }
                                    putJsonObject("save_as") {
                                        put("type", "string")
                                        put("description", "Optional workspace filename to save downloaded image/PDF/document or extracted text")
                                    }
                                }
                                putJsonArray("required") { add(JsonPrimitive("url")) }
                            }
                        }
                    },
                )
                add(
                    buildJsonObject {
                        put("type", "function")
                        putJsonObject("function") {
                            put("name", "plugin_call")
                            put(
                                "description",
                                "Execute an enabled HTTP/REST Plugin listed under [ACTIVE_PLUGINS] by passing its plugin_id and parameters.",
                            )
                            putJsonObject("parameters") {
                                put("type", "object")
                                putJsonObject("properties") {
                                    putJsonObject("plugin_id") {
                                        put("type", "string")
                                        put("description", "Plugin ID from [ACTIVE_PLUGINS]")
                                    }
                                    putJsonObject("path_suffix") {
                                        put("type", "string")
                                        put("description", "Optional path appended to baseUrl")
                                    }
                                    putJsonObject("params") {
                                        put("type", "object")
                                        put("description", "Key-value parameters for {{placeholder}} substitution, query string, or JSON body")
                                    }
                                }
                                putJsonArray("required") { add(JsonPrimitive("plugin_id")) }
                            }
                        }
                    },
                )
                add(
                    buildJsonObject {
                        put("type", "function")
                        putJsonObject("function") {
                            put("name", "task_plan")
                            put(
                                "description",
                                "Create or update a visible multi-step execution checklist when handling complex prompts, multi-sheet workbooks, research reports, or batch edits.",
                            )
                            putJsonObject("parameters") {
                                put("type", "object")
                                putJsonObject("properties") {
                                    putJsonObject("goal") {
                                        put("type", "string")
                                        put("description", "Concise goal title for the checklist card")
                                    }
                                    putJsonObject("tasks") {
                                        put("type", "array")
                                        put("description", "Ordered task steps with id, title, status (pending|in_progress|done)")
                                        putJsonObject("items") {
                                            put("type", "object")
                                            putJsonObject("properties") {
                                                putJsonObject("id") { put("type", "string") }
                                                putJsonObject("title") { put("type", "string") }
                                                putJsonObject("status") {
                                                    put("type", "string")
                                                    put("description", "pending | in_progress | done")
                                                }
                                            }
                                            putJsonArray("required") {
                                                add(JsonPrimitive("id"))
                                                add(JsonPrimitive("title"))
                                                add(JsonPrimitive("status"))
                                            }
                                        }
                                    }
                                }
                                putJsonArray("required") { add(JsonPrimitive("tasks")) }
                            }
                        }
                        },
                    )
                }
            }
            put("tool_choice", "auto")
        }
    }

    private fun parseNonStreamingJson(raw: String): StreamEvent.Completed {
        val obj = runCatching { json.parseToJsonElement(raw).asObjectOrNull() }.getOrNull()
            ?: return StreamEvent.Completed(raw, null, emptyList())
        obj["error"]?.let {
            val msg = it.asObjectOrNull()?.get("message").asStringOrNull() ?: it.toString()
            throw classifyErrorMessage(429, msg)
        }
        val cachedTokens = obj["usage"]?.let { extractCachedTokens(it) } ?: 0
        val choice = obj["choices"].asArrayOrNull()?.firstOrNull().asObjectOrNull()
        val finishReason = choice?.get("finish_reason").asStringOrNull()
        val msg = choice?.get("message").asObjectOrNull()
            ?: return StreamEvent.Completed(raw, null, emptyList(), cachedTokens = cachedTokens, finishReason = finishReason)
        val content = msg["content"].asStringOrNull().orEmpty()
        val thinking = msg["reasoning_content"].asStringOrNull() ?: msg["reasoning"].asStringOrNull()
        val toolCalls = msg["tool_calls"].asArrayOrNull()?.mapNotNull { el ->
            val tc = el.asObjectOrNull() ?: return@mapNotNull null
            val fn = tc["function"].asObjectOrNull() ?: return@mapNotNull null
            val name = fn["name"].asStringOrNull()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            ToolCallData(
                id = tc["id"].asStringOrNull()?.takeIf { it.isNotBlank() } ?: "call_${UUID.randomUUID().toString().take(8)}",
                name = name,
                argumentsJson = fn["arguments"].asStringOrNull() ?: "{}",
            )
        }.orEmpty()
        return StreamEvent.Completed(
            content = content,
            thinking = thinking,
            toolCalls = toolCalls,
            cachedTokens = cachedTokens,
            finishReason = finishReason,
        )
    }

    private fun extractCachedTokens(usageEl: JsonElement): Int {
        val usage = usageEl.asObjectOrNull() ?: return 0
        val openAiCached = (usage["prompt_tokens_details"].asObjectOrNull()
            ?.get("cached_tokens") as? JsonPrimitive)?.intOrNull ?: 0
        val anthropicCached = (usage["cache_read_input_tokens"] as? JsonPrimitive)?.intOrNull ?: 0
        val directCached = (usage["cached_tokens"] as? JsonPrimitive)?.intOrNull ?: 0
        return maxOf(openAiCached, anthropicCached, directCached)
    }

    private fun JsonElement?.asStringOrNull(): String? =
        (this as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonElement?.asObjectOrNull(): JsonObject? = this as? JsonObject

    private fun JsonElement?.asArrayOrNull(): JsonArray? = this as? JsonArray

    private fun classifyHttpError(code: Int, body: String, providerName: String): LlmException {
        return classifyErrorMessage(code, "$providerName ($code): ${body.ifBlank { "Request failed" }}")
    }

    private fun classifyErrorMessage(code: Int, detail: String): LlmException {
        val lower = detail.lowercase()
        val isQuota = code == 402 ||
            lower.contains("quota") ||
            lower.contains("limit_reached") ||
            lower.contains("insufficient") ||
            lower.contains("billing") ||
            lower.contains("credit") ||
            lower.contains("exhausted") ||
            (code == 429 && (lower.contains("daily") || lower.contains("exceeded")))
        if (isQuota) return LlmException(LlmErrorKind.QUOTA, code, detail)

        val isTransient = code == 429 || code in 500..599 || code == 408 ||
            lower.contains("rate limit") || lower.contains("overloaded") || lower.contains("temporarily")
        if (isTransient) return LlmException(LlmErrorKind.TRANSIENT, code, detail)

        return LlmException(LlmErrorKind.TERMINAL, code, detail)
    }

    private class ToolAccumulator(
        var id: String,
        val name: StringBuilder = StringBuilder(),
        val args: StringBuilder = StringBuilder(),
    )
}
