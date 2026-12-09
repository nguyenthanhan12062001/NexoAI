package com.example.ui.viewmodel

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.NexoApp
import com.example.agent.StreamingTurnState
import com.example.data.AccentPreset
import com.example.data.AiStylePreset
import com.example.data.AppFontFamilyOption
import com.example.data.AppSettings
import com.example.data.ChatBackgroundPreset
import com.example.data.FallbackRule
import com.example.data.FontScalePreset
import com.example.data.ImportedExtensionResult
import com.example.data.WorkspaceRepository
import com.example.data.db.ChatMessageEntity
import com.example.data.db.ChatSessionEntity
import com.example.data.db.DocumentEntity
import com.example.data.db.FileVersionEntity
import com.example.data.db.MemoryNoteEntity
import com.example.data.db.PluginEntity
import com.example.data.db.SkillEntity
import com.example.data.db.ToolExecutionLogEntity
import com.example.data.db.WorkflowRunEntity
import com.example.data.db.WorkflowTaskEntity
import com.example.data.db.WorkspaceEntity
import com.example.tools.RegisteredTool
import com.example.tools.SecretRedactor
import com.example.llm.CatalogModel
import com.example.llm.KiloCatalogService
import com.example.office.DocxProEngine
import com.example.office.KotlinOoxmlEngine
import com.example.office.OfficeCliExecutor
import com.example.office.PdfEngine
import com.example.office.PptxProEngine
import com.example.office.ScanFilterMode
import com.example.office.SlidePreviewCard
import com.example.office.XlsxChartPreviewData
import com.example.office.XlsxProEngine
import com.example.ui.i18n.appStringsFor
import com.example.update.DownloadProgress
import com.example.update.StableReleaseInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.URLEncoder
import java.util.Locale
import java.util.UUID

data class QueuedPrompt(
    val id: String = UUID.randomUUID().toString(),
    val workspaceId: String,
    val sessionId: String?,
    val text: String,
)

data class ChatScrollState(
    val index: Int = 0,
    val offset: Int = 0,
    val wasAtBottom: Boolean = true,
)

enum class MainTab {
    CHAT,       // LEFT pill tab (default focus on startup)
    DOCUMENTS,  // RIGHT pill tab
}

enum class DocFilter {
    ALL,
    PDF,
    DOCX,
    XLSX,
    PPTX,
    OTHER,
}

data class DocumentPreviewState(
    val document: DocumentEntity,
    val isLoading: Boolean = true,
    val textContent: String = "",
    val pdfPages: List<Bitmap> = emptyList(),
    val totalPdfPages: Int = 0,
    val slideCards: List<SlidePreviewCard> = emptyList(),
    val imageBitmap: Bitmap? = null,
    val imageDimensions: Pair<Int, Int>? = null,
    val spreadsheetSheets: List<KotlinOoxmlEngine.SpreadsheetSheetPreview> = emptyList(),
    val xlsxCharts: List<XlsxChartPreviewData> = emptyList(),
    val codeLanguage: String? = null,
    val isRawTextOrCode: Boolean = false,
    val isBinaryMetadataOnly: Boolean = false,
    val initialPage: Int = 1,
    val sheetFilter: String? = null,
    val error: String? = null,
)

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class Available(val release: StableReleaseInfo) : UpdateUiState
    data class Downloading(val release: StableReleaseInfo, val percent: Int) : UpdateUiState
    data class ReadyToInstall(
        val release: StableReleaseInfo,
        val apkFile: File,
        val needsInstallPermission: Boolean,
    ) : UpdateUiState
    data class Error(val message: String) : UpdateUiState
}

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as NexoApp
    private val settingsRepo = app.settingsRepository
    private val workspaceRepo = app.workspaceRepository
    private val chatRepo = app.chatRepository
    private val memoryRepo = app.memoryRepository
    private val skillPluginRepo = app.skillPluginRepository
    private val ragRepo = app.documentRagRepository
    private val catalogService = app.kiloCatalogService
    private val agentEngine = app.agentEngine
    private val cliExecutor: OfficeCliExecutor = app.officeCliExecutor
    private val appUpdater = app.appUpdater

    val settings: StateFlow<AppSettings> = settingsRepo.settingsFlow
        .catch { emit(AppSettings()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val workspaces: StateFlow<List<WorkspaceEntity>> = workspaceRepo.observeWorkspaces()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val activeWorkspace: StateFlow<WorkspaceEntity?> = combine(workspaces, settings) { list, s ->
        list.firstOrNull { it.id == s.activeWorkspaceId } ?: list.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val documents: StateFlow<List<DocumentEntity>> = activeWorkspace.flatMapLatest { ws ->
        if (ws == null) flowOf(emptyList()) else workspaceRepo.observeDocuments(ws.id)
    }.catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val memories: StateFlow<List<MemoryNoteEntity>> = memoryRepo.observeAllMemories()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val skills: StateFlow<List<SkillEntity>> = skillPluginRepo.observeSkills()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val plugins: StateFlow<List<PluginEntity>> = skillPluginRepo.observePlugins()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val registeredTools: StateFlow<List<RegisteredTool>> = app.toolRegistry.tools

    val workspaceFileVersions: StateFlow<List<FileVersionEntity>> = activeWorkspace.flatMapLatest { ws ->
        if (ws == null) flowOf(emptyList()) else app.fileVersionRepository.observeWorkspaceVersions(ws.id)
    }.catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val workspaceWorkflows: StateFlow<List<WorkflowRunEntity>> = activeWorkspace.flatMapLatest { ws ->
        if (ws == null) flowOf(emptyList()) else app.workflowOrchestrator.observeRuns(ws.id)
    }.catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val recentToolLogs: StateFlow<List<ToolExecutionLogEntity>> = app.database.toolEcosystemDao()
        .observeRecentLogs(limit = 80)
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val sessions: StateFlow<List<ChatSessionEntity>> = activeWorkspace.flatMapLatest { ws ->
        if (ws == null) flowOf(emptyList()) else chatRepo.observeSessions(ws.id)
    }.catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _activeSessionId = MutableStateFlow<String?>(null)
    val activeSession: StateFlow<ChatSessionEntity?> = combine(_activeSessionId, sessions) { id, list ->
        if (id == null) null else list.firstOrNull { it.id == id }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val messages: StateFlow<List<ChatMessageEntity>> = activeSession.flatMapLatest { s ->
        if (s == null) flowOf(emptyList()) else chatRepo.observeMessages(s.id)
    }.catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val attachedDocs: StateFlow<List<DocumentEntity>> = combine(activeSession, documents) { session, docs ->
        if (session == null) emptyList()
        else {
            val ids = chatRepo.decodeAttachedDocIds(session.attachedDocIdsJson).toSet()
            docs.filter { it.id in ids }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val streamState: StateFlow<StreamingTurnState> = agentEngine.streamState

    private val _activeTab = MutableStateFlow(MainTab.CHAT)
    val activeTab: StateFlow<MainTab> = _activeTab.asStateFlow()

    private val _docSearchQuery = MutableStateFlow("")
    val docSearchQuery: StateFlow<String> = _docSearchQuery.asStateFlow()

    private val _docFilter = MutableStateFlow(DocFilter.ALL)
    val docFilter: StateFlow<DocFilter> = _docFilter.asStateFlow()

    private val _selectedDocIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedDocIds: StateFlow<Set<String>> = _selectedDocIds.asStateFlow()

    val filteredDocuments: StateFlow<List<DocumentEntity>> =
        combine(documents, _docSearchQuery, _docFilter) { list, query, filter ->
            list.filter { doc ->
                val matchesQuery = query.isBlank() || doc.fileName.contains(query.trim(), ignoreCase = true)
                val ext = doc.extension.lowercase()
                val matchesFilter = when (filter) {
                    DocFilter.ALL -> true
                    DocFilter.PDF -> ext == "pdf"
                    DocFilter.DOCX -> ext == "docx" || ext == "doc"
                    DocFilter.XLSX -> ext == "xlsx" || ext == "xls" || ext == "csv"
                    DocFilter.PPTX -> ext == "pptx" || ext == "ppt"
                    DocFilter.OTHER -> ext !in setOf("pdf", "docx", "doc", "xlsx", "xls", "csv", "pptx", "ppt")
                }
                matchesQuery && matchesFilter
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _kiloModels = MutableStateFlow(KiloCatalogService.defaultKiloModels())
    val catalogModels: StateFlow<List<CatalogModel>> = combine(_kiloModels, settings) { kilo, s ->
        catalogService.buildFullCatalog(kilo, s)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, KiloCatalogService.defaultKiloModels())

    private val _isRefreshingCatalog = MutableStateFlow(false)
    val isRefreshingCatalog: StateFlow<Boolean> = _isRefreshingCatalog.asStateFlow()

    private val _showSettings = MutableStateFlow(false)
    val showSettings: StateFlow<Boolean> = _showSettings.asStateFlow()

    private val _showWorkspaceSheet = MutableStateFlow(false)
    val showWorkspaceSheet: StateFlow<Boolean> = _showWorkspaceSheet.asStateFlow()

    private val _showModelPicker = MutableStateFlow(false)
    val showModelPicker: StateFlow<Boolean> = _showModelPicker.asStateFlow()

    private val _showScanToPdf = MutableStateFlow(false)
    val showScanToPdf: StateFlow<Boolean> = _showScanToPdf.asStateFlow()

    private val _isCreatingScanPdf = MutableStateFlow(false)
    val isCreatingScanPdf: StateFlow<Boolean> = _isCreatingScanPdf.asStateFlow()

    private val _showSkillsPluginsDialog = MutableStateFlow(false)
    val showSkillsPluginsDialog: StateFlow<Boolean> = _showSkillsPluginsDialog.asStateFlow()

    private val _showToolEcosystemDialog = MutableStateFlow(false)
    val showToolEcosystemDialog: StateFlow<Boolean> = _showToolEcosystemDialog.asStateFlow()

    private val _showAgentActivityDialog = MutableStateFlow(false)
    val showAgentActivityDialog: StateFlow<Boolean> = _showAgentActivityDialog.asStateFlow()

    private val _previewState = MutableStateFlow<DocumentPreviewState?>(null)
    val previewState: StateFlow<DocumentPreviewState?> = _previewState.asStateFlow()

    private val _statusToast = MutableStateFlow<String?>(null)
    val statusToast: StateFlow<String?> = _statusToast.asStateFlow()

    private val _updateState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()

    private val _forceReplayOnboarding = MutableStateFlow(false)
    val showOnboarding: StateFlow<Boolean> = combine(settings, _forceReplayOnboarding) { s, replay ->
        !s.hasCompletedOnboarding || replay
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _messageQueue = MutableStateFlow<List<QueuedPrompt>>(emptyList())
    val messageQueue: StateFlow<List<QueuedPrompt>> = _messageQueue.asStateFlow()

    private val _pendingSharedComposerText = MutableStateFlow<String?>(null)
    val pendingSharedComposerText: StateFlow<String?> = _pendingSharedComposerText.asStateFlow()

    private var activeTurnJob: Job? = null
    private var updateDownloadJob: Job? = null
    private var stoppedByUser = false
    private val chatScrollStates = HashMap<String, ChatScrollState>()

    fun getChatScrollState(sessionKey: String): ChatScrollState? = chatScrollStates[sessionKey]

    fun saveChatScrollState(sessionKey: String, index: Int, offset: Int, wasAtBottom: Boolean) {
        chatScrollStates[sessionKey] = ChatScrollState(index = index, offset = offset, wasAtBottom = wasAtBottom)
    }

    init {
        viewModelScope.launch {
            try {
                runCatching { skillPluginRepo.ensureBuiltInSeeds() }
                val def = runCatching { workspaceRepo.ensureDefaultWorkspace() }.getOrNull()
                val cur = runCatching { settingsRepo.getSnapshot() }.getOrDefault(AppSettings())
                val all = workspaces.value
                val resolvedWsId = if (def != null && all.isNotEmpty() && all.none { it.id == cur.activeWorkspaceId }) {
                    runCatching { settingsRepo.setActiveWorkspace(def.id) }
                    def.id
                } else {
                    cur.activeWorkspaceId
                }
                val syncedDocs = runCatching { workspaceRepo.syncWorkspaceFiles(resolvedWsId) }.getOrDefault(emptyList())
                launch(Dispatchers.IO) { runCatching { ragRepo.prewarmWorkspace(syncedDocs) } }
                refreshModels(force = false)

                delay(1500)
                checkForUpdates(manual = false)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
            }
        }
    }

    fun clearToast() {
        _statusToast.value = null
    }

    fun selectTab(tab: MainTab) {
        _activeTab.value = tab
    }

    fun openSettings(open: Boolean) {
        _showSettings.value = open
    }

    fun openWorkspaceSheet(open: Boolean) {
        _showWorkspaceSheet.value = open
    }

    fun openModelPicker(open: Boolean) {
        _showModelPicker.value = open
    }

    fun openScanToPdf(open: Boolean) {
        _showScanToPdf.value = open
    }

    fun openSkillsPlugins(open: Boolean) {
        _showSkillsPluginsDialog.value = open
    }

    fun openToolEcosystem(open: Boolean) {
        _showToolEcosystemDialog.value = open
    }

    fun openAgentActivity(open: Boolean) {
        _showAgentActivityDialog.value = open
    }

    suspend fun loadWorkflowTasks(runId: String): List<WorkflowTaskEntity> =
        withContext(Dispatchers.IO) {
            app.database.toolEcosystemDao().getWorkflowTasks(runId)
        }

    fun toggleToolEnabled(toolId: String, enabled: Boolean) {
        viewModelScope.launch {
            app.toolRegistry.setToolEnabled(toolId, enabled)
        }
    }

    fun rollbackFileVersion(fileName: String, versionNumber: Int) {
        viewModelScope.launch {
            val ws = activeWorkspace.value ?: return@launch
            val wsDir = workspaceRepo.workspaceDir(ws.id)
            val res = app.fileVersionRepository.rollbackFile(
                workspaceId = ws.id,
                workspaceDir = wsDir,
                fileName = fileName,
                targetVersionNumber = versionNumber,
            )
            res.onSuccess { restored ->
                workspaceRepo.syncWorkspaceFiles(ws.id)
                val strings = appStringsFor(settings.value.appLanguage)
                _statusToast.value = strings.toolRollbackSuccessToast(restored.fileName, restored.versionNumber)
            }.onFailure { err ->
                _statusToast.value = err.message ?: "Rollback failed"
            }
        }
    }

    fun cancelWorkflowRun(runId: String) {
        viewModelScope.launch {
            app.workflowOrchestrator.cancelWorkflow(runId)
        }
    }

    fun resolveToolApproval(approved: Boolean) {
        agentEngine.resolvePendingApproval(approved)
    }

    fun setDocSearchQuery(q: String) {
        _docSearchQuery.value = q
    }

    fun setDocFilter(filter: DocFilter) {
        _docFilter.value = filter
    }

    fun toggleDocSelection(docId: String) {
        val current = _selectedDocIds.value.toMutableSet()
        if (!current.add(docId)) current.remove(docId)
        _selectedDocIds.value = current
    }

    fun clearDocSelection() {
        _selectedDocIds.value = emptySet()
    }

    fun refreshModels(force: Boolean = true) {
        viewModelScope.launch {
            _isRefreshingCatalog.value = true
            _kiloModels.value = catalogService.fetchKiloFreeModels(forceRefresh = force)
            _isRefreshingCatalog.value = false
        }
    }

    // -------------------------------------------------------------------------
    // Onboarding & Feature Discovery
    // -------------------------------------------------------------------------

    fun completeOnboarding() {
        viewModelScope.launch {
            _forceReplayOnboarding.value = false
            settingsRepo.setOnboardingCompleted(true)
        }
    }

    fun replayOnboarding() {
        _showSettings.value = false
        _activeTab.value = MainTab.CHAT
        _forceReplayOnboarding.value = true
    }

    // -------------------------------------------------------------------------
    // Stable-only GitHub Auto Updater
    // -------------------------------------------------------------------------

    fun checkForUpdates(manual: Boolean = true) {
        if (_updateState.value is UpdateUiState.Downloading) return
        viewModelScope.launch {
            if (manual) _updateState.value = UpdateUiState.Checking
            val res = appUpdater.checkForStableUpdate()
            res.onSuccess { release ->
                if (release != null) {
                    val dismissed = settings.value.dismissedUpdateVersion
                    if (manual || dismissed != release.versionName) {
                        _updateState.value = UpdateUiState.Available(release)
                    } else {
                        _updateState.value = UpdateUiState.Idle
                    }
                } else {
                    _updateState.value = UpdateUiState.Idle
                    if (manual) {
                        _statusToast.value = appStringsFor(settings.value.appLanguage).updateUpToDate
                    }
                }
            }.onFailure { err ->
                _updateState.value = UpdateUiState.Idle
                if (manual) {
                    _statusToast.value = err.message ?: "Update check failed"
                }
            }
        }
    }

    fun startUpdateDownload() {
        val current = _updateState.value
        val release = when (current) {
            is UpdateUiState.Available -> current.release
            is UpdateUiState.Error -> return
            else -> return
        }
        updateDownloadJob?.cancel()
        updateDownloadJob = viewModelScope.launch {
            _updateState.value = UpdateUiState.Downloading(release, 0)
            appUpdater.downloadApk(release).collect { progress ->
                when (progress) {
                    is DownloadProgress.InProgress -> {
                        _updateState.value = UpdateUiState.Downloading(release, progress.percent)
                    }
                    is DownloadProgress.Completed -> {
                        val needsPerm = !appUpdater.canRequestPackageInstalls()
                        _updateState.value = UpdateUiState.ReadyToInstall(
                            release = release,
                            apkFile = progress.apkFile,
                            needsInstallPermission = needsPerm,
                        )
                    }
                    is DownloadProgress.Failed -> {
                        _updateState.value = UpdateUiState.Error(progress.message)
                    }
                }
            }
        }
    }

    fun dismissUpdateDialog() {
        val cur = _updateState.value
        updateDownloadJob?.cancel()
        if (cur is UpdateUiState.Available) {
            viewModelScope.launch {
                settingsRepo.setDismissedUpdateVersion(cur.release.versionName)
            }
        }
        _updateState.value = UpdateUiState.Idle
    }

    fun refreshInstallPermissionState() {
        val cur = _updateState.value
        if (cur is UpdateUiState.ReadyToInstall) {
            _updateState.value = cur.copy(needsInstallPermission = !appUpdater.canRequestPackageInstalls())
        }
    }

    fun createInstallApkIntent(file: File): Intent = appUpdater.buildInstallApkIntent(file)

    fun createUnknownSourcesIntent(): Intent = appUpdater.buildUnknownSourcesSettingsIntent()

    // -------------------------------------------------------------------------
    // Workspace & Document management
    // -------------------------------------------------------------------------

    fun resolveWorkspacePath(workspace: WorkspaceEntity?): String =
        workspace?.let { workspaceRepo.effectiveWorkspacePath(it) }.orEmpty()

    fun selectWorkspace(workspaceId: String) {
        viewModelScope.launch {
            activeTurnJob?.cancel()
            settingsRepo.setActiveWorkspace(workspaceId)
            val syncedDocs = workspaceRepo.syncWorkspaceFiles(workspaceId)
            launch(Dispatchers.IO) { runCatching { ragRepo.prewarmWorkspace(syncedDocs) } }
            _activeSessionId.value = null
            _selectedDocIds.value = emptySet()
            _showWorkspaceSheet.value = false
            val ws = workspaces.value.firstOrNull { it.id == workspaceId }
            if (ws != null) {
                _statusToast.value = "Workspace \"${ws.name}\": ${workspaceRepo.effectiveWorkspacePath(ws)}"
            }
        }
    }

    fun createWorkspace(name: String, description: String = "") {
        viewModelScope.launch {
            val ws = workspaceRepo.createWorkspace(name, description)
            settingsRepo.setActiveWorkspace(ws.id)
            _activeSessionId.value = null
            _selectedDocIds.value = emptySet()
            _showWorkspaceSheet.value = false
            _statusToast.value = "Workspace \"${ws.name}\": ${workspaceRepo.effectiveWorkspacePath(ws)}"
        }
    }

    fun renameWorkspace(workspaceId: String, newName: String) {
        viewModelScope.launch {
            workspaceRepo.renameWorkspace(workspaceId, newName)
        }
    }

    fun deleteWorkspace(workspaceId: String) {
        viewModelScope.launch {
            workspaceRepo.deleteWorkspace(workspaceId)
            val remaining = workspaceRepo.ensureDefaultWorkspace()
            if (settings.value.activeWorkspaceId == workspaceId) {
                settingsRepo.setActiveWorkspace(remaining.id)
                _activeSessionId.value = null
            }
        }
    }

    fun importFilesAndOpenNewChat(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val ws = activeWorkspace.value ?: workspaceRepo.ensureDefaultWorkspace()
            val imported = workspaceRepo.importUris(ws.id, uris)
            if (imported.isEmpty()) {
                _statusToast.value = "Cannot read selected files"
                return@launch
            }
            launch(Dispatchers.IO) { runCatching { ragRepo.prewarmWorkspace(imported) } }
            openNewChatWithDocsInternal(ws, imported)
        }
    }

    fun importDirectoryTree(treeUri: Uri) {
        viewModelScope.launch {
            try {
                val ws = activeWorkspace.value ?: workspaceRepo.ensureDefaultWorkspace()
                val formattedPath = WorkspaceRepository.formatTreeUriPath(treeUri)
                val imported = workspaceRepo.importDirectoryTree(ws.id, treeUri)
                if (imported.isEmpty()) {
                    _statusToast.value = "Đã chọn thư mục: $formattedPath (chưa có tệp hợp lệ)"
                    return@launch
                }
                launch(Dispatchers.IO) { runCatching { ragRepo.prewarmWorkspace(imported) } }
                _statusToast.value = "Đã chọn thư mục: $formattedPath (${imported.size} tệp)"
            } catch (t: Throwable) {
                _statusToast.value = t.message ?: "Không thể đọc thư mục đã chọn"
            }
        }
    }

    fun openNewChatWithSelectedDocs() {
        val ids = _selectedDocIds.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val ws = activeWorkspace.value ?: workspaceRepo.ensureDefaultWorkspace()
            val docs = workspaceRepo.getDocumentsByIds(ids)
            if (docs.isEmpty()) return@launch
            _selectedDocIds.value = emptySet()
            openNewChatWithDocsInternal(ws, docs)
        }
    }

    fun openNewChatWithSingleDoc(doc: DocumentEntity) {
        viewModelScope.launch {
            val ws = activeWorkspace.value ?: workspaceRepo.ensureDefaultWorkspace()
            openNewChatWithDocsInternal(ws, listOf(doc))
        }
    }

    fun toggleDocumentTemplate(doc: DocumentEntity) {
        viewModelScope.launch {
            workspaceRepo.setDocumentTemplate(doc, !doc.isTemplate)
        }
    }

    private suspend fun openNewChatWithDocsInternal(ws: WorkspaceEntity, docs: List<DocumentEntity>) {
        val curSettings = settings.value
        val title = when (docs.size) {
            1 -> docs.first().fileName.take(48)
            else -> "${docs.size} files (${docs.first().fileName})".take(48)
        }
        val session = chatRepo.createSession(
            workspaceId = ws.id,
            title = title,
            providerId = curSettings.activeProviderId,
            modelId = curSettings.activeModelId,
            attachedDocIds = docs.map { it.id },
        )
        _activeSessionId.value = session.id
        _activeTab.value = MainTab.CHAT
    }

    fun attachUrisToCurrentChat(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val ws = activeWorkspace.value ?: workspaceRepo.ensureDefaultWorkspace()
            val imported = workspaceRepo.importUris(ws.id, uris)
            if (imported.isEmpty()) return@launch
            imported.take(3).forEach { doc ->
                launch(Dispatchers.IO) { runCatching { ragRepo.ensureIndexed(doc) } }
            }
            val existingSession = activeSession.value
            if (existingSession == null) {
                openNewChatWithDocsInternal(ws, imported)
            } else {
                val oldIds = chatRepo.decodeAttachedDocIds(existingSession.attachedDocIdsJson)
                chatRepo.updateAttachedDocs(existingSession.id, oldIds + imported.map { it.id })
            }
        }
    }

    fun toggleAttachExistingDocToCurrentChat(docId: String) {
        viewModelScope.launch {
            val ws = activeWorkspace.value ?: workspaceRepo.ensureDefaultWorkspace()
            val strings = appStringsFor(settings.value.appLanguage)
            val cur = activeSession.value ?: chatRepo.createSession(
                workspaceId = ws.id,
                title = strings.newChat,
                providerId = settings.value.activeProviderId,
                modelId = settings.value.activeModelId,
            ).also { _activeSessionId.value = it.id }

            val currentIds = chatRepo.decodeAttachedDocIds(cur.attachedDocIdsJson).toMutableList()
            if (docId in currentIds) currentIds.remove(docId) else currentIds.add(docId)
            chatRepo.updateAttachedDocs(cur.id, currentIds)
        }
    }

    fun renameDocument(doc: DocumentEntity, newName: String) {
        viewModelScope.launch {
            val ok = workspaceRepo.renameDocument(doc, newName)
            if (!ok) _statusToast.value = "Invalid or duplicate filename"
        }
    }

    fun deleteDocument(doc: DocumentEntity) {
        viewModelScope.launch {
            workspaceRepo.deleteDocument(doc)
            _selectedDocIds.value = _selectedDocIds.value - doc.id
        }
    }

    fun deleteSelectedDocuments() {
        val ids = _selectedDocIds.value
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val docsToDelete = workspaceRepo.getDocumentsByIds(ids.toList())
            docsToDelete.forEach { workspaceRepo.deleteDocument(it) }
            _selectedDocIds.value = emptySet()
        }
    }

    fun createShareSelectedDocumentsIntent(): Intent? {
        val ids = _selectedDocIds.value
        if (ids.isEmpty()) return null
        val selectedDocs = documents.value.filter { it.id in ids }
        if (selectedDocs.isEmpty()) return null
        if (selectedDocs.size == 1) {
            return createShareOrViewIntent(selectedDocs.first(), isViewAction = false)
        }
        val uris = ArrayList<Uri>()
        selectedDocs.forEach { doc ->
            val file = workspaceRepo.resolveDocumentFile(doc)
            if (file.exists()) {
                uris.add(FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file))
            }
        }
        if (uris.isEmpty()) return null
        val sendIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(sendIntent, selectedDocs.joinToString { it.fileName }.take(48))
    }

    // -------------------------------------------------------------------------
    // Local Long-Term Memory CRUD
    // -------------------------------------------------------------------------

    fun saveManualMemory(scope: String, topic: String, content: String) {
        if (content.isBlank()) return
        viewModelScope.launch {
            val wsId = activeWorkspace.value?.id ?: "default"
            memoryRepo.saveMemory(scope = scope, workspaceId = wsId, topic = topic, content = content)
        }
    }

    fun deleteMemory(id: String) {
        viewModelScope.launch {
            memoryRepo.deleteMemory(id)
        }
    }

    // -------------------------------------------------------------------------
    // Scan Images to PDF
    // -------------------------------------------------------------------------

    fun createPdfFromScanImages(
        imageFiles: List<File>,
        rotationsDeg: List<Int>,
        filterMode: ScanFilterMode,
        outputFileName: String,
        openChatAfter: Boolean,
    ) {
        if (imageFiles.isEmpty() || _isCreatingScanPdf.value) return
        viewModelScope.launch {
            _isCreatingScanPdf.value = true
            try {
                val ws = activeWorkspace.value ?: workspaceRepo.ensureDefaultWorkspace()
                val wsDir = workspaceRepo.workspaceDir(ws.id)
                val safeRawName = outputFileName.trim()
                    .replace(Regex("""[\\/:*?"<>|]"""), "_")
                    .ifBlank { "Scan.pdf" }
                    .let { if (it.endsWith(".pdf", true)) it else "$it.pdf" }

                var targetFile = File(wsDir, safeRawName)
                if (targetFile.exists()) {
                    val stem = safeRawName.substringBeforeLast('.')
                    var idx = 1
                    while (targetFile.exists()) {
                        targetFile = File(wsDir, "${stem}_$idx.pdf")
                        idx++
                    }
                }

                withContext(Dispatchers.IO) {
                    PdfEngine.createPdfFromImages(
                        context = app,
                        imageFiles = imageFiles,
                        outFile = targetFile,
                        rotationsDeg = rotationsDeg,
                        filterMode = filterMode,
                        fitA4 = true,
                    )
                }

                val synced = workspaceRepo.syncWorkspaceFiles(ws.id, markNewAsAi = false)
                val createdDoc = synced.firstOrNull { it.fileName.equals(targetFile.name, ignoreCase = true) }
                if (createdDoc != null) {
                    launch(Dispatchers.IO) { runCatching { ragRepo.ensureIndexed(createdDoc) } }
                }
                withContext(Dispatchers.IO) {
                    imageFiles.forEach { f ->
                        if (f.absolutePath.startsWith(app.cacheDir.absolutePath)) {
                            runCatching { f.delete() }
                        }
                    }
                }

                _showScanToPdf.value = false
                val strings = appStringsFor(settings.value.appLanguage)
                _statusToast.value = strings.scanSuccessToast(targetFile.name)

                if (openChatAfter && createdDoc != null) {
                    openNewChatWithDocsInternal(ws, listOf(createdDoc))
                }
            } catch (t: Throwable) {
                _statusToast.value = t.message ?: "Scan to PDF failed"
            } finally {
                _isCreatingScanPdf.value = false
            }
        }
    }

    // -------------------------------------------------------------------------
    // Skills & Plugins CRUD + Import
    // -------------------------------------------------------------------------

    fun toggleSkill(id: String, enabled: Boolean) {
        viewModelScope.launch { skillPluginRepo.toggleSkill(id, enabled) }
    }

    fun saveSkill(
        id: String?,
        name: String,
        description: String,
        promptInstructions: String,
        triggerHint: String,
    ) {
        viewModelScope.launch {
            skillPluginRepo.saveSkill(
                id = id,
                name = name,
                description = description,
                promptInstructions = promptInstructions,
                triggerHint = triggerHint,
            )
            _statusToast.value = name
        }
    }

    fun deleteSkill(id: String) {
        viewModelScope.launch { skillPluginRepo.deleteSkill(id) }
    }

    fun togglePlugin(id: String, enabled: Boolean) {
        viewModelScope.launch { skillPluginRepo.togglePlugin(id, enabled) }
    }

    fun savePlugin(
        id: String?,
        name: String,
        description: String,
        baseUrl: String,
        method: String,
        headersJson: String,
        defaultParamsJson: String,
    ) {
        viewModelScope.launch {
            skillPluginRepo.savePlugin(
                id = id,
                name = name,
                description = description,
                baseUrl = baseUrl,
                method = method,
                headersJson = headersJson,
                defaultParamsJson = defaultParamsJson,
            )
            _statusToast.value = name
        }
    }

    fun deletePlugin(id: String) {
        viewModelScope.launch { skillPluginRepo.deletePlugin(id) }
    }

    suspend fun testPlugin(
        baseUrl: String,
        method: String,
        headersJson: String,
        defaultParamsJson: String,
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val rawUrl = baseUrl.trim()
        if (rawUrl.isBlank()) return@withContext false to "Error: URL is blank"

        val jsonParser = Json { ignoreUnknownKeys = true }
        val params = LinkedHashMap<String, String>()
        runCatching {
            jsonParser.parseToJsonElement(defaultParamsJson.ifBlank { "{}" }).jsonObject
        }.getOrNull()?.forEach { (k, v) ->
            params[k] = (v as? JsonPrimitive)?.content ?: v.toString()
        }

        val used = HashSet<String>()
        val placeholderRegex = Regex("""\{\{([A-Za-z0-9_\-]+)\}\}""")
        val resolvedUrl = placeholderRegex.replace(rawUrl) { m ->
            val key = m.groupValues[1]
            used.add(key)
            URLEncoder.encode(params[key].orEmpty(), "UTF-8").replace("+", "%20")
        }
        val parsed = resolvedUrl.toHttpUrlOrNull()
            ?: return@withContext false to "Error: Invalid URL ($resolvedUrl)"

        val upperMethod = method.trim().uppercase(Locale.US).let {
            if (it in setOf("GET", "POST", "PUT", "PATCH", "DELETE")) it else "GET"
        }
        val usesJsonBody = upperMethod in setOf("POST", "PUT", "PATCH")
        val urlBuilder = parsed.newBuilder()
        if (!usesJsonBody) {
            for ((k, v) in params) {
                if (k !in used && v.isNotBlank()) urlBuilder.addQueryParameter(k, v)
            }
        }
        val reqBuilder = Request.Builder()
            .url(urlBuilder.build())
            .header("User-Agent", "NexoAI-Android-PluginTester/1.3")
        runCatching {
            jsonParser.parseToJsonElement(headersJson.ifBlank { "{}" }).jsonObject
        }.getOrNull()?.forEach { (hk, hv) ->
            val hVal = (hv as? JsonPrimitive)?.content ?: hv.toString()
            if (hk.isNotBlank() && hVal.isNotBlank()) reqBuilder.header(hk, hVal)
        }
        if (usesJsonBody) {
            val bodyJson = buildJsonObject {
                for ((k, v) in params) {
                    if (k !in used) put(k, JsonPrimitive(v))
                }
            }.toString()
            reqBuilder.method(upperMethod, bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
        } else if (upperMethod == "DELETE") {
            reqBuilder.delete()
        } else {
            reqBuilder.get()
        }

        val startedMs = System.currentTimeMillis()
        runCatching {
            app.okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                val elapsed = (System.currentTimeMillis() - startedMs).coerceAtLeast(0L)
                val rawBody = resp.body?.string().orEmpty()
                val snippet = SecretRedactor.redact(rawBody.take(2000))
                    .ifBlank { "(empty response body)" }
                resp.isSuccessful to "HTTP ${resp.code} (${elapsed}ms)\n$snippet"
            }
        }.getOrElse { err ->
            false to "Error: ${SecretRedactor.redact(err.message ?: err::class.simpleName.orEmpty())}"
        }
    }

    fun importSkillOrPluginFromUri(uri: Uri) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val resolver = app.contentResolver
                    var fileName = "extension.md"
                    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (idx >= 0) fileName = cursor.getString(idx) ?: fileName
                        }
                    }
                    val rawText = resolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: throw IllegalStateException("Cannot read selected file")
                    skillPluginRepo.importFromFileContent(fileName, rawText).getOrThrow()
                }
            }
            res.onSuccess { imported ->
                _statusToast.value = when (imported) {
                    is ImportedExtensionResult.SkillsImported -> imported.items.joinToString { it.name }
                    is ImportedExtensionResult.PluginsImported -> imported.items.joinToString { it.name }
                }
            }.onFailure { err ->
                _statusToast.value = err.message ?: "Import failed"
            }
        }
    }

    // -------------------------------------------------------------------------
    // Chat actions & mid-conversation model switching
    // -------------------------------------------------------------------------

    fun startNewChat() {
        activeTurnJob?.cancel()
        _activeSessionId.value = null
        _activeTab.value = MainTab.CHAT
    }

    fun selectSession(sessionId: String) {
        activeTurnJob?.cancel()
        _activeSessionId.value = sessionId
        _activeTab.value = MainTab.CHAT
    }

    fun deleteSession(sessionId: String) {
        viewModelScope.launch {
            if (_activeSessionId.value == sessionId) {
                activeTurnJob?.cancel()
                _activeSessionId.value = null
            }
            chatRepo.deleteSession(sessionId)
        }
    }

    fun sendMessage(rawText: String) {
        val text = rawText.trim()
        if (text.isBlank()) return
        if (activeTurnJob?.isActive == true || streamState.value.isRunning) {
            enqueuePrompt(text)
            return
        }
        launchChatTurn(text)
    }

    fun enqueuePrompt(rawText: String) {
        val text = rawText.trim()
        if (text.isBlank()) return
        val wsId = activeWorkspace.value?.id ?: settings.value.activeWorkspaceId
        val curSessionId = activeSession.value?.id
        _messageQueue.value = _messageQueue.value + QueuedPrompt(
            workspaceId = wsId,
            sessionId = curSessionId,
            text = text,
        )
        _statusToast.value = appStringsFor(settings.value.appLanguage).queuedToast
    }

    fun removeQueuedPrompt(id: String) {
        _messageQueue.value = _messageQueue.value.filterNot { it.id == id }
    }

    fun clearMessageQueue() {
        _messageQueue.value = emptyList()
    }

    fun promoteQueuedPrompt(id: String) {
        val list = _messageQueue.value
        val target = list.firstOrNull { it.id == id } ?: return
        _messageQueue.value = listOf(target) + list.filterNot { it.id == id }
    }

    fun sendNextQueuedNow() {
        if (activeTurnJob?.isActive == true || streamState.value.isRunning) return
        val currentWsId = activeWorkspace.value?.id ?: settings.value.activeWorkspaceId
        val next = _messageQueue.value.firstOrNull { it.workspaceId == currentWsId }
            ?: _messageQueue.value.firstOrNull()
            ?: return
        _messageQueue.value = _messageQueue.value.filterNot { it.id == next.id }
        launchChatTurn(next.text, targetSessionIdOverride = next.sessionId)
    }

    private fun launchChatTurn(text: String, targetSessionIdOverride: String? = null) {
        stoppedByUser = false
        val previousJob = activeTurnJob
        activeTurnJob = viewModelScope.launch {
            runCatching { previousJob?.cancelAndJoin() }
            var resolvedSessionId: String? = targetSessionIdOverride
            var activeWsIdForQueue: String? = null
            var finishedNormally = false
            try {
                val ws = activeWorkspace.value ?: workspaceRepo.ensureDefaultWorkspace()
                activeWsIdForQueue = ws.id
                val curSettings = settings.value
                val resolvedSession = when {
                    !targetSessionIdOverride.isNullOrBlank() ->
                        sessions.value.firstOrNull { it.id == targetSessionIdOverride } ?: activeSession.value
                    else -> activeSession.value
                } ?: chatRepo.createSession(
                    workspaceId = ws.id,
                    title = text.take(48),
                    providerId = curSettings.activeProviderId,
                    modelId = curSettings.activeModelId,
                ).also { _activeSessionId.value = it.id }
                resolvedSessionId = resolvedSession.id

                saveChatScrollState(resolvedSession.id, index = 0, offset = 0, wasAtBottom = true)
                val docIds = chatRepo.decodeAttachedDocIds(resolvedSession.attachedDocIdsJson)
                val attached = workspaceRepo.getDocumentsByIds(docIds)
                agentEngine.runTurn(
                    sessionId = resolvedSession.id,
                    userText = text,
                    workspace = ws,
                    attachedDocs = attached,
                )
                finishedNormally = !stoppedByUser
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                agentEngine.cancelImmediately()
                _statusToast.value = t.message ?: "Lỗi xử lý yêu cầu"
            } finally {
                if (finishedNormally) {
                    val activeWsId = activeWorkspace.value?.id ?: activeWsIdForQueue
                    val nextQueued = if (activeWsId != null) {
                        _messageQueue.value.firstOrNull { it.workspaceId == activeWsId }
                    } else null
                    val queued = nextQueued ?: _messageQueue.value.firstOrNull()
                    if (queued != null && (activeWsId == null || queued.workspaceId == activeWsId)) {
                        _messageQueue.value = _messageQueue.value.filterNot { it.id == queued.id }
                        launchChatTurn(queued.text, targetSessionIdOverride = queued.sessionId ?: resolvedSessionId)
                    }
                }
            }
        }
    }

    fun stopGeneration() {
        stoppedByUser = true
        activeTurnJob?.cancel()
        agentEngine.cancelImmediately()
        _statusToast.value = appStringsFor(settings.value.appLanguage).stoppedGenerationToast
    }

    fun editAndResendMessage(userMessage: ChatMessageEntity, updatedText: String) {
        val clean = updatedText.trim()
        if (clean.isBlank()) return
        viewModelScope.launch {
            try {
                activeTurnJob?.cancelAndJoin()
                agentEngine.cancelImmediately()
                chatRepo.deleteMessagesFrom(userMessage.sessionId, userMessage.createdAt)
                launchChatTurn(clean, targetSessionIdOverride = userMessage.sessionId)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _statusToast.value = t.message ?: "Không thể gửi lại tin nhắn"
            }
        }
    }

    fun regenerateAssistantMessage(assistantMessage: ChatMessageEntity) {
        viewModelScope.launch {
            try {
                val session = chatRepo.getSession(assistantMessage.sessionId) ?: return@launch
                val msgs = chatRepo.getMessages(session.id)
                val prevUser = msgs.lastOrNull { it.role == "user" && it.createdAt < assistantMessage.createdAt }
                    ?: return@launch
                activeTurnJob?.cancelAndJoin()
                agentEngine.cancelImmediately()
                chatRepo.deleteMessagesFrom(session.id, prevUser.createdAt + 1)

                stoppedByUser = false
                activeTurnJob = viewModelScope.launch {
                    try {
                        val ws = activeWorkspace.value ?: workspaceRepo.ensureDefaultWorkspace()
                        val docIds = chatRepo.decodeAttachedDocIds(session.attachedDocIdsJson)
                        val attached = workspaceRepo.getDocumentsByIds(docIds)
                        agentEngine.runTurn(
                            sessionId = session.id,
                            userText = prevUser.content,
                            workspace = ws,
                            attachedDocs = attached,
                            appendUserMessage = false,
                        )
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        agentEngine.cancelImmediately()
                        _statusToast.value = t.message ?: "Không thể tạo lại phản hồi"
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _statusToast.value = t.message ?: "Không thể tạo lại phản hồi"
            }
        }
    }

    fun consumePendingComposerText() {
        _pendingSharedComposerText.value = null
    }

    fun handleIncomingShare(uris: List<Uri>, sharedText: String?) {
        viewModelScope.launch {
            val strings = appStringsFor(settings.value.appLanguage)
            val ws = activeWorkspace.value ?: workspaceRepo.ensureDefaultWorkspace()
            _showSettings.value = false
            _activeTab.value = MainTab.CHAT

            if (uris.isNotEmpty()) {
                val imported = workspaceRepo.importUris(ws.id, uris)
                if (imported.isNotEmpty()) {
                    launch(Dispatchers.IO) { runCatching { ragRepo.prewarmWorkspace(imported) } }
                    openNewChatWithDocsInternal(ws, imported)
                    _statusToast.value = strings.sharedFilesImportedToast(imported.size)
                }
            }

            val text = sharedText?.trim().orEmpty()
            if (text.isNotEmpty()) {
                val isUrlOnly = text.startsWith("http://", true) || text.startsWith("https://", true)
                val formatted = if (isUrlOnly && !text.contains('\n')) {
                    when (strings.langCode) {
                        "en" -> "Read and summarize this webpage cleanly:\n$text"
                        "id" -> "Baca dan rangkum halaman web ini:\n$text"
                        else -> "Hãy đọc và tổng hợp chi tiết nội dung trang web này:\n$text"
                    }
                } else {
                    text
                }
                _pendingSharedComposerText.value = formatted
                if (uris.isEmpty()) {
                    _statusToast.value = strings.sharedTextReadyToast
                }
            }
        }
    }

    fun selectModel(providerId: String, modelId: String) {
        viewModelScope.launch {
            settingsRepo.setActiveModel(providerId, modelId)
            activeSession.value?.let { session ->
                chatRepo.updateSessionModel(session.id, providerId, modelId)
            }
            _showModelPicker.value = false
            _statusToast.value = modelId
        }
    }

    // -------------------------------------------------------------------------
    // Preview & Sharing
    // -------------------------------------------------------------------------

    fun openDocumentPreview(
        doc: DocumentEntity,
        initialPage: Int = 1,
        sheetFilter: String? = null,
    ) {
        val targetPage = initialPage.coerceAtLeast(1)
        _previewState.value = DocumentPreviewState(
            document = doc,
            isLoading = true,
            initialPage = targetPage,
            sheetFilter = sheetFilter,
        )
        viewModelScope.launch {
            val file = workspaceRepo.resolveDocumentFile(doc)
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val wsDir = workspaceRepo.workspaceDir(doc.workspaceId)
                    val ext = doc.extension.lowercase()
                    when {
                        ext == "pdf" -> {
                            val totalPages = PdfEngine.getPageCount(file)
                            val pagesToRender = maxOf(20, targetPage + 2).let { wanted ->
                                if (totalPages > 0) minOf(wanted, totalPages) else wanted
                            }
                            val pages = PdfEngine.renderPreviewPages(file, maxPages = pagesToRender, targetWidthPx = 1080)
                            val text = PdfEngine.readPages(app, file, 1, maxOf(5, targetPage))
                            DocumentPreviewState(
                                document = doc,
                                isLoading = false,
                                textContent = text,
                                pdfPages = pages,
                                totalPdfPages = if (totalPages > 0) totalPages else pages.size,
                                initialPage = targetPage,
                            )
                        }
                        ext in setOf("png", "jpg", "jpeg", "webp", "bmp", "gif") -> {
                            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            BitmapFactory.decodeFile(file.absolutePath, bounds)
                            val bmp = PdfEngine.decodeAndProcessScanBitmap(
                                file = file,
                                extraRotateDeg = 0,
                                filterMode = ScanFilterMode.ORIGINAL,
                                maxDim = 2048,
                            ) ?: throw IllegalStateException("Cannot decode image")
                            val dims = if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                                bounds.outWidth to bounds.outHeight
                            } else {
                                bmp.width to bmp.height
                            }
                            DocumentPreviewState(
                                document = doc,
                                isLoading = false,
                                imageBitmap = bmp,
                                imageDimensions = dims,
                            )
                        }
                        ext == "pptx" -> {
                            val slides = PptxProEngine.parsePptxForPreview(file)
                            val cliRes = cliExecutor.execute("office markdown \"${doc.fileName}\"", wsDir)
                            val txt = if (cliRes.exitCode == 0) cliRes.stdout else cliRes.stderr
                            DocumentPreviewState(
                                document = doc,
                                isLoading = false,
                                textContent = txt,
                                slideCards = slides,
                            )
                        }
                        ext == "xlsx" || ext == "xlsm" -> {
                            val structured = runCatching {
                                KotlinOoxmlEngine.readXlsxStructured(file, sheetSelector = sheetFilter, maxRows = 250)
                            }.getOrDefault(emptyList())
                            val charts = runCatching {
                                XlsxProEngine.parseChartsForPreview(file)
                            }.getOrDefault(emptyList())
                            val cliRes = if (!sheetFilter.isNullOrBlank()) {
                                cliExecutor.execute("office xlsx read \"${doc.fileName}\" --sheet \"${sheetFilter}\"", wsDir)
                            } else {
                                cliExecutor.execute("office markdown \"${doc.fileName}\"", wsDir)
                            }
                            val txt = if (cliRes.exitCode == 0) cliRes.stdout else cliRes.stderr
                            DocumentPreviewState(
                                document = doc,
                                isLoading = false,
                                textContent = txt,
                                spreadsheetSheets = structured,
                                xlsxCharts = charts,
                                sheetFilter = sheetFilter,
                            )
                        }
                        ext == "csv" || ext == "tsv" -> {
                            val rawText = runCatching { file.readText().take(180_000) }.getOrDefault("")
                            val delimiter = if (ext == "tsv") '\t' else ','
                            val parsedRows = parseDelimitedTable(rawText, delimiter, maxRows = 250)
                            val sheet = KotlinOoxmlEngine.SpreadsheetSheetPreview(
                                name = doc.fileName,
                                rows = parsedRows,
                            )
                            DocumentPreviewState(
                                document = doc,
                                isLoading = false,
                                textContent = rawText,
                                spreadsheetSheets = if (parsedRows.isNotEmpty()) listOf(sheet) else emptyList(),
                                isRawTextOrCode = true,
                            )
                        }
                        ext in setOf(
                            "txt", "md", "markdown", "json", "xml", "html", "htm",
                            "bas", "vba", "kt", "kts", "py", "rs", "js", "ts", "tsx",
                            "jsx", "yml", "yaml", "sql", "sh", "log", "ini", "cfg", "toml",
                        ) -> {
                            val rawText = runCatching { file.readText().take(180_000) }.getOrDefault("")
                            val codeLang = if (ext in setOf("md", "markdown", "txt")) null else ext.uppercase()
                            DocumentPreviewState(
                                document = doc,
                                isLoading = false,
                                textContent = rawText,
                                codeLanguage = codeLang,
                                isRawTextOrCode = true,
                            )
                        }
                        else -> {
                            val cliRes = cliExecutor.execute("office markdown \"${doc.fileName}\"", wsDir)
                            val txt = if (cliRes.exitCode == 0) cliRes.stdout.trim() else ""
                            if (txt.isNotBlank()) {
                                DocumentPreviewState(doc, isLoading = false, textContent = txt)
                            } else {
                                DocumentPreviewState(
                                    document = doc,
                                    isLoading = false,
                                    isBinaryMetadataOnly = true,
                                )
                            }
                        }
                    }
                }.getOrElse { err ->
                    DocumentPreviewState(
                        document = doc,
                        isLoading = false,
                        error = err.message ?: "Preview failed",
                    )
                }
            }
            _previewState.value = result
        }
    }

    private fun parseDelimitedTable(raw: String, delimiter: Char, maxRows: Int = 250): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val cell = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < raw.length && rows.size < maxRows) {
            val ch = raw[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < raw.length && raw[i + 1] == '"') {
                        cell.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == delimiter && !inQuotes -> {
                    currentRow.add(cell.toString().trim())
                    cell.setLength(0)
                }
                (ch == '\n' || ch == '\r') && !inQuotes -> {
                    if (ch == '\r' && i + 1 < raw.length && raw[i + 1] == '\n') i++
                    currentRow.add(cell.toString().trim())
                    cell.setLength(0)
                    if (currentRow.any { it.isNotEmpty() }) {
                        rows.add(currentRow.toList())
                    }
                    currentRow.clear()
                }
                else -> cell.append(ch)
            }
            i++
        }
        if (cell.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(cell.toString().trim())
            if (currentRow.any { it.isNotEmpty() }) rows.add(currentRow.toList())
        }
        val maxCols = rows.maxOfOrNull { it.size } ?: 0
        return if (maxCols == 0) emptyList() else rows.map { r -> (0 until maxCols).map { r.getOrElse(it) { "" } } }
    }

    fun openFileByNameInActiveWorkspace(rawTarget: String) {
        val clean = rawTarget.trim()
        val (fileName, initialPage, sheetName) = when {
            clean.contains("#p", ignoreCase = true) -> {
                val idx = clean.indexOf("#p", ignoreCase = true)
                val name = clean.substring(0, idx).trim()
                val page = clean.substring(idx + 2).takeWhile { it.isDigit() }.toIntOrNull() ?: 1
                Triple(name, page, null)
            }
            clean.contains('!') -> {
                val idx = clean.indexOf('!')
                val name = clean.substring(0, idx).trim()
                val sheet = clean.substring(idx + 1).trim().takeIf { it.isNotBlank() }
                Triple(name, 1, sheet)
            }
            else -> Triple(clean, 1, null)
        }

        val doc = documents.value.firstOrNull { it.fileName.equals(fileName, ignoreCase = true) }
        if (doc != null) {
            openDocumentPreview(doc, initialPage = initialPage, sheetFilter = sheetName)
        } else {
            viewModelScope.launch {
                val ws = activeWorkspace.value ?: return@launch
                workspaceRepo.syncWorkspaceFiles(ws.id)
                val synced = documents.value.firstOrNull { it.fileName.equals(fileName, ignoreCase = true) }
                if (synced != null) openDocumentPreview(synced, initialPage = initialPage, sheetFilter = sheetName)
                else _statusToast.value = fileName
            }
        }
    }

    fun exportAssistantMessageToDoc(
        markdownContent: String,
        format: String,
        openPreviewAfter: Boolean = true,
    ) {
        val cleanContent = markdownContent.trim()
        if (cleanContent.isBlank()) return
        viewModelScope.launch {
            val ws = activeWorkspace.value ?: workspaceRepo.ensureDefaultWorkspace()
            val strings = appStringsFor(settings.value.appLanguage)
            val ext = if (format.equals("pdf", true)) "pdf" else "docx"
            val rawHeading = cleanContent.lines()
                .firstOrNull { it.trim().isNotEmpty() }
                .orEmpty()
                .replace(Regex("""^[#>*\s]+"""), "")
                .replace(Regex("""[^\p{L}\p{N}_-]+"""), "_")
                .trim('_')
                .take(28)
                .ifBlank { "NexoAI_Note" }
            val stamp = java.text.SimpleDateFormat("HHmmss", java.util.Locale.US).format(java.util.Date())
            val fileName = "${rawHeading}_$stamp.$ext"
            val wsDir = workspaceRepo.workspaceDir(ws.id)
            val outFile = File(wsDir, fileName)

            val createdDoc = withContext(Dispatchers.IO) {
                runCatching {
                    if (ext == "pdf") {
                        PdfEngine.createFromText(
                            context = app,
                            outFile = outFile,
                            markdownOrText = cleanContent,
                            title = rawHeading.replace('_', ' '),
                        )
                    } else {
                        DocxProEngine.createProDocx(
                            markdown = cleanContent,
                            outFile = outFile,
                            presetId = "report",
                            workspaceDir = wsDir,
                        )
                    }
                    workspaceRepo.syncWorkspaceFiles(ws.id, markNewAsAi = true)
                    val doc = workspaceRepo.syncAndListDocuments(ws.id)
                        .firstOrNull { it.fileName.equals(fileName, ignoreCase = true) }
                    if (doc != null) {
                        runCatching { ragRepo.ensureIndexed(doc) }
                    }
                    doc
                }.getOrNull()
            }

            if (createdDoc != null) {
                _statusToast.value = strings.exportedFileToast(createdDoc.fileName)
                if (openPreviewAfter) {
                    openDocumentPreview(createdDoc)
                }
            } else {
                _statusToast.value = "Export failed"
            }
        }
    }

    fun closePreview() {
        _previewState.value = null
    }

    fun createShareOrViewIntent(doc: DocumentEntity, isViewAction: Boolean): Intent? {
        val file = workspaceRepo.resolveDocumentFile(doc)
        if (!file.exists()) return null
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
        return if (isViewAction) {
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, doc.mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = doc.mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            Intent.createChooser(sendIntent, doc.fileName)
        }
    }

    // -------------------------------------------------------------------------
    // Settings mutations
    // -------------------------------------------------------------------------

    fun setDarkMode(enabled: Boolean) = viewModelScope.launch { settingsRepo.setDarkMode(enabled) }
    fun setFontPreset(preset: FontScalePreset) = viewModelScope.launch { settingsRepo.setFontPreset(preset) }
    fun setAppFontFamily(option: AppFontFamilyOption) = viewModelScope.launch { settingsRepo.setAppFontFamily(option) }
    fun setAppFontScale(scale: Float) = viewModelScope.launch { settingsRepo.setAppFontScale(scale) }
    fun setChatFontFamily(option: AppFontFamilyOption) = viewModelScope.launch { settingsRepo.setChatFontFamily(option) }
    fun setChatFontScale(scale: Float) = viewModelScope.launch { settingsRepo.setChatFontScale(scale) }
    fun setChatBackgroundPreset(preset: ChatBackgroundPreset) = viewModelScope.launch { settingsRepo.setChatBackgroundPreset(preset) }
    fun setChatBackgroundOpacity(opacity: Float) = viewModelScope.launch { settingsRepo.setChatBackgroundOpacity(opacity) }
    fun pickCustomChatBackground(uri: Uri) = viewModelScope.launch {
        val ok = settingsRepo.saveCustomChatBackgroundUri(uri)
        if (!ok) _statusToast.value = "Could not load selected image"
    }
    fun setAccentPreset(preset: AccentPreset) = viewModelScope.launch { settingsRepo.setAccentPreset(preset) }
    fun setAutoFallback(enabled: Boolean) = viewModelScope.launch { settingsRepo.setAutoFallbackEnabled(enabled) }
    fun setFallbackChain(chain: List<FallbackRule>) = viewModelScope.launch { settingsRepo.setFallbackChain(chain) }
    fun setResponseLanguage(lang: String) = viewModelScope.launch { settingsRepo.setResponseLanguage(lang) }
    fun setAppLanguage(langCode: String) = viewModelScope.launch { settingsRepo.setAppLanguage(langCode, syncResponseLanguage = true) }
    fun setFastMode(enabled: Boolean) = viewModelScope.launch { settingsRepo.setFastModeEnabled(enabled) }
    fun setAiStylePreset(preset: AiStylePreset) = viewModelScope.launch { settingsRepo.setAiStylePreset(preset) }
    fun setCustomInstructions(text: String) = viewModelScope.launch { settingsRepo.setCustomInstructions(text) }
    fun setAdaptiveLearningEnabled(enabled: Boolean) = viewModelScope.launch { settingsRepo.setAdaptiveLearningEnabled(enabled) }

    fun saveProviderCredentials(
        openCodeZenKey: String,
        geminiKey: String,
        customBaseUrl: String,
        customApiKey: String,
        customModelId: String,
    ) {
        viewModelScope.launch {
            settingsRepo.setProviderCredentials(
                openCodeZenKey = openCodeZenKey,
                geminiKey = geminiKey,
                customBaseUrl = customBaseUrl,
                customApiKey = customApiKey,
                customModelId = customModelId,
            )
            _statusToast.value = "Saved"
        }
    }

    fun wipeAllLocalData() {
        viewModelScope.launch {
            activeTurnJob?.cancel()
            memoryRepo.clearAll()
            workspaceRepo.wipeAllLocalData()
            settingsRepo.clearAllSettings()
            val def = workspaceRepo.ensureDefaultWorkspace()
            settingsRepo.setActiveWorkspace(def.id)
            _activeSessionId.value = null
            _selectedDocIds.value = emptySet()
            _showSettings.value = false
        }
    }
}
