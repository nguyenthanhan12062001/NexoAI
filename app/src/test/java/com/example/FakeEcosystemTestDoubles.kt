package com.example

import android.content.Context
import com.example.data.db.FileVersionEntity
import com.example.data.db.LocalDatasetEntity
import com.example.data.db.MemoryDao
import com.example.data.db.PluginDao
import com.example.data.db.SavedPipelineEntity
import com.example.data.db.SkillDao
import com.example.data.db.ToolConfigEntity
import com.example.data.db.ToolEcosystemDao
import com.example.data.db.ToolExecutionLogEntity
import com.example.data.db.WorkflowRunEntity
import com.example.data.db.WorkflowTaskEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap

class FakeToolEcosystemDao : ToolEcosystemDao {
    private val toolConfigs = ConcurrentHashMap<String, ToolConfigEntity>()
    private val toolConfigsFlow = MutableStateFlow<List<ToolConfigEntity>>(emptyList())

    private val fileVersions = mutableListOf<FileVersionEntity>()
    private val fileVersionsFlow = MutableStateFlow<List<FileVersionEntity>>(emptyList())

    private val logs = mutableListOf<ToolExecutionLogEntity>()
    private val logsFlow = MutableStateFlow<List<ToolExecutionLogEntity>>(emptyList())

    private val workflowRuns = ConcurrentHashMap<String, WorkflowRunEntity>()
    private val workflowRunsFlow = MutableStateFlow<List<WorkflowRunEntity>>(emptyList())
    private val workflowTasks = ConcurrentHashMap<String, WorkflowTaskEntity>()

    private val pipelines = ConcurrentHashMap<String, SavedPipelineEntity>()
    private val datasets = ConcurrentHashMap<String, LocalDatasetEntity>()

    override fun observeToolConfigs(): Flow<List<ToolConfigEntity>> = toolConfigsFlow
    override suspend fun getAllToolConfigs(): List<ToolConfigEntity> = toolConfigs.values.toList()
    override suspend fun getToolConfig(toolId: String): ToolConfigEntity? = toolConfigs[toolId]
    override suspend fun upsertToolConfig(config: ToolConfigEntity) {
        toolConfigs[config.toolId] = config
        toolConfigsFlow.value = toolConfigs.values.toList()
    }

    override suspend fun getFileVersions(workspaceId: String, fileName: String): List<FileVersionEntity> =
        synchronized(fileVersions) {
            fileVersions
                .filter { it.workspaceId == workspaceId && it.fileName == fileName }
                .sortedByDescending { it.versionNumber }
        }

    override fun observeWorkspaceFileVersions(workspaceId: String, limit: Int): Flow<List<FileVersionEntity>> =
        fileVersionsFlow.map { list ->
            list.filter { it.workspaceId == workspaceId }
                .sortedByDescending { it.createdAt }
                .take(limit)
        }

    override suspend fun getFileVersionById(id: String): FileVersionEntity? =
        synchronized(fileVersions) { fileVersions.firstOrNull { it.id == id } }

    override suspend fun insertFileVersion(version: FileVersionEntity) {
        synchronized(fileVersions) {
            fileVersions.removeAll { it.id == version.id }
            fileVersions.add(version)
            fileVersionsFlow.value = fileVersions.toList()
        }
    }

    override fun observeRecentLogs(limit: Int): Flow<List<ToolExecutionLogEntity>> =
        logsFlow.map { list -> list.sortedByDescending { it.createdAt }.take(limit) }

    override suspend fun insertExecutionLog(log: ToolExecutionLogEntity) {
        synchronized(logs) {
            logs.removeAll { it.executionId == log.executionId }
            logs.add(log)
            logsFlow.value = logs.toList()
        }
    }

    override suspend fun getLastLogForTool(toolId: String): ToolExecutionLogEntity? =
        synchronized(logs) { logs.filter { it.toolId == toolId }.maxByOrNull { it.createdAt } }

    override fun observeWorkflowRuns(workspaceId: String, limit: Int): Flow<List<WorkflowRunEntity>> =
        workflowRunsFlow.map { list ->
            list.filter { it.workspaceId == workspaceId }
                .sortedByDescending { it.updatedAt }
                .take(limit)
        }

    override suspend fun getWorkflowRun(runId: String): WorkflowRunEntity? = workflowRuns[runId]
    override suspend fun upsertWorkflowRun(run: WorkflowRunEntity) {
        workflowRuns[run.runId] = run
        workflowRunsFlow.value = workflowRuns.values.toList()
    }

    override suspend fun getWorkflowTasks(runId: String): List<WorkflowTaskEntity> =
        workflowTasks.values.filter { it.runId == runId }.sortedBy { it.orderIndex }

    override suspend fun upsertWorkflowTasks(tasks: List<WorkflowTaskEntity>) {
        tasks.forEach { workflowTasks[it.id] = it }
    }

    override suspend fun upsertWorkflowTask(task: WorkflowTaskEntity) {
        workflowTasks[task.id] = task
    }

    override suspend fun getPipelines(workspaceId: String): List<SavedPipelineEntity> =
        pipelines.values.filter { it.workspaceId == workspaceId }.sortedByDescending { it.updatedAt }

    override suspend fun getPipelineByName(workspaceId: String, name: String): SavedPipelineEntity? =
        pipelines.values.firstOrNull { it.workspaceId == workspaceId && it.name == name }

    override suspend fun upsertPipeline(pipeline: SavedPipelineEntity) {
        pipelines[pipeline.id] = pipeline
    }

    override suspend fun deletePipeline(id: String) {
        pipelines.remove(id)
    }

    override suspend fun getDatasets(workspaceId: String): List<LocalDatasetEntity> =
        datasets.values.filter { it.workspaceId == workspaceId }.sortedByDescending { it.updatedAt }

    override suspend fun getDatasetByName(workspaceId: String, tableName: String): LocalDatasetEntity? =
        datasets.values.firstOrNull { it.workspaceId == workspaceId && it.tableName == tableName }

    override suspend fun upsertDataset(dataset: LocalDatasetEntity) {
        datasets[dataset.id] = dataset
    }

    override suspend fun deleteDatasetByName(workspaceId: String, tableName: String) {
        datasets.values.removeAll { it.workspaceId == workspaceId && it.tableName.equals(tableName, ignoreCase = true) }
    }
}

object TestStubs {
    fun stubContext(): Context = object : android.content.ContextWrapper(null) {}

    fun stubMemoryDao(): MemoryDao = stubInterface()
    fun stubSkillDao(): SkillDao = stubInterface()
    fun stubPluginDao(): PluginDao = stubInterface()

    @Suppress("UNCHECKED_CAST")
    private inline fun <reified T : Any> stubInterface(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            when (method.returnType) {
                List::class.java -> emptyList<Any>()
                Flow::class.java -> MutableStateFlow(emptyList<Any>())
                else -> null
            }
        } as T
}
