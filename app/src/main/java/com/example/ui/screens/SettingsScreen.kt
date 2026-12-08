package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WarningAmber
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.BuildConfig
import com.example.data.AccentPreset
import com.example.data.AiStylePreset
import com.example.data.AppFontFamilyOption
import com.example.data.AppSettings
import com.example.data.ChatBackgroundPreset
import com.example.data.db.MemoryNoteEntity
import com.example.office.NativeOxideBridge
import com.example.tools.RegisteredTool
import com.example.tools.ToolPermission
import com.example.tools.ToolRiskLevel
import com.example.ui.components.NexoLogoIcon
import com.example.ui.i18n.AppLanguageOption
import com.example.ui.i18n.AppStrings
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.LocalNexoColors
import com.example.ui.theme.NexoDanger
import com.example.ui.theme.NexoSuccess
import com.example.ui.theme.NexoWarning
import com.example.ui.theme.resolveComposeFontFamily
import kotlin.math.roundToInt

private enum class SettingsSection {
    HOME,
    APPEARANCE,
    MODELS,
    AGENT_TOOLS,
    SKILLS_PLUGINS,
    WORKSPACE_DATA,
    LANGUAGE,
    MEMORY,
    SECURITY,
    ABOUT,
}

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
    enabledToolsCount: Int = 0,
    totalToolsCount: Int = 0,
    onOpenToolEcosystem: () -> Unit = {},
    registeredTools: List<RegisteredTool> = emptyList(),
    workflowRunsCount: Int = 0,
    fileVersionsCount: Int = 0,
    toolLogsCount: Int = 0,
    onOpenAgentActivity: () -> Unit = {},
    onWipeAllData: () -> Unit,
) {
    val colors = LocalNexoColors.current
    val strings = LocalAppStrings.current
    var currentSection by rememberSaveable { mutableStateOf(SettingsSection.HOME) }

    var showAppFontFamilyDialog by remember { mutableStateOf(false) }
    var showAppFontSizeDialog by remember { mutableStateOf(false) }
    var showChatFontFamilyDialog by remember { mutableStateOf(false) }
    var showChatFontSizeDialog by remember { mutableStateOf(false) }
    var showWipeConfirmDialog by remember { mutableStateOf(false) }

    BackHandler {
        if (currentSection != SettingsSection.HOME) {
            currentSection = SettingsSection.HOME
        } else {
            onBack()
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            onPickCustomChatBackground(uri)
        }
    }

    val headerTitle = when (currentSection) {
        SettingsSection.HOME -> strings.settingsTitle
        SettingsSection.APPEARANCE -> strings.settingsGroupAppearance
        SettingsSection.MODELS -> strings.settingsGroupModels
        SettingsSection.AGENT_TOOLS -> strings.settingsGroupAgent
        SettingsSection.SKILLS_PLUGINS -> strings.settingsGroupSkills
        SettingsSection.WORKSPACE_DATA -> strings.settingsGroupWorkspace
        SettingsSection.LANGUAGE -> strings.settingsGroupLanguage
        SettingsSection.MEMORY -> strings.settingsGroupMemory
        SettingsSection.SECURITY -> strings.settingsGroupSecurity
        SettingsSection.ABOUT -> strings.settingsGroupAbout
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg),
    ) {
        // Top Header Bar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            IconButton(
                onClick = {
                    if (currentSection != SettingsSection.HOME) {
                        currentSection = SettingsSection.HOME
                    } else {
                        onBack()
                    }
                },
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .testTag("settings_back_button"),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = strings.backLabel,
                    tint = colors.textPrimary,
                )
            }
            Spacer(Modifier.width(4.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = headerTitle,
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (currentSection == SettingsSection.HOME) {
                    Text(
                        text = strings.settingsHeaderSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        AnimatedContent(
            targetState = currentSection,
            transitionSpec = {
                val enter = fadeIn(tween(200)) + slideInHorizontally(tween(200)) { width ->
                    if (targetState == SettingsSection.HOME) -width / 6 else width / 6
                }
                val exit = fadeOut(tween(150)) + slideOutHorizontally(tween(150)) { width ->
                    if (targetState == SettingsSection.HOME) width / 8 else -width / 8
                }
                enter togetherWith exit
            },
            label = "settings_section_transition",
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) { section ->
            Box(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 720.dp)
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    when (section) {
                        SettingsSection.HOME -> {
                            SettingsHomeContent(
                                settings = settings,
                                workspaceCount = workspaceCount,
                                documentCount = documentCount,
                                memoriesCount = memories.size,
                                activeSkillsPluginsCount = activeSkillsPluginsCount,
                                enabledToolsCount = enabledToolsCount,
                                totalToolsCount = totalToolsCount,
                                onNavigate = { currentSection = it },
                            )
                        }

                        SettingsSection.APPEARANCE -> {
                            AppearanceSettingsPage(
                                settings = settings,
                                strings = strings,
                                onToggleDarkMode = onToggleDarkMode,
                                onSelectAccentPreset = onSelectAccentPreset,
                                onOpenAppFontFamily = { showAppFontFamilyDialog = true },
                                onOpenAppFontSize = { showAppFontSizeDialog = true },
                                onOpenChatFontFamily = { showChatFontFamilyDialog = true },
                                onOpenChatFontSize = { showChatFontSizeDialog = true },
                                onSelectChatBackgroundPreset = onSelectChatBackgroundPreset,
                                onSetChatBackgroundOpacity = onSetChatBackgroundOpacity,
                                onPickWallpaperPhoto = {
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                    )
                                },
                                onSelectAiStylePreset = onSelectAiStylePreset,
                                onSaveCustomInstructions = onSaveCustomInstructions,
                                onToggleAdaptiveLearning = onToggleAdaptiveLearning,
                            )
                        }

                        SettingsSection.MODELS -> {
                            ModelsSettingsPage(
                                settings = settings,
                                strings = strings,
                                onOpenModelPicker = onOpenModelPicker,
                                onToggleFastMode = onToggleFastMode,
                                onToggleAutoFallback = onToggleAutoFallback,
                                onSaveProviderCredentials = onSaveProviderCredentials,
                            )
                        }

                        SettingsSection.AGENT_TOOLS -> {
                            AgentToolsSettingsPage(
                                enabledToolsCount = enabledToolsCount,
                                totalToolsCount = totalToolsCount,
                                workflowRunsCount = workflowRunsCount,
                                fileVersionsCount = fileVersionsCount,
                                toolLogsCount = toolLogsCount,
                                strings = strings,
                                onOpenToolEcosystem = onOpenToolEcosystem,
                                onOpenAgentActivity = onOpenAgentActivity,
                            )
                        }

                        SettingsSection.SKILLS_PLUGINS -> {
                            SkillsPluginsSettingsPage(
                                activeCount = activeSkillsPluginsCount,
                                strings = strings,
                                onOpenSkillsPlugins = onOpenSkillsPlugins,
                            )
                        }

                        SettingsSection.WORKSPACE_DATA -> {
                            WorkspaceDataSettingsPage(
                                workspaceCount = workspaceCount,
                                documentCount = documentCount,
                                fileVersionsCount = fileVersionsCount,
                                strings = strings,
                                onOpenWorkspaceSheet = onOpenWorkspaceSheet,
                                onRequestWipeAllData = { showWipeConfirmDialog = true },
                            )
                        }

                        SettingsSection.LANGUAGE -> {
                            LanguageSettingsPage(
                                settings = settings,
                                strings = strings,
                                onSelectAppLanguage = onSelectAppLanguage,
                                onSelectResponseLanguage = onSelectResponseLanguage,
                            )
                        }

                        SettingsSection.MEMORY -> {
                            MemorySettingsPage(
                                memories = memories,
                                strings = strings,
                                onSaveMemoryNote = onSaveMemoryNote,
                                onDeleteMemoryNote = onDeleteMemoryNote,
                            )
                        }

                        SettingsSection.SECURITY -> {
                            SecurityOverviewPage(
                                registeredTools = registeredTools,
                                fileVersionsCount = fileVersionsCount,
                                strings = strings,
                            )
                        }

                        SettingsSection.ABOUT -> {
                            AboutSettingsPage(
                                isCheckingUpdate = isCheckingUpdate,
                                strings = strings,
                                onCheckUpdates = onCheckUpdates,
                                onReplayOnboarding = onReplayOnboarding,
                            )
                        }
                    }

                    Spacer(Modifier.height(28.dp))
                }
            }
        }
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
private fun SettingsHomeContent(
    settings: AppSettings,
    workspaceCount: Int,
    documentCount: Int,
    memoriesCount: Int,
    activeSkillsPluginsCount: Int,
    enabledToolsCount: Int,
    totalToolsCount: Int,
    onNavigate: (SettingsSection) -> Unit,
) {
    val colors = LocalNexoColors.current
    val strings = LocalAppStrings.current

    // App Hero Identity Card
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.card)
            .border(1.dp, colors.border, RoundedCornerShape(20.dp))
            .padding(16.dp),
    ) {
        NexoLogoIcon(size = 52.dp)
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "NexoAI",
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "v${BuildConfig.VERSION_NAME} (${BuildConfig.BUILD_CHANNEL}) • ${strings.authorCredit}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (NativeOxideBridge.isLoaded) "Rust JNI + PDFBox" else "Kotlin OOXML + PDFBox",
                style = MaterialTheme.typography.labelMedium,
                color = colors.accentSecondary,
            )
        }
    }

    Spacer(Modifier.height(16.dp))

    // 9 Category Cards
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SettingsCategoryCard(
            icon = Icons.Outlined.ColorLens,
            title = strings.settingsGroupAppearance,
            subtitle = strings.settingsGroupAppearanceDesc,
            badge = if (settings.isDarkMode) "Dark" else "Light",
            onClick = { onNavigate(SettingsSection.APPEARANCE) },
            modifier = Modifier.testTag("settings_group_appearance"),
        )
        SettingsCategoryCard(
            icon = Icons.Outlined.Psychology,
            title = strings.settingsGroupModels,
            subtitle = strings.settingsGroupModelsDesc,
            badge = settings.activeModelId.substringAfterLast("/").take(18),
            onClick = { onNavigate(SettingsSection.MODELS) },
            modifier = Modifier.testTag("settings_group_models"),
        )
        SettingsCategoryCard(
            icon = Icons.Rounded.Build,
            title = strings.settingsGroupAgent,
            subtitle = strings.settingsGroupAgentDesc,
            badge = if (totalToolsCount > 0) "$enabledToolsCount/$totalToolsCount" else "$enabledToolsCount",
            onClick = { onNavigate(SettingsSection.AGENT_TOOLS) },
            modifier = Modifier.testTag("settings_group_agent"),
        )
        SettingsCategoryCard(
            icon = Icons.Rounded.Extension,
            title = strings.settingsGroupSkills,
            subtitle = strings.settingsGroupSkillsDesc,
            badge = strings.activeCountFormat(activeSkillsPluginsCount),
            onClick = { onNavigate(SettingsSection.SKILLS_PLUGINS) },
            modifier = Modifier.testTag("settings_group_skills"),
        )
        SettingsCategoryCard(
            icon = Icons.Outlined.Storage,
            title = strings.settingsGroupWorkspace,
            subtitle = strings.settingsGroupWorkspaceDesc,
            badge = "$workspaceCount WS • $documentCount",
            onClick = { onNavigate(SettingsSection.WORKSPACE_DATA) },
            modifier = Modifier.testTag("settings_group_workspace"),
        )
        SettingsCategoryCard(
            icon = Icons.Outlined.Translate,
            title = strings.settingsGroupLanguage,
            subtitle = strings.settingsGroupLanguageDesc,
            badge = AppLanguageOption.fromCode(settings.appLanguage).code.uppercase(),
            onClick = { onNavigate(SettingsSection.LANGUAGE) },
            modifier = Modifier.testTag("settings_group_language"),
        )
        SettingsCategoryCard(
            icon = Icons.Outlined.BookmarkBorder,
            title = strings.settingsGroupMemory,
            subtitle = strings.settingsGroupMemoryDesc,
            badge = "$memoriesCount",
            onClick = { onNavigate(SettingsSection.MEMORY) },
            modifier = Modifier.testTag("settings_group_memory"),
        )
        SettingsCategoryCard(
            icon = Icons.Outlined.Security,
            title = strings.settingsGroupSecurity,
            subtitle = strings.settingsGroupSecurityDesc,
            badge = "4/4",
            onClick = { onNavigate(SettingsSection.SECURITY) },
            modifier = Modifier.testTag("settings_group_security"),
        )
        SettingsCategoryCard(
            icon = Icons.Outlined.Info,
            title = strings.settingsGroupAbout,
            subtitle = strings.settingsGroupAboutDesc,
            badge = "v${BuildConfig.VERSION_NAME}",
            onClick = { onNavigate(SettingsSection.ABOUT) },
            modifier = Modifier.testTag("settings_group_about"),
        )
    }
}

@Composable
private fun SettingsCategoryCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    badge: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalNexoColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 66.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(colors.card)
            .border(1.dp, colors.border, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(colors.accentPrimary.copy(alpha = 0.14f)),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.accentSecondary,
                modifier = Modifier.size(21.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (badge.isNotBlank()) {
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.surfaceElevated)
                    .border(0.8.dp, colors.border, CircleShape)
                    .padding(horizontal = 9.dp, vertical = 4.dp),
            ) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(4.dp))
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = colors.textSecondary,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppearanceSettingsPage(
    settings: AppSettings,
    strings: AppStrings,
    onToggleDarkMode: (Boolean) -> Unit,
    onSelectAccentPreset: (AccentPreset) -> Unit,
    onOpenAppFontFamily: () -> Unit,
    onOpenAppFontSize: () -> Unit,
    onOpenChatFontFamily: () -> Unit,
    onOpenChatFontSize: () -> Unit,
    onSelectChatBackgroundPreset: (ChatBackgroundPreset) -> Unit,
    onSetChatBackgroundOpacity: (Float) -> Unit,
    onPickWallpaperPhoto: () -> Unit,
    onSelectAiStylePreset: (AiStylePreset) -> Unit,
    onSaveCustomInstructions: (String) -> Unit,
    onToggleAdaptiveLearning: (Boolean) -> Unit,
) {
    val colors = LocalNexoColors.current
    var opacityDraft by remember(settings.chatBackgroundOpacity) {
        mutableFloatStateOf(settings.chatBackgroundOpacity)
    }
    var draftPreset by remember(settings.aiStylePreset) { mutableStateOf(settings.aiStylePreset) }
    var draftInstructions by remember(settings.customInstructions) { mutableStateOf(settings.customInstructions) }
    var draftAdaptive by remember(settings.adaptiveLearningEnabled) { mutableStateOf(settings.adaptiveLearningEnabled) }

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
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.ColorLens, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Text(strings.accentColor, style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary)
            }
            Spacer(Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AccentPreset.entries.forEach { preset ->
                    val selected = settings.accentPreset == preset
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 40.dp)
                            .clip(CircleShape)
                            .background(if (selected) colors.accentPrimary.copy(alpha = 0.16f) else colors.surfaceElevated)
                            .border(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) colors.accentSecondary else colors.border,
                                shape = CircleShape,
                            )
                            .clickable { onSelectAccentPreset(preset) }
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(Color(preset.primaryHex)),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = preset.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.textPrimary,
                        )
                    }
                }
            }
        }
    }

    Spacer(Modifier.height(16.dp))
    SectionLabel("${strings.appFontFamilyTitle} & ${strings.chatFontFamilyTitle}")
    SettingsGroupCard {
        SettingsValueRow(
            icon = Icons.Outlined.FontDownload,
            title = strings.appFontFamilyTitle,
            value = settings.appFontFamily.displayName,
            onClick = onOpenAppFontFamily,
            modifier = Modifier.testTag("settings_app_font_family_row"),
        )
        GroupDivider()
        SettingsValueRow(
            icon = Icons.Outlined.FormatSize,
            title = strings.appFontSizeTitle,
            value = "${(settings.appFontScale * 100).roundToInt()}%",
            onClick = onOpenAppFontSize,
            modifier = Modifier.testTag("settings_app_font_size_row"),
        )
        GroupDivider()
        SettingsValueRow(
            icon = Icons.Outlined.TextFields,
            title = strings.chatFontFamilyTitle,
            value = settings.chatFontFamily.displayName,
            onClick = onOpenChatFontFamily,
            modifier = Modifier.testTag("settings_chat_font_family_row"),
        )
        GroupDivider()
        SettingsValueRow(
            icon = Icons.Outlined.FormatSize,
            title = strings.chatFontSizeTitle,
            value = "${(settings.chatFontScale * 100).roundToInt()}%",
            onClick = onOpenChatFontSize,
            modifier = Modifier.testTag("settings_chat_font_size_row"),
        )
    }

    Spacer(Modifier.height(16.dp))
    SectionLabel(strings.chatWallpaperTitle)
    SettingsGroupCard {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(14.dp),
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
                            .width(86.dp)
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
                            color = colors.textPrimary,
                            maxLines = 1,
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onPickWallpaperPhoto,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("settings_pick_wallpaper_photo_button"),
                ) {
                    Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(strings.wallpaperPickPhoto)
                }
                if (settings.chatBackgroundPreset != ChatBackgroundPreset.DEFAULT) {
                    TextButton(
                        onClick = { onSelectChatBackgroundPreset(ChatBackgroundPreset.DEFAULT) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text(strings.wallpaperReset)
                    }
                }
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
    }

    Spacer(Modifier.height(16.dp))
    SectionLabel(strings.personalizationTitle)
    SettingsGroupCard {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(14.dp),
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
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { draftPreset = preset }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                ) {
                    RadioButton(selected = draftPreset == preset, onClick = { draftPreset = preset })
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = when (preset) {
                            AiStylePreset.ADAPTIVE -> "Adaptive"
                            AiStylePreset.CONCISE -> "Concise"
                            AiStylePreset.EXECUTIVE -> "Executive"
                            AiStylePreset.DETAILED -> "Detailed"
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                    )
                }
            }

            OutlinedTextField(
                value = draftInstructions,
                onValueChange = { draftInstructions = it },
                label = { Text(strings.customInstructionsLabel) },
                maxLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
            ) {
                Text(
                    text = strings.adaptiveLearningLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                Switch(checked = draftAdaptive, onCheckedChange = { draftAdaptive = it })
            }

            Button(
                onClick = {
                    onSelectAiStylePreset(draftPreset)
                    onSaveCustomInstructions(draftInstructions)
                    onToggleAdaptiveLearning(draftAdaptive)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("settings_save_personalization_button"),
            ) {
                Text(strings.saveLabel)
            }
        }
    }
}

@Composable
private fun ModelsSettingsPage(
    settings: AppSettings,
    strings: AppStrings,
    onOpenModelPicker: () -> Unit,
    onToggleFastMode: (Boolean) -> Unit,
    onToggleAutoFallback: (Boolean) -> Unit,
    onSaveProviderCredentials: (
        openCodeZenKey: String,
        geminiKey: String,
        customBaseUrl: String,
        customApiKey: String,
        customModelId: String,
    ) -> Unit,
) {
    val colors = LocalNexoColors.current
    var zenKey by remember(settings.openCodeZenApiKey) { mutableStateOf(settings.openCodeZenApiKey) }
    var geminiKey by remember(settings.geminiApiKey) { mutableStateOf(settings.geminiApiKey) }
    var customUrl by remember(settings.customBaseUrl) { mutableStateOf(settings.customBaseUrl) }
    var customKey by remember(settings.customApiKey) { mutableStateOf(settings.customApiKey) }
    var customModel by remember(settings.customModelId) { mutableStateOf(settings.customModelId) }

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
    }

    Spacer(Modifier.height(16.dp))
    SectionLabel(strings.providerKeysTitle)
    SettingsGroupCard {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(14.dp),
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
            Button(
                onClick = { onSaveProviderCredentials(zenKey, geminiKey, customUrl, customKey, customModel) },
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("settings_save_provider_keys_button"),
            ) {
                Text(strings.saveLabel)
            }
        }
    }
}

@Composable
private fun AgentToolsSettingsPage(
    enabledToolsCount: Int,
    totalToolsCount: Int,
    workflowRunsCount: Int,
    fileVersionsCount: Int,
    toolLogsCount: Int,
    strings: AppStrings,
    onOpenToolEcosystem: () -> Unit,
    onOpenAgentActivity: () -> Unit,
) {
    val colors = LocalNexoColors.current

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        StatSummaryTile(
            label = strings.toolTabTools,
            value = "$enabledToolsCount/$totalToolsCount",
            modifier = Modifier.weight(1f),
        )
        StatSummaryTile(
            label = strings.toolTabWorkflows,
            value = "$workflowRunsCount",
            modifier = Modifier.weight(1f),
        )
        StatSummaryTile(
            label = strings.toolTabVersions,
            value = "$fileVersionsCount",
            modifier = Modifier.weight(1f),
        )
    }

    Spacer(Modifier.height(14.dp))
    SettingsGroupCard {
        SettingsValueRow(
            icon = Icons.Rounded.Build,
            title = strings.toolEcosystemTitle,
            value = if (totalToolsCount > 0) "$enabledToolsCount/$totalToolsCount" else "$enabledToolsCount",
            onClick = onOpenToolEcosystem,
            modifier = Modifier.testTag("settings_tool_ecosystem_row"),
        )
        GroupDivider()
        SettingsValueRow(
            icon = Icons.Rounded.AccountTree,
            title = strings.agentActivityTitle,
            value = "$toolLogsCount",
            onClick = onOpenAgentActivity,
            modifier = Modifier.testTag("settings_agent_activity_row"),
        )
    }

    Spacer(Modifier.height(16.dp))
    SectionLabel(strings.cliHelpTitle)
    SettingsGroupCard {
        Text(
            text = "• office ls / office info \"file\"\n" +
                "• office markdown \"file.docx\" / office pdf read \"file.pdf\" --from 1 --to 10\n" +
                "• office search \"file\" \"keyword\"\n" +
                "• office xlsx set \"book.xlsx\" 0 B2 42\n" +
                "• office docx create / xlsx create / pptx create / pdf create\n" +
                "• memory_tool: workspace & global durable notes",
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            color = colors.textSecondary,
            modifier = Modifier.padding(14.dp),
        )
    }
}

@Composable
private fun SkillsPluginsSettingsPage(
    activeCount: Int,
    strings: AppStrings,
    onOpenSkillsPlugins: () -> Unit,
) {
    SettingsGroupCard {
        SettingsValueRow(
            icon = Icons.Rounded.Extension,
            title = strings.skillsPluginsTitle,
            value = strings.activeCountFormat(activeCount),
            onClick = onOpenSkillsPlugins,
            modifier = Modifier.testTag("settings_skills_plugins_row"),
        )
    }
}

@Composable
private fun WorkspaceDataSettingsPage(
    workspaceCount: Int,
    documentCount: Int,
    fileVersionsCount: Int,
    strings: AppStrings,
    onOpenWorkspaceSheet: () -> Unit,
    onRequestWipeAllData: () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        StatSummaryTile(label = strings.workspaceLabel, value = "$workspaceCount", modifier = Modifier.weight(1f))
        StatSummaryTile(label = strings.tabDocuments, value = "$documentCount", modifier = Modifier.weight(1f))
        StatSummaryTile(label = strings.toolTabVersions, value = "$fileVersionsCount", modifier = Modifier.weight(1f))
    }

    Spacer(Modifier.height(14.dp))
    SettingsGroupCard {
        SettingsValueRow(
            icon = Icons.Outlined.Storage,
            title = strings.manageWorkspacesTitle,
            value = "$workspaceCount WS • $documentCount",
            onClick = onOpenWorkspaceSheet,
            modifier = Modifier.testTag("settings_manage_workspaces_button"),
        )
    }

    Spacer(Modifier.height(18.dp))
    OutlinedButton(
        onClick = onRequestWipeAllData,
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = NexoDanger),
        border = BorderStroke(1.dp, NexoDanger.copy(alpha = 0.65f)),
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 50.dp)
            .testTag("settings_wipe_data_button"),
    ) {
        Icon(Icons.Outlined.DeleteSweep, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(strings.wipeLocalData, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun LanguageSettingsPage(
    settings: AppSettings,
    strings: AppStrings,
    onSelectAppLanguage: (String) -> Unit,
    onSelectResponseLanguage: (String) -> Unit,
) {
    val colors = LocalNexoColors.current

    SectionLabel(strings.appLanguageTitle)
    SettingsGroupCard {
        AppLanguageOption.entries.forEachIndexed { idx, option ->
            val selected = settings.appLanguage.equals(option.code, ignoreCase = true)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp)
                    .clickable { onSelectAppLanguage(option.code) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                RadioButton(
                    selected = selected,
                    onClick = { onSelectAppLanguage(option.code) },
                )
                Spacer(Modifier.width(6.dp))
                Text(option.nativeLabel, style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary)
            }
            if (idx < AppLanguageOption.entries.lastIndex) GroupDivider()
        }
    }

    Spacer(Modifier.height(16.dp))
    SectionLabel(strings.responseLangTitle)
    SettingsGroupCard {
        val responseOptions = listOf("Tiếng Việt", "English", "Bahasa Indonesia")
        responseOptions.forEachIndexed { idx, lang ->
            val selected = settings.responseLanguage == lang
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp)
                    .clickable { onSelectResponseLanguage(lang) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                RadioButton(
                    selected = selected,
                    onClick = { onSelectResponseLanguage(lang) },
                )
                Spacer(Modifier.width(6.dp))
                Text(lang, style = MaterialTheme.typography.bodyLarge, color = colors.textPrimary)
            }
            if (idx < responseOptions.lastIndex) GroupDivider()
        }
    }
}

@Composable
private fun MemorySettingsPage(
    memories: List<MemoryNoteEntity>,
    strings: AppStrings,
    onSaveMemoryNote: (scope: String, topic: String, content: String) -> Unit,
    onDeleteMemoryNote: (String) -> Unit,
) {
    val colors = LocalNexoColors.current
    var newTopic by remember { mutableStateOf("") }
    var newContent by remember { mutableStateOf("") }
    var newScope by remember { mutableStateOf("workspace") }

    SectionLabel(strings.memoryManagerTitle)
    SettingsGroupCard {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(14.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("workspace" to strings.memoryScopeWorkspace, "global" to strings.memoryScopeGlobal)
                    .forEach { (scopeKey, label) ->
                        val selected = newScope == scopeKey
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .defaultMinSize(minHeight = 36.dp)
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
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
            ) {
                Text(strings.memoryAddButton)
            }
        }
    }

    Spacer(Modifier.height(16.dp))
    SectionLabel("${strings.longTermMemoryTitle} (${memories.size})")
    if (memories.isEmpty()) {
        SettingsGroupCard {
            Text(
                text = strings.memoryEmptyHint,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
                modifier = Modifier.padding(16.dp),
            )
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            memories.forEach { note ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.card)
                        .border(1.dp, colors.border, RoundedCornerShape(14.dp))
                        .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "[${note.scope.uppercase()}] ${note.topic}",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.accentSecondary,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = note.content,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textPrimary,
                        )
                    }
                    IconButton(
                        onClick = { onDeleteMemoryNote(note.id) },
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = strings.menuDelete,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SecurityOverviewPage(
    registeredTools: List<RegisteredTool>,
    fileVersionsCount: Int,
    strings: AppStrings,
) {
    val colors = LocalNexoColors.current
    val context = LocalContext.current

    val readCount = remember(registeredTools) {
        registeredTools.count { ToolPermission.READ in it.metadata.requiredPermissions }
    }
    val writeCount = remember(registeredTools) {
        registeredTools.count { ToolPermission.WRITE in it.metadata.requiredPermissions }
    }
    val deleteCount = remember(registeredTools) {
        registeredTools.count { ToolPermission.DELETE in it.metadata.requiredPermissions }
    }
    val execCount = remember(registeredTools) {
        registeredTools.count { ToolPermission.EXECUTE in it.metadata.requiredPermissions }
    }
    val externalCount = remember(registeredTools) {
        registeredTools.count { ToolPermission.EXTERNAL_ACCESS in it.metadata.requiredPermissions }
    }
    val highRiskCount = remember(registeredTools) {
        registeredTools.count {
            it.metadata.riskLevel == ToolRiskLevel.HIGH || it.metadata.riskLevel == ToolRiskLevel.CRITICAL
        }
    }

    val cameraGranted = remember(context) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    }
    val notificationsGranted = remember(context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    SectionLabel(strings.settingsGroupSecurity)
    SettingsGroupCard {
        SecurityAuditRow(
            icon = Icons.Outlined.Lock,
            title = strings.securitySandboxTitle,
            description = strings.securitySandboxDesc,
        )
        GroupDivider()
        SecurityAuditRow(
            icon = Icons.Outlined.VerifiedUser,
            title = strings.securitySafeEditTitle,
            description = "${strings.securitySafeEditDesc} ($fileVersionsCount)",
        )
        GroupDivider()
        SecurityAuditRow(
            icon = Icons.Rounded.Shield,
            title = strings.securityApprovalTitle,
            description = strings.securityApprovalDesc,
        )
        GroupDivider()
        SecurityAuditRow(
            icon = Icons.Outlined.Security,
            title = strings.securityRedactionTitle,
            description = strings.securityRedactionDesc,
        )
    }

    Spacer(Modifier.height(16.dp))
    SectionLabel("${strings.securityToolPermsTitle} (${registeredTools.size})")
    SettingsGroupCard {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(14.dp),
        ) {
            PermissionCountChip(label = "READ", count = readCount, accent = colors.accentSecondary)
            PermissionCountChip(label = "WRITE", count = writeCount, accent = colors.accentPrimary)
            PermissionCountChip(label = "DELETE", count = deleteCount, accent = NexoDanger)
            PermissionCountChip(label = "EXECUTE", count = execCount, accent = NexoWarning)
            PermissionCountChip(label = "EXTERNAL", count = externalCount, accent = colors.accentSecondary)
            PermissionCountChip(label = "HIGH RISK", count = highRiskCount, accent = NexoDanger)
        }
    }

    Spacer(Modifier.height(16.dp))
    SectionLabel(strings.securityAndroidPermsTitle)
    SettingsGroupCard {
        AndroidPermissionRow(
            title = strings.scanCameraAction,
            granted = cameraGranted,
            grantedLabel = strings.permGrantedLabel,
            deniedLabel = strings.permNotGrantedLabel,
        )
        GroupDivider()
        AndroidPermissionRow(
            title = "Notifications",
            granted = notificationsGranted,
            grantedLabel = strings.permGrantedLabel,
            deniedLabel = strings.permNotGrantedLabel,
        )
    }

    Spacer(Modifier.height(12.dp))
    OutlinedButton(
        onClick = {
            runCatching {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", context.packageName, null)
                }
                context.startActivity(intent)
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .testTag("security_open_app_settings_button"),
    ) {
        Text(strings.updateOpenSettings)
    }
}

@Composable
private fun AboutSettingsPage(
    isCheckingUpdate: Boolean,
    strings: AppStrings,
    onCheckUpdates: () -> Unit,
    onReplayOnboarding: () -> Unit,
) {
    val colors = LocalNexoColors.current

    SettingsGroupCard {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(16.dp),
        ) {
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
                text = if (NativeOxideBridge.isLoaded) "Office Engine: Rust JNI + PDFBox" else "Office Engine: Kotlin OOXML + PDFBox",
                style = MaterialTheme.typography.labelMedium,
                color = colors.textSecondary,
            )
            Text(
                text = strings.aboutDescription,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
        }
    }

    Spacer(Modifier.height(14.dp))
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
    }
}

@Composable
private fun SecurityAuditRow(
    icon: ImageVector,
    title: String,
    description: String,
) {
    val colors = LocalNexoColors.current
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = NexoSuccess, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textPrimary,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            imageVector = Icons.Rounded.CheckCircle,
            contentDescription = null,
            tint = NexoSuccess,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun PermissionCountChip(
    label: String,
    count: Int,
    accent: Color,
) {
    val colors = LocalNexoColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(CircleShape)
            .background(accent.copy(alpha = 0.12f))
            .border(0.8.dp, accent.copy(alpha = 0.35f), CircleShape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.textPrimary,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = "$count",
            style = MaterialTheme.typography.labelSmall,
            color = accent,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun AndroidPermissionRow(
    title: String,
    granted: Boolean,
    grantedLabel: String,
    deniedLabel: String,
) {
    val colors = LocalNexoColors.current
    val statusColor = if (granted) NexoSuccess else NexoWarning
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Icon(
            imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
            contentDescription = null,
            tint = statusColor,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = if (granted) grantedLabel else deniedLabel,
            style = MaterialTheme.typography.labelMedium,
            color = statusColor,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun StatSummaryTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    val colors = LocalNexoColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(colors.card)
            .border(1.dp, colors.border, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = colors.accentSecondary,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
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
            .background(colors.card)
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
