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

