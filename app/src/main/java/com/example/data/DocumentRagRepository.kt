package com.example.data

import com.example.data.db.DocumentChunkDao
import com.example.data.db.DocumentChunkEntity
import com.example.data.db.DocumentEntity
import com.example.office.OfficeCliExecutor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.ln

/**
 * Local Document Parse Cache + Offline BM25 Chunk Retriever.
 * Caches extracted document sections in SQLite keyed by (sizeBytes:lastModified)
 * so repeated reads are instant and long documents can be queried cleanly without re-parsing.
 */
class DocumentRagRepository(
    private val chunkDao: DocumentChunkDao,
    private val workspaceRepository: WorkspaceRepository,
    private val cliExecutor: OfficeCliExecutor,
) {

    suspend fun ensureIndexed(doc: DocumentEntity): List<DocumentChunkEntity> = withContext(Dispatchers.IO) {
        val file = workspaceRepository.resolveDocumentFile(doc)
        if (!file.exists() || !file.isFile) return@withContext emptyList()

        val sig = "${file.length()}:${file.lastModified()}"
        val existing = chunkDao.getByDocument(doc.id)
        if (existing.isNotEmpty() && existing.first().fileSignature == sig) {
            return@withContext existing
        }

        val wsDir = workspaceRepository.workspaceDir(doc.workspaceId)
        val res = cliExecutor.execute("office markdown \"${doc.fileName}\" --max-chars 120000", wsDir)
        val fullText = if (res.exitCode == 0 && res.stdout.isNotBlank()) {
            res.stdout
        } else {
            val txtRes = cliExecutor.execute("office text \"${doc.fileName}\" --max-chars 120000", wsDir)
            txtRes.stdout
        }
        if (fullText.isBlank()) return@withContext emptyList()

        val chunks = splitIntoChunks(fullText, doc, sig)
        chunkDao.deleteForDocument(doc.id)
        if (chunks.isNotEmpty()) {
            chunkDao.upsertAll(chunks)
        }
        chunks
    }

    /**
     * Reads cached document markdown/text instantly if file signature hasn't changed,
     * otherwise indexes and returns the reconstructed content.
     */
    suspend fun getCachedContentOrParse(doc: DocumentEntity, maxChars: Int = 8_000): String {
        val chunks = ensureIndexed(doc)
        if (chunks.isEmpty()) return ""
        val sb = StringBuilder()
        for (c in chunks) {
            if (sb.length + c.content.length > maxChars) {
                val remain = maxChars - sb.length
                if (remain > 80) sb.append(c.content.take(remain)).append("...")
                break
            }
            sb.appendLine("[${c.sectionLabel}]")
            sb.appendLine(c.content)
            sb.appendLine()
        }
        return sb.toString().trim()
    }

    /**
     * Offline BM25 keyword retrieval across attached docs or entire workspace.
     */
    suspend fun searchTopChunks(
        workspaceId: String,
        query: String,
        preferredDocIds: List<String> = emptyList(),
        topK: Int = 5,
    ): List<Pair<DocumentChunkEntity, Double>> = withContext(Dispatchers.IO) {
        val pool = if (preferredDocIds.isNotEmpty()) {
            chunkDao.getByDocuments(preferredDocIds)
        } else {
            chunkDao.getByWorkspace(workspaceId)
        }
        if (pool.isEmpty()) return@withContext emptyList()

        val terms = tokenizeQuery(query)
        if (terms.isEmpty()) return@withContext pool.take(topK).map { it to 1.0 }

        val n = pool.size.toDouble()
        val avgLen = pool.map { it.content.length.toDouble() }.average().coerceAtLeast(100.0)
        val k1 = 1.5
        val b = 0.75

        val df = HashMap<String, Int>()
        val lowerPool = pool.map { it to it.content.lowercase(Locale.ROOT) }
        for (term in terms) {
            df[term] = lowerPool.count { (_, txt) -> txt.contains(term) }
        }

        lowerPool.mapNotNull { (chunk, txt) ->
            var score = 0.0
            val dl = txt.length.toDouble()
            for (term in terms) {
                val tf = countOccurrences(txt, term).toDouble()
                if (tf <= 0.0) continue
                val docFreq = (df[term] ?: 0).toDouble()
                val idf = ln((n - docFreq + 0.5) / (docFreq + 0.5) + 1.0)
                val denom = tf + k1 * (1.0 - b + b * (dl / avgLen))
                score += idf * ((tf * (k1 + 1.0)) / denom)
            }
            if (score > 0.0) chunk to score else null
        }
            .sortedByDescending { it.second }
            .take(topK)
    }

    private fun splitIntoChunks(
        fullText: String,
        doc: DocumentEntity,
        signature: String,
    ): List<DocumentChunkEntity> {
        val maxChunkChars = 1600
        val chunks = mutableListOf<DocumentChunkEntity>()
        var currentSection = doc.extension.uppercase().ifBlank { "DOC" }
        val buffer = StringBuilder()

        fun flush() {
            val text = buffer.toString().trim()
            if (text.isNotEmpty()) {
                chunks.add(
                    DocumentChunkEntity(
                        id = "${doc.id}_${chunks.size}",
                        documentId = doc.id,
                        workspaceId = doc.workspaceId,
                        fileName = doc.fileName,
                        chunkIndex = chunks.size,
                        sectionLabel = currentSection,
                        content = text,
                        fileSignature = signature,
                    ),
                )
            }
            buffer.setLength(0)
        }

        for (line in fullText.lines()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("=== Page ") || trimmed.startsWith("## Sheet:") || trimmed.startsWith("## Slide ")) {
                if (buffer.isNotEmpty()) flush()
                currentSection = trimmed.removePrefix("===").removeSuffix("===").removePrefix("##").trim()
                continue
            }
            if (buffer.length + line.length + 1 > maxChunkChars && buffer.isNotEmpty()) {
                flush()
            }
            buffer.appendLine(line)
        }
        flush()
        return chunks
    }

    private fun tokenizeQuery(query: String): List<String> = query
        .lowercase(Locale.ROOT)
        .split(Regex("""[^\p{L}\p{N}]+"""))
        .filter { it.length >= 2 }
        .distinct()

    private fun countOccurrences(haystack: String, needle: String): Int {
        var count = 0
        var idx = 0
        while (true) {
            idx = haystack.indexOf(needle, idx)
            if (idx < 0) break
            count++
            idx += needle.length
        }
        return count
    }
}
