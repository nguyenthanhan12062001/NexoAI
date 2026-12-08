package com.example

import android.app.Application
import com.example.agent.AgentEngine
import com.example.data.ChatRepository
import com.example.data.DocumentRagRepository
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
        PdfEngine.ensureInitialized(this)

        database = AppDatabase.getInstance(this)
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
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()

        kiloCatalogService = KiloCatalogService(okHttpClient)
        val openAiClient = OpenAiCompatClient(okHttpClient)
        val fallbackManager = FallbackManager(openAiClient)
        officeCliExecutor = OfficeCliExecutor(this)
        webFetcher = WebFetcher(okHttpClient)
        documentRagRepository = DocumentRagRepository(
            chunkDao = database.documentChunkDao(),
            workspaceRepository = workspaceRepository,
            cliExecutor = officeCliExecutor,
        )
        appUpdater = AppUpdater(this, okHttpClient)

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
        )
    }
}
