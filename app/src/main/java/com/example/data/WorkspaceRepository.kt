package com.example.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.db.DocumentDao
import com.example.data.db.DocumentEntity
import com.example.data.db.WorkspaceDao
import com.example.data.db.WorkspaceEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class WorkspaceRepository(
    private val context: Context,
    private val workspaceDao: WorkspaceDao,
    private val documentDao: DocumentDao,
) {
    private val rootDir: File
        get() = File(context.filesDir, "workspaces").apply { mkdirs() }

    fun observeWorkspaces(): Flow<List<WorkspaceEntity>> = workspaceDao.observeAll()

    fun observeDocuments(workspaceId: String): Flow<List<DocumentEntity>> =
        documentDao.observeByWorkspace(workspaceId)

    fun workspaceDir(workspaceId: String): File =
        File(rootDir, workspaceId).apply { mkdirs() }

    fun effectiveWorkspacePath(ws: WorkspaceEntity): String =
        ws.folderPath.ifBlank { workspaceDir(ws.id).absolutePath }

    fun resolveDocumentFile(doc: DocumentEntity): File =
        File(workspaceDir(doc.workspaceId), doc.relativePath)

    suspend fun ensureDefaultWorkspace(): WorkspaceEntity = withContext(Dispatchers.IO) {
        val existing = workspaceDao.getAll()
        if (existing.isNotEmpty()) {
            existing.forEach { workspaceDir(it.id) }
            return@withContext existing.first()
        }
        val def = WorkspaceEntity(
            id = "default",
            name = "Công việc chung",
            description = "Không gian làm việc mặc định",
        )
        workspaceDao.upsert(def)
        workspaceDir(def.id)
        def
    }

    suspend fun createWorkspace(name: String, description: String = ""): WorkspaceEntity =
        withContext(Dispatchers.IO) {
            val id = "ws_${UUID.randomUUID().toString().take(8)}"
            val ws = WorkspaceEntity(
                id = id,
                name = name.trim().ifBlank { "Workspace mới" },
                description = description.trim(),
            )
            workspaceDao.upsert(ws)
            workspaceDir(id)
            ws
        }

    suspend fun renameWorkspace(workspaceId: String, newName: String) {
        if (newName.isBlank()) return
        workspaceDao.rename(workspaceId, newName.trim())
    }

    suspend fun deleteWorkspace(workspaceId: String) = withContext(Dispatchers.IO) {
        workspaceDao.deleteById(workspaceId)
        File(rootDir, workspaceId).deleteRecursively()
        ensureDefaultWorkspace()
    }

    suspend fun importUris(workspaceId: String, uris: List<Uri>): List<DocumentEntity> =
        withContext(Dispatchers.IO) {
            val dir = workspaceDir(workspaceId)
            val imported = mutableListOf<DocumentEntity>()
            for (uri in uris) {
                val originalName = queryDisplayName(uri) ?: "document_${System.currentTimeMillis()}"
                val safeName = deduplicateFileName(dir, sanitizeFileName(originalName))
                val outFile = File(dir, safeName)
                val mime = context.contentResolver.getType(uri) ?: guessMimeFromName(safeName)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    outFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                } ?: continue
                val entity = DocumentEntity(
                    id = UUID.randomUUID().toString(),
                    workspaceId = workspaceId,
                    fileName = safeName,
                    relativePath = safeName,
                    mimeType = mime,
                    extension = outFile.extension.lowercase(),
                    sizeBytes = outFile.length(),
                    importedAt = System.currentTimeMillis(),
                    isGeneratedByAi = false,
                )
                documentDao.upsert(entity)
                imported.add(entity)
            }
            if (imported.isNotEmpty()) {
                workspaceDao.touch(workspaceId)
            }
            imported
        }

    suspend fun importDirectoryTree(workspaceId: String, treeUri: Uri): List<DocumentEntity> =
        withContext(Dispatchers.IO) {
            val dir = workspaceDir(workspaceId)
            val imported = mutableListOf<DocumentEntity>()
            val formattedPath = formatTreeUriPath(treeUri)
            runCatching {
                workspaceDao.updateFolderLocation(
                    id = workspaceId,
                    folderPath = formattedPath,
                    folderTreeUri = treeUri.toString(),
                )
            }
            val rootDocId = runCatching { android.provider.DocumentsContract.getTreeDocumentId(treeUri) }
                .getOrElse {
                    runCatching { android.provider.DocumentsContract.getDocumentId(treeUri) }.getOrNull()
                }
                ?: return@withContext emptyList()

            val projection = arrayOf(
                android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE,
            )
            val pendingDirs = ArrayDeque<Pair<String, Int>>()
            val visitedDirs = HashSet<String>()
            pendingDirs.add(rootDocId to 0)
            val maxFiles = 150

            while (pendingDirs.isNotEmpty() && imported.size < maxFiles) {
                val (currentDocId, depth) = pendingDirs.removeFirst()
                if (!visitedDirs.add(currentDocId)) continue

                val childrenUri = runCatching {
                    android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, currentDocId)
                }.getOrNull() ?: continue

                runCatching {
                    context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                        val idCol = cursor.getColumnIndex(android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                        val nameCol = cursor.getColumnIndex(android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                        val mimeCol = cursor.getColumnIndex(android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE)

                        while (cursor.moveToNext() && imported.size < maxFiles) {
                            val docId = if (idCol >= 0) cursor.getString(idCol) else null
                            val displayName = if (nameCol >= 0) cursor.getString(nameCol) else null
                            if (docId.isNullOrBlank() || displayName.isNullOrBlank()) continue

                            val rawMime = if (mimeCol >= 0) cursor.getString(mimeCol) else null
                            if (rawMime == android.provider.DocumentsContract.Document.MIME_TYPE_DIR) {
                                if (depth < 2) {
                                    pendingDirs.add(docId to (depth + 1))
                                }
                                continue
                            }

                            runCatching {
                                val fileUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                                val safeName = deduplicateFileName(dir, sanitizeFileName(displayName))
                                val outFile = File(dir, safeName)
                                val mime = rawMime?.takeIf { it.isNotBlank() } ?: guessMimeFromName(safeName)
                                val copied = context.contentResolver.openInputStream(fileUri)?.use { input ->
                                    outFile.outputStream().use { output ->
                                        input.copyTo(output)
                                    }
                                    true
                                } ?: false
                                if (!copied) {
                                    outFile.delete()
                                    return@runCatching
                                }
                                val entity = DocumentEntity(
                                    id = UUID.randomUUID().toString(),
                                    workspaceId = workspaceId,
                                    fileName = safeName,
                                    relativePath = safeName,
                                    mimeType = mime,
                                    extension = outFile.extension.lowercase(),
                                    sizeBytes = outFile.length(),
                                    importedAt = System.currentTimeMillis(),
                                    isGeneratedByAi = false,
                                )
                                documentDao.upsert(entity)
                                imported.add(entity)
                            }
                        }
                    }
                }
            }
            if (imported.isNotEmpty()) {
                workspaceDao.touch(workspaceId)
            }
            imported
        }

    suspend fun syncWorkspaceFiles(workspaceId: String, markNewAsAi: Boolean = false): List<DocumentEntity> =
        withContext(Dispatchers.IO) {
            val dir = workspaceDir(workspaceId)
            val diskFiles = dir.listFiles()?.filter { it.isFile && !it.name.startsWith(".tmp_") }.orEmpty()
            val dbDocs = documentDao.getByWorkspace(workspaceId)
            val byName = dbDocs.associateBy { it.fileName }
            val newlyAdded = mutableListOf<DocumentEntity>()

            for (file in diskFiles) {
                val existing = byName[file.name]
                if (existing == null) {
                    val doc = DocumentEntity(
                        id = UUID.randomUUID().toString(),
                        workspaceId = workspaceId,
                        fileName = file.name,
                        relativePath = file.name,
                        mimeType = guessMimeFromName(file.name),
                        extension = file.extension.lowercase(),
                        sizeBytes = file.length(),
                        importedAt = System.currentTimeMillis(),
                        isGeneratedByAi = markNewAsAi,
                    )
                    documentDao.upsert(doc)
                    newlyAdded.add(doc)
                } else if (existing.sizeBytes != file.length()) {
                    documentDao.upsert(existing.copy(sizeBytes = file.length()))
                }
            }
            val diskNames = diskFiles.map { it.name }.toSet()
            for (doc in dbDocs) {
                if (doc.fileName !in diskNames) {
                    documentDao.deleteById(doc.id)
                }
            }
            newlyAdded
        }

    suspend fun syncAndListDocuments(workspaceId: String): List<DocumentEntity> = withContext(Dispatchers.IO) {
        syncWorkspaceFiles(workspaceId)
        documentDao.getByWorkspace(workspaceId)
    }

    suspend fun setDocumentTemplate(doc: DocumentEntity, isTemplate: Boolean) {
        documentDao.setTemplate(doc.id, isTemplate)
    }

    suspend fun getDocumentsByIds(ids: List<String>): List<DocumentEntity> {
        if (ids.isEmpty()) return emptyList()
        return documentDao.getByIds(ids)
    }

    suspend fun renameDocument(doc: DocumentEntity, newNameRaw: String): Boolean = withContext(Dispatchers.IO) {
        val dir = workspaceDir(doc.workspaceId)
        val sanitized = sanitizeFileName(newNameRaw)
        val withExt = if (sanitized.contains('.') || doc.extension.isBlank()) {
            sanitized
        } else {
            "$sanitized.${doc.extension}"
        }
        val oldFile = File(dir, doc.relativePath)
        val newFile = File(dir, withExt)
        if (newFile.exists() && newFile != oldFile) return@withContext false
        if (oldFile.exists() && !oldFile.renameTo(newFile)) return@withContext false
        documentDao.rename(doc.id, withExt)
        true
    }

    suspend fun deleteDocument(doc: DocumentEntity) = withContext(Dispatchers.IO) {
        resolveDocumentFile(doc).delete()
        documentDao.deleteById(doc.id)
    }

    suspend fun wipeAllLocalData() = withContext(Dispatchers.IO) {
        workspaceDao.clearAll()
        rootDir.deleteRecursively()
        ensureDefaultWorkspace()
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
            }
        }.getOrNull()
    }

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw.replace(Regex("""[/\\:*?"<>|]"""), "_").trim()
        return cleaned.ifBlank { "file_${System.currentTimeMillis()}" }
    }

    private fun deduplicateFileName(dir: File, name: String): String {
        var candidate = File(dir, name)
        if (!candidate.exists()) return name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var counter = 1
        while (candidate.exists()) {
            val next = "${base}_($counter)$ext"
            candidate = File(dir, next)
            counter++
        }
        return candidate.name
    }

    companion object {
        fun formatTreeUriPath(treeUri: Uri): String {
            val rawDocId = runCatching { android.provider.DocumentsContract.getTreeDocumentId(treeUri) }
                .getOrElse {
                    runCatching { android.provider.DocumentsContract.getDocumentId(treeUri) }.getOrNull()
                }
            if (!rawDocId.isNullOrBlank()) {
                return when {
                    rawDocId.startsWith("raw:") -> rawDocId.removePrefix("raw:")
                    rawDocId.startsWith("primary:") -> {
                        val rel = rawDocId.removePrefix("primary:").trimStart('/')
                        if (rel.isEmpty()) "/storage/emulated/0" else "/storage/emulated/0/$rel"
                    }
                    rawDocId.startsWith("home:") -> {
                        val rel = rawDocId.removePrefix("home:").trimStart('/')
                        if (rel.isEmpty()) "/storage/emulated/0/Documents" else "/storage/emulated/0/Documents/$rel"
                    }
                    ':' in rawDocId -> {
                        val volume = rawDocId.substringBefore(':').trim()
                        val rel = rawDocId.substringAfter(':').trimStart('/')
                        when {
                            volume.isEmpty() -> "/$rel"
                            rel.isEmpty() -> "/storage/$volume"
                            else -> "/storage/$volume/$rel"
                        }
                    }
                    else -> rawDocId
                }
            }
            val decoded = Uri.decode(treeUri.lastPathSegment ?: treeUri.path ?: treeUri.toString())
            return decoded.ifBlank { treeUri.toString() }
        }

        fun guessMimeFromName(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
            "pdf" -> "application/pdf"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "doc" -> "application/msword"
            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "xls" -> "application/vnd.ms-excel"
            "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            "ppt" -> "application/vnd.ms-powerpoint"
            "csv" -> "text/csv"
            "md" -> "text/markdown"
            "txt" -> "text/plain"
            else -> "application/octet-stream"
        }
    }
}
