package com.example.data

import android.content.Context
import android.net.Uri
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.i18n.AppLanguageOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale

private val Context.dataStore by preferencesDataStore(
    name = "nexo_settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

enum class FontScalePreset(val label: String, val multiplier: Float) {
    SMALL("Nhỏ", 0.9f),
    MEDIUM("Trung bình", 1.0f),
    LARGE("Lớn", 1.15f),
}

enum class AppFontFamilyOption(val displayName: String) {
    PLUS_JAKARTA("Plus Jakarta Sans"),
    BE_VIETNAM("Be Vietnam Pro"),
    INTER("Inter"),
    ROBOTO("Roboto"),
    NUNITO("Nunito"),
    MERRIWEATHER("Merriweather (Serif)"),
    JETBRAINS_MONO("JetBrains Mono"),
    SYSTEM("System Default"),
    ;

    companion object {
        fun fromName(name: String?): AppFontFamilyOption =
            entries.firstOrNull { it.name == name } ?: PLUS_JAKARTA
    }
}

enum class ChatBackgroundPreset {
    DEFAULT,
    AURORA,
    MIDNIGHT_OCEAN,
    WARM_SUNSET,
    FOREST_MIST,
    CUSTOM_IMAGE,
    ;

    companion object {
        fun fromName(name: String?): ChatBackgroundPreset =
            entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

enum class AccentPreset(val label: String, val primaryHex: Long, val secondaryHex: Long) {
    VIOLET_BLUE("Tím - Xanh dương", 0xFF7C5CFF, 0xFF4EA8FF),
    EMERALD_TEAL("Ngọc lục bảo", 0xFF10B981, 0xFF06B6D4),
    CORAL_AMBER("San hô - Hổ phách", 0xFFF43F5E, 0xFFF59E0B),
    ELECTRIC_INDIGO("Chàm rực rỡ", 0xFF6366F1, 0xFFA855F7),
}

enum class AiStylePreset {
    ADAPTIVE,
    CONCISE,
    EXECUTIVE,
    DETAILED,
    ;

    companion object {
        fun fromName(name: String?): AiStylePreset =
            entries.firstOrNull { it.name == name } ?: ADAPTIVE
    }
}

@Serializable
data class FallbackRule(
    val providerId: String,
    val modelId: String,
)

data class AppSettings(
    val isDarkMode: Boolean = true,
    val fontPreset: FontScalePreset = FontScalePreset.MEDIUM,
    val appFontFamily: AppFontFamilyOption = AppFontFamilyOption.PLUS_JAKARTA,
    val appFontScale: Float = 1.0f,
    val chatFontFamily: AppFontFamilyOption = AppFontFamilyOption.PLUS_JAKARTA,
    val chatFontScale: Float = 1.0f,
    val chatBackgroundPreset: ChatBackgroundPreset = ChatBackgroundPreset.DEFAULT,
    val chatBackgroundImagePath: String = "",
    val chatBackgroundOpacity: Float = 0.42f,
    val accentPreset: AccentPreset = AccentPreset.VIOLET_BLUE,
    val activeWorkspaceId: String = "default",
    val activeProviderId: String = "kilo_free",
    val activeModelId: String = "kilo-auto/free",
    val autoFallbackEnabled: Boolean = true,
    val fallbackChain: List<FallbackRule> = defaultFallbackChain(),
    val appLanguage: String = SettingsRepository.resolveSystemDefaultLanguage().code, // "vi", "en", "id"
    val responseLanguage: String = SettingsRepository.resolveSystemDefaultLanguage().responseLangValue,
    val fastModeEnabled: Boolean = true,
    val aiStylePreset: AiStylePreset = AiStylePreset.ADAPTIVE,
    val customInstructions: String = "",
    val adaptiveLearningEnabled: Boolean = true,
    val hasCompletedOnboarding: Boolean = false,
    val dismissedUpdateVersion: String = "",
    val autoCompactThreshold: Float = 0.80f,
    val openCodeZenApiKey: String = "",
    val geminiApiKey: String = "",
    val customBaseUrl: String = "",
    val customApiKey: String = "",
    val customModelId: String = "",
) {
    companion object {
        fun defaultFallbackChain(): List<FallbackRule> = listOf(
            FallbackRule("kilo_free", "kilo-auto/free"),
            FallbackRule("pollinations", "openai-fast"),
        )
    }
}

class SettingsRepository(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val DARK_MODE = booleanPreferencesKey("dark_mode")
        val FONT_PRESET = stringPreferencesKey("font_preset")
        val APP_FONT_FAMILY = stringPreferencesKey("app_font_family")
        val APP_FONT_SCALE = floatPreferencesKey("app_font_scale")
        val CHAT_FONT_FAMILY = stringPreferencesKey("chat_font_family")
        val CHAT_FONT_SCALE = floatPreferencesKey("chat_font_scale")
        val CHAT_BG_PRESET = stringPreferencesKey("chat_bg_preset")
        val CHAT_BG_IMAGE_PATH = stringPreferencesKey("chat_bg_image_path")
        val CHAT_BG_OPACITY = floatPreferencesKey("chat_bg_opacity")
        val ACCENT_PRESET = stringPreferencesKey("accent_preset")
        val ACTIVE_WORKSPACE_ID = stringPreferencesKey("active_workspace_id")
        val ACTIVE_PROVIDER_ID = stringPreferencesKey("active_provider_id")
        val ACTIVE_MODEL_ID = stringPreferencesKey("active_model_id")
        val AUTO_FALLBACK = booleanPreferencesKey("auto_fallback")
        val FALLBACK_CHAIN = stringPreferencesKey("fallback_chain_json")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val RESPONSE_LANGUAGE = stringPreferencesKey("response_language")
        val FAST_MODE_ENABLED = booleanPreferencesKey("fast_mode_enabled")
        val AI_STYLE_PRESET = stringPreferencesKey("ai_style_preset")
        val CUSTOM_INSTRUCTIONS = stringPreferencesKey("custom_instructions")
        val ADAPTIVE_LEARNING = booleanPreferencesKey("adaptive_learning")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val DISMISSED_UPDATE_VERSION = stringPreferencesKey("dismissed_update_version")
        val COMPACT_THRESHOLD = floatPreferencesKey("compact_threshold")
        val OPENCODE_ZEN_KEY = stringPreferencesKey("opencode_zen_key")
        val GEMINI_KEY = stringPreferencesKey("gemini_key")
        val CUSTOM_BASE_URL = stringPreferencesKey("custom_base_url")
        val CUSTOM_API_KEY = stringPreferencesKey("custom_api_key")
        val CUSTOM_MODEL_ID = stringPreferencesKey("custom_model_id")
    }

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        val fontName = prefs[Keys.FONT_PRESET] ?: FontScalePreset.MEDIUM.name
        val fontPreset = FontScalePreset.entries.firstOrNull { it.name == fontName } ?: FontScalePreset.MEDIUM
        val accentName = prefs[Keys.ACCENT_PRESET] ?: AccentPreset.VIOLET_BLUE.name
        val chainJson = prefs[Keys.FALLBACK_CHAIN]
        val parsedChain = if (!chainJson.isNullOrBlank()) {
            runCatching { json.decodeFromString<List<FallbackRule>>(chainJson) }
                .getOrElse { AppSettings.defaultFallbackChain() }
        } else {
            AppSettings.defaultFallbackChain()
        }

        val systemDefaultLang = resolveSystemDefaultLanguage()
        val resolvedAppLang = prefs[Keys.APP_LANGUAGE] ?: systemDefaultLang.code
        val resolvedResponseLang = prefs[Keys.RESPONSE_LANGUAGE]
            ?: AppLanguageOption.fromCode(resolvedAppLang).responseLangValue

        AppSettings(
            isDarkMode = prefs[Keys.DARK_MODE] ?: true,
            fontPreset = fontPreset,
            appFontFamily = AppFontFamilyOption.fromName(prefs[Keys.APP_FONT_FAMILY]),
            appFontScale = (prefs[Keys.APP_FONT_SCALE] ?: fontPreset.multiplier).coerceIn(0.8f, 1.4f),
            chatFontFamily = AppFontFamilyOption.fromName(prefs[Keys.CHAT_FONT_FAMILY]),
            chatFontScale = (prefs[Keys.CHAT_FONT_SCALE] ?: 1.0f).coerceIn(0.8f, 1.5f),
            chatBackgroundPreset = ChatBackgroundPreset.fromName(prefs[Keys.CHAT_BG_PRESET]),
            chatBackgroundImagePath = prefs[Keys.CHAT_BG_IMAGE_PATH].orEmpty(),
            chatBackgroundOpacity = (prefs[Keys.CHAT_BG_OPACITY] ?: 0.42f).coerceIn(0.1f, 0.9f),
            accentPreset = AccentPreset.entries.firstOrNull { it.name == accentName } ?: AccentPreset.VIOLET_BLUE,
            activeWorkspaceId = prefs[Keys.ACTIVE_WORKSPACE_ID] ?: "default",
            activeProviderId = prefs[Keys.ACTIVE_PROVIDER_ID] ?: "kilo_free",
            activeModelId = prefs[Keys.ACTIVE_MODEL_ID] ?: "kilo-auto/free",
            autoFallbackEnabled = prefs[Keys.AUTO_FALLBACK] ?: true,
            fallbackChain = parsedChain,
            appLanguage = resolvedAppLang,
            responseLanguage = resolvedResponseLang,
            fastModeEnabled = prefs[Keys.FAST_MODE_ENABLED] ?: true,
            aiStylePreset = AiStylePreset.fromName(prefs[Keys.AI_STYLE_PRESET]),
            customInstructions = prefs[Keys.CUSTOM_INSTRUCTIONS].orEmpty(),
            adaptiveLearningEnabled = prefs[Keys.ADAPTIVE_LEARNING] ?: true,
            hasCompletedOnboarding = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            dismissedUpdateVersion = prefs[Keys.DISMISSED_UPDATE_VERSION].orEmpty(),
            autoCompactThreshold = prefs[Keys.COMPACT_THRESHOLD] ?: 0.80f,
            openCodeZenApiKey = prefs[Keys.OPENCODE_ZEN_KEY].orEmpty(),
            geminiApiKey = prefs[Keys.GEMINI_KEY].orEmpty(),
            customBaseUrl = prefs[Keys.CUSTOM_BASE_URL].orEmpty(),
            customApiKey = prefs[Keys.CUSTOM_API_KEY].orEmpty(),
            customModelId = prefs[Keys.CUSTOM_MODEL_ID].orEmpty(),
        )
    }

    companion object {
        fun resolveSystemDefaultLanguage(locale: Locale = Locale.getDefault()): AppLanguageOption {
            return when (locale.language.lowercase(Locale.ROOT)) {
                "vi" -> AppLanguageOption.VI
                "id", "in" -> AppLanguageOption.ID
                else -> AppLanguageOption.EN
            }
        }
    }

    suspend fun getSnapshot(): AppSettings = settingsFlow.first()

    suspend fun setDarkMode(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DARK_MODE] = enabled }
    }

    suspend fun setFontPreset(preset: FontScalePreset) {
        context.dataStore.edit {
            it[Keys.FONT_PRESET] = preset.name
            it[Keys.APP_FONT_SCALE] = preset.multiplier
        }
    }

    suspend fun setAppFontFamily(option: AppFontFamilyOption) {
        context.dataStore.edit { it[Keys.APP_FONT_FAMILY] = option.name }
    }

    suspend fun setAppFontScale(scale: Float) {
        val clamped = scale.coerceIn(0.8f, 1.4f)
        val matchedPreset = FontScalePreset.entries.minByOrNull { kotlin.math.abs(it.multiplier - clamped) }
            ?: FontScalePreset.MEDIUM
        context.dataStore.edit {
            it[Keys.APP_FONT_SCALE] = clamped
            it[Keys.FONT_PRESET] = matchedPreset.name
        }
    }

    suspend fun setChatFontFamily(option: AppFontFamilyOption) {
        context.dataStore.edit { it[Keys.CHAT_FONT_FAMILY] = option.name }
    }

    suspend fun setChatFontScale(scale: Float) {
        context.dataStore.edit { it[Keys.CHAT_FONT_SCALE] = scale.coerceIn(0.8f, 1.5f) }
    }

    suspend fun setChatBackgroundPreset(preset: ChatBackgroundPreset) {
        context.dataStore.edit { it[Keys.CHAT_BG_PRESET] = preset.name }
    }

    suspend fun setChatBackgroundOpacity(opacity: Float) {
        context.dataStore.edit { it[Keys.CHAT_BG_OPACITY] = opacity.coerceIn(0.1f, 0.9f) }
    }

    suspend fun saveCustomChatBackgroundUri(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "backgrounds").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val targetFile = File(dir, "chat_bg_${System.currentTimeMillis()}.jpg")
        val copied = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                targetFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            targetFile.exists() && targetFile.length() > 0L
        }.getOrDefault(false)

        if (copied) {
            context.dataStore.edit {
                it[Keys.CHAT_BG_IMAGE_PATH] = targetFile.absolutePath
                it[Keys.CHAT_BG_PRESET] = ChatBackgroundPreset.CUSTOM_IMAGE.name
            }
        }
        copied
    }

    suspend fun setAccentPreset(preset: AccentPreset) {
        context.dataStore.edit { it[Keys.ACCENT_PRESET] = preset.name }
    }

    suspend fun setActiveWorkspace(workspaceId: String) {
        context.dataStore.edit { it[Keys.ACTIVE_WORKSPACE_ID] = workspaceId }
    }

    suspend fun setActiveModel(providerId: String, modelId: String) {
        context.dataStore.edit {
            it[Keys.ACTIVE_PROVIDER_ID] = providerId
            it[Keys.ACTIVE_MODEL_ID] = modelId
        }
    }

    suspend fun setAutoFallbackEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_FALLBACK] = enabled }
    }

    suspend fun setFallbackChain(chain: List<FallbackRule>) {
        context.dataStore.edit { it[Keys.FALLBACK_CHAIN] = json.encodeToString(chain) }
    }

    suspend fun setAppLanguage(langCode: String, syncResponseLanguage: Boolean = true) {
        context.dataStore.edit {
            it[Keys.APP_LANGUAGE] = langCode
            if (syncResponseLanguage) {
                it[Keys.RESPONSE_LANGUAGE] = when (langCode) {
                    "en" -> "English"
                    "id" -> "Bahasa Indonesia"
                    else -> "Tiếng Việt"
                }
            }
        }
    }

    suspend fun setResponseLanguage(language: String) {
        context.dataStore.edit { it[Keys.RESPONSE_LANGUAGE] = language }
    }

    suspend fun setFastModeEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.FAST_MODE_ENABLED] = enabled }
    }

    suspend fun setAiStylePreset(preset: AiStylePreset) {
        context.dataStore.edit { it[Keys.AI_STYLE_PRESET] = preset.name }
    }

    suspend fun setCustomInstructions(instructions: String) {
        context.dataStore.edit { it[Keys.CUSTOM_INSTRUCTIONS] = instructions.trim().take(1200) }
    }

    suspend fun setAdaptiveLearningEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.ADAPTIVE_LEARNING] = enabled }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.dataStore.edit { it[Keys.ONBOARDING_COMPLETED] = completed }
    }

    suspend fun setDismissedUpdateVersion(versionName: String) {
        context.dataStore.edit { it[Keys.DISMISSED_UPDATE_VERSION] = versionName }
    }

    suspend fun setProviderCredentials(
        openCodeZenKey: String,
        geminiKey: String,
        customBaseUrl: String,
        customApiKey: String,
        customModelId: String,
    ) {
        context.dataStore.edit {
            it[Keys.OPENCODE_ZEN_KEY] = openCodeZenKey.trim()
            it[Keys.GEMINI_KEY] = geminiKey.trim()
            it[Keys.CUSTOM_BASE_URL] = customBaseUrl.trim()
            it[Keys.CUSTOM_API_KEY] = customApiKey.trim()
            it[Keys.CUSTOM_MODEL_ID] = customModelId.trim()
        }
    }

    suspend fun clearAllSettings() = withContext(Dispatchers.IO) {
        File(context.filesDir, "backgrounds").deleteRecursively()
        context.dataStore.edit { it.clear() }
    }
}
