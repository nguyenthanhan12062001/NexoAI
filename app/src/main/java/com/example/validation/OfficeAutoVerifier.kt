package com.example.validation

import android.content.Context
import com.example.office.PptxProEngine
import com.example.office.XlsxFormulaEngine
import com.example.office.XlsxProEngine
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Locale
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

data class AutoVerifyReport(
    val allPassed: Boolean,
    val summaryText: String,
)

/**
 * Automatic zero-LLM-cost post-mutation verifier for Office documents (XLSX/DOCX/PPTX/PDF).
 * Appends crisp structural & formula integrity feedback right onto tool output so the AI
 * immediately self-heals on errors without wasting extra round-trips when everything is clean.
 */
object OfficeAutoVerifier {

    fun verifyTouchedOfficeFiles(
        appContext: Context?,
        workspaceDir: File,
        touchedFileNames: List<String>,
        existingOutput: String,
    ): AutoVerifyReport {
        if (touchedFileNames.isEmpty()) return AutoVerifyReport(true, "")
        val officeExts = setOf("xlsx", "xlsm", "docx", "pptx", "pdf")
        val candidates = touchedFileNames.distinct()
            .filter { name -> File(name).extension.lowercase(Locale.ROOT) in officeExts }
            .take(3)
        if (candidates.isEmpty()) return AutoVerifyReport(true, "")

        val okNotes = mutableListOf<String>()
        val issues = mutableListOf<String>()

        for (fileName in candidates) {
            val file = runCatching { ValidationEngine.resolveSandboxedPath(workspaceDir, fileName) }.getOrNull()
                ?: continue
            if (!file.exists() || !file.isFile || file.length() == 0L) {
                issues.add("${file.name}: file missing or empty (0 bytes)")
                continue
            }

            when (file.extension.lowercase(Locale.ROOT)) {
                "xlsx", "xlsm" -> {
                    val alreadyAudited = existingOutput.contains("Audit", ignoreCase = true) &&
                        (existingOutput.contains("Formula errors", ignoreCase = true) || existingOutput.contains("lỗi công thức", true))
                    val audit = XlsxFormulaEngine.auditWorkbook(file, recalculate = !alreadyAudited)
                    val struct = runCatching { XlsxProEngine.inspectWorkbookStructure(file) }.getOrNull()
                    if (audit.issues.isNotEmpty()) {
                        issues.add("${file.name}: ${audit.issues.size} formula error(s): ${audit.issues.take(5).joinToString("; ")}")
                    } else if (struct != null && struct.sheets.isEmpty()) {
                        issues.add("${file.name}: workbook contains 0 sheets")
                    } else {
                        val sCount = struct?.sheets?.size ?: 1
                        val cCount = struct?.chartCount ?: 0
                        okNotes.add("${file.name} (${sCount} sheets, ${cCount} charts, 0 formula errors)")
                    }
                }
                "docx" -> {
                    val docxCheck = verifyDocxPackage(file)
                    if (docxCheck != null) issues.add("${file.name}: $docxCheck")
                    else okNotes.add("${file.name} (DOCX XML valid)")
                }
                "pptx" -> {
                    val slides = runCatching { PptxProEngine.parsePptxForPreview(file) }.getOrElse { e ->
                        issues.add("${file.name}: PPTX XML parse error (${e.message})")
                        null
                    }
                    if (slides != null) {
                        if (slides.isEmpty()) issues.add("${file.name}: presentation contains 0 slides")
                        else okNotes.add("${file.name} (${slides.size} slides XML valid)")
                    }
                }
                "pdf" -> {
                    if (appContext != null) {
                        val res = ValidationEngine.validateFileReadableAndValid(appContext, file)
                        if (!res.isValid) {
                            issues.add("${file.name}: ${res.errors.joinToString("; ").ifBlank { res.summary }}")
                        } else {
                            okNotes.add("${file.name} (${res.details["pages"] ?: "?"} pages valid)")
                        }
                    } else {
                        val header = runCatching { file.inputStream().use { ByteArray(4).also { b -> it.read(b) }.toString(Charsets.US_ASCII) } }.getOrDefault("")
                        if (header != "%PDF") issues.add("${file.name}: invalid PDF header")
                        else okNotes.add("${file.name} (PDF header valid)")
                    }
                }
            }
        }

        if (issues.isEmpty() && okNotes.isEmpty()) return AutoVerifyReport(true, "")

        val msg = buildString {
            if (issues.isNotEmpty()) {
                appendLine("[AUTO_VERIFY_WARNING — FIX REQUIRED BEFORE ANSWERING USER]")
                issues.forEach { appendLine("- $it") }
            }
            if (okNotes.isNotEmpty()) {
                append("[Auto-Verify OK: ${okNotes.joinToString(" | ")}]")
            }
        }.trim()

        return AutoVerifyReport(allPassed = issues.isEmpty(), summaryText = msg)
    }

    private fun verifyDocxPackage(file: File): String? = runCatching {
        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(file.inputStream().buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) entries[entry.name] = zis.readBytes()
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        val docXml = entries["word/document.xml"] ?: return "missing word/document.xml"
        if (docXml.isEmpty()) return "word/document.xml is empty"
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(ByteArrayInputStream(docXml))
        null
    }.getOrElse { e -> "corrupt DOCX XML (${e.message})" }
}
