package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ColorLens
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.FontDownload
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.data.AccentPreset
import com.example.data.AiStylePreset
import com.example.data.AppFontFamilyOption
import com.example.data.AppSettings
import com.example.data.ChatBackgroundPreset
import com.example.data.db.MemoryNoteEntity
import com.example.office.NativeOxideBridge
import com.example.ui.components.NexoLogoIcon
import com.example.ui.i18n.AppLanguageOption
import com.example.ui.i18n.AppStrings
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.LocalNexoColors
import com.example.ui.theme.NexoDanger
import com.example.ui.theme.resolveComposeFontFamily
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    workspaceCount: Int,
    documentCount: Int,
    memories: List<MemoryNoteEntity>,
    isCheckingUpdate: Boolean,
    onBack: () -> Unit,
    onToggleDarkMode: (Boolean) -> Unit,
    onSelectAppFontFamily: (AppFontFamilyOption) -> Unit,
    onSelectAppFontScale: (Float) -> Unit,
    onSelectChatFontFamily: (AppFontFamilyOption) -> Unit,
    onSelectChatFontScale: (Float) -> Unit,
    onSelectChatBackgroundPreset: (ChatBackgroundPreset) -> Unit,
    onSetChatBackgroundOpacity: (Float) -> Unit,
    onPickCustomChatBackground: (Uri) -> Unit,
    onSelectAccentPreset: (AccentPreset) -> Unit,
    onSelectAppLanguage: (String) -> Unit,
    onOpenModelPicker: () -> Unit,
    onToggleFastMode: (Boolean) -> Unit,
    onToggleAutoFallback: (Boolean) -> Unit,
    onSelectResponseLanguage: (String) -> Unit,
    onSaveMemoryNote: (scope: String, topic: String, content: String) -> Unit,
    onDeleteMemoryNote: (String) -> Unit,
    onOpenWorkspaceSheet: () -> Unit,
    onCheckUpdates: () -> Unit,
    onReplayOnboarding: () -> Unit,
    onSaveProviderCredentials: (
        openCodeZenKey: String,
        geminiKey: String,
        customBaseUrl: String,
        customApiKey: String,
        customModelId: String,
    ) -> Unit,
    onSelectAiStylePreset: (AiStylePreset) -> Unit,
    onSaveCustomInstructions: (String) -> Unit,
    onToggleAdaptiveLearning: (Boolean) -> Unit,
    activeSkillsPluginsCount: Int = 0,
    onOpenSkillsPlugins: () -> Unit = {},
    onWipeAllData: () -> Unit,
) {
    BackHandler { onBack() }

    val colors = LocalNexoColors.current
    val strings = LocalAppStrings.current
    var showAppFontFamilyDialog by remember { mutableStateOf(false) }
    var showAppFontSizeDialog by remember { mutableStateOf(false) }
    var showChatFontFamilyDialog by remember { mutableStateOf(false) }
    var showChatFontSizeDialog by remember { mutableStateOf(false) }
    var showChatWallpaperDialog by remember { mutableStateOf(false) }
    var showAccentDialog by remember { mutableStateOf(false) }
    var showAppLangDialog by remember { mutableStateOf(false) }
    var showResponseLangDialog by remember { mutableStateOf(false) }
    var showMemoryDialog by remember { mutableStateOf(false) }
    var showProviderKeysDialog by remember { mutableStateOf(false) }
    var showCliHelpDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showPersonalizationDialog by remember { mutableStateOf(false) }
    var showWipeConfirmDialog by remember { mutableStateOf(false) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            onPickCustomChatBackground(uri)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        // Header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("settings_back_button"),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = strings.backLabel,
                    tint = colors.textPrimary,
                )
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = strings.settingsTitle,
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold,
            )
        }

        Spacer(Modifier.height(14.dp))

        // App Header Card with Version & Author Nguyen Thanh An
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(colors.surface)
                .border(1.dp, colors.border, RoundedCornerShape(18.dp))
                .padding(16.dp),
        ) {
            NexoLogoIcon(size = 54.dp)
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "NexoAI",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                )
                Text(
                    text = "v${BuildConfig.VERSION_NAME} (${BuildConfig.BUILD_CHANNEL}) • ${strings.authorCredit}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary,
                )
                Text(
                    text = if (NativeOxideBridge.isLoaded) "Office Engine: Rust JNI + PDFBox" else "Office Engine: Kotlin OOXML + PDFBox",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.accentSecondary,
                )
            }
        }

        Spacer(Modifier.height(20.dp))
        SectionLabel(strings.sectionAppearance)
        SettingsGroupCard {
            SettingsToggleRow(
                icon = Icons.Outlined.DarkMode,
                title = strings.darkMode,
                checked = settings.isDarkMode,
                onCheckedChange = onToggleDarkMode,
                modifier = Modifier.testTag("settings_dark_mode_switch"),
            )
            GroupDivider()
            SettingsValueRow(
                icon = Icons.Outlined.Translate,
                title = strings.appLanguageTitle,
                value = AppLanguageOption.fromCode(settings.appLanguage).nativeLabel,
                onClick = { showAppLangDialog = true },
                modifier = Modifier.testTag("settings_app_language_row"),
            )
            GroupDivider()
            SettingsValueRow(
                icon = Icons.Outlined.FontDownload,
                title = strings.appFontFamilyTitle,
                value = settings.appFontFamily.displayName,
                onClick = { showAppFontFamilyDialog = true },
                modifier = Modifier.testTag("settings_app_font_family_row"),
            )
            GroupDivider()
            SettingsValueRow(
                icon = Icons.Outlined.FormatSize,
                title = strings.appFontSizeTitle,
                value = "${(settings.appFontScale * 100).roundToInt()}%",
                onClick = { showAppFontSizeDialog = true },
                modifier = Modifier.testTag("settings_app_font_size_row"),
            )
            GroupDivider()
            SettingsValueRow(
                icon = Icons.Outlined.TextFields,
                title = strings.chatFontFamilyTitle,
                value = settings.chatFontFamily.displayName,
                onClick = { showChatFontFamilyDialog = true },
                modifier = Modifier.testTag("settings_chat_font_family_row"),
            )
            GroupDivider()
            SettingsValueRow(
                icon = Icons.Outlined.FormatSize,
                title = strings.chatFontSizeTitle,
                value = "${(settings.chatFontScale * 100).roundToInt()}%",
                onClick = { showChatFontSizeDialog = true },
                modifier = Modifier.testTag("settings_chat_font_size_row"),
            )
            GroupDivider()
            SettingsValueRow(
                icon = Icons.Outlined.Wallpaper,
                title = strings.chatWallpaperTitle,
                value = wallpaperPresetLabel(settings.chatBackgroundPreset, strings),
                onClick = { showChatWallpaperDialog = true },
                modifier = Modifier.testTag("settings_chat_wallpaper_row"),
            )
            GroupDivider()
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp)
                    .clickable { showAccentDialog = true }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.ColorLens,
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(21.dp),
                )
                Spacer(Modifier.width(14.dp))
                Text(
                    text = strings.accentColor,
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(colors.accentBrush),
                )
                Spacer(Modifier.width(8.dp))
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = colors.textSecondary)
            }
        }

        Spacer(Modifier.height(20.dp))
        SectionLabel(strings.sectionAi)
        SettingsGroupCard {
            SettingsValueRow(
                icon = Icons.Outlined.Psychology,
                title = strings.defaultModel,
                value = settings.activeModelId.substringAfterLast("/"),
                onClick = onOpenModelPicker,
                modifier = Modifier.testTag("settings_default_model_row"),
            )
            GroupDivider()
            SettingsToggleRow(
                icon = Icons.Rounded.Bolt,
                title = strings.fastModeSettingTitle,
                checked = settings.fastModeEnabled,
                onCheckedChange = onToggleFastMode,
                modifier = Modifier.testTag("settings_fast_mode_switch"),
            )
            GroupDivider()
            SettingsToggleRow(
                icon = Icons.Rounded.AutoAwesome,
                title = strings.autoFallbackTitle,
                checked = settings.autoFallbackEnabled,
                onCheckedChange = onToggleAutoFallback,
            )
            GroupDivider()
            SettingsValueRow(
                icon = Icons.Outlined.BookmarkBorder,
                title = strings.longTermMemoryTitle,
                value = "${memories.size}",
                onClick = { showMemoryDialog = true },
                modifier = Modifier.testTag("settings_memory_row"),
            )
            GroupDivider()
            SettingsValueRow(
                icon = Icons.Rounded.Extension,
                title = strings.skillsPluginsTitle,
                value = strings.activeCountFormat(activeSkillsPluginsCount),
                onClick = onOpenSkillsPlugins,
                modifier = Modifier.testTag("settings_skills_plugins_row"),
            )
            GroupDivider()
            SettingsValueRow(
                icon = Icons.Outlined.Psychology,
                title = strings.personalizationTitle,
                value = settings.aiStylePreset.name,
                onClick = { showPersonalizationDialog = true },
                modifier = Modifier.testTag("settings_personalization_row"),
            )
            GroupDivider()
            SettingsValueRow(
                icon = Icons.Outlined.Key,
                title = strings.providerKeysTitle,
                value = strings.freeOptionalValue,
                onClick = { showProviderKeysDialog = true },
                modifier = Modifier.testTag("settings_provider_keys_row"),
            )
            GroupDivider()
            SettingsValueRow(
                icon = Icons.Outlined.Language,
                title = strings.responseLangTitle,
                value = settings.responseLanguage,
                onClick = { showResponseLangDialog = true },
            )
            GroupDivider()
            SettingsValueRow(
                icon = Icons.Outlined.Storage,
                title = strings.manageWorkspacesTitle,
                value = "$workspaceCount WS • $documentCount",
                onClick = onOpenWorkspaceSheet,
            )
        }

        Spacer(Modifier.height(20.dp))
        SectionLabel(strings.sectionUpdateAndMore)
        SettingsGroupCard {
            SettingsValueRow(
                icon = Icons.Outlined.SystemUpdate,
                title = strings.checkUpdateTitle,
                value = if (isCheckingUpdate) strings.checkingUpdate else "v${BuildConfig.VERSION_NAME}",
                onClick = { if (!isCheckingUpdate) onCheckUpdates() },
                modifier = Modifier.testTag("settings_check_update_row"),
            )
            GroupDivider()
            SettingsValueRow(
                icon = Icons.Outlined.School,
                title = strings.replayOnboardingTitle,
                value = "",
                onClick = onReplayOnboarding,
                modifier = Modifier.testTag("settings_replay_onboarding_row"),
            )
            GroupDivider()
            SettingsValueRow(
                icon = Icons.Outlined.HelpOutline,
                title = strings.cliHelpTitle,
                value = "",
                onClick = { showCliHelpDialog = true },
            )
            GroupDivider()
            SettingsValueRow(
                icon = Icons.Outlined.Info,
                title = strings.aboutTitle,
                value = "Nguyen Thanh An",
                onClick = { showAboutDialog = true },
                modifier = Modifier.testTag("settings_about_row"),
            )
        }

        Spacer(Modifier.height(18.dp))

        OutlinedButton(
            onClick = { showWipeConfirmDialog = true },
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = NexoDanger),
            border = androidx.compose.foundation.BorderStroke(1.dp, NexoDanger.copy(alpha = 0.65f)),
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 50.dp)
                .testTag("settings_wipe_data_button"),
        ) {
            Icon(Icons.Outlined.DeleteSweep, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(strings.wipeLocalData, style = MaterialTheme.typography.labelLarge)
        }
        Spacer(Modifier.height(28.dp))
    }

    if (showAppLangDialog) {
        AlertDialog(
            onDismissRequest = { showAppLangDialog = false },
            title = { Text(strings.appLanguageTitle) },
            text = {
                Column {
                    AppLanguageOption.entries.forEach { option ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectAppLanguage(option.code)
                                    showAppLangDialog = false
                                }
                                .padding(vertical = 8.dp),
                        ) {
                            RadioButton(
                                selected = settings.appLanguage.equals(option.code, ignoreCase = true),
                                onClick = {
                                    onSelectAppLanguage(option.code)
                                    showAppLangDialog = false
                                },
                            )
                            Text(option.nativeLabel, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAppLangDialog = false }) { Text(strings.closeLabel) } },
        )
    }

    if (showAppFontFamilyDialog) {
        FontFamilyPickerDialog(
            title = strings.appFontFamilyTitle,
            selected = settings.appFontFamily,
            sampleText = strings.fontSizePreviewSample,
            closeLabel = strings.closeLabel,
            onSelect = {
                onSelectAppFontFamily(it)
                showAppFontFamilyDialog = false
            },
            onDismiss = { showAppFontFamilyDialog = false },
        )
    }

    if (showChatFontFamilyDialog) {
        FontFamilyPickerDialog(
            title = strings.chatFontFamilyTitle,
            selected = settings.chatFontFamily,
            sampleText = strings.fontSizePreviewSample,
            closeLabel = strings.closeLabel,
            onSelect = {
                onSelectChatFontFamily(it)
                showChatFontFamilyDialog = false
            },
            onDismiss = { showChatFontFamilyDialog = false },
        )
    }

    if (showAppFontSizeDialog) {
        FontScaleDialog(
            title = strings.appFontSizeTitle,
            initialScale = settings.appFontScale,
            minScale = 0.85f,
            maxScale = 1.35f,
            fontOption = settings.appFontFamily,
            sampleText = strings.fontSizePreviewSample,
            saveLabel = strings.saveLabel,
            cancelLabel = strings.cancelLabel,
            onSave = {
                onSelectAppFontScale(it)
                showAppFontSizeDialog = false
            },
            onDismiss = { showAppFontSizeDialog = false },
        )
    }

    if (showChatFontSizeDialog) {
        FontScaleDialog(
            title = strings.chatFontSizeTitle,
            initialScale = settings.chatFontScale,
            minScale = 0.85f,
            maxScale = 1.45f,
            fontOption = settings.chatFontFamily,
            sampleText = strings.fontSizePreviewSample,
            saveLabel = strings.saveLabel,
            cancelLabel = strings.cancelLabel,
            onSave = {
                onSelectChatFontScale(it)
                showChatFontSizeDialog = false
            },
            onDismiss = { showChatFontSizeDialog = false },
        )
    }

    if (showChatWallpaperDialog) {
        var opacityDraft by remember(settings.chatBackgroundOpacity) {
            mutableFloatStateOf(settings.chatBackgroundOpacity)
        }
        AlertDialog(
            onDismissRequest = { showChatWallpaperDialog = false },
            title = { Text(strings.chatWallpaperTitle) },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        listOf(
                            ChatBackgroundPreset.DEFAULT,
                            ChatBackgroundPreset.AURORA,
                            ChatBackgroundPreset.MIDNIGHT_OCEAN,
                            ChatBackgroundPreset.WARM_SUNSET,
                            ChatBackgroundPreset.FOREST_MIST,
                        ).forEach { preset ->
                            val isSelected = settings.chatBackgroundPreset == preset
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .width(84.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .border(
                                        width = if (isSelected) 2.dp else 1.dp,
                                        color = if (isSelected) colors.accentSecondary else colors.border,
                                        shape = RoundedCornerShape(12.dp),
                                    )
                                    .clickable { onSelectChatBackgroundPreset(preset) }
                                    .padding(6.dp),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(42.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(presetSwatchBrush(preset, colors.bg)),
                                ) {
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = wallpaperPresetLabel(preset, strings),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("settings_pick_wallpaper_photo_button"),
                    ) {
                        Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(strings.wallpaperPickPhoto)
                    }

                    if (settings.chatBackgroundPreset != ChatBackgroundPreset.DEFAULT) {
                        Column {
                            Text(
                                text = "${strings.wallpaperOpacityLabel}: ${(opacityDraft * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.textSecondary,
                            )
                            Slider(
                                value = opacityDraft,
                                onValueChange = { opacityDraft = it },
                                onValueChangeFinished = { onSetChatBackgroundOpacity(opacityDraft) },
                                valueRange = 0.15f..0.85f,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showChatWallpaperDialog = false }) { Text(strings.closeLabel) }
            },
            dismissButton = {
                if (settings.chatBackgroundPreset != ChatBackgroundPreset.DEFAULT) {
                    TextButton(
                        onClick = { onSelectChatBackgroundPreset(ChatBackgroundPreset.DEFAULT) },
                    ) {
                        Text(strings.wallpaperReset)
                    }
                }
            },
        )
    }

    if (showAccentDialog) {
        AlertDialog(
            onDismissRequest = { showAccentDialog = false },
            title = { Text(strings.accentColor) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AccentPreset.entries.forEach { preset ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectAccentPreset(preset)
                                    showAccentDialog = false
                                }
                                .padding(vertical = 6.dp),
                        ) {
                            RadioButton(
                                selected = settings.accentPreset == preset,
                                onClick = {
                                    onSelectAccentPreset(preset)
                                    showAccentDialog = false
                                },
                            )
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(Color(preset.primaryHex)),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(preset.label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAccentDialog = false }) { Text(strings.closeLabel) } },
        )
    }

    if (showResponseLangDialog) {
        val options = listOf("Tiếng Việt", "English", "Bahasa Indonesia")
        AlertDialog(
            onDismissRequest = { showResponseLangDialog = false },
            title = { Text(strings.responseLangTitle) },
            text = {
                Column {
                    options.forEach { lang ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectResponseLanguage(lang)
                                    showResponseLangDialog = false
                                }
                                .padding(vertical = 8.dp),
                        ) {
                            RadioButton(
                                selected = settings.responseLanguage == lang,
                                onClick = {
                                    onSelectResponseLanguage(lang)
                                    showResponseLangDialog = false
                                },
                            )
                            Text(lang, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showResponseLangDialog = false }) { Text(strings.closeLabel) } },
        )
    }

    if (showMemoryDialog) {
        var newTopic by remember { mutableStateOf("") }
        var newContent by remember { mutableStateOf("") }
        var newScope by remember { mutableStateOf("workspace") }

        AlertDialog(
            onDismissRequest = { showMemoryDialog = false },
            title = { Text(strings.memoryManagerTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("workspace" to strings.memoryScopeWorkspace, "global" to strings.memoryScopeGlobal)
                            .forEach { (scopeKey, label) ->
                                val selected = newScope == scopeKey
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(
                                            if (selected) colors.accentPrimary.copy(alpha = 0.22f)
                                            else colors.surfaceElevated,
                                        )
                                        .border(1.dp, if (selected) colors.accentSecondary else colors.border, CircleShape)
                                        .clickable { newScope = scopeKey }
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Text(label, style = MaterialTheme.typography.labelMedium, color = colors.textPrimary)
                                }
                            }
                    }
                    OutlinedTextField(
                        value = newTopic,
                        onValueChange = { newTopic = it },
                        label = { Text(strings.memoryAddTopic) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = newContent,
                        onValueChange = { newContent = it },
                        label = { Text(strings.memoryAddContent) },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            if (newContent.isNotBlank()) {
                                onSaveMemoryNote(newScope, newTopic.ifBlank { "Note" }, newContent)
                                newTopic = ""
                                newContent = ""
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(strings.memoryAddButton)
                    }
                    HorizontalDivider(color = colors.border)
                    if (memories.isEmpty()) {
                        Text(
                            text = strings.memoryEmptyHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.heightIn(max = 200.dp),
                        ) {
                            items(memories, key = { it.id }) { note ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(colors.surfaceElevated)
                                        .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "[${note.scope.uppercase()}] ${note.topic}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.accentSecondary,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Text(
                                            text = note.content,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.textPrimary,
                                        )
                                    }
                                    IconButton(
                                        onClick = { onDeleteMemoryNote(note.id) },
                                        modifier = Modifier.size(34.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.DeleteOutline,
                                            contentDescription = strings.menuDelete,
                                            tint = colors.textSecondary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showMemoryDialog = false }) { Text(strings.closeLabel) } },
        )
    }

    if (showProviderKeysDialog) {
        var zenKey by remember { mutableStateOf(settings.openCodeZenApiKey) }
        var geminiKey by remember { mutableStateOf(settings.geminiApiKey) }
        var customUrl by remember { mutableStateOf(settings.customBaseUrl) }
        var customKey by remember { mutableStateOf(settings.customApiKey) }
        var customModel by remember { mutableStateOf(settings.customModelId) }

        AlertDialog(
            onDismissRequest = { showProviderKeysDialog = false },
            title = { Text(strings.providerKeysTitle) },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = "Kilo Free Gateway & Pollinations AI work out of the box without any key.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                    OutlinedTextField(
                        value = zenKey,
                        onValueChange = { zenKey = it },
                        label = { Text("OpenCode Zen API Key") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = geminiKey,
                        onValueChange = { geminiKey = it },
                        label = { Text("Google Gemini API Key") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = customUrl,
                        onValueChange = { customUrl = it },
                        label = { Text("Custom OpenAI Base URL") },
                        placeholder = { Text("https://api.openai.com/v1") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = customKey,
                        onValueChange = { customKey = it },
                        label = { Text("Custom API Key") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = customModel,
                        onValueChange = { customModel = it },
                        label = { Text("Custom Model ID") },
                        placeholder = { Text("gpt-4o-mini") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveProviderCredentials(zenKey, geminiKey, customUrl, customKey, customModel)
                        showProviderKeysDialog = false
                    },
                ) { Text(strings.saveLabel) }
            },
            dismissButton = {
                TextButton(onClick = { showProviderKeysDialog = false }) { Text(strings.cancelLabel) }
            },
        )
    }

    if (showCliHelpDialog) {
        AlertDialog(
            onDismissRequest = { showCliHelpDialog = false },
            title = { Text(strings.cliHelpTitle) },
            text = {
                Text(
                    text = "• `office ls` / `office info \"file\"`\n" +
                        "• `office markdown \"file.docx\"` / `office pdf read \"file.pdf\" --from 1 --to 10`\n" +
                        "• `office search \"file\" \"keyword\"`\n" +
                        "• `office xlsx set \"book.xlsx\" 0 B2 42`\n" +
                        "• `office docx create` / `office xlsx create` / `office pptx create` / `office pdf create`\n" +
                        "• `memory_tool`: save/search/list durable workspace or global memories.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = { TextButton(onClick = { showCliHelpDialog = false }) { Text(strings.understoodLabel) } },
        )
    }

    if (showAboutDialog) {
        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            title = { Text(strings.aboutDialogTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "NexoAI v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE} • ${BuildConfig.BUILD_CHANNEL})",
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.accentSecondary,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = strings.authorCredit,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = strings.aboutDescription,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showAboutDialog = false }) { Text(strings.closeLabel) } },
        )
    }

    if (showPersonalizationDialog) {
        var draftPreset by remember(settings.aiStylePreset) { mutableStateOf(settings.aiStylePreset) }
        var draftInstructions by remember(settings.customInstructions) { mutableStateOf(settings.customInstructions) }
        var draftAdaptive by remember(settings.adaptiveLearningEnabled) { mutableStateOf(settings.adaptiveLearningEnabled) }

        AlertDialog(
            onDismissRequest = { showPersonalizationDialog = false },
            title = { Text(strings.personalizationTitle) },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = strings.aiStylePresetLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.textSecondary,
                    )
                    AiStylePreset.entries.forEach { preset ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { draftPreset = preset }
                                .padding(vertical = 4.dp),
                        ) {
                            RadioButton(selected = draftPreset == preset, onClick = { draftPreset = preset })
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = when (preset) {
                                    AiStylePreset.ADAPTIVE -> "Adaptive (Tự học / ChatGPT-like)"
                                    AiStylePreset.CONCISE -> "Concise (Ngắn gọn, súc tích)"
                                    AiStylePreset.EXECUTIVE -> "Executive (Trang trọng, hành chính)"
                                    AiStylePreset.DETAILED -> "Detailed (Chi tiết, từng bước)"
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.textPrimary,
                            )
                        }
                    }

                    HorizontalDivider(color = colors.border)

                    OutlinedTextField(
                        value = draftInstructions,
                        onValueChange = { draftInstructions = it },
                        label = { Text(strings.customInstructionsLabel) },
                        placeholder = { Text("vd: Luôn dùng ngôi xưng mình/bạn, không dùng emoji...") },
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = strings.adaptiveLearningLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(checked = draftAdaptive, onCheckedChange = { draftAdaptive = it })
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSelectAiStylePreset(draftPreset)
                        onSaveCustomInstructions(draftInstructions)
                        onToggleAdaptiveLearning(draftAdaptive)
                        showPersonalizationDialog = false
                    },
                ) { Text(strings.saveLabel) }
            },
            dismissButton = {
                TextButton(onClick = { showPersonalizationDialog = false }) { Text(strings.cancelLabel) }
            },
        )
    }

    if (showWipeConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showWipeConfirmDialog = false },
            title = { Text(strings.wipeConfirmTitle) },
            text = { Text(strings.wipeConfirmBody) },
            confirmButton = {
                Button(
                    onClick = {
                        showWipeConfirmDialog = false
                        onWipeAllData()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NexoDanger),
                ) { Text(strings.wipeConfirmAction) }
            },
            dismissButton = {
                TextButton(onClick = { showWipeConfirmDialog = false }) { Text(strings.cancelLabel) }
            },
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    val colors = LocalNexoColors.current
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = colors.textSecondary,
        modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
    )
}

@Composable
private fun SettingsGroupCard(content: @Composable () -> Unit) {
    val colors = LocalNexoColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(18.dp)),
    ) {
        content()
    }
}

@Composable
private fun GroupDivider() {
    HorizontalDivider(color = LocalNexoColors.current.border.copy(alpha = 0.7f), thickness = 0.6.dp)
}

@Composable
private fun SettingsToggleRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalNexoColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 54.dp)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Icon(icon, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(21.dp))
        Spacer(Modifier.width(14.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SettingsValueRow(
    icon: ImageVector,
    title: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalNexoColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 54.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(21.dp))
        Spacer(Modifier.width(14.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        if (value.isNotBlank()) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary,
                modifier = Modifier.padding(end = 4.dp),
            )
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = colors.textSecondary)
    }
}

@Composable
private fun FontFamilyPickerDialog(
    title: String,
    selected: AppFontFamilyOption,
    sampleText: String,
    closeLabel: String,
    onSelect: (AppFontFamilyOption) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalNexoColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                AppFontFamilyOption.entries.forEach { option ->
                    val optionFamily = resolveComposeFontFamily(option)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable { onSelect(option) }
                            .padding(vertical = 6.dp),
                    ) {
                        RadioButton(
                            selected = selected == option,
                            onClick = { onSelect(option) },
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = option.displayName,
                                style = MaterialTheme.typography.bodyLarge.copy(fontFamily = optionFamily),
                                color = colors.textPrimary,
                            )
                            Text(
                                text = sampleText.take(44),
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = optionFamily),
                                color = colors.textSecondary,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(closeLabel) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FontScaleDialog(
    title: String,
    initialScale: Float,
    minScale: Float,
    maxScale: Float,
    fontOption: AppFontFamilyOption,
    sampleText: String,
    saveLabel: String,
    cancelLabel: String,
    onSave: (Float) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalNexoColors.current
    var draftScale by remember(initialScale) { mutableFloatStateOf(initialScale.coerceIn(minScale, maxScale)) }
    val previewFamily = resolveComposeFontFamily(fontOption)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("$title (${(draftScale * 100).roundToInt()}%)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(0.9f, 1.0f, 1.15f, 1.3f).filter { it in minScale..maxScale }.forEach { preset ->
                        val active = kotlin.math.abs(draftScale - preset) < 0.03f
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    if (active) colors.accentPrimary.copy(alpha = 0.22f)
                                    else colors.surfaceElevated,
                                )
                                .border(
                                    1.dp,
                                    if (active) colors.accentSecondary else colors.border,
                                    CircleShape,
                                )
                                .clickable { draftScale = preset }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = "${(preset * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.textPrimary,
                            )
                        }
                    }
                }
                Slider(
                    value = draftScale,
                    onValueChange = { draftScale = it },
                    valueRange = minScale..maxScale,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceElevated)
                        .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                        .padding(12.dp),
                ) {
                    Text(
                        text = sampleText,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontFamily = previewFamily,
                            fontSize = (15.5f * draftScale).sp,
                            lineHeight = (22.5f * draftScale).sp,
                        ),
                        color = colors.textPrimary,
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(draftScale) }) { Text(saveLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(cancelLabel) }
        },
    )
}

private fun wallpaperPresetLabel(preset: ChatBackgroundPreset, strings: AppStrings): String = when (preset) {
    ChatBackgroundPreset.DEFAULT -> strings.wallpaperDefault
    ChatBackgroundPreset.AURORA -> strings.wallpaperAurora
    ChatBackgroundPreset.MIDNIGHT_OCEAN -> strings.wallpaperOcean
    ChatBackgroundPreset.WARM_SUNSET -> strings.wallpaperSunset
    ChatBackgroundPreset.FOREST_MIST -> strings.wallpaperForest
    ChatBackgroundPreset.CUSTOM_IMAGE -> strings.wallpaperCustom
}

private fun presetSwatchBrush(preset: ChatBackgroundPreset, defaultBg: Color): Brush = when (preset) {
    ChatBackgroundPreset.DEFAULT -> Brush.linearGradient(listOf(defaultBg, defaultBg))
    ChatBackgroundPreset.AURORA -> Brush.linearGradient(listOf(Color(0xFF7C5CFF), Color(0xFF06B6D4)))
    ChatBackgroundPreset.MIDNIGHT_OCEAN -> Brush.linearGradient(listOf(Color(0xFF0EA5E9), Color(0xFF1E3A8A)))
    ChatBackgroundPreset.WARM_SUNSET -> Brush.linearGradient(listOf(Color(0xFFF43F5E), Color(0xFFF59E0B)))
    ChatBackgroundPreset.FOREST_MIST -> Brush.linearGradient(listOf(Color(0xFF10B981), Color(0xFF065F46)))
    ChatBackgroundPreset.CUSTOM_IMAGE -> Brush.linearGradient(listOf(Color(0xFF6366F1), Color(0xFFA855F7)))
}
