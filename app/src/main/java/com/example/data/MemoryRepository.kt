package com.example.data

import com.example.data.db.MemoryDao
import com.example.data.db.MemoryNoteEntity
import kotlinx.coroutines.flow.Flow
import java.util.UUID

class MemoryRepository(private val memoryDao: MemoryDao) {

    fun observeAllMemories(): Flow<List<MemoryNoteEntity>> = memoryDao.observeAll()

    suspend fun getPromptMemories(workspaceId: String, limit: Int = 10): List<MemoryNoteEntity> {
        return memoryDao.getRelevantForWorkspace(workspaceId).take(limit)
    }

    suspend fun saveMemory(
        scope: String,
        workspaceId: String,
        topic: String,
        content: String,
        importance: Int = 3,
    ): MemoryNoteEntity {
        val cleanScope = if (scope.lowercase() == "global") "global" else "workspace"
        val cleanWs = if (cleanScope == "global") "" else workspaceId
        val existing = memoryDao.getRelevantForWorkspace(cleanWs)
            .firstOrNull { it.scope == cleanScope && it.topic.equals(topic.trim(), ignoreCase = true) }

        val note = MemoryNoteEntity(
            id = existing?.id ?: UUID.randomUUID().toString(),
            scope = cleanScope,
            workspaceId = cleanWs,
            topic = topic.trim().ifBlank { "Ghi chú" },
            content = content.trim(),
            importance = importance.coerceIn(1, 5),
            updatedAt = System.currentTimeMillis(),
        )
        memoryDao.upsert(note)
        return note
    }

    suspend fun searchMemories(workspaceId: String, query: String): List<MemoryNoteEntity> {
        val all = memoryDao.getRelevantForWorkspace(workspaceId)
        if (query.isBlank()) return all
        val tokens = query.lowercase().split(Regex("""\s+""")).filter { it.length > 1 }
        return all.filter { note ->
            val hay = "${note.topic} ${note.content}".lowercase()
            tokens.any { hay.contains(it) }
        }
    }

    suspend fun deleteMemory(id: String) = memoryDao.deleteById(id)

    suspend fun clearAll() = memoryDao.clearAll()
}
