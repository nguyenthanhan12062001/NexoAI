package com.example.data

import com.example.data.db.ChatDao
import com.example.data.db.ChatMessageEntity
import com.example.data.db.ChatSessionEntity
import com.example.data.db.WorkspaceDao
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

class ChatRepository(
    private val chatDao: ChatDao,
    private val workspaceDao: WorkspaceDao,
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun observeSessions(workspaceId: String): Flow<List<ChatSessionEntity>> =
        chatDao.observeSessions(workspaceId)

    fun observeMessages(sessionId: String): Flow<List<ChatMessageEntity>> =
        chatDao.observeMessages(sessionId)

    suspend fun getSession(sessionId: String): ChatSessionEntity? = chatDao.getSession(sessionId)

    suspend fun getMessages(sessionId: String): List<ChatMessageEntity> = chatDao.getMessages(sessionId)

    suspend fun createSession(
        workspaceId: String,
        title: String,
        providerId: String,
        modelId: String,
        attachedDocIds: List<String> = emptyList(),
    ): ChatSessionEntity {
        val session = ChatSessionEntity(
            id = UUID.randomUUID().toString(),
            workspaceId = workspaceId,
            title = title,
            providerId = providerId,
            modelId = modelId,
            attachedDocIdsJson = json.encodeToString(attachedDocIds),
        )
        chatDao.upsertSession(session)
        workspaceDao.touch(workspaceId)
        return session
    }

    suspend fun updateSessionModel(sessionId: String, providerId: String, modelId: String) {
        chatDao.updateModel(sessionId, providerId, modelId)
    }

    suspend fun updateSessionTitle(sessionId: String, title: String) {
        chatDao.updateTitle(sessionId, title.take(60))
    }

    suspend fun updateAttachedDocs(sessionId: String, docIds: List<String>) {
        chatDao.updateAttachedDocs(sessionId, json.encodeToString(docIds.distinct()))
    }

    suspend fun updateCompactedSummary(sessionId: String, summary: String?) {
        chatDao.updateCompactedSummary(sessionId, summary)
    }

    suspend fun upsertMessage(message: ChatMessageEntity) {
        chatDao.upsertMessage(message)
    }

    suspend fun deleteSession(sessionId: String) {
        chatDao.deleteSession(sessionId)
    }

    suspend fun deleteMessagesFrom(sessionId: String, fromCreatedAt: Long) {
        chatDao.deleteMessagesFrom(sessionId, fromCreatedAt)
    }

    fun decodeAttachedDocIds(rawJson: String): List<String> =
        runCatching { json.decodeFromString<List<String>>(rawJson) }.getOrDefault(emptyList())
}
