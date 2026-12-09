package com.example.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "workspaces")
data class WorkspaceEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String = "",
    val folderPath: String = "",
    val folderTreeUri: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "documents",
    foreignKeys = [
        ForeignKey(
            entity = WorkspaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["workspaceId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("workspaceId")],
)
data class DocumentEntity(
    @PrimaryKey val id: String,
    val workspaceId: String,
    val fileName: String,
    val relativePath: String,
    val mimeType: String,
    val extension: String,
    val sizeBytes: Long,
    val pageOrSheetCount: Int = 0,
    val importedAt: Long = System.currentTimeMillis(),
    val isGeneratedByAi: Boolean = false,
    val isTemplate: Boolean = false,
)

@Entity(
    tableName = "chat_sessions",
    foreignKeys = [
        ForeignKey(
            entity = WorkspaceEntity::class,
            parentColumns = ["id"],
            childColumns = ["workspaceId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("workspaceId")],
)
data class ChatSessionEntity(
    @PrimaryKey val id: String,
    val workspaceId: String,
    val title: String,
    val providerId: String,
    val modelId: String,
    val attachedDocIdsJson: String = "[]",
    val compactedSummary: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "chat_messages",
    foreignKeys = [
        ForeignKey(
            entity = ChatSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("sessionId")],
)
data class ChatMessageEntity(
    @PrimaryKey val id: String,
    val sessionId: String,
    val role: String, // "user", "assistant", "tool", "system"
    val content: String,
    val thinking: String? = null,
    val providerId: String? = null,
    val modelId: String? = null,
    val toolCallsJson: String? = null,
    val toolCallId: String? = null,
    val toolName: String? = null,
    val reasoningDetailsJson: String? = null,
    val cachedTokens: Int = 0,
    val isError: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)

/**
 * Local 2-tier long-term AI memory:
 * - scope = "global": user preferences, writing style, formatting rules across all workspaces
 * - scope = "workspace": facts, KPIs, terminology, conclusions tied to a specific workspaceId
 */
@Entity(
    tableName = "memory_notes",
    indices = [Index("scope"), Index("workspaceId")],
)
data class MemoryNoteEntity(
    @PrimaryKey val id: String,
    val scope: String, // "global" or "workspace"
    val workspaceId: String = "",
    val topic: String,
    val content: String,
    val importance: Int = 3, // 1..5
    val updatedAt: Long = System.currentTimeMillis(),
)

/**
 * Local Document Parse Cache + Chunk Index for fast offline BM25 RAG retrieval.
 */
@Entity(
    tableName = "document_chunks",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("documentId"), Index("workspaceId")],
)
data class DocumentChunkEntity(
    @PrimaryKey val id: String,
    val documentId: String,
    val workspaceId: String,
    val fileName: String,
    val chunkIndex: Int,
    val sectionLabel: String, // e.g., "Page 3" or "Sheet: DoanhThu" or "Section 1"
    val content: String,
    val fileSignature: String, // "$sizeBytes:$lastModified" for instant cache validation
    val updatedAt: Long = System.currentTimeMillis(),
)

/**
 * Modular AI Skill (prompt playbook / .md / SKILL.md instruction package) stored locally in Room.
 */
@Entity(
    tableName = "skills",
    indices = [Index("isEnabled")],
)
data class SkillEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String = "",
    val promptInstructions: String,
    val triggerHint: String = "",
    val isEnabled: Boolean = true,
    val isBuiltIn: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
)

/**
 * Custom HTTP/REST API Plugin exposed to the AI via `plugin_call`.
 */
@Entity(
    tableName = "plugins",
    indices = [Index("isEnabled")],
)
data class PluginEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String = "",
    val baseUrl: String,
    val method: String = "GET", // GET or POST
    val headersJson: String = "{}",
    val defaultParamsJson: String = "{}",
    val isEnabled: Boolean = true,
    val isBuiltIn: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "tool_configs")
data class ToolConfigEntity(
    @PrimaryKey val toolId: String,
    val isEnabled: Boolean = true,
    val lastStatus: String = "READY",
    val lastError: String? = null,
    val lastRunAt: Long = 0L,
    val runCount: Int = 0,
)

@Entity(
    tableName = "file_versions",
    indices = [Index("workspaceId"), Index("fileName")],
)
data class FileVersionEntity(
    @PrimaryKey val id: String,
    val workspaceId: String,
    val fileName: String,
    val versionNumber: Int,
    val backupRelPath: String,
    val sizeBytes: Long,
    val sha256: String,
    val operation: String,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "tool_execution_logs",
    indices = [Index("sessionId"), Index("toolId"), Index("createdAt")],
)
data class ToolExecutionLogEntity(
    @PrimaryKey val executionId: String,
    val sessionId: String = "",
    val workspaceId: String = "",
    val toolId: String,
    val category: String,
    val status: String, // COMPLETED | FAILED | WAITING_FOR_APPROVAL | CANCELLED
    val durationMs: Long = 0L,
    val inputSummary: String = "",
    val outputSummary: String = "",
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "workflow_runs",
    indices = [Index("workspaceId"), Index("sessionId"), Index("status")],
)
data class WorkflowRunEntity(
    @PrimaryKey val runId: String,
    val workspaceId: String,
    val sessionId: String = "",
    val goal: String,
    val status: String, // PENDING | RUNNING | COMPLETED | FAILED | CANCELLED | RETRYING | WAITING_FOR_APPROVAL
    val currentStepId: String? = null,
    val errorSummary: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "workflow_tasks",
    foreignKeys = [
        ForeignKey(
            entity = WorkflowRunEntity::class,
            parentColumns = ["runId"],
            childColumns = ["runId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("runId")],
)
data class WorkflowTaskEntity(
    @PrimaryKey val id: String,
    val runId: String,
    val taskId: String,
    val orderIndex: Int = 0,
    val title: String,
    val toolId: String = "",
    val argsJson: String = "{}",
    val dependsOnJson: String = "[]",
    val status: String = "PENDING",
    val retryCount: Int = 0,
    val maxRetries: Int = 1,
    val outputText: String = "",
    val errorMessage: String? = null,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "saved_pipelines",
    indices = [Index("workspaceId"), Index("name")],
)
data class SavedPipelineEntity(
    @PrimaryKey val id: String,
    val workspaceId: String,
    val name: String,
    val description: String = "",
    val kind: String = "data_transform", // data_transform | automation
    val stepsJson: String = "[]",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "local_datasets",
    indices = [Index("workspaceId"), Index("tableName")],
)
data class LocalDatasetEntity(
    @PrimaryKey val id: String,
    val workspaceId: String,
    val tableName: String,
    val sourceFile: String = "",
    val columnsJson: String = "[]",
    val rowsJson: String = "[]",
    val rowCount: Int = 0,
    val updatedAt: Long = System.currentTimeMillis(),
)
