package com.example.ui.i18n

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf

enum class AppLanguageOption(val code: String, val nativeLabel: String, val responseLangValue: String) {
    VI("vi", "Tiếng Việt", "Tiếng Việt"),
    EN("en", "English", "English"),
    ID("id", "Bahasa Indonesia", "Bahasa Indonesia"),
    ;

    companion object {
        fun fromCode(code: String): AppLanguageOption = when {
            code.equals("in", ignoreCase = true) -> ID
            else -> entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: VI
        }
    }
}

@Immutable
data class ChatUiStrings(
    val tabChat: String,
    val tabDocuments: String,
    val newChat: String,
    val chatHistory: String,
    val workspaceLabel: String,
    val defaultWorkspaceName: String,
    val chatGreetingTitle: String,
    val chatGreetingSubtitle: String,
    val chatInputPlaceholder: String,
    val chipSummarize: String,
    val chipAnalyze: String,
    val chipDraftDoc: String,
    val chipPickDocs: String,
    val fastModeLabel: String,
    val deepModeLabel: String,
    val respondingLabel: String,
    val thinkingLive: String,
    val thinkingDone: String,
    val scrollToBottom: String,
    val cacheHitFormat: (Int) -> String,
    val switchModelRetry: String,
    val openFilePrefix: String,
    val runningStepsTitle: (Int) -> String,
    val expandEditorLabel: String,
    val collapseEditorLabel: String,
    val showMoreLabel: String,
    val showLessLabel: String,
    val expandedPromptTitle: String,
    val clearLabel: String,
    val charCountFormat: (Int) -> String,
    val queueTitleFormat: (Int) -> String,
    val queuedToast: String,
    val queueSendNext: String,
    val queueClearAll: String,
    val queueEditItem: String,
    val queueMoveUp: String,
    val queueSendButton: String,
    val stopGenerationLabel: String,
    val stoppedGenerationToast: String,
    val editPromptLabel: String,
    val editingBannerLabel: String,
    val regenerateLabel: String,
    val copyLabel: String,
    val copiedToast: String,
    val voiceInputLabel: String,
    val voiceUnavailableToast: String,
    val slashCommandsTitle: String,
    val sharedFilesImportedToast: (Int) -> String,
    val sharedTextReadyToast: String,
    val personalizationTitle: String,
    val aiStylePresetLabel: String,
    val customInstructionsLabel: String,
    val adaptiveLearningLabel: String,
    val copyPlainTextLabel: String,
    val copyMarkdownLabel: String,
    val exportDocxLabel: String,
    val exportPdfLabel: String,
    val exportedFileToast: (String) -> String,
    val taskPlanTitle: String,
    val contextCompactedLabel: String,
)

@Immutable
data class DocumentsUiStrings(
    val docsSearchPlaceholder: String,
    val docFilterAll: String,
    val docFilterOther: String,
    val selectedFilesCount: (Int) -> String,
    val openNewChat: String,
    val docsEmptyTitle: String,
    val docsEmptyHint: String,
    val menuPreview: String,
    val menuAskAi: String,
    val menuPinTemplate: String,
    val menuUnpinTemplate: String,
    val templateBadge: String,
    val menuOpenExternal: String,
    val menuShare: String,
    val menuRename: String,
    val menuDelete: String,
    val renameDialogTitle: String,
    val fileNameLabel: String,
    val smartAssistantTitle: String,
    val smartAssistantSelectedHint: (Int) -> String,
    val smartAssistantIdleHint: String,
    val scanPdfTitle: String,
    val scanPdfAction: String,
    val scanCameraAction: String,
    val scanGalleryAction: String,
    val scanFilterOriginal: String,
    val scanFilterEnhance: String,
    val scanFilterBw: String,
    val scanFileNameLabel: String,
    val scanCreatePdfAction: String,
    val scanOpenChatAfter: String,
    val scanEmptyHint: String,
    val scanRotateLabel: String,
    val scanPageLabel: (Int) -> String,
    val scanSuccessToast: (String) -> String,
    val previewTableView: String,
    val previewChartsView: String,
    val previewMarkdownView: String,
    val previewCodeView: String,
    val previewPageJumpFormat: (Int) -> String,
    val previewZoomReset: String,
    val previewUnsupportedBinaryHint: String,
    val docsListViewDesc: String,
    val docsGridViewDesc: String,
    val docTimeToday: String,
    val docTimeYesterday: String,
    val docTimeThisWeek: String,
    val docTimeThisMonth: String,
    val docTimeOlder: String,
    val docAiBadge: String,
    val docsSearchEmptyTitle: String,
    val docsSearchEmptyHint: String,
    val docsClearFilterLabel: String,
    val batchShareLabel: String,
    val batchDeleteLabel: String,
    val previewPrevLabel: String,
    val previewNextLabel: String,
    val previewSlideCounterFormat: (Int, Int) -> String,
    val previewPageCounterFormat: (Int, Int) -> String,
    val previewReadingModeTitle: String,
)

@Immutable
data class SettingsUiStrings(
    val settingsTitle: String,
    val backLabel: String,
    val saveLabel: String,
    val cancelLabel: String,
    val closeLabel: String,
    val understoodLabel: String,
    val sectionAppearance: String,
    val darkMode: String,
    val fontSize: String,
    val appFontFamilyTitle: String,
    val appFontSizeTitle: String,
    val chatFontFamilyTitle: String,
    val chatFontSizeTitle: String,
    val chatWallpaperTitle: String,
    val wallpaperDefault: String,
    val wallpaperAurora: String,
    val wallpaperOcean: String,
    val wallpaperSunset: String,
    val wallpaperForest: String,
    val wallpaperCustom: String,
    val wallpaperPickPhoto: String,
    val wallpaperOpacityLabel: String,
    val wallpaperReset: String,
    val fontSizePreviewSample: String,
    val accentColor: String,
    val appLanguageTitle: String,
    val sectionAi: String,
    val defaultModel: String,
    val fastModeSettingTitle: String,
    val autoFallbackTitle: String,
    val providerKeysTitle: String,
    val freeOptionalValue: String,
    val responseLangTitle: String,
    val longTermMemoryTitle: String,
    val manageWorkspacesTitle: String,
    val sectionUpdateAndMore: String,
    val checkUpdateTitle: String,
    val checkingUpdate: String,
    val replayOnboardingTitle: String,
    val cliHelpTitle: String,
    val aboutTitle: String,
    val aboutDialogTitle: String,
    val authorCredit: String,
    val aboutDescription: String,
    val wipeLocalData: String,
    val wipeConfirmTitle: String,
    val wipeConfirmBody: String,
    val wipeConfirmAction: String,
    val memoryManagerTitle: String,
    val memoryEmptyHint: String,
    val memoryAddTopic: String,
    val memoryAddContent: String,
    val memoryScopeGlobal: String,
    val memoryScopeWorkspace: String,
    val memoryAddButton: String,
    val updateAvailableTitle: (String) -> String,
    val updateDownloading: (Int) -> String,
    val updateInstallNow: String,
    val updateDownloadInstall: String,
    val updateLater: String,
    val updatePermissionNeeded: String,
    val updateOpenSettings: String,
    val updateUpToDate: String,
    val settingsHeaderSubtitle: String,
    val settingsGroupAppearance: String,
    val settingsGroupAppearanceDesc: String,
    val settingsGroupModels: String,
    val settingsGroupModelsDesc: String,
    val settingsGroupAgent: String,
    val settingsGroupAgentDesc: String,
    val settingsGroupSkills: String,
    val settingsGroupSkillsDesc: String,
    val settingsGroupWorkspace: String,
    val settingsGroupWorkspaceDesc: String,
    val settingsGroupLanguage: String,
    val settingsGroupLanguageDesc: String,
    val settingsGroupMemory: String,
    val settingsGroupMemoryDesc: String,
    val settingsGroupSecurity: String,
    val settingsGroupSecurityDesc: String,
    val settingsGroupAbout: String,
    val settingsGroupAboutDesc: String,
)

@Immutable
data class OnboardingUiStrings(
    val onboardingSkip: String,
    val onboardingNext: String,
    val onboardingStartTour: String,
    val onboardingDone: String,
    val slide1Title: String,
    val slide1Desc: String,
    val slide2Title: String,
    val slide2Desc: String,
    val slide3Title: String,
    val slide3Desc: String,
    val spot1Title: String,
    val spot1Desc: String,
    val spot2Title: String,
    val spot2Desc: String,
    val spot3Title: String,
    val spot3Desc: String,
    val spot4Title: String,
    val spot4Desc: String,
)

@Immutable
data class EcosystemUiStrings(
    val skillsPluginsTitle: String,
    val skillsTabLabel: String,
    val pluginsTabLabel: String,
    val addSkillLabel: String,
    val addPluginLabel: String,
    val importSkillFileLabel: String,
    val skillNameLabel: String,
    val skillDescLabel: String,
    val skillPromptLabel: String,
    val skillTriggerLabel: String,
    val pluginUrlLabel: String,
    val pluginMethodLabel: String,
    val pluginHeadersLabel: String,
    val pluginParamsLabel: String,
    val pluginTestButtonLabel: String,
    val pluginTestingLabel: String,
    val builtinBadge: String,
    val activeCountFormat: (Int) -> String,
    val toolEcosystemTitle: String,
    val toolTabTools: String,
    val toolTabVersions: String,
    val toolTabWorkflows: String,
    val toolEcosystemEmptyTools: String,
    val toolEcosystemEmptyVersions: String,
    val toolEcosystemEmptyWorkflows: String,
    val toolRollbackLabel: String,
    val toolRollbackSuccessToast: (String, Int) -> String,
    val toolCancelWorkflowLabel: String,
    val toolApprovalTitle: String,
    val toolApprovalAllow: String,
    val toolApprovalDecline: String,
    val toolRunsCountFormat: (Int) -> String,
    val agentActivityTitle: String,
    val agentActivityTabRuns: String,
    val agentActivityTabLogs: String,
    val agentActivityEmptyRuns: String,
    val agentActivityEmptyLogs: String,
    val agentActivityAll: String,
    val agentActivityRunning: String,
    val agentActivityCompleted: String,
    val agentActivityFailed: String,
    val toolSummaryCompletedFormat: (Int) -> String,
    val expandOutputLabel: String,
    val collapseOutputLabel: String,
    val securitySandboxTitle: String,
    val securitySandboxDesc: String,
    val securitySafeEditTitle: String,
    val securitySafeEditDesc: String,
    val securityApprovalTitle: String,
    val securityApprovalDesc: String,
    val securityRedactionTitle: String,
    val securityRedactionDesc: String,
    val securityToolPermsTitle: String,
    val securityAndroidPermsTitle: String,
    val permGrantedLabel: String,
    val permNotGrantedLabel: String,
)

@Immutable
data class AppStrings(
    val langCode: String,
    val chat: ChatUiStrings,
    val docs: DocumentsUiStrings,
    val settings: SettingsUiStrings,
    val onboarding: OnboardingUiStrings,
    val ecosystem: EcosystemUiStrings,
) {
    val tabChat: String get() = chat.tabChat
    val tabDocuments: String get() = chat.tabDocuments
    val newChat: String get() = chat.newChat
    val chatHistory: String get() = chat.chatHistory
    val workspaceLabel: String get() = chat.workspaceLabel
    val defaultWorkspaceName: String get() = chat.defaultWorkspaceName
    val chatGreetingTitle: String get() = chat.chatGreetingTitle
    val chatGreetingSubtitle: String get() = chat.chatGreetingSubtitle
    val chatInputPlaceholder: String get() = chat.chatInputPlaceholder
    val chipSummarize: String get() = chat.chipSummarize
    val chipAnalyze: String get() = chat.chipAnalyze
    val chipDraftDoc: String get() = chat.chipDraftDoc
    val chipPickDocs: String get() = chat.chipPickDocs
    val fastModeLabel: String get() = chat.fastModeLabel
    val deepModeLabel: String get() = chat.deepModeLabel
    val respondingLabel: String get() = chat.respondingLabel
    val thinkingLive: String get() = chat.thinkingLive
    val thinkingDone: String get() = chat.thinkingDone
    val scrollToBottom: String get() = chat.scrollToBottom
    val cacheHitFormat: (Int) -> String get() = chat.cacheHitFormat
    val switchModelRetry: String get() = chat.switchModelRetry
    val openFilePrefix: String get() = chat.openFilePrefix
    val runningStepsTitle: (Int) -> String get() = chat.runningStepsTitle
    val expandEditorLabel: String get() = chat.expandEditorLabel
    val collapseEditorLabel: String get() = chat.collapseEditorLabel
    val showMoreLabel: String get() = chat.showMoreLabel
    val showLessLabel: String get() = chat.showLessLabel
    val expandedPromptTitle: String get() = chat.expandedPromptTitle
    val clearLabel: String get() = chat.clearLabel
    val charCountFormat: (Int) -> String get() = chat.charCountFormat
    val queueTitleFormat: (Int) -> String get() = chat.queueTitleFormat
    val queuedToast: String get() = chat.queuedToast
    val queueSendNext: String get() = chat.queueSendNext
    val queueClearAll: String get() = chat.queueClearAll
    val queueEditItem: String get() = chat.queueEditItem
    val queueMoveUp: String get() = chat.queueMoveUp
    val queueSendButton: String get() = chat.queueSendButton
    val stopGenerationLabel: String get() = chat.stopGenerationLabel
    val stoppedGenerationToast: String get() = chat.stoppedGenerationToast

    val docsSearchPlaceholder: String get() = docs.docsSearchPlaceholder
    val docFilterAll: String get() = docs.docFilterAll
    val docFilterOther: String get() = docs.docFilterOther
    val selectedFilesCount: (Int) -> String get() = docs.selectedFilesCount
    val openNewChat: String get() = docs.openNewChat
    val docsEmptyTitle: String get() = docs.docsEmptyTitle
    val docsEmptyHint: String get() = docs.docsEmptyHint
    val menuPreview: String get() = docs.menuPreview
    val menuAskAi: String get() = docs.menuAskAi
    val menuPinTemplate: String get() = docs.menuPinTemplate
    val menuUnpinTemplate: String get() = docs.menuUnpinTemplate
    val templateBadge: String get() = docs.templateBadge
    val menuOpenExternal: String get() = docs.menuOpenExternal
    val menuShare: String get() = docs.menuShare
    val menuRename: String get() = docs.menuRename
    val menuDelete: String get() = docs.menuDelete
    val renameDialogTitle: String get() = docs.renameDialogTitle
    val fileNameLabel: String get() = docs.fileNameLabel
    val smartAssistantTitle: String get() = docs.smartAssistantTitle
    val smartAssistantSelectedHint: (Int) -> String get() = docs.smartAssistantSelectedHint
    val smartAssistantIdleHint: String get() = docs.smartAssistantIdleHint

    val settingsTitle: String get() = settings.settingsTitle
    val backLabel: String get() = settings.backLabel
    val saveLabel: String get() = settings.saveLabel
    val cancelLabel: String get() = settings.cancelLabel
    val closeLabel: String get() = settings.closeLabel
    val understoodLabel: String get() = settings.understoodLabel
    val sectionAppearance: String get() = settings.sectionAppearance
    val darkMode: String get() = settings.darkMode
    val fontSize: String get() = settings.fontSize
    val appFontFamilyTitle: String get() = settings.appFontFamilyTitle
    val appFontSizeTitle: String get() = settings.appFontSizeTitle
    val chatFontFamilyTitle: String get() = settings.chatFontFamilyTitle
    val chatFontSizeTitle: String get() = settings.chatFontSizeTitle
    val chatWallpaperTitle: String get() = settings.chatWallpaperTitle
    val wallpaperDefault: String get() = settings.wallpaperDefault
    val wallpaperAurora: String get() = settings.wallpaperAurora
    val wallpaperOcean: String get() = settings.wallpaperOcean
    val wallpaperSunset: String get() = settings.wallpaperSunset
    val wallpaperForest: String get() = settings.wallpaperForest
    val wallpaperCustom: String get() = settings.wallpaperCustom
    val wallpaperPickPhoto: String get() = settings.wallpaperPickPhoto
    val wallpaperOpacityLabel: String get() = settings.wallpaperOpacityLabel
    val wallpaperReset: String get() = settings.wallpaperReset
    val fontSizePreviewSample: String get() = settings.fontSizePreviewSample
    val accentColor: String get() = settings.accentColor
    val appLanguageTitle: String get() = settings.appLanguageTitle
    val sectionAi: String get() = settings.sectionAi
    val defaultModel: String get() = settings.defaultModel
    val fastModeSettingTitle: String get() = settings.fastModeSettingTitle
    val autoFallbackTitle: String get() = settings.autoFallbackTitle
    val providerKeysTitle: String get() = settings.providerKeysTitle
    val freeOptionalValue: String get() = settings.freeOptionalValue
    val responseLangTitle: String get() = settings.responseLangTitle
    val longTermMemoryTitle: String get() = settings.longTermMemoryTitle
    val manageWorkspacesTitle: String get() = settings.manageWorkspacesTitle
    val sectionUpdateAndMore: String get() = settings.sectionUpdateAndMore
    val checkUpdateTitle: String get() = settings.checkUpdateTitle
    val checkingUpdate: String get() = settings.checkingUpdate
    val replayOnboardingTitle: String get() = settings.replayOnboardingTitle
    val cliHelpTitle: String get() = settings.cliHelpTitle
    val aboutTitle: String get() = settings.aboutTitle
    val aboutDialogTitle: String get() = settings.aboutDialogTitle
    val authorCredit: String get() = settings.authorCredit
    val aboutDescription: String get() = settings.aboutDescription
    val wipeLocalData: String get() = settings.wipeLocalData
    val wipeConfirmTitle: String get() = settings.wipeConfirmTitle
    val wipeConfirmBody: String get() = settings.wipeConfirmBody
    val wipeConfirmAction: String get() = settings.wipeConfirmAction
    val memoryManagerTitle: String get() = settings.memoryManagerTitle
    val memoryEmptyHint: String get() = settings.memoryEmptyHint
    val memoryAddTopic: String get() = settings.memoryAddTopic
    val memoryAddContent: String get() = settings.memoryAddContent
    val memoryScopeGlobal: String get() = settings.memoryScopeGlobal
    val memoryScopeWorkspace: String get() = settings.memoryScopeWorkspace
    val memoryAddButton: String get() = settings.memoryAddButton
    val updateAvailableTitle: (String) -> String get() = settings.updateAvailableTitle
    val updateDownloading: (Int) -> String get() = settings.updateDownloading
    val updateInstallNow: String get() = settings.updateInstallNow
    val updateDownloadInstall: String get() = settings.updateDownloadInstall
    val updateLater: String get() = settings.updateLater
    val updatePermissionNeeded: String get() = settings.updatePermissionNeeded
    val updateOpenSettings: String get() = settings.updateOpenSettings
    val updateUpToDate: String get() = settings.updateUpToDate

    val onboardingSkip: String get() = onboarding.onboardingSkip
    val onboardingNext: String get() = onboarding.onboardingNext
    val onboardingStartTour: String get() = onboarding.onboardingStartTour
    val onboardingDone: String get() = onboarding.onboardingDone
    val slide1Title: String get() = onboarding.slide1Title
    val slide1Desc: String get() = onboarding.slide1Desc
    val slide2Title: String get() = onboarding.slide2Title
    val slide2Desc: String get() = onboarding.slide2Desc
    val slide3Title: String get() = onboarding.slide3Title
    val slide3Desc: String get() = onboarding.slide3Desc
    val spot1Title: String get() = onboarding.spot1Title
    val spot1Desc: String get() = onboarding.spot1Desc
    val spot2Title: String get() = onboarding.spot2Title
    val spot2Desc: String get() = onboarding.spot2Desc
    val spot3Title: String get() = onboarding.spot3Title
    val spot3Desc: String get() = onboarding.spot3Desc
    val spot4Title: String get() = onboarding.spot4Title
    val spot4Desc: String get() = onboarding.spot4Desc

    val editPromptLabel: String get() = chat.editPromptLabel
    val editingBannerLabel: String get() = chat.editingBannerLabel
    val regenerateLabel: String get() = chat.regenerateLabel
    val copyLabel: String get() = chat.copyLabel
    val copiedToast: String get() = chat.copiedToast
    val voiceInputLabel: String get() = chat.voiceInputLabel
    val voiceUnavailableToast: String get() = chat.voiceUnavailableToast
    val slashCommandsTitle: String get() = chat.slashCommandsTitle
    val sharedFilesImportedToast: (Int) -> String get() = chat.sharedFilesImportedToast
    val sharedTextReadyToast: String get() = chat.sharedTextReadyToast
    val personalizationTitle: String get() = chat.personalizationTitle
    val aiStylePresetLabel: String get() = chat.aiStylePresetLabel
    val customInstructionsLabel: String get() = chat.customInstructionsLabel
    val adaptiveLearningLabel: String get() = chat.adaptiveLearningLabel

    val scanPdfTitle: String get() = docs.scanPdfTitle
    val scanPdfAction: String get() = docs.scanPdfAction
    val scanCameraAction: String get() = docs.scanCameraAction
    val scanGalleryAction: String get() = docs.scanGalleryAction
    val scanFilterOriginal: String get() = docs.scanFilterOriginal
    val scanFilterEnhance: String get() = docs.scanFilterEnhance
    val scanFilterBw: String get() = docs.scanFilterBw
    val scanFileNameLabel: String get() = docs.scanFileNameLabel
    val scanCreatePdfAction: String get() = docs.scanCreatePdfAction
    val scanOpenChatAfter: String get() = docs.scanOpenChatAfter
    val scanEmptyHint: String get() = docs.scanEmptyHint
    val scanRotateLabel: String get() = docs.scanRotateLabel
    val scanPageLabel: (Int) -> String get() = docs.scanPageLabel
    val scanSuccessToast: (String) -> String get() = docs.scanSuccessToast

    val skillsPluginsTitle: String get() = ecosystem.skillsPluginsTitle
    val skillsTabLabel: String get() = ecosystem.skillsTabLabel
    val pluginsTabLabel: String get() = ecosystem.pluginsTabLabel
    val addSkillLabel: String get() = ecosystem.addSkillLabel
    val addPluginLabel: String get() = ecosystem.addPluginLabel
    val importSkillFileLabel: String get() = ecosystem.importSkillFileLabel
    val skillNameLabel: String get() = ecosystem.skillNameLabel
    val skillDescLabel: String get() = ecosystem.skillDescLabel
    val skillPromptLabel: String get() = ecosystem.skillPromptLabel
    val skillTriggerLabel: String get() = ecosystem.skillTriggerLabel
    val pluginUrlLabel: String get() = ecosystem.pluginUrlLabel
    val pluginMethodLabel: String get() = ecosystem.pluginMethodLabel
    val pluginHeadersLabel: String get() = ecosystem.pluginHeadersLabel
    val pluginParamsLabel: String get() = ecosystem.pluginParamsLabel
    val pluginTestButtonLabel: String get() = ecosystem.pluginTestButtonLabel
    val pluginTestingLabel: String get() = ecosystem.pluginTestingLabel
    val builtinBadge: String get() = ecosystem.builtinBadge
    val activeCountFormat: (Int) -> String get() = ecosystem.activeCountFormat

    val previewTableView: String get() = docs.previewTableView
    val previewChartsView: String get() = docs.previewChartsView
    val previewMarkdownView: String get() = docs.previewMarkdownView
    val previewCodeView: String get() = docs.previewCodeView
    val previewPageJumpFormat: (Int) -> String get() = docs.previewPageJumpFormat
    val previewZoomReset: String get() = docs.previewZoomReset
    val previewUnsupportedBinaryHint: String get() = docs.previewUnsupportedBinaryHint

    val copyPlainTextLabel: String get() = chat.copyPlainTextLabel
    val copyMarkdownLabel: String get() = chat.copyMarkdownLabel
    val exportDocxLabel: String get() = chat.exportDocxLabel
    val exportPdfLabel: String get() = chat.exportPdfLabel
    val exportedFileToast: (String) -> String get() = chat.exportedFileToast
    val taskPlanTitle: String get() = chat.taskPlanTitle
    val contextCompactedLabel: String get() = chat.contextCompactedLabel

    val toolEcosystemTitle: String get() = ecosystem.toolEcosystemTitle
    val toolTabTools: String get() = ecosystem.toolTabTools
    val toolTabVersions: String get() = ecosystem.toolTabVersions
    val toolTabWorkflows: String get() = ecosystem.toolTabWorkflows
    val toolEcosystemEmptyTools: String get() = ecosystem.toolEcosystemEmptyTools
    val toolEcosystemEmptyVersions: String get() = ecosystem.toolEcosystemEmptyVersions
    val toolEcosystemEmptyWorkflows: String get() = ecosystem.toolEcosystemEmptyWorkflows
    val toolRollbackLabel: String get() = ecosystem.toolRollbackLabel
    val toolRollbackSuccessToast: (String, Int) -> String get() = ecosystem.toolRollbackSuccessToast
    val toolCancelWorkflowLabel: String get() = ecosystem.toolCancelWorkflowLabel
    val toolApprovalTitle: String get() = ecosystem.toolApprovalTitle
    val toolApprovalAllow: String get() = ecosystem.toolApprovalAllow
    val toolApprovalDecline: String get() = ecosystem.toolApprovalDecline
    val toolRunsCountFormat: (Int) -> String get() = ecosystem.toolRunsCountFormat

    val docsListViewDesc: String get() = docs.docsListViewDesc
    val docsGridViewDesc: String get() = docs.docsGridViewDesc
    val docTimeToday: String get() = docs.docTimeToday
    val docTimeYesterday: String get() = docs.docTimeYesterday
    val docTimeThisWeek: String get() = docs.docTimeThisWeek
    val docTimeThisMonth: String get() = docs.docTimeThisMonth
    val docTimeOlder: String get() = docs.docTimeOlder
    val docAiBadge: String get() = docs.docAiBadge
    val docsSearchEmptyTitle: String get() = docs.docsSearchEmptyTitle
    val docsSearchEmptyHint: String get() = docs.docsSearchEmptyHint
    val docsClearFilterLabel: String get() = docs.docsClearFilterLabel
    val batchShareLabel: String get() = docs.batchShareLabel
    val batchDeleteLabel: String get() = docs.batchDeleteLabel

    val agentActivityTitle: String get() = ecosystem.agentActivityTitle
    val agentActivityTabRuns: String get() = ecosystem.agentActivityTabRuns
    val agentActivityTabLogs: String get() = ecosystem.agentActivityTabLogs
    val agentActivityEmptyRuns: String get() = ecosystem.agentActivityEmptyRuns
    val agentActivityEmptyLogs: String get() = ecosystem.agentActivityEmptyLogs
    val agentActivityAll: String get() = ecosystem.agentActivityAll
    val agentActivityRunning: String get() = ecosystem.agentActivityRunning
    val agentActivityCompleted: String get() = ecosystem.agentActivityCompleted
    val agentActivityFailed: String get() = ecosystem.agentActivityFailed
    val toolSummaryCompletedFormat: (Int) -> String get() = ecosystem.toolSummaryCompletedFormat
    val expandOutputLabel: String get() = ecosystem.expandOutputLabel
    val collapseOutputLabel: String get() = ecosystem.collapseOutputLabel

    val previewPrevLabel: String get() = docs.previewPrevLabel
    val previewNextLabel: String get() = docs.previewNextLabel
    val previewSlideCounterFormat: (Int, Int) -> String get() = docs.previewSlideCounterFormat
    val previewPageCounterFormat: (Int, Int) -> String get() = docs.previewPageCounterFormat
    val previewReadingModeTitle: String get() = docs.previewReadingModeTitle

    val settingsHeaderSubtitle: String get() = settings.settingsHeaderSubtitle
    val settingsGroupAppearance: String get() = settings.settingsGroupAppearance
    val settingsGroupAppearanceDesc: String get() = settings.settingsGroupAppearanceDesc
    val settingsGroupModels: String get() = settings.settingsGroupModels
    val settingsGroupModelsDesc: String get() = settings.settingsGroupModelsDesc
    val settingsGroupAgent: String get() = settings.settingsGroupAgent
    val settingsGroupAgentDesc: String get() = settings.settingsGroupAgentDesc
    val settingsGroupSkills: String get() = settings.settingsGroupSkills
    val settingsGroupSkillsDesc: String get() = settings.settingsGroupSkillsDesc
    val settingsGroupWorkspace: String get() = settings.settingsGroupWorkspace
    val settingsGroupWorkspaceDesc: String get() = settings.settingsGroupWorkspaceDesc
    val settingsGroupLanguage: String get() = settings.settingsGroupLanguage
    val settingsGroupLanguageDesc: String get() = settings.settingsGroupLanguageDesc
    val settingsGroupMemory: String get() = settings.settingsGroupMemory
    val settingsGroupMemoryDesc: String get() = settings.settingsGroupMemoryDesc
    val settingsGroupSecurity: String get() = settings.settingsGroupSecurity
    val settingsGroupSecurityDesc: String get() = settings.settingsGroupSecurityDesc
    val settingsGroupAbout: String get() = settings.settingsGroupAbout
    val settingsGroupAboutDesc: String get() = settings.settingsGroupAboutDesc

    val securitySandboxTitle: String get() = ecosystem.securitySandboxTitle
    val securitySandboxDesc: String get() = ecosystem.securitySandboxDesc
    val securitySafeEditTitle: String get() = ecosystem.securitySafeEditTitle
    val securitySafeEditDesc: String get() = ecosystem.securitySafeEditDesc
    val securityApprovalTitle: String get() = ecosystem.securityApprovalTitle
    val securityApprovalDesc: String get() = ecosystem.securityApprovalDesc
    val securityRedactionTitle: String get() = ecosystem.securityRedactionTitle
    val securityRedactionDesc: String get() = ecosystem.securityRedactionDesc
    val securityToolPermsTitle: String get() = ecosystem.securityToolPermsTitle
    val securityAndroidPermsTitle: String get() = ecosystem.securityAndroidPermsTitle
    val permGrantedLabel: String get() = ecosystem.permGrantedLabel
    val permNotGrantedLabel: String get() = ecosystem.permNotGrantedLabel
}

val LocalAppStrings = staticCompositionLocalOf { vietnameseStrings() }

fun appStringsFor(langCode: String): AppStrings = when (langCode.lowercase()) {
    "en" -> englishStrings()
    "id" -> indonesianStrings()
    else -> vietnameseStrings()
}

private fun vietnameseStrings() = AppStrings(
    langCode = "vi",
    chat = ChatUiStrings(
        tabChat = "Chat",
        tabDocuments = "Tài liệu",
        newChat = "Đoạn chat mới",
        chatHistory = "Lịch sử hội thoại",
        workspaceLabel = "Workspace",
        defaultWorkspaceName = "Công việc chung",
        chatGreetingTitle = "Chào bạn!",
        chatGreetingSubtitle = "Tôi là NexoAI, trợ lý AI đa năng cho công việc và xử lý tài liệu văn phòng của bạn.",
        chatInputPlaceholder = "Nhập tin nhắn hoặc gõ / để mở lệnh nhanh...",
        chipSummarize = "Tóm tắt tài liệu này",
        chipAnalyze = "Phân tích nội dung",
        chipDraftDoc = "Soạn thảo văn bản",
        chipPickDocs = "Chọn thêm tài liệu",
        fastModeLabel = "Nhanh",
        deepModeLabel = "Chuyên sâu",
        respondingLabel = "Đang xử lý...",
        thinkingLive = "Đang suy nghĩ...",
        thinkingDone = "Quá trình suy nghĩ",
        scrollToBottom = "Xuống cuối",
        cacheHitFormat = { tokens -> "Cache hit • $tokens token" },
        switchModelRetry = "Đổi model & thử lại",
        openFilePrefix = "Mở",
        runningStepsTitle = { count -> "Tiến trình công cụ ($count bước)" },
        expandEditorLabel = "Mở rộng khung nhập",
        collapseEditorLabel = "Thu gọn",
        showMoreLabel = "Xem thêm",
        showLessLabel = "Thu gọn",
        expandedPromptTitle = "Soạn thảo Prompt",
        clearLabel = "Xóa trắng",
        charCountFormat = { chars -> "$chars ký tự" },
        queueTitleFormat = { count -> "Hàng chờ gửi ($count)" },
        queuedToast = "Đã thêm vào hàng chờ gửi",
        queueSendNext = "Gửi ngay",
        queueClearAll = "Xóa tất cả",
        queueEditItem = "Sửa lại",
        queueMoveUp = "Đưa lên đầu",
        queueSendButton = "Xếp hàng chờ",
        stopGenerationLabel = "Dừng tạo",
        stoppedGenerationToast = "Đã dừng phản hồi AI",
        editPromptLabel = "Sửa & gửi lại",
        editingBannerLabel = "Đang chỉnh sửa tin nhắn đã gửi",
        regenerateLabel = "Tạo lại",
        copyLabel = "Sao chép",
        copiedToast = "Đã sao chép nội dung",
        voiceInputLabel = "Nhập bằng giọng nói",
        voiceUnavailableToast = "Thiết bị chưa hỗ trợ nhận diện giọng nói",
        slashCommandsTitle = "Lệnh nhanh (/)",
        sharedFilesImportedToast = { count -> "Đã nhập $count tệp vào Workspace" },
        sharedTextReadyToast = "Đã chèn nội dung chia sẻ vào khung nhập",
        personalizationTitle = "Cá nhân hóa & Tự học AI",
        aiStylePresetLabel = "Phong cách phản hồi chuẩn",
        customInstructionsLabel = "Chỉ dẫn tùy chỉnh thêm cho AI",
        adaptiveLearningLabel = "Tự học thói quen & cách nói chuyện (ChatGPT-like)",
        copyPlainTextLabel = "Chép văn bản",
        copyMarkdownLabel = "Chép Markdown",
        exportDocxLabel = "Xuất Word",
        exportPdfLabel = "Xuất PDF",
        exportedFileToast = { name -> "Đã xuất & lưu vào Workspace: $name" },
        taskPlanTitle = "Kế hoạch thực thi AI",
        contextCompactedLabel = "Đã nén ngữ cảnh cũ để tiết kiệm token",
    ),
    docs = DocumentsUiStrings(
        docsSearchPlaceholder = "Tìm kiếm tài liệu...",
        docFilterAll = "Tất cả",
        docFilterOther = "Khác",
        selectedFilesCount = { count -> "Đã chọn $count tệp" },
        openNewChat = "Mở chat mới",
        docsEmptyTitle = "Chưa có tài liệu nào trong workspace này",
        docsEmptyHint = "Nhấn nút + bên dưới để chọn 1 hoặc nhiều tài liệu (PDF, Word, Excel, PowerPoint...) và bắt đầu trò chuyện với AI ngay.",
        menuPreview = "Xem trước",
        menuAskAi = "Hỏi AI (đoạn chat mới)",
        menuPinTemplate = "Ghim làm mẫu chuẩn",
        menuUnpinTemplate = "Bỏ ghim mẫu chuẩn",
        templateBadge = "MẪU",
        menuOpenExternal = "Mở bằng ứng dụng ngoài",
        menuShare = "Chia sẻ",
        menuRename = "Đổi tên",
        menuDelete = "Xóa",
        renameDialogTitle = "Đổi tên tài liệu",
        fileNameLabel = "Tên tệp",
        smartAssistantTitle = "Trợ lý thông minh",
        smartAssistantSelectedHint = { count -> "Nhấn để mở chat mới phân tích $count tệp đã chọn" },
        smartAssistantIdleHint = "Chọn 1 hoặc nhiều tệp để nhập & mở chat AI ngay",
        scanPdfTitle = "Scan ảnh sang PDF",
        scanPdfAction = "Scan PDF",
        scanCameraAction = "Chụp ảnh",
        scanGalleryAction = "Chọn ảnh",
        scanFilterOriginal = "Ảnh gốc",
        scanFilterEnhance = "Tài liệu rõ",
        scanFilterBw = "Đen trắng",
        scanFileNameLabel = "Tên file PDF đầu ra",
        scanCreatePdfAction = "Tạo PDF",
        scanOpenChatAfter = "Mở chat AI phân tích ngay",
        scanEmptyHint = "Chụp trang tài liệu bằng camera hoặc chọn nhiều ảnh từ thư viện để ghép thành file PDF A4 gọn đẹp.",
        scanRotateLabel = "Xoay 90°",
        scanPageLabel = { idx -> "Trang $idx" },
        scanSuccessToast = { name -> "Đã tạo PDF scan: $name" },
        previewTableView = "Bảng tính",
        previewChartsView = "Biểu đồ",
        previewMarkdownView = "Văn bản",
        previewCodeView = "Mã nguồn",
        previewPageJumpFormat = { page -> "Trang $page" },
        previewZoomReset = "100%",
        previewUnsupportedBinaryHint = "Định dạng nhị phân hoặc chưa hỗ trợ xem trực tiếp nội dung bên trong. Bạn có thể mở bằng ứng dụng ngoài hoặc chia sẻ tệp này.",
        docsListViewDesc = "Dạng danh sách",
        docsGridViewDesc = "Dạng lưới",
        docTimeToday = "Hôm nay",
        docTimeYesterday = "Hôm qua",
        docTimeThisWeek = "Tuần này",
        docTimeThisMonth = "Tháng này",
        docTimeOlder = "Cũ hơn",
        docAiBadge = "AI",
        docsSearchEmptyTitle = "Không tìm thấy tài liệu phù hợp",
        docsSearchEmptyHint = "Thử từ khóa khác hoặc xóa bộ lọc định dạng hiện tại.",
        docsClearFilterLabel = "Xóa bộ lọc",
        batchShareLabel = "Chia sẻ",
        batchDeleteLabel = "Xóa",
        previewPrevLabel = "Trước",
        previewNextLabel = "Tiếp",
        previewSlideCounterFormat = { cur, total -> "Slide $cur / $total" },
        previewPageCounterFormat = { cur, total -> "Trang $cur / $total" },
        previewReadingModeTitle = "Chế độ đọc",
    ),
    settings = SettingsUiStrings(
        settingsTitle = "Cài đặt",
        backLabel = "Quay lại",
        saveLabel = "Lưu",
        cancelLabel = "Hủy",
        closeLabel = "Đóng",
        understoodLabel = "Đã hiểu",
        sectionAppearance = "Giao diện & Ngôn ngữ",
        darkMode = "Chế độ tối",
        fontSize = "Kích thước chữ",
        appFontFamilyTitle = "Font chữ ứng dụng",
        appFontSizeTitle = "Cỡ chữ ứng dụng",
        chatFontFamilyTitle = "Font chữ đoạn chat",
        chatFontSizeTitle = "Cỡ chữ đoạn chat",
        chatWallpaperTitle = "Hình nền đoạn chat",
        wallpaperDefault = "Mặc định",
        wallpaperAurora = "Cực quang",
        wallpaperOcean = "Đại dương đêm",
        wallpaperSunset = "Hoàng hôn ấm",
        wallpaperForest = "Rừng sương",
        wallpaperCustom = "Ảnh tùy chọn",
        wallpaperPickPhoto = "Chọn ảnh từ thư viện",
        wallpaperOpacityLabel = "Độ rõ hình nền",
        wallpaperReset = "Về mặc định",
        fontSizePreviewSample = "NexoAI giúp tóm tắt và xử lý tài liệu văn phòng nhanh chóng.",
        accentColor = "Màu chủ đạo",
        appLanguageTitle = "Ngôn ngữ ứng dụng",
        sectionAi = "Trí tuệ nhân tạo & Bộ nhớ",
        defaultModel = "Mô hình mặc định",
        fastModeSettingTitle = "Chế độ phản hồi nhanh (Fast Mode)",
        autoFallbackTitle = "Tự động Fallback khi hết quota",
        providerKeysTitle = "API Key & Endpoint tuỳ chỉnh",
        freeOptionalValue = "Miễn phí / Tuỳ chọn",
        responseLangTitle = "Ngôn ngữ AI trả lời",
        longTermMemoryTitle = "Trí nhớ dài hạn AI",
        manageWorkspacesTitle = "Quản lý Workspace & Dữ liệu",
        sectionUpdateAndMore = "Cập nhật & Thông tin",
        checkUpdateTitle = "Kiểm tra cập nhật (GitHub Stable)",
        checkingUpdate = "Đang kiểm tra...",
        replayOnboardingTitle = "Xem lại hướng dẫn sử dụng",
        cliHelpTitle = "Hướng dẫn Office CLI",
        aboutTitle = "Giới thiệu",
        aboutDialogTitle = "Về NexoAI",
        authorCredit = "Tác giả: Nguyen Thanh An",
        aboutDescription = "Trợ lý AI xử lý tài liệu văn phòng lưu trữ cục bộ theo Workspace, tích hợp trí nhớ dài hạn, chỉ mục RAG offline, Prompt Cache và Office CLI (Rust office_oxide JNI + PDFBox-Android).",
        wipeLocalData = "Đặt lại dữ liệu cục bộ",
        wipeConfirmTitle = "Đặt lại dữ liệu cục bộ?",
        wipeConfirmBody = "Thao tác này sẽ xóa toàn bộ Workspace, tài liệu đã nhập, trí nhớ dài hạn, lịch sử chat và cài đặt hiện tại trên thiết bị.",
        wipeConfirmAction = "Xóa toàn bộ",
        memoryManagerTitle = "Trí nhớ dài hạn AI",
        memoryEmptyHint = "Chưa có ghi chú nào. Bạn có thể tự thêm hoặc bảo AI \"Hãy nhớ...\" trong lúc chat.",
        memoryAddTopic = "Chủ đề (vd: Định dạng báo cáo)",
        memoryAddContent = "Nội dung ghi nhớ",
        memoryScopeGlobal = "Toàn cục",
        memoryScopeWorkspace = "Workspace này",
        memoryAddButton = "Lưu ghi nhớ",
        updateAvailableTitle = { ver -> "Có bản cập nhật Stable v$ver" },
        updateDownloading = { pct -> "Đang tải APK... $pct%" },
        updateInstallNow = "Cài đặt ngay",
        updateDownloadInstall = "Tải & Cài đặt",
        updateLater = "Để sau",
        updatePermissionNeeded = "Cần cấp quyền cài đặt ứng dụng không rõ nguồn cho NexoAI để cập nhật trực tiếp.",
        updateOpenSettings = "Mở Cài đặt quyền",
        updateUpToDate = "Bạn đang dùng phiên bản Stable mới nhất",
        settingsHeaderSubtitle = "Tùy chỉnh giao diện, mô hình AI, công cụ cục bộ & bảo mật",
        settingsGroupAppearance = "Giao diện & cá nhân hóa",
        settingsGroupAppearanceDesc = "Chủ đề, màu nhấn, font chữ, hình nền & phong cách AI",
        settingsGroupModels = "AI Model & nhà cung cấp",
        settingsGroupModelsDesc = "Mô hình mặc định, chế độ nhanh, Fallback & API Keys",
        settingsGroupAgent = "Agent & công cụ",
        settingsGroupAgentDesc = "Quản lý Tool Registry, phiên bản tệp & nhật ký chạy",
        settingsGroupSkills = "Kỹ năng & Plugin",
        settingsGroupSkillsDesc = "Bộ kỹ năng Markdown (.md) và HTTP/API Plugins",
        settingsGroupWorkspace = "Workspace & dữ liệu",
        settingsGroupWorkspaceDesc = "Quản lý dự án độc lập & dọn dữ liệu cục bộ",
        settingsGroupLanguage = "Ngôn ngữ",
        settingsGroupLanguageDesc = "Ngôn ngữ giao diện và ngôn ngữ phản hồi AI",
        settingsGroupMemory = "Bộ nhớ dài hạn",
        settingsGroupMemoryDesc = "Ghi chú bền vững cấp Toàn cục & Workspace",
        settingsGroupSecurity = "Quyền truy cập & bảo mật",
        settingsGroupSecurityDesc = "Sandbox tệp, Safe-Edit, phê duyệt rủi ro & ẩn khóa",
        settingsGroupAbout = "Thông tin ứng dụng & cập nhật",
        settingsGroupAboutDesc = "Phiên bản, bản phát hành GitHub Stable & trợ giúp",
    ),
    onboarding = OnboardingUiStrings(
        onboardingSkip = "Bỏ qua",
        onboardingNext = "Tiếp theo",
        onboardingStartTour = "Khám phá từng tính năng",
        onboardingDone = "Hoàn tất",
        slide1Title = "Chào mừng đến với NexoAI",
        slide1Desc = "Trợ lý văn phòng thông minh theo Workspace — phân tích PDF, Word, Excel, PowerPoint ngay trên thiết bị.",
        slide2Title = "Nhanh hơn & Thông minh hơn",
        slide2Desc = "Tích hợp Prompt Cache Hit, bộ nhớ dài hạn cục bộ, chỉ mục tìm kiếm offline và chế độ Phản hồi nhanh.",
        slide3Title = "Tự động chuyển model & Cập nhật",
        slide3Desc = "Hỗ trợ đa mô hình miễn phí, tự động đổi nguồn khi hết quota và cập nhật bản Stable từ GitHub.",
        spot1Title = "Chọn Model & Tốc độ phản hồi",
        spot1Desc = "Nhấn vào đây để đổi mô hình AI bất kỳ lúc nào mà vẫn giữ nguyên toàn bộ ngữ cảnh đoạn chat.",
        spot2Title = "Chuyển Workspace độc lập",
        spot2Desc = "Mỗi dự án có thư mục tài liệu, trí nhớ dài hạn và lịch sử trò chuyện riêng biệt.",
        spot3Title = "Tab Tài liệu (Workspace Vault)",
        spot3Desc = "Nhấn sang tab Tài liệu để quản lý, ghim mẫu chuẩn hoặc chọn nhiều file cùng lúc.",
        spot4Title = "Nhập nhiều file & Mở chat ngay",
        spot4Desc = "Nhấn nút + để chọn 1 hoặc nhiều tài liệu nhập vào workspace và tự động tạo đoạn chat mới.",
    ),
    ecosystem = EcosystemUiStrings(
        skillsPluginsTitle = "Kỹ năng & Plugin (Skills)",
        skillsTabLabel = "Kỹ năng (Skills)",
        pluginsTabLabel = "Plugin API",
        addSkillLabel = "Thêm Skill",
        addPluginLabel = "Thêm Plugin",
        importSkillFileLabel = "Nhập file (.md/.json)",
        skillNameLabel = "Tên kỹ năng",
        skillDescLabel = "Mô tả ngắn",
        skillPromptLabel = "Hướng dẫn chi tiết cho AI (Prompt / Markdown)",
        skillTriggerLabel = "Từ khóa kích hoạt (tuỳ chọn)",
        pluginUrlLabel = "URL Endpoint (hỗ trợ {{param}})",
        pluginMethodLabel = "Phương thức HTTP",
        pluginHeadersLabel = "Headers (JSON)",
        pluginParamsLabel = "Tham số mặc định (JSON)",
        pluginTestButtonLabel = "Kiểm tra API",
        pluginTestingLabel = "Đang thử...",
        builtinBadge = "MẶC ĐỊNH",
        activeCountFormat = { count -> "$count đang bật" },
        toolEcosystemTitle = "Hệ sinh thái Công cụ & Quy trình",
        toolTabTools = "Công cụ",
        toolTabVersions = "Phiên bản tệp",
        toolTabWorkflows = "Quy trình",
        toolEcosystemEmptyTools = "Chưa có công cụ cục bộ nào được đăng ký.",
        toolEcosystemEmptyVersions = "Chưa có bản sao lưu phiên bản nào trong Workspace này.",
        toolEcosystemEmptyWorkflows = "Chưa có quy trình tự động nào chạy trong Workspace này.",
        toolRollbackLabel = "Khôi phục",
        toolRollbackSuccessToast = { name, ver -> "Đã khôi phục $name về bản v$ver" },
        toolCancelWorkflowLabel = "Hủy quy trình",
        toolApprovalTitle = "Xác nhận thao tác công cụ",
        toolApprovalAllow = "Cho phép thực thi",
        toolApprovalDecline = "Từ chối",
        toolRunsCountFormat = { runs -> "$runs lượt chạy" },
        agentActivityTitle = "Trung tâm Hoạt động Agent",
        agentActivityTabRuns = "Quy trình",
        agentActivityTabLogs = "Nhật ký công cụ",
        agentActivityEmptyRuns = "Chưa có quy trình Agent nào được ghi nhận.",
        agentActivityEmptyLogs = "Chưa có lượt gọi công cụ cục bộ nào.",
        agentActivityAll = "Tất cả",
        agentActivityRunning = "Đang chạy",
        agentActivityCompleted = "Hoàn tất",
        agentActivityFailed = "Thất bại",
        toolSummaryCompletedFormat = { files -> "Hoàn tất • Đã cập nhật $files tệp" },
        expandOutputLabel = "Xem chi tiết",
        collapseOutputLabel = "Thu gọn",
        securitySandboxTitle = "Cô lập thư mục Workspace (Sandbox)",
        securitySandboxDesc = "Mọi thao tác tệp của công cụ được kiểm tra đường dẫn chuẩn hóa, chặn path traversal và giới hạn trong thư mục Workspace.",
        securitySafeEditTitle = "Safe-Edit & Rollback SHA-256",
        securitySafeEditDesc = "Tự động sao lưu phiên bản trước khi ghi đè tệp và ghi nhận mã kiểm SHA-256 để khôi phục bất kỳ lúc nào.",
        securityApprovalTitle = "Cổng phê duyệt thao tác rủi ro",
        securityApprovalDesc = "Các thao tác xóa tệp hoặc ghi đè nhạy cảm đều tạm dừng chờ người dùng xác nhận trực tiếp.",
        securityRedactionTitle = "Che giấu thông tin nhạy cảm (SecretRedactor)",
        securityRedactionDesc = "API Key, Bearer token và chuỗi bí mật được che trước khi ghi nhật ký thực thi công cụ.",
        securityToolPermsTitle = "Phân nhóm quyền công cụ đã đăng ký",
        securityAndroidPermsTitle = "Quyền hệ thống Android",
        permGrantedLabel = "Đã cấp",
        permNotGrantedLabel = "Chưa cấp",
    ),
)

private fun englishStrings() = AppStrings(
    langCode = "en",
    chat = ChatUiStrings(
        tabChat = "Chat",
        tabDocuments = "Documents",
        newChat = "New chat",
        chatHistory = "Chat History",
        workspaceLabel = "Workspace",
        defaultWorkspaceName = "General Work",
        chatGreetingTitle = "Hello!",
        chatGreetingSubtitle = "I am NexoAI, your AI assistant for office work and document processing.",
        chatInputPlaceholder = "Type a message or / for quick commands...",
        chipSummarize = "Summarize document",
        chipAnalyze = "Analyze content",
        chipDraftDoc = "Draft document",
        chipPickDocs = "Pick documents",
        fastModeLabel = "Fast",
        deepModeLabel = "Deep",
        respondingLabel = "Processing...",
        thinkingLive = "Thinking...",
        thinkingDone = "Reasoning process",
        scrollToBottom = "Scroll down",
        cacheHitFormat = { tokens -> "Cache hit • $tokens tok" },
        switchModelRetry = "Switch model & retry",
        openFilePrefix = "Open",
        runningStepsTitle = { count -> "Tool activity ($count steps)" },
        expandEditorLabel = "Expand editor",
        collapseEditorLabel = "Collapse",
        showMoreLabel = "Show more",
        showLessLabel = "Show less",
        expandedPromptTitle = "Compose Prompt",
        clearLabel = "Clear",
        charCountFormat = { chars -> "$chars chars" },
        queueTitleFormat = { count -> "Message Queue ($count)" },
        queuedToast = "Added to send queue",
        queueSendNext = "Send now",
        queueClearAll = "Clear all",
        queueEditItem = "Edit",
        queueMoveUp = "Move to top",
        queueSendButton = "Add to queue",
        stopGenerationLabel = "Stop",
        stoppedGenerationToast = "Stopped AI generation",
        editPromptLabel = "Edit & resend",
        editingBannerLabel = "Editing previous message",
        regenerateLabel = "Regenerate",
        copyLabel = "Copy",
        copiedToast = "Copied to clipboard",
        voiceInputLabel = "Voice input",
        voiceUnavailableToast = "Speech recognition unavailable on this device",
        slashCommandsTitle = "Quick commands (/)",
        sharedFilesImportedToast = { count -> "Imported $count shared file(s) to Workspace" },
        sharedTextReadyToast = "Loaded shared content into prompt composer",
        personalizationTitle = "AI Personalization & Habit Learning",
        aiStylePresetLabel = "Response Style Preset",
        customInstructionsLabel = "Custom AI Instructions",
        adaptiveLearningLabel = "Adaptive Habit & Tone Learning",
        copyPlainTextLabel = "Copy Text",
        copyMarkdownLabel = "Copy MD",
        exportDocxLabel = "Export Word",
        exportPdfLabel = "Export PDF",
        exportedFileToast = { name -> "Exported & saved to Workspace: $name" },
        taskPlanTitle = "AI Execution Plan",
        contextCompactedLabel = "Older context compacted for efficiency",
    ),
    docs = DocumentsUiStrings(
        docsSearchPlaceholder = "Search documents...",
        docFilterAll = "All",
        docFilterOther = "Other",
        selectedFilesCount = { count -> "$count selected" },
        openNewChat = "New chat",
        docsEmptyTitle = "No documents in this workspace yet",
        docsEmptyHint = "Tap + below to import one or multiple documents (PDF, Word, Excel, PowerPoint...) and start chatting right away.",
        menuPreview = "Preview",
        menuAskAi = "Ask AI (new chat)",
        menuPinTemplate = "Pin as template",
        menuUnpinTemplate = "Unpin template",
        templateBadge = "TEMPLATE",
        menuOpenExternal = "Open with another app",
        menuShare = "Share",
        menuRename = "Rename",
        menuDelete = "Delete",
        renameDialogTitle = "Rename document",
        fileNameLabel = "File name",
        smartAssistantTitle = "Smart Assistant",
        smartAssistantSelectedHint = { count -> "Tap to open a new chat analyzing $count selected files" },
        smartAssistantIdleHint = "Pick 1 or multiple files to import & start AI chat",
        scanPdfTitle = "Scan Images to PDF",
        scanPdfAction = "Scan PDF",
        scanCameraAction = "Camera",
        scanGalleryAction = "Gallery",
        scanFilterOriginal = "Original",
        scanFilterEnhance = "Doc Enhance",
        scanFilterBw = "B&W Scan",
        scanFileNameLabel = "Output PDF filename",
        scanCreatePdfAction = "Create PDF",
        scanOpenChatAfter = "Open AI chat after saving",
        scanEmptyHint = "Capture pages with camera or pick photos from gallery to build a crisp A4 PDF in your workspace.",
        scanRotateLabel = "Rotate 90°",
        scanPageLabel = { idx -> "Page $idx" },
        scanSuccessToast = { name -> "Created scanned PDF: $name" },
        previewTableView = "Table",
        previewChartsView = "Charts",
        previewMarkdownView = "Markdown",
        previewCodeView = "Code",
        previewPageJumpFormat = { page -> "Page $page" },
        previewZoomReset = "100%",
        previewUnsupportedBinaryHint = "Binary or unsupported inline format. Use Open External or Share above to view this file in another app.",
        docsListViewDesc = "List view",
        docsGridViewDesc = "Grid view",
        docTimeToday = "Today",
        docTimeYesterday = "Yesterday",
        docTimeThisWeek = "This week",
        docTimeThisMonth = "This month",
        docTimeOlder = "Older",
        docAiBadge = "AI",
        docsSearchEmptyTitle = "No matching documents found",
        docsSearchEmptyHint = "Try another keyword or clear your active format filter.",
        docsClearFilterLabel = "Clear filter",
        batchShareLabel = "Share",
        batchDeleteLabel = "Delete",
        previewPrevLabel = "Prev",
        previewNextLabel = "Next",
        previewSlideCounterFormat = { cur, total -> "Slide $cur / $total" },
        previewPageCounterFormat = { cur, total -> "Page $cur / $total" },
        previewReadingModeTitle = "Reading Mode",
    ),
    settings = SettingsUiStrings(
        settingsTitle = "Settings",
        backLabel = "Back",
        saveLabel = "Save",
        cancelLabel = "Cancel",
        closeLabel = "Close",
        understoodLabel = "Got it",
        sectionAppearance = "Appearance & Language",
        darkMode = "Dark mode",
        fontSize = "Text size",
        appFontFamilyTitle = "App font family",
        appFontSizeTitle = "App text size",
        chatFontFamilyTitle = "Chat font family",
        chatFontSizeTitle = "Chat text size",
        chatWallpaperTitle = "Chat wallpaper",
        wallpaperDefault = "Default",
        wallpaperAurora = "Aurora",
        wallpaperOcean = "Midnight Ocean",
        wallpaperSunset = "Warm Sunset",
        wallpaperForest = "Forest Mist",
        wallpaperCustom = "Custom photo",
        wallpaperPickPhoto = "Choose photo from gallery",
        wallpaperOpacityLabel = "Background intensity",
        wallpaperReset = "Reset default",
        fontSizePreviewSample = "NexoAI summarizes and processes your office documents seamlessly.",
        accentColor = "Accent color",
        appLanguageTitle = "App language",
        sectionAi = "AI Engine & Memory",
        defaultModel = "Default model",
        fastModeSettingTitle = "Fast Response Mode",
        autoFallbackTitle = "Auto fallback on quota limit",
        providerKeysTitle = "API Keys & Custom Endpoints",
        freeOptionalValue = "Free / Optional",
        responseLangTitle = "AI response language",
        longTermMemoryTitle = "Long-Term AI Memory",
        manageWorkspacesTitle = "Workspaces & Local Storage",
        sectionUpdateAndMore = "Updates & Info",
        checkUpdateTitle = "Check for updates (GitHub Stable)",
        checkingUpdate = "Checking...",
        replayOnboardingTitle = "Replay onboarding guide",
        cliHelpTitle = "Office CLI guide",
        aboutTitle = "About",
        aboutDialogTitle = "About NexoAI",
        authorCredit = "Author: Nguyen Thanh An",
        aboutDescription = "Local-first Workspace Office AI assistant with durable 2-tier memory, offline BM25 RAG indexing, Prompt Cache awareness, and native Office CLI (Rust office_oxide JNI + PDFBox-Android).",
        wipeLocalData = "Reset all local data",
        wipeConfirmTitle = "Reset all local data?",
        wipeConfirmBody = "This removes all workspaces, imported documents, AI memories, chat history, and settings on this device.",
        wipeConfirmAction = "Reset all",
        memoryManagerTitle = "Long-Term AI Memory",
        memoryEmptyHint = "No memory notes yet. Add one manually or ask AI to \"Remember...\" in chat.",
        memoryAddTopic = "Topic (e.g. Report format)",
        memoryAddContent = "Memory note",
        memoryScopeGlobal = "Global",
        memoryScopeWorkspace = "This Workspace",
        memoryAddButton = "Save memory",
        updateAvailableTitle = { ver -> "Stable Update v$ver Available" },
        updateDownloading = { pct -> "Downloading APK... $pct%" },
        updateInstallNow = "Install now",
        updateDownloadInstall = "Download & Install",
        updateLater = "Later",
        updatePermissionNeeded = "Allow NexoAI to install unknown apps to apply direct APK updates.",
        updateOpenSettings = "Open Permission Settings",
        updateUpToDate = "You are on the latest Stable version",
        settingsHeaderSubtitle = "Customize appearance, AI models, local tools & security",
        settingsGroupAppearance = "Appearance & Personalization",
        settingsGroupAppearanceDesc = "Theme, accent color, fonts, wallpaper & AI persona",
        settingsGroupModels = "AI Models & Providers",
        settingsGroupModelsDesc = "Default model, Fast Mode, failover & custom API keys",
        settingsGroupAgent = "Agent & Local Tools",
        settingsGroupAgentDesc = "Tool Registry, file snapshots & execution activity logs",
        settingsGroupSkills = "Skills & Plugins",
        settingsGroupSkillsDesc = "Markdown skill playbooks & HTTP/API plugins",
        settingsGroupWorkspace = "Workspace & Storage",
        settingsGroupWorkspaceDesc = "Project vaults and local storage management",
        settingsGroupLanguage = "Language",
        settingsGroupLanguageDesc = "App interface language & AI response language",
        settingsGroupMemory = "Long-Term Memory",
        settingsGroupMemoryDesc = "Persistent Global & Workspace notes",
        settingsGroupSecurity = "Permissions & Security",
        settingsGroupSecurityDesc = "Workspace sandbox, Safe-Edit, approval gate & redaction",
        settingsGroupAbout = "App Info & Updates",
        settingsGroupAboutDesc = "Version, GitHub Stable releases & guides",
    ),
    onboarding = OnboardingUiStrings(
        onboardingSkip = "Skip",
        onboardingNext = "Next",
        onboardingStartTour = "Start Feature Tour",
        onboardingDone = "Finish",
        slide1Title = "Welcome to NexoAI",
        slide1Desc = "Your Workspace-organized Office AI assistant for PDF, Word, Excel, and PowerPoint right on Android.",
        slide2Title = "Faster & Smarter Execution",
        slide2Desc = "Built with Prompt Cache Hits, local long-term memory, offline document RAG, and Fast Mode.",
        slide3Title = "Seamless Failover & Updates",
        slide3Desc = "Multiple free AI gateways with automatic quota failover and direct Stable APK updates from GitHub.",
        spot1Title = "Model Switcher & Speed Mode",
        spot1Desc = "Tap here anytime to switch AI models mid-conversation while preserving full context.",
        spot2Title = "Workspace Switcher",
        spot2Desc = "Keep each project isolated with its own documents, long-term memories, and chat history.",
        spot3Title = "Documents Tab",
        spot3Desc = "Switch to Documents to browse, pin standard templates, or multi-select files for AI.",
        spot4Title = "Multi-File Import & Instant Chat",
        spot4Desc = "Tap + to pick one or multiple documents, import them into your workspace, and launch a new chat.",
    ),
    ecosystem = EcosystemUiStrings(
        skillsPluginsTitle = "Skills & Plugins",
        skillsTabLabel = "Skills",
        pluginsTabLabel = "Plugins",
        addSkillLabel = "Add Skill",
        addPluginLabel = "Add Plugin",
        importSkillFileLabel = "Import (.md/.json)",
        skillNameLabel = "Skill name",
        skillDescLabel = "Short description",
        skillPromptLabel = "AI instructions (Prompt / Markdown)",
        skillTriggerLabel = "Trigger keywords (optional)",
        pluginUrlLabel = "Endpoint URL (supports {{param}})",
        pluginMethodLabel = "HTTP Method",
        pluginHeadersLabel = "Headers (JSON)",
        pluginParamsLabel = "Default params (JSON)",
        pluginTestButtonLabel = "Test API",
        pluginTestingLabel = "Testing...",
        builtinBadge = "BUILT-IN",
        activeCountFormat = { count -> "$count active" },
        toolEcosystemTitle = "Tool Ecosystem & Workflows",
        toolTabTools = "Tools",
        toolTabVersions = "File Versions",
        toolTabWorkflows = "Workflows",
        toolEcosystemEmptyTools = "No local tools registered yet.",
        toolEcosystemEmptyVersions = "No file backup snapshots recorded in this workspace yet.",
        toolEcosystemEmptyWorkflows = "No multi-step workflows executed in this workspace yet.",
        toolRollbackLabel = "Rollback",
        toolRollbackSuccessToast = { name, ver -> "Restored $name to v$ver" },
        toolCancelWorkflowLabel = "Cancel run",
        toolApprovalTitle = "Confirm Tool Action",
        toolApprovalAllow = "Allow",
        toolApprovalDecline = "Decline",
        toolRunsCountFormat = { runs -> "$runs runs" },
        agentActivityTitle = "Agent Activity Center",
        agentActivityTabRuns = "Workflows",
        agentActivityTabLogs = "Tool Logs",
        agentActivityEmptyRuns = "No workflow runs recorded yet.",
        agentActivityEmptyLogs = "No local tool executions logged yet.",
        agentActivityAll = "All",
        agentActivityRunning = "Running",
        agentActivityCompleted = "Completed",
        agentActivityFailed = "Failed",
        toolSummaryCompletedFormat = { files -> "Completed • Updated $files file(s)" },
        expandOutputLabel = "Details",
        collapseOutputLabel = "Collapse",
        securitySandboxTitle = "Workspace Path Sandbox",
        securitySandboxDesc = "All file tool arguments are canonicalized and confined inside the active Workspace directory, blocking traversal.",
        securitySafeEditTitle = "Safe-Edit & SHA-256 Rollback",
        securitySafeEditDesc = "Automatic pre-write snapshots with SHA-256 checksums let you restore previous file versions anytime.",
        securityApprovalTitle = "Interactive Approval Gate",
        securityApprovalDesc = "Destructive deletions and sensitive overwrite actions pause for explicit user confirmation before executing.",
        securityRedactionTitle = "Secret Redaction in Tool Logs",
        securityRedactionDesc = "API keys and bearer credentials are redacted before writing local execution logs.",
        securityToolPermsTitle = "Registered Tool Permission Breakdown",
        securityAndroidPermsTitle = "Android Runtime Permissions",
        permGrantedLabel = "Granted",
        permNotGrantedLabel = "Not granted",
    ),
)

private fun indonesianStrings() = AppStrings(
    langCode = "id",
    chat = ChatUiStrings(
        tabChat = "Obrolan",
        tabDocuments = "Dokumen",
        newChat = "Obrolan baru",
        chatHistory = "Riwayat Obrolan",
        workspaceLabel = "Workspace",
        defaultWorkspaceName = "Pekerjaan Umum",
        chatGreetingTitle = "Halo!",
        chatGreetingSubtitle = "Saya NexoAI, asisten AI serbaguna untuk pekerjaan kantor dan pemrosesan dokumen Anda.",
        chatInputPlaceholder = "Ketik pesan atau / untuk perintah cepat...",
        chipSummarize = "Ringkas dokumen ini",
        chipAnalyze = "Analisis isi",
        chipDraftDoc = "Buat draf dokumen",
        chipPickDocs = "Pilih dokumen",
        fastModeLabel = "Cepat",
        deepModeLabel = "Mendalam",
        respondingLabel = "Memproses...",
        thinkingLive = "Sedang berpikir...",
        thinkingDone = "Proses berpikir",
        scrollToBottom = "Ke bawah",
        cacheHitFormat = { tokens -> "Cache hit • $tokens tok" },
        switchModelRetry = "Ganti model & coba lagi",
        openFilePrefix = "Buka",
        runningStepsTitle = { count -> "Aktivitas alat ($count langkah)" },
        expandEditorLabel = "Perluas editor",
        collapseEditorLabel = "Perkecil",
        showMoreLabel = "Selengkapnya",
        showLessLabel = "Ringkas",
        expandedPromptTitle = "Tulis Prompt",
        clearLabel = "Bersihkan",
        charCountFormat = { chars -> "$chars karakter" },
        queueTitleFormat = { count -> "Antrean Kirim ($count)" },
        queuedToast = "Ditambahkan ke antrean kirim",
        queueSendNext = "Kirim sekarang",
        queueClearAll = "Hapus semua",
        queueEditItem = "Ubah",
        queueMoveUp = "Naikkan ke atas",
        queueSendButton = "Tambah ke antrean",
        stopGenerationLabel = "Berhenti",
        stoppedGenerationToast = "Respons AI dihentikan",
        editPromptLabel = "Ubah & kirim ulang",
        editingBannerLabel = "Mengedit pesan sebelumnya",
        regenerateLabel = "Buat ulang",
        copyLabel = "Salin",
        copiedToast = "Disalin ke papan klip",
        voiceInputLabel = "Input suara",
        voiceUnavailableToast = "Pengenalan suara tidak tersedia di perangkat ini",
        slashCommandsTitle = "Perintah cepat (/)",
        sharedFilesImportedToast = { count -> "Mengimpor $count file ke Workspace" },
        sharedTextReadyToast = "Konten yang dibagikan siap di kolom input",
        personalizationTitle = "Personalisasi AI & Pembelajaran Kebiasaan",
        aiStylePresetLabel = "Gaya Respons Standar",
        customInstructionsLabel = "Instruksi Kustom AI",
        adaptiveLearningLabel = "Pembelajaran Nada & Kebiasaan Adaptif",
        copyPlainTextLabel = "Salin Teks",
        copyMarkdownLabel = "Salin MD",
        exportDocxLabel = "Ekspor Word",
        exportPdfLabel = "Ekspor PDF",
        exportedFileToast = { name -> "Diekspor & disimpan ke Workspace: $name" },
        taskPlanTitle = "Rencana Tugas AI",
        contextCompactedLabel = "Konteks lama dipadatkan agar hemat token",
    ),
    docs = DocumentsUiStrings(
        docsSearchPlaceholder = "Cari dokumen...",
        docFilterAll = "Semua",
        docFilterOther = "Lainnya",
        selectedFilesCount = { count -> "$count dipilih" },
        openNewChat = "Buka obrolan baru",
        docsEmptyTitle = "Belum ada dokumen di workspace ini",
        docsEmptyHint = "Ketuk + di bawah untuk mengimpor satu atau beberapa dokumen (PDF, Word, Excel, PowerPoint...) dan langsung mulai mengobrol.",
        menuPreview = "Pratinjau",
        menuAskAi = "Tanya AI (obrolan baru)",
        menuPinTemplate = "Sematkan sebagai templat",
        menuUnpinTemplate = "Lepas sematan templat",
        templateBadge = "TEMPLAT",
        menuOpenExternal = "Buka dengan aplikasi lain",
        menuShare = "Bagikan",
        menuRename = "Ubah nama",
        menuDelete = "Hapus",
        renameDialogTitle = "Ubah nama dokumen",
        fileNameLabel = "Nama file",
        smartAssistantTitle = "Asisten Cerdas",
        smartAssistantSelectedHint = { count -> "Ketuk untuk membuka obrolan baru menganalisis $count file terpilih" },
        smartAssistantIdleHint = "Pilih 1 atau banyak file untuk impor & buka obrolan AI",
        scanPdfTitle = "Pindai Gambar ke PDF",
        scanPdfAction = "Scan PDF",
        scanCameraAction = "Kamera",
        scanGalleryAction = "Galeri",
        scanFilterOriginal = "Asli",
        scanFilterEnhance = "Dokumen Jelas",
        scanFilterBw = "Hitam Putih",
        scanFileNameLabel = "Nama file PDF hasil",
        scanCreatePdfAction = "Buat PDF",
        scanOpenChatAfter = "Buka obrolan AI setelah selesai",
        scanEmptyHint = "Ambil foto halaman atau pilih gambar dari galeri untuk membuat PDF A4 rapi di workspace Anda.",
        scanRotateLabel = "Putar 90°",
        scanPageLabel = { idx -> "Hal $idx" },
        scanSuccessToast = { name -> "Berhasil membuat PDF: $name" },
        previewTableView = "Tabel",
        previewChartsView = "Grafik",
        previewMarkdownView = "Markdown",
        previewCodeView = "Kode",
        previewPageJumpFormat = { page -> "Hal $page" },
        previewZoomReset = "100%",
        previewUnsupportedBinaryHint = "Format biner tidak didukung untuk pratinjau langsung. Gunakan Buka Eksternal atau Bagikan di atas.",
        docsListViewDesc = "Tampilan daftar",
        docsGridViewDesc = "Tampilan kisi",
        docTimeToday = "Hari ini",
        docTimeYesterday = "Kemarin",
        docTimeThisWeek = "Minggu ini",
        docTimeThisMonth = "Bulan ini",
        docTimeOlder = "Lebih lama",
        docAiBadge = "AI",
        docsSearchEmptyTitle = "Tidak ada dokumen yang cocok",
        docsSearchEmptyHint = "Coba kata kunci lain atau bersihkan filter format saat ini.",
        docsClearFilterLabel = "Bersihkan filter",
        batchShareLabel = "Bagikan",
        batchDeleteLabel = "Hapus",
        previewPrevLabel = "Sebelumnya",
        previewNextLabel = "Berikutnya",
        previewSlideCounterFormat = { cur, total -> "Slide $cur / $total" },
        previewPageCounterFormat = { cur, total -> "Hal $cur / $total" },
        previewReadingModeTitle = "Mode Baca",
    ),
    settings = SettingsUiStrings(
        settingsTitle = "Pengaturan",
        backLabel = "Kembali",
        saveLabel = "Simpan",
        cancelLabel = "Batal",
        closeLabel = "Tutup",
        understoodLabel = "Mengerti",
        sectionAppearance = "Tampilan & Bahasa",
        darkMode = "Mode gelap",
        fontSize = "Ukuran teks",
        appFontFamilyTitle = "Font aplikasi",
        appFontSizeTitle = "Ukuran teks aplikasi",
        chatFontFamilyTitle = "Font obrolan",
        chatFontSizeTitle = "Ukuran teks obrolan",
        chatWallpaperTitle = "Latar belakang obrolan",
        wallpaperDefault = "Default",
        wallpaperAurora = "Aurora",
        wallpaperOcean = "Samudra Malam",
        wallpaperSunset = "Senja Hangat",
        wallpaperForest = "Kabut Hutan",
        wallpaperCustom = "Foto kustom",
        wallpaperPickPhoto = "Pilih foto dari galeri",
        wallpaperOpacityLabel = "Intensitas latar belakang",
        wallpaperReset = "Atur ulang",
        fontSizePreviewSample = "NexoAI merangkum dan memproses dokumen kantor Anda dengan cepat.",
        accentColor = "Warna aksen",
        appLanguageTitle = "Bahasa aplikasi",
        sectionAi = "Kecerdasan Buatan & Memori",
        defaultModel = "Model default",
        fastModeSettingTitle = "Mode Respons Cepat (Fast Mode)",
        autoFallbackTitle = "Fallback otomatis saat kuota habis",
        providerKeysTitle = "API Key & Endpoint Kustom",
        freeOptionalValue = "Gratis / Opsional",
        responseLangTitle = "Bahasa respons AI",
        longTermMemoryTitle = "Memori Jangka Panjang AI",
        manageWorkspacesTitle = "Kelola Workspace & Penyimpanan",
        sectionUpdateAndMore = "Pembaruan & Informasi",
        checkUpdateTitle = "Periksa pembaruan (GitHub Stable)",
        checkingUpdate = "Memeriksa...",
        replayOnboardingTitle = "Putar ulang panduan awal",
        cliHelpTitle = "Panduan Office CLI",
        aboutTitle = "Tentang",
        aboutDialogTitle = "Tentang NexoAI",
        authorCredit = "Penulis: Nguyen Thanh An",
        aboutDescription = "Asisten AI dokumen kantor berbasis Workspace lokal dengan memori 2 tingkat, indeks RAG offline BM25, Prompt Cache, dan Office CLI (Rust office_oxide JNI + PDFBox-Android).",
        wipeLocalData = "Reset semua data lokal",
        wipeConfirmTitle = "Reset semua data lokal?",
        wipeConfirmBody = "Tindakan ini menghapus semua Workspace, dokumen impor, memori jangka panjang, riwayat obrolan, dan pengaturan di perangkat ini.",
        wipeConfirmAction = "Hapus semua",
        memoryManagerTitle = "Memori Jangka Panjang AI",
        memoryEmptyHint = "Belum ada catatan memori. Tambahkan manual atau minta AI \"Ingat bahwa...\" saat mengobrol.",
        memoryAddTopic = "Topik (mis. Format laporan)",
        memoryAddContent = "Isi catatan memori",
        memoryScopeGlobal = "Global",
        memoryScopeWorkspace = "Workspace ini",
        memoryAddButton = "Simpan memori",
        updateAvailableTitle = { ver -> "Pembaruan Stable v$ver Tersedia" },
        updateDownloading = { pct -> "Mengunduh APK... $pct%" },
        updateInstallNow = "Pasang sekarang",
        updateDownloadInstall = "Unduh & Pasang",
        updateLater = "Nanti",
        updatePermissionNeeded = "Izinkan NexoAI memasang aplikasi dari sumber tidak dikenal untuk pembaruan langsung.",
        updateOpenSettings = "Buka Pengaturan Izin",
        updateUpToDate = "Anda sudah menggunakan versi Stable terbaru",
        settingsHeaderSubtitle = "Atur tampilan, model AI, alat lokal & keamanan",
        settingsGroupAppearance = "Tampilan & Personalisasi",
        settingsGroupAppearanceDesc = "Tema, warna aksen, font, latar & gaya AI",
        settingsGroupModels = "Model AI & Penyedia",
        settingsGroupModelsDesc = "Model utama, Mode Cepat, failover & API Key",
        settingsGroupAgent = "Agent & Alat Lokal",
        settingsGroupAgentDesc = "Tool Registry, versi file & pusat aktivitas",
        settingsGroupSkills = "Skill & Plugin",
        settingsGroupSkillsDesc = "Panduan Skill Markdown & Plugin API",
        settingsGroupWorkspace = "Workspace & Penyimpanan",
        settingsGroupWorkspaceDesc = "Kelola proyek terpisah & reset data lokal",
        settingsGroupLanguage = "Bahasa",
        settingsGroupLanguageDesc = "Bahasa aplikasi dan bahasa respons AI",
        settingsGroupMemory = "Memori Jangka Panjang",
        settingsGroupMemoryDesc = "Catatan permanen tingkat Global & Workspace",
        settingsGroupSecurity = "Izin & Keamanan",
        settingsGroupSecurityDesc = "Sandbox jalur, Safe-Edit, konfirmasi & penyamaran kunci",
        settingsGroupAbout = "Tentang Aplikasi & Pembaruan",
        settingsGroupAboutDesc = "Versi aplikasi, rilis Stable GitHub & panduan",
    ),
    onboarding = OnboardingUiStrings(
        onboardingSkip = "Lewati",
        onboardingNext = "Lanjut",
        onboardingStartTour = "Mulai Tur Fitur",
        onboardingDone = "Selesai",
        slide1Title = "Selamat datang di NexoAI",
        slide1Desc = "Asisten AI dokumen kantor berbasis Workspace untuk PDF, Word, Excel, dan PowerPoint langsung di perangkat Anda.",
        slide2Title = "Lebih Cepat & Lebih Cerdas",
        slide2Desc = "Dilengkapi Prompt Cache Hit, memori jangka panjang lokal, pencarian RAG offline, dan Mode Cepat.",
        slide3Title = "Auto-Fallback & Pembaruan Mudah",
        slide3Desc = "Dukungan model gratis dengan perpindahan otomatis saat kuota habis serta pembaruan APK Stable dari GitHub.",
        spot1Title = "Pilih Model & Mode Kecepatan",
        spot1Desc = "Ketuk di sini kapan saja untuk mengganti model AI tanpa kehilangan konteks obrolan.",
        spot2Title = "Beralih Workspace",
        spot2Desc = "Pisahkan dokumen, memori jangka panjang, dan riwayat obrolan untuk setiap proyek.",
        spot3Title = "Tab Dokumen",
        spot3Desc = "Beralih ke tab Dokumen untuk mengelola file, menyematkan templat standar, atau memilih banyak file.",
        spot4Title = "Impor Banyak File & Obrolan Instan",
        spot4Desc = "Ketuk + untuk memilih satu atau banyak dokumen, impor ke workspace, dan langsung buka obrolan baru.",
    ),
    ecosystem = EcosystemUiStrings(
        skillsPluginsTitle = "Skill & Plugin",
        skillsTabLabel = "Skills",
        pluginsTabLabel = "Plugin API",
        addSkillLabel = "Tambah Skill",
        addPluginLabel = "Tambah Plugin",
        importSkillFileLabel = "Impor (.md/.json)",
        skillNameLabel = "Nama skill",
        skillDescLabel = "Deskripsi singkat",
        skillPromptLabel = "Instruksi AI (Prompt / Markdown)",
        skillTriggerLabel = "Kata kunci pemicu (opsional)",
        pluginUrlLabel = "URL Endpoint (mendukung {{param}})",
        pluginMethodLabel = "Metode HTTP",
        pluginHeadersLabel = "Header (JSON)",
        pluginParamsLabel = "Parameter default (JSON)",
        pluginTestButtonLabel = "Uji API",
        pluginTestingLabel = "Menguji...",
        builtinBadge = "BAWAAN",
        activeCountFormat = { count -> "$count aktif" },
        toolEcosystemTitle = "Ekosistem Alat & Alur Kerja",
        toolTabTools = "Alat",
        toolTabVersions = "Versi File",
        toolTabWorkflows = "Alur Kerja",
        toolEcosystemEmptyTools = "Belum ada alat lokal yang terdaftar.",
        toolEcosystemEmptyVersions = "Belum ada cadangan versi file di workspace ini.",
        toolEcosystemEmptyWorkflows = "Belum ada alur kerja multi-langkah di workspace ini.",
        toolRollbackLabel = "Pulihkan",
        toolRollbackSuccessToast = { name, ver -> "Memulihkan $name ke v$ver" },
        toolCancelWorkflowLabel = "Batalkan",
        toolApprovalTitle = "Konfirmasi Tindakan Alat",
        toolApprovalAllow = "Izinkan",
        toolApprovalDecline = "Tolak",
        toolRunsCountFormat = { runs -> "$runs kali dijalankan" },
        agentActivityTitle = "Pusat Aktivitas Agent",
        agentActivityTabRuns = "Alur Kerja",
        agentActivityTabLogs = "Log Alat",
        agentActivityEmptyRuns = "Belum ada riwayat alur kerja Agent.",
        agentActivityEmptyLogs = "Belum ada eksekusi alat lokal yang tercatat.",
        agentActivityAll = "Semua",
        agentActivityRunning = "Berjalan",
        agentActivityCompleted = "Selesai",
        agentActivityFailed = "Gagal",
        toolSummaryCompletedFormat = { files -> "Selesai • Memperbarui $files file" },
        expandOutputLabel = "Detail",
        collapseOutputLabel = "Tutup",
        securitySandboxTitle = "Sandbox Direktori Workspace",
        securitySandboxDesc = "Semua jalur file dari alat diverifikasi agar tetap berada di dalam Workspace aktif.",
        securitySafeEditTitle = "Safe-Edit & Rollback SHA-256",
        securitySafeEditDesc = "Cadangan otomatis dengan hash SHA-256 dibuat sebelum penulisan ulang sehingga file bisa dipulihkan.",
        securityApprovalTitle = "Gerbang Persetujuan Interaktif",
        securityApprovalDesc = "Tindakan hapus atau penimpaan penting menunggu konfirmasi pengguna terlebih dahulu.",
        securityRedactionTitle = "Penyamaran Kunci Rahasia",
        securityRedactionDesc = "API Key dan token sensitif disamarkan sebelum disimpan ke log alat.",
        securityToolPermsTitle = "Rincian Izin Alat Terdaftar",
        securityAndroidPermsTitle = "Izin Sistem Android",
        permGrantedLabel = "Diizinkan",
        permNotGrantedLabel = "Belum diizinkan",
    ),
)
