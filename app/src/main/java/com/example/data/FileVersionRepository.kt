package com.example.data

import android.content.Context
import com.example.data.db.FileVersionEntity
import com.example.data.db.ToolEcosystemDao
import com.example.validation.ValidationEngine
import com.example.validation.ValidationResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.UUID

data class SafeEditOutcome(
    val file: File,
    val createdNew: Boolean,
    val previousVersion: FileVersionEntity?,
    val newVersion: FileVersionEntity?,
    val validation: ValidationResult,
)

class FileVersionRepository(
    private val context: Context?,
    private val dao: ToolEcosystemDao,
) {
    fun observeWorkspaceVersions(workspaceId: String, limit: Int = 60): Flow<List<FileVersionEntity>> =
        dao.observeWorkspaceFileVersions(workspaceId, limit)

    suspend fun getFileVersions(workspaceId: String, fileName: String): List<FileVersionEntity> =
        withContext(Dispatchers.IO) {
            dao.getFileVersions(workspaceId, fileName)
        }

    suspend fun snapshotFile(
        workspaceId: String,
        workspaceDir: File,
        targetFile: File,
        operation: String,
    ): FileVersionEntity? = withContext(Dispatchers.IO) {
        if (!targetFile.exists() || !targetFile.isFile) return@withContext null
        val versionsDir = File(workspaceDir, ".nexo_versions/${sanitizeSegment(targetFile.name)}").apply { mkdirs() }
        val existing = dao.getFileVersions(workspaceId, targetFile.name)
        val sha = sha256(targetFile)
        val latest = existing.firstOrNull()
        if (latest != null && latest.sha256 == sha) {
            return@withContext latest
        }
        val nextNum = (existing.maxOfOrNull { it.versionNumber } ?: 0) + 1
        val bakFileName = "v${nextNum}_${System.currentTimeMillis()}.bak"
        val bakFile = File(versionsDir, bakFileName)
        targetFile.copyTo(bakFile, overwrite = true)

        val relPath = ".nexo_versions/${sanitizeSegment(targetFile.name)}/$bakFileName"
        val entity = FileVersionEntity(
            id = UUID.randomUUID().toString(),
            workspaceId = workspaceId,
            fileName = targetFile.name,
            versionNumber = nextNum,
            backupRelPath = relPath,
            sizeBytes = targetFile.length(),
            sha256 = sha,
            operation = operation,
        )
        dao.insertFileVersion(entity)
        entity
    }

    /**
     * Mandatory Safe File Edit pattern:
     * 1. Snapshot existing file if present.
     * 2. Edit a temporary copy inside workspaceDir.
     * 3. Validate temp copy (ZIP/XML/PDF re-open & integrity check) before commit.
     * 4. Atomically replace original file.
     * 5. Record post-edit version snapshot metadata.
     */
    suspend fun <T> executeSafeEdit(
        workspaceId: String,
        workspaceDir: File,
        targetFile: File,
        operation: String,
        strictSpreadsheetFormulaErrors: Boolean = false,
        editBlock: (workingFile: File) -> T,
    ): Pair<T, SafeEditOutcome> = withContext(Dispatchers.IO) {
        workspaceDir.mkdirs()
        val canonicalTarget = ValidationEngine.resolveSandboxedPath(
            workspaceDir,
            targetFile.relativeToOrSelf(workspaceDir).path,
        )
        val existed = canonicalTarget.exists() && canonicalTarget.isFile
        val prevSnapshot = if (existed) {
            snapshotFile(workspaceId, workspaceDir, canonicalTarget, "before:$operation")
        } else {
            null
        }

        val tempWork = File(
            canonicalTarget.parentFile ?: workspaceDir,
            ".tmp_edit_${UUID.randomUUID().toString().take(8)}_${canonicalTarget.name}",
        )
        try {
            if (existed) {
                canonicalTarget.copyTo(tempWork, overwrite = true)
            }
            val result = editBlock(tempWork)
            val validation = ValidationEngine.validateFileReadableAndValid(
                context = context,
                file = tempWork,
                strictSpreadsheetFormulaErrors = strictSpreadsheetFormulaErrors,
            )
            if (!validation.isValid) {
                tempWork.delete()
                throw IllegalStateException("Safe-edit validation failed (${canonicalTarget.name}): ${validation.errors.joinToString("; ")}")
            }
            atomicReplace(tempWork, canonicalTarget)
            val newSnapshot = snapshotFile(workspaceId, workspaceDir, canonicalTarget, operation)
            val outcome = SafeEditOutcome(
                file = canonicalTarget,
                createdNew = !existed,
                previousVersion = prevSnapshot,
                newVersion = newSnapshot,
                validation = validation,
            )
            result to outcome
        } catch (t: Throwable) {
            if (tempWork.exists()) tempWork.delete()
            throw t
        }
    }

    suspend fun rollbackFile(
        workspaceId: String,
        workspaceDir: File,
        fileName: String,
        targetVersionNumber: Int? = null,
    ): Result<FileVersionEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val targetFile = ValidationEngine.resolveSandboxedPath(workspaceDir, fileName)
            val versions = dao.getFileVersions(workspaceId, fileName)
            if (versions.isEmpty()) {
                throw IllegalStateException("No version history available for '$fileName'")
            }
            val currentSha = if (targetFile.exists()) sha256(targetFile) else ""
            val chosen = if (targetVersionNumber != null) {
                versions.firstOrNull { it.versionNumber == targetVersionNumber }
                    ?: throw IllegalArgumentException("Version v$targetVersionNumber not found for '$fileName'")
            } else {
                versions.firstOrNull { it.sha256 != currentSha } ?: versions.first()
            }
            val backupFile = File(workspaceDir, chosen.backupRelPath)
            if (!backupFile.exists() || !backupFile.isFile) {
                throw IllegalStateException("Backup file missing for version v${chosen.versionNumber}")
            }
            if (targetFile.exists()) {
                snapshotFile(workspaceId, workspaceDir, targetFile, "before:rollback_v${chosen.versionNumber}")
            }
            val tempRestore = File(workspaceDir, ".tmp_restore_${UUID.randomUUID().toString().take(8)}_${targetFile.name}")
            backupFile.copyTo(tempRestore, overwrite = true)
            atomicReplace(tempRestore, targetFile)
            chosen
        }
    }

    private fun atomicReplace(tempFile: File, targetFile: File) {
        targetFile.parentFile?.mkdirs()
        if (targetFile.exists()) {
            targetFile.delete()
        }
        if (!tempFile.renameTo(targetFile)) {
            tempFile.copyTo(targetFile, overwrite = true)
            tempFile.delete()
        }
    }

    private fun sanitizeSegment(raw: String): String =
        raw.replace(Regex("""[^A-Za-z0-9._-]"""), "_").ifBlank { "file" }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                md.update(buf, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
