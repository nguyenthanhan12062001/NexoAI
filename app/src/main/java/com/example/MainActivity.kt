package com.example

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.db.DocumentEntity
import com.example.ui.components.DiscoveryTarget
import com.example.ui.components.FloatingPillNav
import com.example.ui.components.ModelPickerSheet
import com.example.ui.components.OnboardingAndDiscoveryOverlay
import com.example.ui.components.ScanToPdfDialog
import com.example.ui.components.WorkspaceSheet
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.i18n.appStringsFor
import androidx.compose.ui.platform.testTag
import com.example.ui.screens.AgentActivityCenterDialog
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.DocumentPreviewDialog
import com.example.ui.screens.DocumentsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SkillsPluginsDialog
import com.example.ui.screens.ToolEcosystemDialog
import com.example.ui.theme.NexoTheme
import com.example.ui.viewmodel.MainTab
import com.example.ui.viewmodel.MainViewModel
import com.example.ui.viewmodel.UpdateUiState

class MainActivity : ComponentActivity() {
    private val mainVm: MainViewModel by viewModels()

    @OptIn(ExperimentalLayoutApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        var initialShareIntent: Intent? = null
        if (savedInstanceState == null) {
            initialShareIntent = intent
        }
        setContent {
            val vm = mainVm
            LaunchedEffect(Unit) {
                initialShareIntent?.let {
                    dispatchIncomingShareIntent(it)
                    initialShareIntent = null
                }
            }
            val settings by vm.settings.collectAsStateWithLifecycle()
            val workspaces by vm.workspaces.collectAsStateWithLifecycle()
            val activeWorkspace by vm.activeWorkspace.collectAsStateWithLifecycle()
            val documents by vm.documents.collectAsStateWithLifecycle()
            val filteredDocs by vm.filteredDocuments.collectAsStateWithLifecycle()
            val docSearch by vm.docSearchQuery.collectAsStateWithLifecycle()
            val docFilter by vm.docFilter.collectAsStateWithLifecycle()
            val selectedDocIds by vm.selectedDocIds.collectAsStateWithLifecycle()
            val memories by vm.memories.collectAsStateWithLifecycle()
            val sessions by vm.sessions.collectAsStateWithLifecycle()
            val activeSession by vm.activeSession.collectAsStateWithLifecycle()
            val messages by vm.messages.collectAsStateWithLifecycle()
            val attachedDocs by vm.attachedDocs.collectAsStateWithLifecycle()
            val streamState by vm.streamState.collectAsStateWithLifecycle()
            val activeTab by vm.activeTab.collectAsStateWithLifecycle()
            val catalogModels by vm.catalogModels.collectAsStateWithLifecycle()
            val isRefreshingCatalog by vm.isRefreshingCatalog.collectAsStateWithLifecycle()
            val showSettings by vm.showSettings.collectAsStateWithLifecycle()
            val showWorkspaceSheet by vm.showWorkspaceSheet.collectAsStateWithLifecycle()
            val showModelPicker by vm.showModelPicker.collectAsStateWithLifecycle()
            val previewState by vm.previewState.collectAsStateWithLifecycle()
            val statusToast by vm.statusToast.collectAsStateWithLifecycle()
            val updateState by vm.updateState.collectAsStateWithLifecycle()
            val showOnboarding by vm.showOnboarding.collectAsStateWithLifecycle()
            val messageQueue by vm.messageQueue.collectAsStateWithLifecycle()
            val pendingSharedComposerText by vm.pendingSharedComposerText.collectAsStateWithLifecycle()
            val skills by vm.skills.collectAsStateWithLifecycle()
            val plugins by vm.plugins.collectAsStateWithLifecycle()
            val showScanToPdf by vm.showScanToPdf.collectAsStateWithLifecycle()
            val isCreatingScanPdf by vm.isCreatingScanPdf.collectAsStateWithLifecycle()
            val showSkillsPluginsDialog by vm.showSkillsPluginsDialog.collectAsStateWithLifecycle()
            val showToolEcosystemDialog by vm.showToolEcosystemDialog.collectAsStateWithLifecycle()
            val showAgentActivityDialog by vm.showAgentActivityDialog.collectAsStateWithLifecycle()
            val registeredTools by vm.registeredTools.collectAsStateWithLifecycle()
            val workspaceFileVersions by vm.workspaceFileVersions.collectAsStateWithLifecycle()
            val workspaceWorkflows by vm.workspaceWorkflows.collectAsStateWithLifecycle()
            val recentToolLogs by vm.recentToolLogs.collectAsStateWithLifecycle()
            val activeSkillsPluginsCount = remember(skills, plugins) {
                skills.count { it.isEnabled } + plugins.count { it.isEnabled }
            }
            val enabledToolsCount = remember(registeredTools) {
                registeredTools.count { it.isEnabled && it.availability.isAvailable }
            }
            val hasActiveAgentActivity = remember(workspaceWorkflows, streamState.isRunning) {
                streamState.isRunning || workspaceWorkflows.any {
                    it.status in setOf("RUNNING", "PENDING", "RETRYING", "WAITING_FOR_APPROVAL")
                }
            }

            var isChatDrawerOpen by remember { mutableStateOf(false) }
            val isImeVisible = WindowInsets.isImeVisible
            val targetBounds = remember { mutableStateMapOf<DiscoveryTarget, Rect>() }
            val appStrings = remember(settings.appLanguage) { appStringsFor(settings.appLanguage) }

            val unknownSourcesLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartActivityForResult(),
            ) {
                vm.refreshInstallPermissionState()
            }

            val workspaceFolderLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocumentTree(),
            ) { uri ->
                uri?.let {
                    val rwFlag = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    val persistedRw = runCatching {
                        contentResolver.takePersistableUriPermission(it, rwFlag)
                    }.isSuccess
                    if (!persistedRw) {
                        runCatching {
                            contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                    }
                    vm.importDirectoryTree(it)
                }
            }

            LaunchedEffect(statusToast) {
                statusToast?.let {
                    Toast.makeText(this@MainActivity, it, Toast.LENGTH_SHORT).show()
                    vm.clearToast()
                }
            }

            fun launchFileIntent(doc: DocumentEntity, isViewAction: Boolean) {
                val intent = vm.createShareOrViewIntent(doc, isViewAction) ?: return
                runCatching {
                    startActivity(Intent.createChooser(intent, doc.fileName))
                }.onFailure {
                    Toast.makeText(
                        this@MainActivity,
                        "Cannot open ${doc.fileName}",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }

            CompositionLocalProvider(LocalAppStrings provides appStrings) {
                NexoTheme(
                    darkTheme = settings.isDarkMode,
                    accentPreset = settings.accentPreset,
                    appFontFamily = settings.appFontFamily,
                    appFontScale = settings.appFontScale,
                    chatFontFamily = settings.chatFontFamily,
                    chatFontScale = settings.chatFontScale,
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        if (showSettings) {
                            Scaffold(
                                contentWindowInsets = WindowInsets.systemBars,
                                modifier = Modifier.fillMaxSize(),
                            ) { innerPadding ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(innerPadding),
                                ) {
                                    SettingsScreen(
                                        settings = settings,
                                        workspaceCount = workspaces.size,
                                        documentCount = documents.size,
                                        memories = memories,
                                        isCheckingUpdate = updateState is UpdateUiState.Checking,
                                        onBack = { vm.openSettings(false) },
                                        onToggleDarkMode = vm::setDarkMode,
                                        onSelectAppFontFamily = vm::setAppFontFamily,
                                        onSelectAppFontScale = vm::setAppFontScale,
                                        onSelectChatFontFamily = vm::setChatFontFamily,
                                        onSelectChatFontScale = vm::setChatFontScale,
                                        onSelectChatBackgroundPreset = vm::setChatBackgroundPreset,
                                        onSetChatBackgroundOpacity = vm::setChatBackgroundOpacity,
                                        onPickCustomChatBackground = vm::pickCustomChatBackground,
                                        onSelectAccentPreset = vm::setAccentPreset,
                                        onSelectAppLanguage = vm::setAppLanguage,
                                        onOpenModelPicker = { vm.openModelPicker(true) },
                                        onToggleFastMode = vm::setFastMode,
                                        onToggleAutoFallback = vm::setAutoFallback,
                                        onSelectResponseLanguage = vm::setResponseLanguage,
                                        onSaveMemoryNote = vm::saveManualMemory,
                                        onDeleteMemoryNote = vm::deleteMemory,
                                        onOpenWorkspaceSheet = { vm.openWorkspaceSheet(true) },
                                        onCheckUpdates = { vm.checkForUpdates(manual = true) },
                                        onReplayOnboarding = vm::replayOnboarding,
                                         onSaveProviderCredentials = vm::saveProviderCredentials,
                                         onSelectAiStylePreset = vm::setAiStylePreset,
                                         onSaveCustomInstructions = vm::setCustomInstructions,
                                         onToggleAdaptiveLearning = vm::setAdaptiveLearningEnabled,
                                        activeSkillsPluginsCount = activeSkillsPluginsCount,
                                        onOpenSkillsPlugins = { vm.openSkillsPlugins(true) },
                                        enabledToolsCount = enabledToolsCount,
                                        totalToolsCount = registeredTools.size,
                                        onOpenToolEcosystem = { vm.openToolEcosystem(true) },
                                        registeredTools = registeredTools,
                                        workflowRunsCount = workspaceWorkflows.size,
                                        fileVersionsCount = workspaceFileVersions.size,
                                        toolLogsCount = recentToolLogs.size,
                                        onOpenAgentActivity = { vm.openAgentActivity(true) },
                                        onWipeAllData = vm::wipeAllLocalData,
                                    )
                                }
                            }
                        } else {
                            val showBottomBar = !isImeVisible && !(activeTab == MainTab.CHAT && isChatDrawerOpen)
                            Scaffold(
                                bottomBar = {
                                    AnimatedVisibility(
                                        visible = showBottomBar,
                                        enter = fadeIn() + slideInVertically { it },
                                        exit = fadeOut() + slideOutVertically { it },
                                    ) {
                                        FloatingPillNav(
                                            activeTab = activeTab,
                                            docCount = documents.size,
                                            onSelectTab = vm::selectTab,
                                            onDocsTabPositioned = { rect ->
                                                targetBounds[DiscoveryTarget.DOCS_TAB] = rect
                                            },
                                            modifier = Modifier.navigationBarsPadding(),
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxSize(),
                            ) { innerPadding ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(top = innerPadding.calculateTopPadding()),
                                ) {
                                    when (activeTab) {
                                        MainTab.CHAT -> {
                                            ChatScreen(
                                                workspace = activeWorkspace,
                                                activeWorkspacePath = vm.resolveWorkspacePath(activeWorkspace),
                                                sessions = sessions,
                                                activeSession = activeSession,
                                                messages = messages,
                                                attachedDocs = attachedDocs,
                                                activeModelId = activeSession?.modelId ?: settings.activeModelId,
                                                isFastMode = settings.fastModeEnabled,
                                                isImeVisible = isImeVisible,
                                                streamState = streamState,
                                                bottomNavInsetPadding = innerPadding,
                                                chatBackgroundPreset = settings.chatBackgroundPreset,
                                                chatBackgroundImagePath = settings.chatBackgroundImagePath,
                                                chatBackgroundOpacity = settings.chatBackgroundOpacity,
                                                queuedMessages = messageQueue.filter { it.workspaceId == activeWorkspace?.id },
                                                pendingComposerText = pendingSharedComposerText,
                                                onConsumePendingComposerText = vm::consumePendingComposerText,
                                                onSelectSession = vm::selectSession,
                                                onNewChat = vm::startNewChat,
                                                onDeleteSession = vm::deleteSession,
                                                onSendMessage = vm::sendMessage,
                                                onEditAndResend = vm::editAndResendMessage,
                                                onRegenerateMessage = vm::regenerateAssistantMessage,
                                                onStopGeneration = vm::stopGeneration,
                                                onRemoveQueued = vm::removeQueuedPrompt,
                                                onPromoteQueued = vm::promoteQueuedPrompt,
                                                onClearQueue = vm::clearMessageQueue,
                                                onSendNextQueuedNow = vm::sendNextQueuedNow,
                                                onAttachUris = vm::attachUrisToCurrentChat,
                                                onToggleAttachDoc = vm::toggleAttachExistingDocToCurrentChat,
                                                onToggleFastMode = vm::setFastMode,
                                                onOpenWorkspaceSheet = { vm.openWorkspaceSheet(true) },
                                                onOpenModelPicker = { vm.openModelPicker(true) },
                                                onOpenSettings = { vm.openSettings(true) },
                                                onOpenFileByName = vm::openFileByNameInActiveWorkspace,
                                                onOpenDocumentsTab = { vm.selectTab(MainTab.DOCUMENTS) },
                                                onExportMessageDoc = { content, format ->
                                                    vm.exportAssistantMessageToDoc(content, format, openPreviewAfter = true)
                                                },
                                                activeSkillsPluginsCount = activeSkillsPluginsCount,
                                                onOpenSkillsPlugins = { vm.openSkillsPlugins(true) },
                                                onOpenScanPdf = { vm.openScanToPdf(true) },
                                                hasActiveAgentActivity = hasActiveAgentActivity,
                                                onOpenAgentActivity = { vm.openAgentActivity(true) },
                                                onGetSavedScrollState = vm::getChatScrollState,
                                                onSaveScrollState = vm::saveChatScrollState,
                                                onDrawerOpenChanged = { open -> isChatDrawerOpen = open },
                                                onModelPillPositioned = { rect ->
                                                    targetBounds[DiscoveryTarget.MODEL_PILL] = rect
                                                },
                                                onWorkspaceChipPositioned = { rect ->
                                                    targetBounds[DiscoveryTarget.WORKSPACE_CHIP] = rect
                                                },
                                            )
                                        }
                                        MainTab.DOCUMENTS -> {
                                            DocumentsScreen(
                                                workspace = activeWorkspace,
                                                activeWorkspacePath = vm.resolveWorkspacePath(activeWorkspace),
                                                documents = filteredDocs,
                                                hasAnyDocsInWorkspace = documents.isNotEmpty(),
                                                searchQuery = docSearch,
                                                activeFilter = docFilter,
                                                selectedDocIds = selectedDocIds,
                                                bottomNavInsetPadding = innerPadding,
                                                onSearchChange = vm::setDocSearchQuery,
                                                onFilterChange = vm::setDocFilter,
                                                onToggleSelectDoc = vm::toggleDocSelection,
                                                onClearSelection = vm::clearDocSelection,
                                                onImportMultipleAndNewChat = vm::importFilesAndOpenNewChat,
                                                onOpenNewChatWithSelected = vm::openNewChatWithSelectedDocs,
                                                onShareSelected = {
                                                    vm.createShareSelectedDocumentsIntent()?.let { shareIntent ->
                                                        runCatching { startActivity(shareIntent) }.onFailure {
                                                            Toast.makeText(
                                                                this@MainActivity,
                                                                "Cannot share selected documents",
                                                                Toast.LENGTH_SHORT,
                                                            ).show()
                                                        }
                                                    }
                                                },
                                                onDeleteSelected = vm::deleteSelectedDocuments,
                                                onOpenNewChatWithSingle = vm::openNewChatWithSingleDoc,
                                                onToggleTemplate = vm::toggleDocumentTemplate,
                                                onPreviewDocument = vm::openDocumentPreview,
                                                onShareDocument = { launchFileIntent(it, isViewAction = false) },
                                                onOpenExternal = { launchFileIntent(it, isViewAction = true) },
                                                onRenameDocument = vm::renameDocument,
                                                onDeleteDocument = vm::deleteDocument,
                                                onOpenWorkspaceSheet = { vm.openWorkspaceSheet(true) },
                                                onOpenSettings = { vm.openSettings(true) },
                                                onOpenScanPdf = { vm.openScanToPdf(true) },
                                                onImportFabPositioned = { rect ->
                                                    targetBounds[DiscoveryTarget.DOCS_IMPORT_FAB] = rect
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (showWorkspaceSheet) {
                            WorkspaceSheet(
                                workspaces = workspaces,
                                activeWorkspaceId = activeWorkspace?.id,
                                resolveWorkspacePath = vm::resolveWorkspacePath,
                                onSelectWorkspace = vm::selectWorkspace,
                                onCreateWorkspace = vm::createWorkspace,
                                onRenameWorkspace = vm::renameWorkspace,
                                onDeleteWorkspace = vm::deleteWorkspace,
                                onSelectWorkspaceFolder = {
                                    runCatching { workspaceFolderLauncher.launch(null) }.onFailure {
                                        Toast.makeText(
                                            this@MainActivity,
                                            "Thiết bị không hỗ trợ chọn thư mục",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                },
                                onDismiss = { vm.openWorkspaceSheet(false) },
                            )
                        }

                        if (showModelPicker) {
                            ModelPickerSheet(
                                models = catalogModels,
                                activeProviderId = activeSession?.providerId ?: settings.activeProviderId,
                                activeModelId = activeSession?.modelId ?: settings.activeModelId,
                                autoFallbackEnabled = settings.autoFallbackEnabled,
                                isRefreshing = isRefreshingCatalog,
                                onSelectModel = vm::selectModel,
                                onToggleAutoFallback = vm::setAutoFallback,
                                onRefreshCatalog = { vm.refreshModels(force = true) },
                                onDismiss = { vm.openModelPicker(false) },
                            )
                        }

                        previewState?.let { preview ->
                            DocumentPreviewDialog(
                                state = preview,
                                onDismiss = vm::closePreview,
                                onOpenExternal = { launchFileIntent(preview.document, isViewAction = true) },
                                onShare = { launchFileIntent(preview.document, isViewAction = false) },
                            )
                        }

                        if (showScanToPdf) {
                            ScanToPdfDialog(
                                isCreating = isCreatingScanPdf,
                                onDismiss = { vm.openScanToPdf(false) },
                                onCreatePdf = { files, rotations, filter, fileName, openChatAfter ->
                                    vm.createPdfFromScanImages(files, rotations, filter, fileName, openChatAfter)
                                },
                            )
                        }

                        if (showSkillsPluginsDialog) {
                            SkillsPluginsDialog(
                                skills = skills,
                                plugins = plugins,
                                onDismiss = { vm.openSkillsPlugins(false) },
                                onToggleSkill = vm::toggleSkill,
                                onSaveSkill = vm::saveSkill,
                                onDeleteSkill = vm::deleteSkill,
                                onTogglePlugin = vm::togglePlugin,
                                onSavePlugin = vm::savePlugin,
                                onDeletePlugin = vm::deletePlugin,
                                onImportFileUri = vm::importSkillOrPluginFromUri,
                                onTestPlugin = vm::testPlugin,
                            )
                        }

                        if (showToolEcosystemDialog) {
                            ToolEcosystemDialog(
                                tools = registeredTools,
                                fileVersions = workspaceFileVersions,
                                workflowRuns = workspaceWorkflows,
                                onDismiss = { vm.openToolEcosystem(false) },
                                onToggleTool = vm::toggleToolEnabled,
                                onRollbackVersion = vm::rollbackFileVersion,
                                onCancelWorkflow = vm::cancelWorkflowRun,
                            )
                        }

                        if (showAgentActivityDialog) {
                            AgentActivityCenterDialog(
                                workflowRuns = workspaceWorkflows,
                                toolLogs = recentToolLogs,
                                onLoadWorkflowTasks = vm::loadWorkflowTasks,
                                onCancelWorkflow = vm::cancelWorkflowRun,
                                onDismiss = { vm.openAgentActivity(false) },
                            )
                        }

                        streamState.pendingApproval?.let { pending ->
                            AlertDialog(
                                onDismissRequest = { vm.resolveToolApproval(false) },
                                title = { Text(appStrings.toolApprovalTitle) },
                                text = {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            text = pending.toolId,
                                            style = MaterialTheme.typography.titleSmall,
                                        )
                                        Text(
                                            text = pending.reason,
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                        if (pending.summary.isNotBlank()) {
                                            Text(
                                                text = pending.summary,
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                        }
                                    }
                                },
                                confirmButton = {
                                    Button(
                                        onClick = { vm.resolveToolApproval(true) },
                                        modifier = Modifier.testTag("approve_tool_button"),
                                    ) {
                                        Text(appStrings.toolApprovalAllow)
                                    }
                                },
                                dismissButton = {
                                    TextButton(
                                        onClick = { vm.resolveToolApproval(false) },
                                        modifier = Modifier.testTag("decline_tool_button"),
                                    ) {
                                        Text(appStrings.toolApprovalDecline)
                                    }
                                },
                            )
                        }

                        // Stable GitHub APK Update Dialog
                        when (val u = updateState) {
                            is UpdateUiState.Available -> {
                                AlertDialog(
                                    onDismissRequest = vm::dismissUpdateDialog,
                                    title = { Text(appStrings.updateAvailableTitle(u.release.versionName)) },
                                    text = {
                                        Column(
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.verticalScroll(rememberScrollState()),
                                        ) {
                                            if (u.release.title.isNotBlank()) {
                                                Text(
                                                    text = u.release.title,
                                                    style = MaterialTheme.typography.titleSmall,
                                                )
                                            }
                                            if (u.release.releaseNotes.isNotBlank()) {
                                                Text(
                                                    text = u.release.releaseNotes.take(1500),
                                                    style = MaterialTheme.typography.bodySmall,
                                                )
                                            }
                                        }
                                    },
                                    confirmButton = {
                                        Button(onClick = vm::startUpdateDownload) {
                                            Text(appStrings.updateDownloadInstall)
                                        }
                                    },
                                    dismissButton = {
                                        TextButton(onClick = vm::dismissUpdateDialog) {
                                            Text(appStrings.updateLater)
                                        }
                                    },
                                )
                            }
                            is UpdateUiState.Downloading -> {
                                AlertDialog(
                                    onDismissRequest = {},
                                    title = { Text(appStrings.updateAvailableTitle(u.release.versionName)) },
                                    text = {
                                        Column(modifier = Modifier.fillMaxWidth()) {
                                            Text(appStrings.updateDownloading(u.percent))
                                            Spacer(Modifier.height(10.dp))
                                            LinearProgressIndicator(
                                                progress = { (u.percent / 100f).coerceIn(0f, 1f) },
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }
                                    },
                                    confirmButton = {},
                                    dismissButton = {
                                        TextButton(onClick = vm::dismissUpdateDialog) {
                                            Text(appStrings.cancelLabel)
                                        }
                                    },
                                )
                            }
                            is UpdateUiState.ReadyToInstall -> {
                                AlertDialog(
                                    onDismissRequest = vm::dismissUpdateDialog,
                                    title = { Text(appStrings.updateAvailableTitle(u.release.versionName)) },
                                    text = {
                                        Text(
                                            text = if (u.needsInstallPermission) {
                                                appStrings.updatePermissionNeeded
                                            } else {
                                                u.apkFile.name
                                            },
                                        )
                                    },
                                    confirmButton = {
                                        Button(
                                            onClick = {
                                                if (u.needsInstallPermission) {
                                                    unknownSourcesLauncher.launch(vm.createUnknownSourcesIntent())
                                                } else {
                                                    runCatching {
                                                        startActivity(vm.createInstallApkIntent(u.apkFile))
                                                    }
                                                }
                                            },
                                        ) {
                                            Text(
                                                if (u.needsInstallPermission) appStrings.updateOpenSettings
                                                else appStrings.updateInstallNow,
                                            )
                                        }
                                    },
                                    dismissButton = {
                                        TextButton(onClick = vm::dismissUpdateDialog) {
                                            Text(appStrings.updateLater)
                                        }
                                    },
                                )
                            }
                            is UpdateUiState.Error -> {
                                AlertDialog(
                                    onDismissRequest = vm::dismissUpdateDialog,
                                    title = { Text(appStrings.checkUpdateTitle) },
                                    text = { Text(u.message) },
                                    confirmButton = {
                                        TextButton(onClick = vm::dismissUpdateDialog) {
                                            Text(appStrings.closeLabel)
                                        }
                                    },
                                )
                            }
                            else -> {}
                        }

                        // First-Launch Onboarding + Live Feature Discovery
                        if (showOnboarding && !showSettings) {
                            OnboardingAndDiscoveryOverlay(
                                currentLangCode = settings.appLanguage,
                                targetBounds = targetBounds,
                                onSelectLanguage = vm::setAppLanguage,
                                onPrepareTargetTab = { target ->
                                    when (target) {
                                        DiscoveryTarget.MODEL_PILL,
                                        DiscoveryTarget.WORKSPACE_CHIP,
                                        DiscoveryTarget.DOCS_TAB -> vm.selectTab(MainTab.CHAT)
                                        DiscoveryTarget.DOCS_IMPORT_FAB -> vm.selectTab(MainTab.DOCUMENTS)
                                    }
                                },
                                onFinish = {
                                    vm.selectTab(MainTab.CHAT)
                                    vm.completeOnboarding()
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        dispatchIncomingShareIntent(intent)
    }

    @Suppress("DEPRECATION")
    private fun dispatchIncomingShareIntent(intent: Intent?) {
        intent ?: return
        val action = intent.action ?: return
        if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return

        val uris = mutableListOf<Uri>()
        when (action) {
            Intent.ACTION_SEND -> {
                val singleUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (singleUri != null) uris.add(singleUri)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }
                if (!list.isNullOrEmpty()) uris.addAll(list)
            }
        }
        val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
        if (uris.isNotEmpty() || !sharedText.isNullOrBlank()) {
            mainVm.handleIncomingShare(uris, sharedText)
        }
    }
}
