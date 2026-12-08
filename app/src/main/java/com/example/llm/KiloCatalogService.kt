package com.example.llm

import com.example.data.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

class KiloCatalogService(private val client: OkHttpClient) {
    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var cachedKiloModels: List<CatalogModel> = defaultKiloModels()

    suspend fun fetchKiloFreeModels(forceRefresh: Boolean = false): List<CatalogModel> =
        withContext(Dispatchers.IO) {
            if (!forceRefresh && cachedKiloModels.size > 2) {
                return@withContext cachedKiloModels
            }
            val result = runCatching {
                val request = Request.Builder()
                    .url("https://api.kilo.ai/api/gateway/models")
                    .header("Accept", "application/json")
                    .build()
                client.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    val body = resp.body?.string().orEmpty()
                    val root = json.parseToJsonElement(body).jsonObject
                    val data = root["data"]?.jsonArray ?: return@use defaultKiloModels()
                    val parsed = data.mapNotNull { el ->
                        val obj = el.jsonObject
                        val id = obj["id"]?.jsonPrimitive?.content ?: return@mapNotNull null
                        val isFreeFlag = obj["isFree"]?.jsonPrimitive?.booleanOrNull == true
                        val pricing = obj["pricing"]?.jsonObject
                        val promptPrice = pricing?.get("prompt")?.jsonPrimitive?.content?.toDoubleOrNull()
                        val isFree = isFreeFlag || id.endsWith(":free") || id.contains("auto/free") || (promptPrice == 0.0)
                        if (!isFree) return@mapNotNull null

                        val params = obj["supported_parameters"]?.jsonArray
                            ?.mapNotNull { it.jsonPrimitive.content }
                            .orEmpty()
                        val supportsTools = params.isEmpty() || "tools" in params
                        if (!supportsTools) return@mapNotNull null

                        val name = obj["name"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: id
                        val ctx = obj["context_length"]?.jsonPrimitive?.intOrNull ?: 128_000
                        CatalogModel(
                            providerId = ProviderType.KILO_FREE.id,
                            modelId = id,
                            displayName = name,
                            description = "Miễn phí • Hỗ trợ Office Tool Calling",
                            contextLength = ctx,
                            supportsTools = true,
                            isFree = true,
                        )
                    }.sortedWith(compareByDescending<CatalogModel> { it.modelId == "kilo-auto/free" }.thenBy { it.displayName })

                    val withAuto = if (parsed.any { it.modelId == "kilo-auto/free" }) {
                        parsed
                    } else {
                        defaultKiloModels() + parsed
                    }
                    cachedKiloModels = withAuto.distinctBy { it.modelId }
                    cachedKiloModels
                }
            }
            result.getOrElse { cachedKiloModels }
        }

    fun buildFullCatalog(
        kiloModels: List<CatalogModel>,
        settings: AppSettings,
    ): List<CatalogModel> {
        val list = mutableListOf<CatalogModel>()
        list.addAll(kiloModels.ifEmpty { defaultKiloModels() })
        list.add(
            CatalogModel(
                providerId = ProviderType.POLLINATIONS.id,
                modelId = "openai-fast",
                displayName = "Pollinations Fast (Free)",
                description = "Miễn phí dự phòng không cần API Key",
                contextLength = 64_000,
                supportsTools = true,
                isFree = true,
            ),
        )
        if (settings.openCodeZenApiKey.isNotBlank()) {
            list.add(
                CatalogModel(
                    providerId = ProviderType.OPENCODE_ZEN.id,
                    modelId = "claude-sonnet-4-5",
                    displayName = "OpenCode Zen (Claude / GLM)",
                    description = "Dùng OpenCode Zen API Key của bạn",
                    contextLength = 200_000,
                    supportsTools = true,
                    isFree = false,
                ),
            )
            list.add(
                CatalogModel(
                    providerId = ProviderType.OPENCODE_ZEN.id,
                    modelId = "gpt-5-nano",
                    displayName = "OpenCode Zen (GPT-5 Nano)",
                    description = "Dùng OpenCode Zen API Key của bạn",
                    contextLength = 128_000,
                    supportsTools = true,
                    isFree = false,
                ),
            )
        }
        if (settings.geminiApiKey.isNotBlank()) {
            list.add(
                CatalogModel(
                    providerId = ProviderType.GEMINI.id,
                    modelId = "gemini-2.5-flash",
                    displayName = "Gemini 2.5 Flash",
                    description = "Dùng Gemini API Key của bạn",
                    contextLength = 1_000_000,
                    supportsTools = true,
                    isFree = false,
                ),
            )
            list.add(
                CatalogModel(
                    providerId = ProviderType.GEMINI.id,
                    modelId = "gemini-2.5-pro",
                    displayName = "Gemini 2.5 Pro",
                    description = "Dùng Gemini API Key của bạn",
                    contextLength = 1_000_000,
                    supportsTools = true,
                    isFree = false,
                ),
            )
        }
        if (settings.customBaseUrl.isNotBlank() && settings.customModelId.isNotBlank()) {
            list.add(
                CatalogModel(
                    providerId = ProviderType.OPENAI_COMPAT.id,
                    modelId = settings.customModelId,
                    displayName = "Custom (${settings.customModelId})",
                    description = settings.customBaseUrl,
                    contextLength = 128_000,
                    supportsTools = true,
                    isFree = false,
                ),
            )
        }
        return list
    }

    companion object {
        fun defaultKiloModels(): List<CatalogModel> = listOf(
            CatalogModel(
                providerId = ProviderType.KILO_FREE.id,
                modelId = "kilo-auto/free",
                displayName = "Kilo Auto Free",
                description = "Tự động chọn model miễn phí mạnh nhất (hỗ trợ Tool Calling)",
                contextLength = 128_000,
                supportsTools = true,
                isFree = true,
            ),
            CatalogModel(
                providerId = ProviderType.KILO_FREE.id,
                modelId = "z-ai/glm-4.5-air:free",
                displayName = "GLM 4.5 Air (Free)",
                description = "Miễn phí qua Kilo Gateway",
                contextLength = 128_000,
                supportsTools = true,
                isFree = true,
            ),
        )
    }
}
