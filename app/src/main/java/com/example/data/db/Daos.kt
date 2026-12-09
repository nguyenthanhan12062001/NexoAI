package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkspaceDao {
    @Query("SELECT * FROM workspaces ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<WorkspaceEntity>>

    @Query("SELECT * FROM workspaces ORDER BY updatedAt DESC")
    suspend fun getAll(): List<WorkspaceEntity>

    @Query("SELECT * FROM workspaces WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): WorkspaceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(workspace: WorkspaceEntity)

    @Query("UPDATE workspaces SET name = :name, updatedAt = :updatedAt WHERE id = :id")
    suspend fun rename(id: String, name: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE workspaces SET folderPath = :folderPath, folderTreeUri = :folderTreeUri, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateFolderLocation(
        id: String,
        folderPath: String,
        folderTreeUri: String,
        updatedAt: Long = System.currentTimeMillis(),
    )

    @Query("UPDATE workspaces SET updatedAt = :updatedAt WHERE id = :id")
    suspend fun touch(id: String, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM workspaces WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM workspaces")
    suspend fun clearAll()
}

@Dao
interface DocumentDao {
    @Query("SELECT * FROM documents WHERE workspaceId = :workspaceId ORDER BY isTemplate DESC, importedAt DESC")
    fun observeByWorkspace(workspaceId: String): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE workspaceId = :workspaceId ORDER BY isTemplate DESC, importedAt DESC")
    suspend fun getByWorkspace(workspaceId: String): List<DocumentEntity>

    @Query("SELECT * FROM documents WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<String>): List<DocumentEntity>

    @Query("SELECT * FROM documents WHERE workspaceId = :workspaceId AND fileName = :fileName LIMIT 1")
    suspend fun findByName(workspaceId: String, fileName: String): DocumentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(doc: DocumentEntity)

    @Query("UPDATE documents SET fileName = :newName, relativePath = :newName WHERE id = :id")
    suspend fun rename(id: String, newName: String)

    @Query("UPDATE documents SET isTemplate = :isTemplate WHERE id = :id")
    suspend fun setTemplate(id: String, isTemplate: Boolean)

    @Query("DELETE FROM documents WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface ChatDao {
    @Query("SELECT * FROM chat_sessions WHERE workspaceId = :workspaceId ORDER BY updatedAt DESC")
    fun observeSessions(workspaceId: String): Flow<List<ChatSessionEntity>>

    @Query("SELECT * FROM chat_sessions WHERE id = :sessionId LIMIT 1")
    suspend fun getSession(sessionId: String): ChatSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSession(session: ChatSessionEntity)

    @Query("UPDATE chat_sessions SET title = :title, updatedAt = :updatedAt WHERE id = :sessionId")
    suspend fun updateTitle(sessionId: String, title: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE chat_sessions SET providerId = :providerId, modelId = :modelId, updatedAt = :updatedAt WHERE id = :sessionId")
    suspend fun updateModel(sessionId: String, providerId: String, modelId: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE chat_sessions SET attachedDocIdsJson = :attachedJson, updatedAt = :updatedAt WHERE id = :sessionId")
    suspend fun updateAttachedDocs(sessionId: String, attachedJson: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE chat_sessions SET compactedSummary = :summary, updatedAt = :updatedAt WHERE id = :sessionId")
    suspend fun updateCompactedSummary(sessionId: String, summary: String?, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM chat_sessions WHERE id = :sessionId")
    suspend fun deleteSession(sessionId: String)

    @Query("SELECT * FROM chat_messages WHERE sessionId = :sessionId ORDER BY createdAt ASC")
    fun observeMessages(sessionId: String): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages WHERE sessionId = :sessionId ORDER BY createdAt ASC")
    suspend fun getMessages(sessionId: String): List<ChatMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessage(message: ChatMessageEntity)

    @Query("DELETE FROM chat_messages WHERE sessionId = :sessionId")
    suspend fun deleteMessagesForSession(sessionId: String)

    @Query("DELETE FROM chat_messages WHERE sessionId = :sessionId AND createdAt >= :fromCreatedAt")
    suspend fun deleteMessagesFrom(sessionId: String, fromCreatedAt: Long)
}

@Dao
interface MemoryDao {
    @Query("SELECT * FROM memory_notes ORDER BY importance DESC, updatedAt DESC")
    fun observeAll(): Flow<List<MemoryNoteEntity>>

    @Query("SELECT * FROM memory_notes WHERE scope = 'global' OR (scope = 'workspace' AND workspaceId = :workspaceId) ORDER BY importance DESC, updatedAt DESC")
    suspend fun getRelevantForWorkspace(workspaceId: String): List<MemoryNoteEntity>

    @Query("SELECT * FROM memory_notes WHERE scope = 'style' ORDER BY importance DESC, updatedAt DESC LIMIT :limit")
    suspend fun getStyleNotes(limit: Int = 12): List<MemoryNoteEntity>

    @Query("SELECT * FROM memory_notes WHERE scope = 'style' AND LOWER(topic) = LOWER(:topic) LIMIT 1")
    suspend fun getStyleByTopic(topic: String): MemoryNoteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(note: MemoryNoteEntity)

    @Query("DELETE FROM memory_notes WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM memory_notes")
    suspend fun clearAll()
}

@Dao
interface DocumentChunkDao {
    @Query("SELECT * FROM document_chunks WHERE documentId = :documentId ORDER BY chunkIndex ASC")
    suspend fun getByDocument(documentId: String): List<DocumentChunkEntity>

    @Query("SELECT * FROM document_chunks WHERE workspaceId = :workspaceId")
    suspend fun getByWorkspace(workspaceId: String): List<DocumentChunkEntity>

    @Query("SELECT * FROM document_chunks WHERE documentId IN (:documentIds)")
    suspend fun getByDocuments(documentIds: List<String>): List<DocumentChunkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(chunks: List<DocumentChunkEntity>)

    @Query("DELETE FROM document_chunks WHERE documentId = :documentId")
    suspend fun deleteForDocument(documentId: String)
}

@Dao
interface SkillDao {
    @Query("SELECT * FROM skills ORDER BY isBuiltIn DESC, updatedAt DESC")
    fun observeAll(): Flow<List<SkillEntity>>

    @Query("SELECT * FROM skills ORDER BY isBuiltIn DESC, updatedAt DESC")
    suspend fun getAll(): List<SkillEntity>

    @Query("SELECT * FROM skills WHERE isEnabled = 1 ORDER BY isBuiltIn DESC, updatedAt DESC")
    suspend fun getEnabled(): List<SkillEntity>

    @Query("SELECT * FROM skills WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): SkillEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(skill: SkillEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(skills: List<SkillEntity>)

    @Query("UPDATE skills SET isEnabled = :enabled, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM skills WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface PluginDao {
    @Query("SELECT * FROM plugins ORDER BY isBuiltIn DESC, updatedAt DESC")
    fun observeAll(): Flow<List<PluginEntity>>

    @Query("SELECT * FROM plugins ORDER BY isBuiltIn DESC, updatedAt DESC")
    suspend fun getAll(): List<PluginEntity>

    @Query("SELECT * FROM plugins WHERE isEnabled = 1 ORDER BY isBuiltIn DESC, updatedAt DESC")
    suspend fun getEnabled(): List<PluginEntity>

    @Query("SELECT * FROM plugins WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PluginEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(plugin: PluginEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(plugins: List<PluginEntity>)

    @Query("UPDATE plugins SET isEnabled = :enabled, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM plugins WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface ToolEcosystemDao {
    // Tool configs
    @Query("SELECT * FROM tool_configs")
    fun observeToolConfigs(): Flow<List<ToolConfigEntity>>

    @Query("SELECT * FROM tool_configs")
    suspend fun getAllToolConfigs(): List<ToolConfigEntity>

    @Query("SELECT * FROM tool_configs WHERE toolId = :toolId LIMIT 1")
    suspend fun getToolConfig(toolId: String): ToolConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertToolConfig(config: ToolConfigEntity)

    // File versions
    @Query("SELECT * FROM file_versions WHERE workspaceId = :workspaceId AND fileName = :fileName ORDER BY versionNumber DESC")
    suspend fun getFileVersions(workspaceId: String, fileName: String): List<FileVersionEntity>

    @Query("SELECT * FROM file_versions WHERE workspaceId = :workspaceId ORDER BY createdAt DESC LIMIT :limit")
    fun observeWorkspaceFileVersions(workspaceId: String, limit: Int = 60): Flow<List<FileVersionEntity>>

    @Query("SELECT * FROM file_versions WHERE id = :id LIMIT 1")
    suspend fun getFileVersionById(id: String): FileVersionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFileVersion(version: FileVersionEntity)

    // Execution logs
    @Query("SELECT * FROM tool_execution_logs ORDER BY createdAt DESC LIMIT :limit")
    fun observeRecentLogs(limit: Int = 80): Flow<List<ToolExecutionLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExecutionLog(log: ToolExecutionLogEntity)

    @Query("SELECT * FROM tool_execution_logs WHERE toolId = :toolId ORDER BY createdAt DESC LIMIT 1")
    suspend fun getLastLogForTool(toolId: String): ToolExecutionLogEntity?

    // Workflows
    @Query("SELECT * FROM workflow_runs WHERE workspaceId = :workspaceId ORDER BY updatedAt DESC LIMIT :limit")
    fun observeWorkflowRuns(workspaceId: String, limit: Int = 30): Flow<List<WorkflowRunEntity>>

    @Query("SELECT * FROM workflow_runs WHERE runId = :runId LIMIT 1")
    suspend fun getWorkflowRun(runId: String): WorkflowRunEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWorkflowRun(run: WorkflowRunEntity)

    @Query("SELECT * FROM workflow_tasks WHERE runId = :runId ORDER BY orderIndex ASC")
    suspend fun getWorkflowTasks(runId: String): List<WorkflowTaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWorkflowTask(task: WorkflowTaskEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWorkflowTasks(tasks: List<WorkflowTaskEntity>)

    // Saved pipelines
    @Query("SELECT * FROM saved_pipelines WHERE workspaceId = :workspaceId ORDER BY updatedAt DESC")
    suspend fun getPipelines(workspaceId: String): List<SavedPipelineEntity>

    @Query("SELECT * FROM saved_pipelines WHERE workspaceId = :workspaceId AND LOWER(name) = LOWER(:name) LIMIT 1")
    suspend fun getPipelineByName(workspaceId: String, name: String): SavedPipelineEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPipeline(pipeline: SavedPipelineEntity)

    @Query("DELETE FROM saved_pipelines WHERE id = :id")
    suspend fun deletePipeline(id: String)

    // Local datasets
    @Query("SELECT * FROM local_datasets WHERE workspaceId = :workspaceId ORDER BY updatedAt DESC")
    suspend fun getDatasets(workspaceId: String): List<LocalDatasetEntity>

    @Query("SELECT * FROM local_datasets WHERE workspaceId = :workspaceId AND LOWER(tableName) = LOWER(:tableName) LIMIT 1")
    suspend fun getDatasetByName(workspaceId: String, tableName: String): LocalDatasetEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDataset(dataset: LocalDatasetEntity)

    @Query("DELETE FROM local_datasets WHERE workspaceId = :workspaceId AND LOWER(tableName) = LOWER(:tableName)")
    suspend fun deleteDatasetByName(workspaceId: String, tableName: String)
}

