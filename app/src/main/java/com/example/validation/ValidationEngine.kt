package com.example.validation

import android.content.Context
import com.example.data.db.WorkflowTaskEntity
import com.example.office.KotlinOoxmlEngine
import com.example.office.PdfEngine
import com.example.office.XlsxFormulaEngine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

data class ValidationResult(
    val isValid: Boolean,
    val summary: String,
    val errors: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
    val details: Map<String, String> = emptyMap(),
)

object ValidationEngine {
    private val json = Json { ignoreUnknownKeys = true }

    fun resolveSandboxedPath(workspaceDir: File, rawPath: String): File {
        val clean = rawPath.trim().removeSurrounding("\"").removeSurrounding("'").replace("\\\"", "\"").replace("\\'", "'").trim()
        if (clean.isBlank()) throw SecurityException("Empty file path is not allowed")
        workspaceDir.mkdirs()
        val base = workspaceDir.absoluteFile.normalize()

        val target = if (File(clean).isAbsolute) {
            File(clean).absoluteFile.normalize()
        } else {
            val relativeClean = clean.replace('\\', '/').removePrefix("./").removePrefix("/")
            File(base, relativeClean).absoluteFile.normalize()
        }

        val basePathStr = base.absolutePath
        val targetPathStr = target.absolutePath

        val isInside = targetPathStr == basePathStr || targetPathStr.startsWith(basePathStr + File.separator)
        if (!isInside) {
            throw SecurityException("Path escapes workspace sandbox: $rawPath (resolved to $targetPathStr outside $basePathStr)")
        }
        return target
    }

    fun validateFileReadableAndValid(
        context: Context?,
        file: File,
        strictSpreadsheetFormulaErrors: Boolean = true,
    ): ValidationResult {
        if (!file.exists()) {
            return ValidationResult(false, "File does not exist: ${file.name}", errors = listOf("File not found: ${file.name}"))
        }
        if (!file.isFile || !file.canRead()) {
            return ValidationResult(false, "File is not readable: ${file.name}", errors = listOf("Unreadable file: ${file.name}"))
        }
        if (file.length() <= 0L) {
            return ValidationResult(false, "File is empty (0 bytes): ${file.name}", errors = listOf("Empty file: ${file.name}"))
        }

        val ext = file.extension.lowercase()
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val details = LinkedHashMap<String, String>()
        details["fileName"] = file.name
        details["sizeBytes"] = file.length().toString()
        details["extension"] = ext

        when (ext) {
            "xlsx", "xlsm" -> {
                val zipEntries = runCatching { readZipEntries(file) }.getOrElse {
                    errors.add("Corrupt ZIP container in ${file.name}: ${it.message}")
                    return ValidationResult(false, "Invalid XLSX archive", errors, warnings, details)
                }
                if (!zipEntries.containsKey("[Content_Types].xml")) errors.add("Missing [Content_Types].xml")
                if (!zipEntries.containsKey("xl/workbook.xml")) errors.add("Missing xl/workbook.xml")
                zipEntries.filterKeys { it.endsWith(".xml", true) || it.endsWith(".rels", true) }.forEach { (path, bytes) ->
                    runCatching { parseXml(bytes) }.onFailure {
                        errors.add("Malformed XML in $path: ${it.message}")
                    }
                }
                val sheets = runCatching { KotlinOoxmlEngine.listXlsxSheets(file) }.getOrDefault(emptyList())
                details["sheetCount"] = sheets.size.toString()
                if (sheets.isEmpty()) errors.add("Workbook contains 0 sheets")

                if (errors.isEmpty()) {
                    val audit = runCatching { XlsxFormulaEngine.auditWorkbook(file, recalculate = false) }.getOrNull()
                    if (audit != null) {
                        details["totalFormulas"] = audit.totalFormulas.toString()
                        details["formulaIssues"] = audit.issues.size.toString()
                        if (audit.issues.isNotEmpty()) {
                            if (strictSpreadsheetFormulaErrors) {
                                errors.addAll(audit.issues)
                            } else {
                                warnings.addAll(audit.issues)
                            }
                        }
                    }
                }
            }
            "docx" -> {
                val zipEntries = runCatching { readZipEntries(file) }.getOrElse {
                    errors.add("Corrupt ZIP container in ${file.name}: ${it.message}")
                    return ValidationResult(false, "Invalid DOCX archive", errors, warnings, details)
                }
                if (!zipEntries.containsKey("[Content_Types].xml")) errors.add("Missing [Content_Types].xml")
                if (!zipEntries.containsKey("word/document.xml")) errors.add("Missing word/document.xml")
                zipEntries.filterKeys { it.endsWith(".xml", true) || it.endsWith(".rels", true) }.forEach { (path, bytes) ->
                    runCatching { parseXml(bytes) }.onFailure {
                        errors.add("Malformed XML in $path: ${it.message}")
                    }
                }
                val text = runCatching { KotlinOoxmlEngine.readDocxText(file) }.getOrDefault("")
                details["charCount"] = text.length.toString()
            }
            "pptx" -> {
                val zipEntries = runCatching { readZipEntries(file) }.getOrElse {
                    errors.add("Corrupt ZIP container in ${file.name}: ${it.message}")
                    return ValidationResult(false, "Invalid PPTX archive", errors, warnings, details)
                }
                if (!zipEntries.containsKey("[Content_Types].xml")) errors.add("Missing [Content_Types].xml")
                if (!zipEntries.containsKey("ppt/presentation.xml")) errors.add("Missing ppt/presentation.xml")
                val slideKeys = zipEntries.keys.filter { it.matches(Regex("""ppt/slides/slide\d+\.xml""")) }
                details["slideCount"] = slideKeys.size.toString()
                if (slideKeys.isEmpty()) warnings.add("Presentation contains 0 slides")
                zipEntries.filterKeys { it.endsWith(".xml", true) || it.endsWith(".rels", true) }.forEach { (path, bytes) ->
                    runCatching { parseXml(bytes) }.onFailure {
                        errors.add("Malformed XML in $path: ${it.message}")
                    }
                }
            }
            "pdf" -> {
                val header = runCatching { file.inputStream().use { it.readNBytes(5).decodeToString() } }.getOrDefault("")
                if (!header.startsWith("%PDF-")) {
                    errors.add("Missing %PDF- signature in ${file.name}")
                } else if (context != null) {
                    val info = runCatching { PdfEngine.getInfo(context, file) }.getOrElse {
                        errors.add("PDF load failed: ${it.message}")
                        ""
                    }
                    if (info.isNotBlank()) details["pdfInfo"] = info.replace("\n", "; ")
                }
            }
            "json" -> {
                runCatching { json.parseToJsonElement(file.readText()) }.onFailure {
                    errors.add("Invalid JSON syntax in ${file.name}: ${it.message}")
                }
            }
            "xml" -> {
                runCatching { parseXml(file.readBytes()) }.onFailure {
                    errors.add("Malformed XML in ${file.name}: ${it.message}")
                }
            }
            "csv", "tsv" -> {
                val lines = runCatching { file.readLines() }.getOrElse {
                    errors.add("Cannot read delimited file: ${it.message}")
                    emptyList()
                }
                details["lineCount"] = lines.size.toString()
                if (lines.isEmpty()) warnings.add("Delimited file has no rows")
            }
        }

        val ok = errors.isEmpty()
        val summary = if (ok) {
            "Validated ${file.name} OK" + if (warnings.isNotEmpty()) " (${warnings.size} warning(s))" else ""
        } else {
            "Validation failed for ${file.name}: ${errors.first()}"
        }
        return ValidationResult(ok, summary, errors, warnings, details)
    }

    fun validateJsonAgainstSchema(args: JsonObject, schema: JsonObject): ValidationResult {
        val required = schema["required"]?.let { el ->
            (el as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }
        }.orEmpty()
        val props = (schema["properties"] as? JsonObject) ?: JsonObject(emptyMap())
        val errors = mutableListOf<String>()

        for (req in required) {
            val v = args[req]
            if (v == null || (v is JsonPrimitive && v.isString && v.content.isBlank())) {
                errors.add("Missing required parameter '$req'")
            }
        }
        for ((key, value) in args) {
            val propDef = props[key] as? JsonObject ?: continue
            val expectedType = propDef["type"]?.jsonPrimitive?.content?.lowercase() ?: continue
            when (expectedType) {
                "string" -> if (value !is JsonPrimitive || !value.isString) {
                    errors.add("Parameter '$key' must be a string")
                }
                "integer", "number" -> {
                    val prim = value as? JsonPrimitive
                    val num = prim?.content?.toDoubleOrNull()
                    if (num == null) errors.add("Parameter '$key' must be numeric")
                }
                "boolean" -> {
                    val prim = value as? JsonPrimitive
                    val b = prim?.content?.lowercase()
                    if (b !in setOf("true", "false")) errors.add("Parameter '$key' must be boolean")
                }
                "array" -> if (value !is JsonArray) {
                    errors.add("Parameter '$key' must be an array")
                }
                "object" -> if (value !is JsonObject) {
                    errors.add("Parameter '$key' must be an object")
                }
            }
            val enumArr = propDef["enum"] as? JsonArray
            if (enumArr != null && value is JsonPrimitive) {
                val allowed = enumArr.map { it.jsonPrimitive.content }
                if (value.content !in allowed) {
                    errors.add("Parameter '$key' value '${value.content}' not in allowed enum $allowed")
                }
            }
        }
        return ValidationResult(
            isValid = errors.isEmpty(),
            summary = if (errors.isEmpty()) "Schema valid" else errors.joinToString("; "),
            errors = errors,
        )
    }

    fun validateWorkflowDag(tasks: List<WorkflowTaskEntity>): ValidationResult {
        if (tasks.isEmpty()) {
            return ValidationResult(false, "Workflow must contain at least 1 task", errors = listOf("Empty task list"))
        }
        val errors = mutableListOf<String>()
        val ids = tasks.map { it.taskId }
        val idSet = ids.toSet()
        if (ids.size != idSet.size) {
            errors.add("Duplicate task IDs detected in workflow")
        }
        val adj = HashMap<String, List<String>>()
        for (t in tasks) {
            val deps = runCatching {
                json.parseToJsonElement(t.dependsOnJson).jsonArray.map { it.jsonPrimitive.content }
            }.getOrDefault(emptyList())
            for (d in deps) {
                if (d !in idSet) {
                    errors.add("Task '${t.taskId}' depends on unknown task '$d'")
                }
                if (d == t.taskId) {
                    errors.add("Task '${t.taskId}' cannot depend on itself")
                }
            }
            adj[t.taskId] = deps
        }
        // Cycle detection via 3-color DFS
        val color = HashMap<String, Int>() // 0=unvisited, 1=visiting, 2=done
        fun hasCycle(node: String): Boolean {
            when (color[node]) {
                1 -> return true
                2 -> return false
            }
            color[node] = 1
            for (dep in adj[node].orEmpty()) {
                if (dep in idSet && hasCycle(dep)) return true
            }
            color[node] = 2
            return false
        }
        for (id in idSet) {
            if (hasCycle(id)) {
                errors.add("Cyclic dependency detected involving task '$id'")
                break
            }
        }
        return ValidationResult(
            isValid = errors.isEmpty(),
            summary = if (errors.isEmpty()) "Workflow DAG valid (${tasks.size} task(s))" else errors.joinToString("; "),
            errors = errors,
        )
    }

    private fun readZipEntries(file: File): LinkedHashMap<String, ByteArray> {
        val map = LinkedHashMap<String, ByteArray>()
        ZipInputStream(file.inputStream().buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) map[entry.name] = zis.readBytes()
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return map
    }

    private fun parseXml(bytes: ByteArray) {
        DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
    }
}
