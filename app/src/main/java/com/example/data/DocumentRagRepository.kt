package com.example.data

import com.example.data.db.DocumentChunkDao
import com.example.data.db.DocumentChunkEntity
import com.example.data.db.DocumentEntity
import com.example.office.OfficeCliExecutor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.text.Normalizer
import java.util.Locale
import kotlin.math.ln

/**
 * Local Document Parse Cache + Offline Hybrid BM25 + Vietnamese-Folded Chunk Retriever.
 * Caches extracted document sections in SQLite keyed by (sizeBytes:lastModified)
 * so repeated reads are instant and queries work across accented & unaccented text.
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
     * Background pre-warming for an entire workspace so opening/asking about files is instant.
     */
    suspend fun prewarmWorkspace(docs: List<DocumentEntity>, maxDocs: Int = 15) = withContext(Dispatchers.IO) {
        if (docs.isEmpty()) return@withContext
        val semaphore = Semaphore(2)
        coroutineScope {
            docs.take(maxDocs).forEach { doc ->
                launch {
                    semaphore.withPermit {
                        runCatching { ensureIndexed(doc) }
                    }
                }
            }
        }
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
     * Hybrid Local Search:
     * 1) Exact lowercase BM25 score
     * 2) Diacritic-folded Vietnamese/Unicode BM25 score (so "bao cao" matches "Báo cáo")
     * 3) Multi-term co-occurrence + title/section match bonus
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

        val rawTerms = tokenizeQuery(query)
        val foldedTerms = tokenizeQuery(foldDiacritics(query))
        if (rawTerms.isEmpty() && foldedTerms.isEmpty()) return@withContext pool.take(topK).map { it to 1.0 }

        val n = pool.size.toDouble()
        val avgLen = pool.map { it.content.length.toDouble() }.average().coerceAtLeast(100.0)
        val k1 = 1.5
        val b = 0.75

        data class PreparedChunk(
            val chunk: DocumentChunkEntity,
            val lowerText: String,
            val foldedText: String,
            val metaFolded: String,
        )

        val prepared = pool.map { c ->
            PreparedChunk(
                chunk = c,
                lowerText = c.content.lowercase(Locale.ROOT),
                foldedText = foldDiacritics(c.content),
                metaFolded = foldDiacritics("${c.fileName} ${c.sectionLabel}"),
            )
        }

        val dfExact = HashMap<String, Int>()
        for (t in rawTerms) dfExact[t] = prepared.count { it.lowerText.contains(t) }

        val dfFolded = HashMap<String, Int>()
        for (t in foldedTerms) dfFolded[t] = prepared.count { it.foldedText.contains(t) }

        val termPairs = rawTerms.zip(foldedTerms.ifEmpty { rawTerms })

        prepared.mapNotNull { item ->
            var score = 0.0
            val dl = item.lowerText.length.toDouble()
            var matchedTerms = 0

            for (i in foldedTerms.indices) {
                val fTerm = foldedTerms[i]
                val rTerm = termPairs.getOrNull(i)?.first ?: fTerm

                val tfExact = countOccurrences(item.lowerText, rTerm).toDouble()
                val tfFolded = countOccurrences(item.foldedText, fTerm).toDouble()
                if (tfExact <= 0.0 && tfFolded <= 0.0 && !item.metaFolded.contains(fTerm)) continue

                matchedTerms++
                if (tfExact > 0.0) {
                    val docFreq = (dfExact[rTerm] ?: 0).toDouble()
                    val idf = ln((n - docFreq + 0.5) / (docFreq + 0.5) + 1.0)
                    val denom = tfExact + k1 * (1.0 - b + b * (dl / avgLen))
                    score += idf * ((tfExact * (k1 + 1.0)) / denom) * 1.15
                }
                if (tfFolded > 0.0) {
                    val docFreq = (dfFolded[fTerm] ?: 0).toDouble()
                    val idf = ln((n - docFreq + 0.5) / (docFreq + 0.5) + 1.0)
                    val denom = tfFolded + k1 * (1.0 - b + b * (dl / avgLen))
                    score += idf * ((tfFolded * (k1 + 1.0)) / denom) * 0.85
                }
                if (item.metaFolded.contains(fTerm)) {
                    score += 0.9
                }
            }

            if (matchedTerms >= 2 && foldedTerms.size >= 2) {
                score *= (1.0 + 0.12 * matchedTerms.coerceAtMost(5))
            }

            if (score > 0.0) item.chunk to score else null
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

    private fun foldDiacritics(input: String): String {
        val decomposed = Normalizer.normalize(input.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return DIACRITIC_REGEX.replace(decomposed, "")
            .replace('đ', 'd')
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

    companion object {
        private val DIACRITIC_REGEX = Regex("""\p{InCombiningDiacriticalMarks}+""")
    }
}
