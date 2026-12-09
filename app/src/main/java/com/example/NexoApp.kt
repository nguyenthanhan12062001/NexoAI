package com.example

import android.app.Application
import com.example.agent.AgentEngine
import com.example.agent.WorkflowOrchestrator
import com.example.automation.AutomationEngine
import com.example.data.ChatRepository
import com.example.data.DataTransformationEngine
import com.example.data.DocumentRagRepository
import com.example.data.FileVersionRepository
import com.example.data.MemoryRepository
import com.example.data.SettingsRepository
import com.example.data.SkillPluginRepository
import com.example.data.WorkspaceRepository
import com.example.data.db.AppDatabase
import com.example.llm.FallbackManager
import com.example.llm.KiloCatalogService
import com.example.llm.OpenAiCompatClient
import com.example.office.OfficeCliExecutor
import com.example.office.PdfEngine
import com.example.tools.BuiltinToolRegistrar
import com.example.tools.ToolExecutionManager
import com.example.tools.ToolRegistry
import com.example.update.AppUpdater
import com.example.web.WebFetcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class NexoApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var database: AppDatabase
        private set
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var workspaceRepository: WorkspaceRepository
        private set
    lateinit var chatRepository: ChatRepository
        private set
    lateinit var memoryRepository: MemoryRepository
        private set
    lateinit var skillPluginRepository: SkillPluginRepository
        private set
    lateinit var documentRagRepository: DocumentRagRepository
        private set
    lateinit var fileVersionRepository: FileVersionRepository
        private set
    lateinit var dataTransformationEngine: DataTransformationEngine
        private set
    lateinit var automationEngine: AutomationEngine
        private set
    lateinit var toolRegistry: ToolRegistry
        private set
    lateinit var toolExecutionManager: ToolExecutionManager
        private set
    lateinit var workflowOrchestrator: WorkflowOrchestrator
        private set
    lateinit var okHttpClient: OkHttpClient
        private set
    lateinit var kiloCatalogService: KiloCatalogService
        private set
    lateinit var officeCliExecutor: OfficeCliExecutor
        private set
    lateinit var webFetcher: WebFetcher
        private set
    lateinit var agentEngine: AgentEngine
        private set
    lateinit var appUpdater: AppUpdater
        private set

    override fun onCreate() {
        super.onCreate()
        runCatching { PdfEngine.ensureInitialized(this) }

        database = AppDatabase.getInstance(this)
        val ecosystemDao = database.toolEcosystemDao()
        settingsRepository = SettingsRepository(this)
        workspaceRepository = WorkspaceRepository(
            context = this,
            workspaceDao = database.workspaceDao(),
            documentDao = database.documentDao(),
        )
        chatRepository = ChatRepository(
            chatDao = database.chatDao(),
            workspaceDao = database.workspaceDao(),
        )
        memoryRepository = MemoryRepository(database.memoryDao())
        skillPluginRepository = SkillPluginRepository(
            skillDao = database.skillDao(),
            pluginDao = database.pluginDao(),
        )
        appScope.launch {
            runCatching { skillPluginRepository.ensureBuiltInSeeds() }
        }

        okHttpClient = OkHttpClient.Builder()
            .connectionPool(ConnectionPool(5, 5, TimeUnit.MINUTES))
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(240, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        fileVersionRepository = FileVersionRepository(this, ecosystemDao)
        officeCliExecutor = OfficeCliExecutor(this, fileVersionRepository)
        webFetcher = WebFetcher(okHttpClient)
        dataTransformationEngine = DataTransformationEngine(ecosystemDao, fileVersionRepository)
        automationEngine = AutomationEngine(this, dataTransformationEngine, fileVersionRepository)

        toolRegistry = ToolRegistry(ecosystemDao)
        toolExecutionManager = ToolExecutionManager(toolRegistry, ecosystemDao)
        workflowOrchestrator = WorkflowOrchestrator(ecosystemDao, toolExecutionManager)

        kiloCatalogService = KiloCatalogService(okHttpClient)
        val openAiClient = OpenAiCompatClient(okHttpClient, toolRegistry)
        val fallbackManager = FallbackManager(openAiClient)
        documentRagRepository = DocumentRagRepository(
            chunkDao = database.documentChunkDao(),
            workspaceRepository = workspaceRepository,
            cliExecutor = officeCliExecutor,
        )
        appUpdater = AppUpdater(this, okHttpClient)

        val subAgentEngine = com.example.agent.SubAgentEngine(
            settingsRepository = settingsRepository,
            fallbackManager = fallbackManager,
            executionManager = toolExecutionManager,
        )

        agentEngine = AgentEngine(
            context = this,
            chatRepository = chatRepository,
            workspaceRepository = workspaceRepository,
            settingsRepository = settingsRepository,
            fallbackManager = fallbackManager,
            officeCli = officeCliExecutor,
            memoryRepository = memoryRepository,
            documentRagRepository = documentRagRepository,
            webFetcher = webFetcher,
            skillPluginRepository = skillPluginRepository,
            httpClient = okHttpClient,
            toolRegistry = toolRegistry,
            toolExecutionManager = toolExecutionManager,
            subAgentEngine = subAgentEngine,
        )

        BuiltinToolRegistrar.registerAll(
            registry = toolRegistry,
            appContext = this,
            officeCli = officeCliExecutor,
            memoryRepository = memoryRepository,
            webFetcher = webFetcher,
            skillPluginRepository = skillPluginRepository,
            httpClient = okHttpClient,
            fileVersionRepository = fileVersionRepository,
            dataTransformationEngine = dataTransformationEngine,
            automationEngine = automationEngine,
            workflowOrchestratorProvider = { workflowOrchestrator },
            onTaskPlanUpdated = { goal, tasks -> agentEngine.updateTaskPlan(goal, tasks) },
            subAgentEngineProvider = { subAgentEngine },
            documentRagRepository = documentRagRepository,
        )
    }
}
