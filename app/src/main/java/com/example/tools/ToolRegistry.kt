package com.example.tools

import com.example.data.db.ToolConfigEntity
import com.example.data.db.ToolEcosystemDao
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap

class ToolRegistry(
    private val ecosystemDao: ToolEcosystemDao? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val handlers = ConcurrentHashMap<String, LocalToolHandler>()
    private val configCache = ConcurrentHashMap<String, ToolConfigEntity>()

    private val _tools = MutableStateFlow<List<RegisteredTool>>(emptyList())
    val tools: StateFlow<List<RegisteredTool>> = _tools.asStateFlow()

    init {
        if (ecosystemDao != null) {
            scope.launch {
                runCatching {
                    ecosystemDao.getAllToolConfigs().forEach { cfg ->
                        configCache[cfg.toolId] = cfg
                    }
                    refreshState()
                }
            }
        }
    }

    fun register(handler: LocalToolHandler) {
        handlers[handler.metadata.id] = handler
        refreshState()
    }

    fun unregister(toolId: String) {
        handlers.remove(toolId)
        refreshState()
    }

    fun getHandler(toolId: String): LocalToolHandler? = handlers[toolId]

    fun listRegisteredTools(category: ToolCategory? = null): List<RegisteredTool> {
        val current = _tools.value
        return if (category == null) current else current.filter { it.metadata.category == category }
    }

    fun isToolEnabled(toolId: String): Boolean =
        configCache[toolId]?.isEnabled ?: true

    suspend fun setToolEnabled(toolId: String, enabled: Boolean) {
        val existing = configCache[toolId] ?: ToolConfigEntity(toolId = toolId)
        val updated = existing.copy(isEnabled = enabled)
        configCache[toolId] = updated
        ecosystemDao?.upsertToolConfig(updated)
        refreshState()
    }

    suspend fun recordExecutionOutcome(toolId: String, result: ToolExecutionResult) {
        val prev = configCache[toolId] ?: ToolConfigEntity(toolId = toolId)
        val updated = prev.copy(
            lastStatus = result.status.name,
            lastError = result.error?.take(400),
            lastRunAt = System.currentTimeMillis(),
            runCount = prev.runCount + 1,
        )
        configCache[toolId] = updated
        ecosystemDao?.upsertToolConfig(updated)
        refreshState()
    }

    fun refreshState() {
        val ordered = handlers.values
            .sortedWith(compareBy({ it.metadata.category.ordinal }, { it.metadata.id }))
            .map { handler ->
                val cfg = configCache[handler.metadata.id]
                RegisteredTool(
                    metadata = handler.metadata,
                    isEnabled = cfg?.isEnabled ?: true,
                    availability = runCatching { handler.checkAvailability(null) }
                        .getOrElse { ToolAvailability(false, it.message ?: "Availability check error") },
                    lastStatus = cfg?.lastStatus ?: "READY",
                    lastError = cfg?.lastError,
                    lastRunAt = cfg?.lastRunAt ?: 0L,
                    runCount = cfg?.runCount ?: 0,
                )
            }
        _tools.value = ordered
    }

    /**
     * Generates OpenAI-compatible `tools` JSON array directly from active registry tools.
     */
    fun buildOpenAiToolsJson(
        extraLegacyTools: List<JsonObject> = emptyList(),
        enabledOnly: Boolean = true,
        allowedToolIds: Set<String>? = null,
    ): JsonArray = buildJsonArray {
        for (tool in listRegisteredTools()) {
            if (enabledOnly && (!tool.isEnabled || !tool.availability.isAvailable)) continue
            if (allowedToolIds != null && tool.metadata.id !in allowedToolIds) continue
            add(
                buildJsonObject {
                    put("type", "function")
                    put("function", buildJsonObject {
                        put("name", tool.metadata.id)
                        put("description", tool.metadata.description)
                        put("parameters", tool.metadata.parameterSchema)
                    })
                },
            )
        }
        for (extra in extraLegacyTools) {
            add(extra)
        }
    }

    /**
     * Generates Gemini `functionDeclarations` JSON array directly from active registry tools.
     */
    fun buildGeminiFunctionDeclarations(
        extraLegacyDeclarations: List<JsonObject> = emptyList(),
        enabledOnly: Boolean = true,
        allowedToolIds: Set<String>? = null,
    ): JsonArray = buildJsonArray {
        for (tool in listRegisteredTools()) {
            if (enabledOnly && (!tool.isEnabled || !tool.availability.isAvailable)) continue
            if (allowedToolIds != null && tool.metadata.id !in allowedToolIds) continue
            add(
                buildJsonObject {
                    put("name", tool.metadata.id)
                    put("description", tool.metadata.description)
                    put("parameters", toGeminiSchema(tool.metadata.parameterSchema))
                },
            )
        }
        for (extra in extraLegacyDeclarations) {
            add(extra)
        }
    }

    fun buildDiscoveryCatalogText(): String = buildString {
        appendLine("[ACTIVE_LOCAL_TOOL_ECOSYSTEM]")
        val active = listRegisteredTools().filter { it.isEnabled && it.availability.isAvailable }
        for (tool in active) {
            val perms = tool.metadata.requiredPermissions.joinToString(",") { it.name }
            appendLine("- ${tool.metadata.id} [${tool.metadata.category.label}] (perms=$perms, risk=${tool.metadata.riskLevel}): ${tool.metadata.description}")
            if (tool.metadata.capabilityNotes.isNotBlank()) {
                appendLine("  Notes: ${tool.metadata.capabilityNotes}")
            }
        }
        val disabled = listRegisteredTools().filter { !it.isEnabled || !it.availability.isAvailable }
        if (disabled.isNotEmpty()) {
            appendLine("Unavailable/Disabled tools: ${disabled.joinToString { "${it.metadata.id}(${if (!it.isEnabled) "disabled" else it.availability.reason})" }}")
        }
        append("[/ACTIVE_LOCAL_TOOL_ECOSYSTEM]")
    }

    /**
     * Token-saving routed catalog: lists active routed tool IDs concisely (schemas are already
     * attached via function calling) plus dormant groups that can be unlocked via `activate_tools`.
     */
    fun buildCompactDiscoveryCatalogText(
        routedToolIds: Set<String>?,
        dormantGroupsSummary: String = "",
    ): String = buildString {
        appendLine("[ACTIVE_ROUTED_TOOLS]")
        val active = listRegisteredTools().filter {
            it.isEnabled && it.availability.isAvailable && (routedToolIds == null || it.metadata.id in routedToolIds)
        }
        appendLine("Attached tool schemas (${active.size}): ${active.joinToString(", ") { it.metadata.id }}")
        active.filter { it.metadata.capabilityNotes.isNotBlank() }.forEach { tool ->
            appendLine("- ${tool.metadata.id}: ${tool.metadata.capabilityNotes}")
        }
        if (dormantGroupsSummary.isNotBlank()) {
            appendLine("On-demand dormant tool groups (call `activate_tools` if needed): $dormantGroupsSummary")
        }
        append("[/ACTIVE_ROUTED_TOOLS]")
    }

    private fun toGeminiSchema(schema: JsonObject): JsonObject = buildJsonObject {
        schema.forEach { (k, v) ->
            when {
                k == "type" && v is JsonPrimitive && v.isString -> {
                    put("type", v.content.uppercase())
                }
                k == "properties" && v is JsonObject -> {
                    put("properties", buildJsonObject {
                        v.forEach { (propName, propVal) ->
                            if (propVal is JsonObject) {
                                put(propName, toGeminiSchema(propVal))
                            } else {
                                put(propName, propVal)
                            }
                        }
                    })
                }
                k == "items" && v is JsonObject -> {
                    put("items", toGeminiSchema(v))
                }
                k == "additionalProperties" -> Unit // Gemini schema rejects additionalProperties
                else -> put(k, convertJsonElementForGemini(v))
            }
        }
    }

    private fun convertJsonElementForGemini(el: JsonElement): JsonElement = when (el) {
        is JsonObject -> toGeminiSchema(el)
        is JsonArray -> JsonArray(el.map { convertJsonElementForGemini(it) })
        else -> el
    }
}
