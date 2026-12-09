package com.example.office

import android.content.Context
import com.example.data.FileVersionRepository
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CliResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String = "",
    val touchedFiles: List<File> = emptyList(),
)

class OfficeCliExecutor(
    private val context: Context,
    private val fileVersionRepository: FileVersionRepository? = null,
) {

    fun execute(commandLine: String, workspaceDir: File, workspaceId: String = "default"): CliResult {
        workspaceDir.mkdirs()
        val tokens = tokenize(commandLine.trim())
        if (tokens.isEmpty()) {
            return CliResult(1, "", "Empty command. Try: office help")
        }
        val args = if (tokens.first() == "office" || tokens.first() == "office-oxide") {
            tokens.drop(1)
        } else {
            tokens
        }
        if (args.isEmpty()) return CliResult(0, helpText())

        return try {
            val result = when (val cmd = args[0].lowercase()) {
                "help", "--help", "-h" -> CliResult(0, helpText())
                "ls", "list" -> cmdList(workspaceDir)
                "info" -> cmdInfo(workspaceDir, args.drop(1))
                "text", "read" -> cmdText(workspaceDir, args.drop(1))
                "markdown", "md" -> cmdMarkdown(workspaceDir, args.drop(1))
                "html" -> cmdHtml(workspaceDir, args.drop(1))
                "ir" -> cmdIr(workspaceDir, args.drop(1))
                "ocr" -> cmdOcr(workspaceDir, args.drop(1))
                "search", "grep" -> cmdSearch(workspaceDir, args.drop(1))
                "replace" -> cmdReplace(workspaceId, workspaceDir, args.drop(1))
                "compare", "diff" -> cmdCompare(workspaceDir, args.drop(1))
                "vba" -> cmdVba(workspaceDir, args.drop(1))
                "xlsx" -> cmdXlsx(workspaceId, workspaceDir, args.drop(1))
                "docx" -> cmdDocx(workspaceId, workspaceDir, args.drop(1))
                "pptx" -> cmdPptx(workspaceId, workspaceDir, args.drop(1))
                "pdf" -> cmdPdf(workspaceId, workspaceDir, args.drop(1))
                "batch" -> cmdBatch(workspaceId, workspaceDir, args.drop(1))
                else -> CliResult(1, "", "Unknown subcommand '$cmd'. Run 'office help'.")
            }
            if (result.exitCode == 0 && fileVersionRepository != null) {
                runBlocking {
                    result.touchedFiles.filter { it.exists() && it.isFile }.forEach { f ->
                        runCatching { fileVersionRepository.snapshotFile(workspaceId, workspaceDir, f, "office_${args[0]}") }
                    }
                }
            }
            result
        } catch (t: Throwable) {
            CliResult(1, "", "Error: ${t.message ?: t::class.simpleName}")
        }
    }

    private fun <T> safeEdit(
        workspaceId: String,
        workspaceDir: File,
        targetFile: File,
        operation: String,
        block: (workingFile: File) -> T,
    ): T {
        val repo = fileVersionRepository ?: return block(targetFile)
        return runBlocking {
            repo.executeSafeEdit(
                workspaceId = workspaceId,
                workspaceDir = workspaceDir,
                targetFile = targetFile,
                operation = operation,
                editBlock = block,
            ).first
        }
    }

    private fun resolveSafe(workspaceDir: File, rawPath: String): File =
        com.example.validation.ValidationEngine.resolveSandboxedPath(workspaceDir, rawPath)

    private fun requireExistingFile(workspaceDir: File, rawPath: String): File {
        val f = resolveSafe(workspaceDir, rawPath)
        if (!f.exists() || !f.isFile) {
            throw IllegalArgumentException("File not found in workspace: $rawPath")
        }
        return f
    }

    private fun cmdList(workspaceDir: File): CliResult {
        val files = workspaceDir.listFiles()?.filter { it.isFile }?.sortedBy { it.name.lowercase() }.orEmpty()
        if (files.isEmpty()) {
            return CliResult(0, "(Workspace đang trống, chưa có tài liệu nào)")
        }
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        val out = buildString {
            appendLine("Files in workspace (${files.size}):")
            for (f in files) {
                val ext = f.extension.uppercase().ifBlank { "FILE" }
                appendLine("- ${f.name} | $ext | ${formatBytes(f.length())} | ${fmt.format(Date(f.lastModified()))}")
            }
            appendLine("Native office_oxide JNI: ${if (NativeOxideBridge.isLoaded) "active" else "fallback Kotlin/PDFBox"}")
        }.trim()
        return CliResult(0, out)
    }

    private fun cmdInfo(workspaceDir: File, args: List<String>): CliResult {
        val path = args.firstOrNull() ?: return CliResult(1, "", "Usage: office info <file>")
        val file = requireExistingFile(workspaceDir, path)
        val ext = file.extension.lowercase()
        val info = when (ext) {
            "pdf" -> PdfEngine.getInfo(context, file)
            "xlsx", "xlsm" -> {
                val sheets = KotlinOoxmlEngine.listXlsxSheets(file)
                "File: ${file.name}\nFormat: XLSX\nSize: ${formatBytes(file.length())}\nSheets (${sheets.size}): ${sheets.joinToString { "${it.index}:${it.name}" }}"
            }
            else -> {
                val preview = extractTextUnified(file).take(300).replace("\n", " ")
                "File: ${file.name}\nFormat: ${ext.uppercase()}\nSize: ${formatBytes(file.length())}\nSnippet: $preview"
            }
        }
        return CliResult(0, info)
    }

    private fun cmdText(workspaceDir: File, args: List<String>): CliResult {
        val path = args.firstOrNull() ?: return CliResult(1, "", "Usage: office text <file> [--max-chars N]")
        val maxChars = flagInt(args, "--max-chars") ?: 30_000
        val file = requireExistingFile(workspaceDir, path)
        val text = extractTextUnified(file)
        return CliResult(0, clipOutput(text, maxChars))
    }

    private fun cmdMarkdown(workspaceDir: File, args: List<String>): CliResult {
        val path = args.firstOrNull() ?: return CliResult(1, "", "Usage: office markdown <file> [--max-chars N]")
        val maxChars = flagInt(args, "--max-chars") ?: 35_000
        val file = requireExistingFile(workspaceDir, path)
        val ext = file.extension.lowercase()
        val md = when (ext) {
            "pdf" -> PdfEngine.readPages(context, file)
            "txt", "md", "csv", "json", "xml", "log", "html", "htm", "bas", "yml", "yaml" -> file.readText()
            "png", "jpg", "jpeg", "webp", "bmp", "gif" -> {
                val ocr = runCatching { MlKitOcrEngine.ocrImageFile(file) }.getOrDefault("")
                if (ocr.isNotBlank()) {
                    "[Image file: ${file.name}, ${formatBytes(file.length())}]\n[OCR trên thiết bị]\n$ocr"
                } else {
                    "[Image file: ${file.name}, ${formatBytes(file.length())}]"
                }
            }
            else -> {
                NativeOxideBridge.toMarkdown(file.absolutePath).getOrElse {
                    when (ext) {
                        "docx" -> KotlinOoxmlEngine.readDocxMarkdown(file)
                        "xlsx" -> KotlinOoxmlEngine.readXlsxMarkdown(file)
                        "pptx" -> KotlinOoxmlEngine.readPptxMarkdown(file)
                        else -> throw IllegalStateException("Cannot read .$ext without native JNI binary: ${it.message}")
                    }
                }
            }
        }
        return CliResult(0, clipOutput(md, maxChars))
    }

    private fun cmdOcr(workspaceDir: File, args: List<String>): CliResult {
        val path = args.firstOrNull() ?: return CliResult(1, "", "Usage: office ocr <image_or_pdf> [--from 1] [--to 10]")
        val file = requireExistingFile(workspaceDir, path)
        val ext = file.extension.lowercase()
        val out = when (ext) {
            "pdf" -> {
                val from = flagInt(args, "--from") ?: 1
                val to = flagInt(args, "--to")
                PdfEngine.ocrPages(file, from, to)
            }
            "png", "jpg", "jpeg", "webp", "bmp" -> {
                val txt = MlKitOcrEngine.ocrImageFile(file)
                if (txt.isBlank()) "(Không nhận diện được chữ trong ảnh ${file.name})"
                else "=== OCR: ${file.name} ===\n$txt"
            }
            else -> return CliResult(1, "", "OCR only supports PDF and image files (png, jpg, jpeg, webp, bmp).")
        }
        return CliResult(0, clipOutput(out, 35_000))
    }

    private fun cmdHtml(workspaceDir: File, args: List<String>): CliResult {
        val path = args.firstOrNull() ?: return CliResult(1, "", "Usage: office html <file>")
        val file = requireExistingFile(workspaceDir, path)
        val html = NativeOxideBridge.toHtml(file.absolutePath).getOrElse {
            val md = cmdMarkdown(workspaceDir, listOf(path)).stdout
            "<pre>${md.replace("<", "&lt;")}</pre>"
        }
        return CliResult(0, clipOutput(html, 35_000))
    }

    private fun cmdIr(workspaceDir: File, args: List<String>): CliResult {
        val path = args.firstOrNull() ?: return CliResult(1, "", "Usage: office ir <file>")
        val file = requireExistingFile(workspaceDir, path)
        val ir = NativeOxideBridge.toIrJson(file.absolutePath).getOrThrow()
        return CliResult(0, clipOutput(ir, 35_000))
    }

    private fun cmdSearch(workspaceDir: File, args: List<String>): CliResult {
        if (args.size < 2) return CliResult(1, "", "Usage: office search <file> <query>")
        val file = requireExistingFile(workspaceDir, args[0])
        val query = args.drop(1).joinToString(" ")
        if (file.extension.equals("pdf", true)) {
            return CliResult(0, PdfEngine.search(context, file, query))
        }
        val text = extractTextUnified(file)
        val matches = text.lines().mapIndexedNotNull { idx, line ->
            if (line.contains(query, ignoreCase = true)) "Line ${idx + 1}: ${line.trim()}" else null
        }
        val msg = if (matches.isEmpty()) {
            "No matches for '$query' in ${file.name}."
        } else {
            "Found ${matches.size} match(es) in ${file.name}:\n" + matches.take(80).joinToString("\n")
        }
        return CliResult(0, msg)
    }

    private fun cmdReplace(workspaceId: String, workspaceDir: File, args: List<String>): CliResult {
        if (args.size < 3) return CliResult(1, "", "Usage: office replace <file> <find> <replace>")
        val file = requireExistingFile(workspaceDir, args[0])
        val find = args[1]
        val replace = args[2]
        val count = safeEdit(workspaceId, workspaceDir, file, "office_replace") { working ->
            NativeOxideBridge.replaceText(working.absolutePath, find, replace).getOrElse {
                when (working.extension.lowercase()) {
                    "docx" -> KotlinOoxmlEngine.replaceDocxText(working, find, replace)
                    "pptx" -> KotlinOoxmlEngine.replacePptxText(working, find, replace)
                    "txt", "md", "csv" -> {
                        val content = working.readText()
                        val hits = content.split(find).size - 1
                        working.writeText(content.replace(find, replace))
                        hits
                    }
                    else -> throw IllegalArgumentException("Replace unsupported for .${working.extension}")
                }
            }
        }
        return CliResult(0, "Replaced $count occurrence(s) in ${file.name}.", touchedFiles = listOf(file))
    }

    private fun cmdCompare(workspaceDir: File, args: List<String>): CliResult {
        if (args.size < 2) return CliResult(1, "", "Usage: office compare <fileA> <fileB>")
        val fileA = requireExistingFile(workspaceDir, args[0])
        val fileB = requireExistingFile(workspaceDir, args[1])
        return CliResult(0, clipOutput(OfficeCompareEngine.compare(context, fileA, fileB), 35_000))
    }

    private fun cmdVba(workspaceDir: File, args: List<String>): CliResult {
        val sub = args.firstOrNull()?.lowercase()
            ?: return CliResult(1, "", "Usage: office vba create <out.bas> --code \"...\" [--module ModuleName]")
        return when (sub) {
            "create" -> {
                val outName = args.getOrNull(1) ?: return CliResult(1, "", "Usage: office vba create <out.bas> --code \"...\" [--module ModuleName]")
                val finalName = if (outName.endsWith(".bas", true)) outName else "$outName.bas"
                val outFile = resolveSafe(workspaceDir, finalName)
                val code = (flagString(args, "--code") ?: flagString(args, "--text")
                    ?: return CliResult(1, "", "Missing --code")).replace("\\n", "\n")
                val moduleName = flagString(args, "--module") ?: outFile.nameWithoutExtension
                XlsxProEngine.writeVbaModule(outFile, moduleName, code)
                CliResult(0, "Created VBA module ${outFile.name} (${formatBytes(outFile.length())}). Import via Alt+F11 -> Import File in desktop Excel.", touchedFiles = listOf(outFile))
            }
            else -> CliResult(1, "", "Unknown vba subcommand: $sub")
        }
    }

    private fun cmdXlsx(workspaceId: String, workspaceDir: File, args: List<String>): CliResult {
        val sub = args.firstOrNull()?.lowercase()
            ?: return CliResult(1, "", "Usage: office xlsx <sheets|read|set|create|create-book|add-sheet|set-range|append-rows|pivot|audit|format-a4> ...")
        return when (sub) {
            "sheets" -> {
                val file = requireExistingFile(workspaceDir, args.getOrNull(1) ?: return CliResult(1, "", "Usage: office xlsx sheets <file>"))
                val sheets = KotlinOoxmlEngine.listXlsxSheets(file)
                CliResult(0, sheets.joinToString("\n") { "${it.index}: ${it.name}" }.ifBlank { "(No sheets)" })
            }
            "read" -> {
                val file = requireExistingFile(workspaceDir, args.getOrNull(1) ?: return CliResult(1, "", "Usage: office xlsx read <file> [--sheet 0] [--max-rows 80]"))
                val sheet = flagString(args, "--sheet")
                val maxRows = flagInt(args, "--max-rows") ?: 80
                CliResult(0, clipOutput(KotlinOoxmlEngine.readXlsxMarkdown(file, sheet, maxRows), 35_000))
            }
            "set" -> {
                if (args.size < 5) {
                    return CliResult(1, "", "Usage: office xlsx set <file> <sheetIndex> <cellRef> <value> [--type string|number|bool|formula|empty]")
                }
                val file = requireExistingFile(workspaceDir, args[1])
                val sheetIdx = args[2].toIntOrNull() ?: return CliResult(1, "", "Invalid sheetIndex: ${args[2]}")
                val cellRef = args[3]
                val value = args[4]
                val kind = flagString(args, "--type") ?: inferCellType(value)
                safeEdit(workspaceId, workspaceDir, file, "xlsx_set") { working ->
                    if (kind != "formula") {
                        NativeOxideBridge.setXlsxCell(working.absolutePath, sheetIdx, cellRef, value, kind)
                            .getOrElse { KotlinOoxmlEngine.setXlsxCell(working, sheetIdx, cellRef, value, kind) }
                    } else {
                        KotlinOoxmlEngine.setXlsxCell(working, sheetIdx, cellRef, value, kind)
                    }
                    XlsxFormulaEngine.auditWorkbook(working, recalculate = true)
                }
                CliResult(0, "Updated ${file.name} sheet[$sheetIdx] $cellRef = $value ($kind)", touchedFiles = listOf(file))
            }
            "create" -> {
                val outName = args.getOrNull(1) ?: return CliResult(1, "", "Usage: office xlsx create <out.xlsx> --csv \"A,B\\n1,2\" [--sheet Sheet1]")
                val outFile = resolveSafe(workspaceDir, outName)
                val rowsJson = flagString(args, "--rows")
                val csv = flagString(args, "--csv") ?: flagString(args, "--md")
                val rows = when {
                    !rowsJson.isNullOrBlank() -> parseJsonRowsInput(rowsJson, flagString(args, "--headers"))
                    !csv.isNullOrBlank() -> parseRowsFromInput(csv)
                    else -> return CliResult(1, "", "Missing --csv, --md, or --rows content")
                }
                val sheetName = flagString(args, "--sheet") ?: flagString(args, "--name") ?: "Sheet1"
                val audit = safeEdit(workspaceId, workspaceDir, outFile, "xlsx_create") { working ->
                    XlsxProEngine.createStyledSingleSheet(rows, working, sheetName)
                }
                val issueNote = if (audit.issues.isEmpty()) "Formulas OK (${audit.totalFormulas})." else "Formula issues: ${audit.issues.joinToString("; ")}"
                CliResult(0, "Created styled spreadsheet ${outFile.name} (${rows.size} rows). $issueNote", touchedFiles = listOf(outFile))
            }
            "create-book" -> {
                val outName = args.getOrNull(1) ?: return CliResult(1, "", "Usage: office xlsx create-book <out.xlsx> --spec '<json>'")
                val outFile = resolveSafe(workspaceDir, outName)
                val specJson = flagString(args, "--spec")
                    ?: flagString(args, "--spec-file")?.let { requireExistingFile(workspaceDir, it).readText() }
                    ?: return CliResult(1, "", "Missing --spec JSON or --spec-file")
                val audit = safeEdit(workspaceId, workspaceDir, outFile, "xlsx_create_book") { working ->
                    XlsxProEngine.createWorkbookFromJsonSpec(specJson, working)
                }
                val issueMsg = if (audit.issues.isEmpty()) "All ${audit.totalFormulas} formula(s) audited & cached cleanly." else "Formula issues: ${audit.issues.joinToString("; ")}"
                CliResult(0, "Created multi-sheet workbook ${outFile.name} (${formatBytes(outFile.length())}). $issueMsg", touchedFiles = listOf(outFile))
            }
            "add-sheet" -> {
                val fileArg = args.getOrNull(1)
                    ?: return CliResult(1, "", "Usage: office xlsx add-sheet <file.xlsx> <sheetName> --csv \"Col1,Col2\\nA,1\"")
                val file = requireExistingFile(workspaceDir, fileArg)
                val sheetName = flagString(args, "--name")
                    ?: args.getOrNull(2)?.takeIf { !it.startsWith("--") }
                    ?: return CliResult(1, "", "Missing sheet name (positional or --name)")
                val rowsJson = flagString(args, "--rows")
                val csv = flagString(args, "--csv") ?: flagString(args, "--md")
                val headersRaw = flagString(args, "--headers")
                val rows = when {
                    !rowsJson.isNullOrBlank() -> parseJsonRowsInput(rowsJson, headersRaw)
                    !csv.isNullOrBlank() -> parseRowsFromInput(csv)
                    !headersRaw.isNullOrBlank() -> listOf(parseHeadersFlag(headersRaw))
                    else -> listOf(emptyList())
                }
                safeEdit(workspaceId, workspaceDir, file, "xlsx_add_sheet") { working ->
                    XlsxProEngine.addSheet(working, sheetName, rows)
                    XlsxFormulaEngine.auditWorkbook(working, recalculate = true)
                }
                CliResult(0, "Added sheet '$sheetName' (${rows.size} rows) to ${file.name}.", touchedFiles = listOf(file))
            }
            "set-range" -> {
                val fileArg = args.getOrNull(1)
                    ?: return CliResult(1, "", "Usage: office xlsx set-range <file.xlsx> <sheet> <startCell> --csv|--rows ...")
                val file = requireExistingFile(workspaceDir, fileArg)
                val sheetFlag = flagString(args, "--sheet")
                val startFlag = flagString(args, "--start")
                val positional = positionalArgsAfterCommand(args.drop(2))
                val sheet = sheetFlag ?: positional.getOrNull(0)
                    ?: return CliResult(1, "", "Missing sheet name (positional or --sheet)")
                val startCell = startFlag ?: positional.getOrNull(if (sheetFlag == null) 1 else 0) ?: "A1"
                val rowsJson = flagString(args, "--rows")
                val csv = flagString(args, "--csv") ?: flagString(args, "--md")
                val rows = when {
                    !rowsJson.isNullOrBlank() -> parseJsonRowsInput(rowsJson)
                    !csv.isNullOrBlank() -> parseRowsFromInput(csv)
                    else -> return CliResult(1, "", "Missing --rows JSON or --csv/--md content")
                }
                val (cells, audit) = safeEdit(workspaceId, workspaceDir, file, "xlsx_set_range") { working ->
                    val c = XlsxProEngine.setRange(working, sheet, startCell, rows)
                    val a = XlsxFormulaEngine.auditWorkbook(working, recalculate = true)
                    c to a
                }
                CliResult(0, "Updated $cells cell(s) in ${file.name} ($sheet!$startCell). Audited ${audit.totalFormulas} formulas.", touchedFiles = listOf(file))
            }
            "append-rows" -> {
                val fileArg = args.getOrNull(1)
                    ?: return CliResult(1, "", "Usage: office xlsx append-rows <file.xlsx> <sheet> --csv|--rows ...")
                val file = requireExistingFile(workspaceDir, fileArg)
                val sheet = flagString(args, "--sheet")
                    ?: args.getOrNull(2)?.takeIf { !it.startsWith("--") }
                    ?: return CliResult(1, "", "Missing sheet name (positional or --sheet)")
                val rowsJson = flagString(args, "--rows")
                val csv = flagString(args, "--csv") ?: flagString(args, "--md")
                val rows = when {
                    !rowsJson.isNullOrBlank() -> parseJsonRowsInput(rowsJson)
                    !csv.isNullOrBlank() -> parseRowsFromInput(csv)
                    else -> return CliResult(1, "", "Missing --rows JSON or --csv/--md content")
                }
                val (cells, audit) = safeEdit(workspaceId, workspaceDir, file, "xlsx_append_rows") { working ->
                    val c = XlsxProEngine.appendRows(working, sheet, rows)
                    val a = XlsxFormulaEngine.auditWorkbook(working, recalculate = true)
                    c to a
                }
                CliResult(0, "Appended ${rows.size} row(s) ($cells cells) to $sheet in ${file.name}. Audited ${audit.totalFormulas} formulas.", touchedFiles = listOf(file))
            }
            "audit" -> {
                val file = requireExistingFile(workspaceDir, args.getOrNull(1) ?: return CliResult(1, "", "Usage: office xlsx audit <file.xlsx> [--recalc]"))
                val recalc = args.any { it.equals("--recalc", true) } || true
                val report = XlsxFormulaEngine.auditWorkbook(file, recalculate = recalc)
                val msg = buildString {
                    appendLine("Audit ${file.name}: ${report.totalFormulas} formula(s), ${report.recalculatedCount} cached value(s) refreshed.")
                    if (report.unsupportedFunctions.isNotEmpty()) {
                        appendLine("Unsupported function(s): ${report.unsupportedFunctions.joinToString()}")
                    }
                    if (report.issues.isEmpty()) {
                        append("No syntax or evaluation errors detected.")
                    } else {
                        appendLine("Issues (${report.issues.size}):")
                        report.issues.take(40).forEach { appendLine("- $it") }
                    }
                }.trim()
                CliResult(0, msg, touchedFiles = if (report.recalculatedCount > 0) listOf(file) else emptyList())
            }
            "format-a4" -> {
                val file = requireExistingFile(workspaceDir, args.getOrNull(1) ?: return CliResult(1, "", "Usage: office xlsx format-a4 <file.xlsx> [--landscape] [--margins standard|narrow|wide]"))
                val landscape = args.any { it.equals("--landscape", true) }
                val margins = flagString(args, "--margins") ?: "standard"
                val sheetCount = safeEdit(workspaceId, workspaceDir, file, "xlsx_format_a4") { working ->
                    KotlinOoxmlEngine.formatXlsxA4(working, landscape = landscape, marginsPreset = margins)
                }
                CliResult(0, "Formatted $sheetCount sheet(s) in ${file.name} in-place for A4 print (${if (landscape) "landscape" else "portrait"}, fitToWidth=1).", touchedFiles = listOf(file))
            }
            "pivot" -> {
                if (args.size < 3) {
                    return CliResult(1, "", "Usage: office xlsx pivot <src.csv|xlsx|json> <out.xlsx> --row <col> [--pivot <col>] --value <col> [--agg sum|avg|min|max|count] [--sheet 0] [--theme navy] [--chart bar|line|pie|none]")
                }
                val srcFile = requireExistingFile(workspaceDir, args[1])
                val outFile = resolveSafe(workspaceDir, args[2])
                val rowCol = flagString(args, "--row") ?: return CliResult(1, "", "Missing --row <column>")
                val pivotCol = flagString(args, "--pivot")
                val valCol = flagString(args, "--value") ?: "*"
                val aggOp = flagString(args, "--agg") ?: "sum"
                val srcSheet = flagString(args, "--sheet")
                val theme = flagString(args, "--theme") ?: "navy"
                val chartType = flagString(args, "--chart") ?: "bar"
                val ds = com.example.data.DataProcessingEngine.loadDataset(srcFile, sheetSelector = srcSheet)
                val audit = safeEdit(workspaceId, workspaceDir, outFile, "xlsx_pivot") { working ->
                    XlsxProEngine.createPivotWorkbook(
                        columns = ds.columns,
                        rows = ds.rows,
                        rowColumn = rowCol,
                        pivotColumn = pivotCol,
                        valueColumn = valCol,
                        aggOp = aggOp,
                        outFile = working,
                        theme = theme,
                        chartType = chartType,
                    )
                }
                val issueMsg = if (audit.issues.isEmpty()) "All ${audit.totalFormulas} Pivot formula(s) audited & cached cleanly." else "Formula issues: ${audit.issues.joinToString("; ")}"
                CliResult(0, "Created dynamic Pivot workbook ${outFile.name} from ${srcFile.name}. $issueMsg", touchedFiles = listOf(outFile))
            }
            else -> CliResult(1, "", "Unknown xlsx subcommand: $sub")
        }
    }

    private fun cmdDocx(workspaceId: String, workspaceDir: File, args: List<String>): CliResult {
        val sub = args.firstOrNull()?.lowercase()
            ?: return CliResult(1, "", "Usage: office docx <create|append|add-image|format-a4|fill-template|mail-merge> ...")
        return when (sub) {
            "create" -> {
                val outName = args.getOrNull(1) ?: return CliResult(1, "", "Usage: office docx create <out.docx> --md \"# Title...\" [--preset official|contract|report|modern|executive|emerald|minimal] [--landscape]")
                val outFile = resolveSafe(workspaceDir, outName)
                val md = flagString(args, "--md") ?: flagString(args, "--text")
                    ?: return CliResult(1, "", "Missing --md or --text content")
                val normalized = md.replace("\\n", "\n")
                val preset = flagString(args, "--preset") ?: "modern"
                val margins = flagString(args, "--margins")
                val header = flagString(args, "--header")
                val footer = flagString(args, "--footer")
                val showPageNums = !args.any { it.equals("--no-page-num", true) }
                val landscape = args.any { it.equals("--landscape", true) }
                safeEdit(workspaceId, workspaceDir, outFile, "docx_create") { working ->
                    DocxProEngine.createProDocx(
                        markdown = normalized,
                        outFile = working,
                        presetId = preset,
                        marginsOverride = margins,
                        headerText = header,
                        footerText = footer,
                        showPageNumbers = showPageNums,
                        workspaceDir = workspaceDir,
                        landscape = landscape,
                    )
                }
                CliResult(0, "Created DOCX ${outFile.name} (preset=$preset, ${formatBytes(outFile.length())}).", touchedFiles = listOf(outFile))
            }
            "append" -> {
                val file = requireExistingFile(workspaceDir, args.getOrNull(1) ?: return CliResult(1, "", "Usage: office docx append <file.docx> <text> [--heading 1..3] OR office docx append <file.docx> --md \"## Section...\" [--preset report]"))
                val md = flagString(args, "--md") ?: flagString(args, "--markdown")
                if (md != null) {
                    val preset = flagString(args, "--preset") ?: "report"
                    safeEdit(workspaceId, workspaceDir, file, "docx_append_md") { working ->
                        DocxProEngine.appendMarkdownToDocx(
                            docxFile = working,
                            markdown = md.replace("\\n", "\n"),
                            presetId = preset,
                            workspaceDir = workspaceDir,
                        )
                    }
                    CliResult(0, "Appended styled Markdown section to ${file.name}.", touchedFiles = listOf(file))
                } else {
                    val text = flagString(args, "--text")
                        ?: args.getOrNull(2)?.takeIf { !it.startsWith("--") }
                        ?: return CliResult(1, "", "Missing paragraph text or --md content")
                    val heading = flagInt(args, "--heading") ?: 0
                    safeEdit(workspaceId, workspaceDir, file, "docx_append") { working ->
                        KotlinOoxmlEngine.appendDocxParagraph(working, text.replace("\\n", "\n"), heading)
                    }
                    CliResult(0, "Appended paragraph to ${file.name}.", touchedFiles = listOf(file))
                }
            }
            "add-image", "insert-image" -> {
                val docArg = args.getOrNull(1)
                val imgArg = flagString(args, "--image") ?: args.getOrNull(2)?.takeIf { !it.startsWith("--") }
                if (docArg == null || imgArg == null) {
                    return CliResult(1, "", "Usage: office docx add-image <file.docx> <image.png> [--width-cm 13] [--caption \"...\"] [--align center|left|right]")
                }
                val docFile = requireExistingFile(workspaceDir, docArg)
                val imgFile = requireExistingFile(workspaceDir, imgArg)
                val widthCm = flagFloat(args, "--width-cm") ?: 13f
                val caption = flagString(args, "--caption")
                val align = flagString(args, "--align") ?: "center"
                safeEdit(workspaceId, workspaceDir, docFile, "docx_add_image") { working ->
                    DocxProEngine.addImageToDocx(working, imgFile, widthCm = widthCm, caption = caption, align = align)
                }
                CliResult(0, "Inserted image ${imgFile.name} into ${docFile.name}.", touchedFiles = listOf(docFile))
            }
            "format-a4" -> {
                val file = requireExistingFile(workspaceDir, args.getOrNull(1) ?: return CliResult(1, "", "Usage: office docx format-a4 <file.docx> [--landscape] [--margins standard|narrow|wide|official] [--font-size 11]"))
                val landscape = args.any { it.equals("--landscape", true) }
                val margins = flagString(args, "--margins") ?: "standard"
                val fontSize = flagInt(args, "--font-size") ?: 0
                val summary = safeEdit(workspaceId, workspaceDir, file, "docx_format_a4") { working ->
                    KotlinOoxmlEngine.formatDocxA4(working, landscape = landscape, marginsPreset = margins, fontSizePt = fontSize)
                }
                CliResult(0, summary, touchedFiles = listOf(file))
            }
            "mail-merge" -> {
                if (args.size < 3) {
                    return CliResult(1, "", "Usage: office docx mail-merge <template.docx> <data.xlsx> [--sheet 0] [--prefix merged] [--max-rows 50]")
                }
                val template = requireExistingFile(workspaceDir, args[1])
                val dataFile = requireExistingFile(workspaceDir, args[2])
                val sheet = flagString(args, "--sheet")
                val prefix = flagString(args, "--prefix") ?: template.nameWithoutExtension
                val maxRows = (flagInt(args, "--max-rows") ?: 50).coerceIn(1, 50)
                val created = DocxProEngine.mailMerge(template, dataFile, workspaceDir, sheet, prefix, maxRows)
                CliResult(
                    0,
                    "Mail merge complete: generated ${created.size} DOCX file(s): ${created.joinToString { it.name }}",
                    touchedFiles = created,
                )
            }
            "fill-template" -> {
                if (args.size < 3) {
                    return CliResult(1, "", "Usage: office docx fill-template <template.docx> <out.docx> --data '{\"Key\":\"Val\"}' [--data-file data.json]")
                }
                val template = requireExistingFile(workspaceDir, args[1])
                val outFile = resolveSafe(workspaceDir, args[2])
                val rawJson = flagString(args, "--data")
                    ?: flagString(args, "--json")
                    ?: flagString(args, "--data-file")?.let { requireExistingFile(workspaceDir, it).readText() }
                    ?: return CliResult(1, "", "Missing --data '<json>' or --data-file <path>")
                val obj = Json.parseToJsonElement(rawJson).jsonObject
                val values = LinkedHashMap<String, String>(obj.size)
                for ((k, v) in obj) {
                    values[k] = (v as? JsonPrimitive)?.content ?: v.toString()
                }
                val hits = safeEdit(workspaceId, workspaceDir, outFile, "docx_fill_template") { working ->
                    DocxProEngine.fillTemplate(template, working, values)
                }
                CliResult(0, "Filled template ${template.name} -> ${outFile.name} ($hits placeholder replacement(s)).", touchedFiles = listOf(outFile))
            }
            else -> CliResult(1, "", "Unknown docx subcommand: $sub")
        }
    }

    private fun cmdPptx(workspaceId: String, workspaceDir: File, args: List<String>): CliResult {
        val sub = args.firstOrNull()?.lowercase()
            ?: return CliResult(1, "", "Usage: office pptx <slides|create|add-image|add-slide|replace-slide|delete-slide|render-slides> ...")
        return when (sub) {
            "slides", "read" -> {
                val file = requireExistingFile(workspaceDir, args.getOrNull(1) ?: return CliResult(1, "", "Usage: office pptx slides <file>"))
                CliResult(0, clipOutput(KotlinOoxmlEngine.readPptxMarkdown(file), 35_000))
            }
            "create" -> {
                val outName = args.getOrNull(1) ?: return CliResult(1, "", "Usage: office pptx create <out.pptx> --md \"# Slide 1\\n- Point\\n---\\n# Slide 2\" [--theme navy|minimal|dark|emerald|warm|midnight|corporate|ocean] [--footer \"...\"]")
                val outFile = resolveSafe(workspaceDir, outName)
                val md = (flagString(args, "--md") ?: flagString(args, "--text")
                    ?: return CliResult(1, "", "Missing --md content")).replace("\\n", "\n")
                val theme = flagString(args, "--theme") ?: "navy"
                val footer = flagString(args, "--footer") ?: "NexoAI"
                val slideCount = safeEdit(workspaceId, workspaceDir, outFile, "pptx_create") { working ->
                    PptxProEngine.createProPptx(md, working, themeId = theme, footerLabel = footer, workspaceDir = workspaceDir)
                }
                CliResult(0, "Created 16:9 PPTX ${outFile.name} ($slideCount slides, theme=$theme, ${formatBytes(outFile.length())}).", touchedFiles = listOf(outFile))
            }
            "add-image", "insert-image" -> {
                val deckArg = args.getOrNull(1)
                val slideNum = flagInt(args, "--slide") ?: args.getOrNull(2)?.toIntOrNull()
                val imgArg = flagString(args, "--image") ?: args.getOrNull(if (flagInt(args, "--slide") != null) 2 else 3)?.takeIf { !it.startsWith("--") }
                if (deckArg == null || slideNum == null || imgArg == null) {
                    return CliResult(1, "", "Usage: office pptx add-image <deck.pptx> <slideNum> <image.png> [--x-cm 17.5] [--y-cm 4.2] [--width-cm 11.5]")
                }
                val deckFile = requireExistingFile(workspaceDir, deckArg)
                val imgFile = requireExistingFile(workspaceDir, imgArg)
                val xCm = flagFloat(args, "--x-cm") ?: 17.5f
                val yCm = flagFloat(args, "--y-cm") ?: 4.2f
                val widthCm = flagFloat(args, "--width-cm") ?: 11.5f
                safeEdit(workspaceId, workspaceDir, deckFile, "pptx_add_image") { working ->
                    PptxProEngine.addImageToPptx(working, slideNum, imgFile, xCm = xCm, yCm = yCm, widthCm = widthCm)
                }
                CliResult(0, "Inserted image ${imgFile.name} on slide $slideNum of ${deckFile.name}.", touchedFiles = listOf(deckFile))
            }
            "add-slide", "replace-slide" -> {
                val deckFile = requireExistingFile(workspaceDir, args.getOrNull(1) ?: return CliResult(1, "", "Usage: office pptx $sub <deck.pptx> --md \"# Title\\n- Bullet\" [--at N | --slide N] [--theme navy] [--footer \"...\"]"))
                val md = (flagString(args, "--md") ?: flagString(args, "--text")
                    ?: return CliResult(1, "", "Missing --md slide content")).replace("\\n", "\n")
                val replaceNum = if (sub == "replace-slide") {
                    flagInt(args, "--slide") ?: args.getOrNull(2)?.toIntOrNull()
                        ?: return CliResult(1, "", "Missing --slide N for replace-slide")
                } else null
                val insertAt = flagInt(args, "--at") ?: -1
                val theme = flagString(args, "--theme")
                val footer = flagString(args, "--footer") ?: "NexoAI"
                val total = safeEdit(workspaceId, workspaceDir, deckFile, "pptx_$sub") { working ->
                    PptxProEngine.addOrUpdateSlide(
                        pptxFile = working,
                        slideMarkdown = md,
                        insertAt = insertAt,
                        replaceSlideNumber = replaceNum,
                        themeId = theme,
                        footerLabel = footer,
                        workspaceDir = workspaceDir,
                    )
                }
                CliResult(0, "Updated ${deckFile.name} ($sub -> total $total slide(s)).", touchedFiles = listOf(deckFile))
            }
            "delete-slide" -> {
                val deckFile = requireExistingFile(workspaceDir, args.getOrNull(1) ?: return CliResult(1, "", "Usage: office pptx delete-slide <deck.pptx> <slideNum>"))
                val slideNum = flagInt(args, "--slide") ?: args.getOrNull(2)?.toIntOrNull()
                    ?: return CliResult(1, "", "Missing slide number")
                val total = safeEdit(workspaceId, workspaceDir, deckFile, "pptx_delete_slide") { working ->
                    PptxProEngine.deleteSlide(working, slideNum)
                }
                CliResult(0, "Deleted slide $slideNum from ${deckFile.name} ($total slide(s) remaining).", touchedFiles = listOf(deckFile))
            }
            "render-slides" -> {
                val deckFile = requireExistingFile(workspaceDir, args.getOrNull(1) ?: return CliResult(1, "", "Usage: office pptx render-slides <deck.pptx> [--prefix slide] [--width-px 1280] [--from 1] [--to 10]"))
                val prefix = flagString(args, "--prefix") ?: deckFile.nameWithoutExtension
                val widthPx = (flagInt(args, "--width-px") ?: 1280).coerceIn(640, 1920)
                val from = flagInt(args, "--from") ?: 1
                val to = flagInt(args, "--to") ?: Int.MAX_VALUE
                val rendered = PptxProEngine.renderSlidesToPng(deckFile, workspaceDir, prefix, widthPx, from, to)
                CliResult(0, "Rendered ${rendered.size} slide(s) to PNG: ${rendered.joinToString { it.name }}", touchedFiles = rendered)
            }
            else -> CliResult(1, "", "Unknown pptx subcommand: $sub")
        }
    }

    private fun cmdPdf(workspaceId: String, workspaceDir: File, args: List<String>): CliResult {
        val sub = args.firstOrNull()?.lowercase()
            ?: return CliResult(1, "", "Usage: office pdf <info|read|ocr|search|extract-blocks|translate-overlay|create|from-images|merge|split|rotate|delete-pages|reorder|page-numbers|format-a4|watermark|stamp-image|render-pages> ...")
        return when (sub) {
            "info" -> {
                val file = requireExistingFile(workspaceDir, args.getOrNull(1) ?: return CliResult(1, "", "Usage: office pdf info <file>"))
                CliResult(0, PdfEngine.getInfo(context, file))
            }
            "read" -> {
                val file = requireExistingFile(workspaceDir, args.getOrNull(1) ?: return CliResult(1, "", "Usage: office pdf read <file> [--from 1] [--to 10]"))
                val from = flagInt(args, "--from") ?: 1
                val to = flagInt(args, "--to")
                CliResult(0, clipOutput(PdfEngine.readPages(context, file, from, to), 35_000))
            }
            "ocr" -> {
                val file = requireExistingFile(workspaceDir, args.getOrNull(1) ?: return CliResult(1, "", "Usage: office pdf ocr <file.pdf> [--from 1] [--to 10]"))
                val from = flagInt(args, "--from") ?: 1
                val to = flagInt(args, "--to")
                CliResult(0, clipOutput(PdfEngine.ocrPages(file, from, to), 35_000))
            }
            "search" -> {
                if (args.size < 3) return CliResult(1, "", "Usage: office pdf search <file> <query>")
                val file = requireExistingFile(workspaceDir, args[1])
                CliResult(0, PdfEngine.search(context, file, args.drop(2).joinToString(" ")))
            }
            "extract-blocks" -> {
                val file = requireExistingFile(workspaceDir, args.getOrNull(1) ?: return CliResult(1, "", "Usage: office pdf extract-blocks <file.pdf> [--from 1] [--to 10]"))
                val from = flagInt(args, "--from") ?: 1
                val to = flagInt(args, "--to")
                val blocks = PdfEngine.extractTextBlocks(context, file, from, to)
                if (blocks.isEmpty()) {
                    return CliResult(0, "(No extractable text blocks found in ${file.name}; pages may be scanned images.)")
                }
                val out = buildString {
                    appendLine("Extracted ${blocks.size} text block(s) from ${file.name} (pass IDs to 'office pdf translate-overlay' to preserve images/covers/layout):")
                    for (b in blocks) {
                        val sizeStr = String.format(Locale.US, "%.1f", b.fontSize)
                        appendLine("[${b.id}] page=${b.page} size=${sizeStr} bold=${b.isBold} | ${b.text}")
                    }
                }.trim()
                CliResult(0, clipOutput(out, 36_000))
            }
            "translate-overlay", "overlay" -> {
                if (args.size < 3) {
                    return CliResult(1, "", "Usage: office pdf translate-overlay <src.pdf> <out.pdf> --blocks '{\"p2_b1\":\"Translated text\"}' [--blocks-file map.json]")
                }
                val srcFile = requireExistingFile(workspaceDir, args[1])
                val outFile = resolveSafe(workspaceDir, args[2])
                val rawJson = flagString(args, "--blocks")
                    ?: flagString(args, "--json")
                    ?: flagString(args, "--blocks-file")?.let { requireExistingFile(workspaceDir, it).readText() }
                    ?: return CliResult(1, "", "Missing --blocks '<json>' or --blocks-file <path>")
                val obj = Json.parseToJsonElement(rawJson).jsonObject
                val map = LinkedHashMap<String, String>()
                for ((k, v) in obj) {
                    map[k] = v.jsonPrimitive.content
                }
                val count = PdfEngine.applyOverlayTranslations(context, srcFile, outFile, map)
                CliResult(
                    0,
                    "Applied layout-preserving PDF overlay to $count block(s) -> ${outFile.name} (${formatBytes(outFile.length())}). Covers, illustrations, photos, and layouts were preserved.",
                    touchedFiles = listOf(outFile),
                )
            }
            "create" -> {
                val outName = args.getOrNull(1) ?: return CliResult(1, "", "Usage: office pdf create <out.pdf> --md \"# Title...\" [--title \"Title\"]")
                val outFile = resolveSafe(workspaceDir, outName)
                val md = (flagString(args, "--md") ?: flagString(args, "--text")
                    ?: return CliResult(1, "", "Missing --md or --text")).replace("\\n", "\n")
                val title = flagString(args, "--title")
                PdfEngine.createFromText(context, outFile, md, title)
                CliResult(0, "Created PDF ${outFile.name} (${formatBytes(outFile.length())}).", touchedFiles = listOf(outFile))
            }
            "from-images" -> {
                val outName = args.getOrNull(1) ?: return CliResult(1, "", "Usage: office pdf from-images <out.pdf> --images \"img1.jpg,img2.png\" [--filter original|enhance|bw]")
                val outFile = resolveSafe(workspaceDir, outName)
                val imgsRaw = flagString(args, "--images") ?: return CliResult(1, "", "Missing --images comma-separated filenames")
                val imgFiles = imgsRaw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.map { requireExistingFile(workspaceDir, it) }
                val filter = when ((flagString(args, "--filter") ?: "enhance").lowercase()) {
                    "original", "none" -> ScanFilterMode.ORIGINAL
                    "bw", "mono", "grayscale" -> ScanFilterMode.BW_SCAN
                    else -> ScanFilterMode.DOCUMENT_ENHANCE
                }
                val pages = PdfEngine.createPdfFromImages(context, imgFiles, outFile, filterMode = filter, fitA4 = true)
                CliResult(0, "Created PDF ${outFile.name} from $pages image(s) (${formatBytes(outFile.length())}).", touchedFiles = listOf(outFile))
            }
            "merge" -> {
                val outName = flagString(args, "--out") ?: args.lastOrNull()
                if (args.size < 4 || outName == null) {
                    return CliResult(1, "", "Usage: office pdf merge <in1.pdf> <in2.pdf> [...] --out <merged.pdf>")
                }
                val inputs = args.drop(1).takeWhile { it != "--out" }.map { requireExistingFile(workspaceDir, it) }
                val outFile = resolveSafe(workspaceDir, outName)
                PdfEngine.merge(context, inputs, outFile)
                CliResult(0, "Merged ${inputs.size} PDFs into ${outFile.name}.", touchedFiles = listOf(outFile))
            }
            "split" -> {
                val file = requireExistingFile(workspaceDir, args.getOrNull(1) ?: return CliResult(1, "", "Usage: office pdf split <in.pdf> --from 1 --to 3 --out <out.pdf>"))
                val from = flagInt(args, "--from") ?: 1
                val to = flagInt(args, "--to") ?: from
                val outName = flagString(args, "--out") ?: "${file.nameWithoutExtension}_${from}_${to}.pdf"
                val outFile = resolveSafe(workspaceDir, outName)
                PdfEngine.split(context, file, from, to, outFile)
                CliResult(0, "Split pages $from-$to into ${outFile.name}.", touchedFiles = listOf(outFile))
            }
            "format-a4" -> {
                val file = requireExistingFile(workspaceDir, args.getOrNull(1) ?: return CliResult(1, "", "Usage: office pdf format-a4 <file.pdf> [--landscape] [--margin-pt 24]"))
                val landscape = args.any { it.equals("--landscape", true) }
                val marginPt = (flagInt(args, "--margin-pt") ?: 24).toFloat()
                val pages = safeEdit(workspaceId, workspaceDir, file, "pdf_format_a4") { working ->
                    PdfEngine.formatPdfA4(context, working, landscape = landscape, marginPt = marginPt)
                }
                CliResult(0, "Scaled $pages PDF page(s) in ${file.name} in-place onto A4 (${if (landscape) "landscape" else "portrait"}).", touchedFiles = listOf(file))
            }
            "watermark" -> {
                val srcFile = requireExistingFile(workspaceDir, args.getOrNull(1) ?: return CliResult(1, "", "Usage: office pdf watermark <src.pdf> [<out.pdf>] --text \"BẢN NHÁP\" [--opacity 0.22] [--angle 45] [--color #DC2626]"))
                val outCandidate = args.getOrNull(2)?.takeIf { !it.startsWith("--") }
                val outFile = if (outCandidate != null) resolveSafe(workspaceDir, outCandidate) else srcFile
                val wmText = flagString(args, "--text") ?: return CliResult(1, "", "Missing --text for watermark")
                val opacity = flagFloat(args, "--opacity") ?: 0.22f
                val angle = flagFloat(args, "--angle") ?: 45f
                val color = flagString(args, "--color") ?: "#DC2626"
                val size = flagFloat(args, "--size") ?: 52f
                val pages = safeEdit(workspaceId, workspaceDir, outFile, "pdf_watermark") { working ->
                    val inputPdf = if (outFile == srcFile) working else srcFile
                    PdfEngine.addWatermark(context, inputPdf, working, wmText, opacity, angle, color, size)
                }
                CliResult(0, "Added watermark '$wmText' across $pages page(s) -> ${outFile.name}.", touchedFiles = listOf(outFile))
            }
            "stamp-image", "sign" -> {
                val srcFile = requireExistingFile(workspaceDir, args.getOrNull(1) ?: return CliResult(1, "", "Usage: office pdf stamp-image <src.pdf> [<out.pdf>] --image <sig.png> [--pages last|all|first|1,2] [--x 400] [--y 52] [--width 110]"))
                val outCandidate = args.getOrNull(2)?.takeIf { !it.startsWith("--") }
                val outFile = if (outCandidate != null) resolveSafe(workspaceDir, outCandidate) else srcFile
                val imgPath = flagString(args, "--image") ?: return CliResult(1, "", "Missing --image path")
                val imgFile = requireExistingFile(workspaceDir, imgPath)
                val pagesSpec = flagString(args, "--pages") ?: "last"
                val xPt = flagFloat(args, "--x")
                val yPt = flagFloat(args, "--y")
                val widthPt = flagFloat(args, "--width") ?: 110f
                val count = safeEdit(workspaceId, workspaceDir, outFile, "pdf_stamp_image") { working ->
                    val inputPdf = if (outFile == srcFile) working else srcFile
                    PdfEngine.stampImage(context, inputPdf, working, imgFile, pagesSpec, xPt, yPt, widthPt)
                }
                CliResult(0, "Stamped ${imgFile.name} onto $count page(s) -> ${outFile.name}.", touchedFiles = listOf(outFile))
            }
            "render-pages" -> {
                val srcFile = requireExistingFile(workspaceDir, args.getOrNull(1) ?: return CliResult(1, "", "Usage: office pdf render-pages <src.pdf> [--from 1] [--to 5] [--prefix page] [--width-px 1440]"))
                val from = flagInt(args, "--from") ?: 1
                val to = flagInt(args, "--to")
                val prefix = flagString(args, "--prefix") ?: srcFile.nameWithoutExtension
                val widthPx = (flagInt(args, "--width-px") ?: 1440).coerceIn(480, 2400)
                val rendered = PdfEngine.renderPagesToFiles(srcFile, workspaceDir, from, to, prefix, widthPx)
                CliResult(0, "Rendered ${rendered.size} PDF page(s) to PNG: ${rendered.joinToString { it.name }}", touchedFiles = rendered)
            }
            "rotate" -> {
                val srcFile = requireExistingFile(workspaceDir, args.getOrNull(1) ?: return CliResult(1, "", "Usage: office pdf rotate <src.pdf> [<out.pdf>] [--pages all|1,3-5] [--degrees 90|180|270]"))
                val outCandidate = args.getOrNull(2)?.takeIf { !it.startsWith("--") }
                val outFile = if (outCandidate != null) resolveSafe(workspaceDir, outCandidate) else srcFile
                val pagesSpec = flagString(args, "--pages") ?: "all"
                val deg = flagInt(args, "--degrees") ?: 90
                val count = safeEdit(workspaceId, workspaceDir, outFile, "pdf_rotate") { working ->
                    val inputPdf = if (outFile == srcFile) working else srcFile
                    PdfEngine.rotatePages(context, inputPdf, working, pagesSpec, deg)
                }
                CliResult(0, "Rotated $count page(s) by $deg° -> ${outFile.name}.", touchedFiles = listOf(outFile))
            }
            "delete-pages" -> {
                val srcFile = requireExistingFile(workspaceDir, args.getOrNull(1) ?: return CliResult(1, "", "Usage: office pdf delete-pages <src.pdf> [<out.pdf>] --pages \"2,4-5\""))
                val outCandidate = args.getOrNull(2)?.takeIf { !it.startsWith("--") }
                val outFile = if (outCandidate != null) resolveSafe(workspaceDir, outCandidate) else srcFile
                val pagesSpec = flagString(args, "--pages") ?: return CliResult(1, "", "Missing --pages for delete-pages")
                val count = safeEdit(workspaceId, workspaceDir, outFile, "pdf_delete_pages") { working ->
                    val inputPdf = if (outFile == srcFile) working else srcFile
                    PdfEngine.deletePages(context, inputPdf, working, pagesSpec)
                }
                CliResult(0, "Deleted $count page(s) -> ${outFile.name}.", touchedFiles = listOf(outFile))
            }
            "reorder" -> {
                val srcFile = requireExistingFile(workspaceDir, args.getOrNull(1) ?: return CliResult(1, "", "Usage: office pdf reorder <src.pdf> [<out.pdf>] --order \"3,1,2\""))
                val outCandidate = args.getOrNull(2)?.takeIf { !it.startsWith("--") }
                val outFile = if (outCandidate != null) resolveSafe(workspaceDir, outCandidate) else srcFile
                val orderRaw = flagString(args, "--order") ?: return CliResult(1, "", "Missing --order comma-separated 1-based page indices")
                val order = orderRaw.split(',').mapNotNull { it.trim().toIntOrNull() }
                val count = safeEdit(workspaceId, workspaceDir, outFile, "pdf_reorder") { working ->
                    val inputPdf = if (outFile == srcFile) working else srcFile
                    PdfEngine.reorderPages(context, inputPdf, working, order)
                }
                CliResult(0, "Reordered $count page(s) -> ${outFile.name}.", touchedFiles = listOf(outFile))
            }
            "page-numbers" -> {
                val srcFile = requireExistingFile(workspaceDir, args.getOrNull(1) ?: return CliResult(1, "", "Usage: office pdf page-numbers <src.pdf> [<out.pdf>] [--format \"Trang {page} / {total}\"] [--position bottom_center|bottom_right|top_right] [--start 1]"))
                val outCandidate = args.getOrNull(2)?.takeIf { !it.startsWith("--") }
                val outFile = if (outCandidate != null) resolveSafe(workspaceDir, outCandidate) else srcFile
                val fmt = flagString(args, "--format") ?: "Trang {page} / {total}"
                val pos = flagString(args, "--position") ?: "bottom_center"
                val startNum = flagInt(args, "--start") ?: 1
                val count = safeEdit(workspaceId, workspaceDir, outFile, "pdf_page_numbers") { working ->
                    val inputPdf = if (outFile == srcFile) working else srcFile
                    PdfEngine.addPageNumbers(context, inputPdf, working, fmt, pos, startNum)
                }
                CliResult(0, "Added page numbers across $count page(s) -> ${outFile.name}.", touchedFiles = listOf(outFile))
            }
            else -> CliResult(1, "", "Unknown pdf subcommand: $sub")
        }
    }

    private fun cmdBatch(workspaceId: String, workspaceDir: File, args: List<String>): CliResult {
        val action = args.firstOrNull()?.lowercase()
            ?: return CliResult(1, "", "Usage: office batch <format-a4|info|audit|watermark|merge-pdf> [--ext docx|xlsx|pdf|all] [--files \"a,b\"] ...")
        val filesFlag = flagString(args, "--files")
        val extFilter = (flagString(args, "--ext") ?: "all").lowercase()
        val candidateFiles = if (!filesFlag.isNullOrBlank()) {
            filesFlag.split(',').map { it.trim() }.filter { it.isNotEmpty() }.map { requireExistingFile(workspaceDir, it) }
        } else {
            workspaceDir.listFiles()
                ?.filter { it.isFile && !it.name.startsWith(".tmp_") }
                ?.filter { extFilter == "all" || it.extension.equals(extFilter, ignoreCase = true) }
                ?.sortedBy { it.name.lowercase() }
                .orEmpty()
        }

        return when (action) {
            "format-a4" -> {
                val landscape = args.any { it.equals("--landscape", true) }
                val margins = flagString(args, "--margins") ?: "standard"
                val touched = mutableListOf<File>()
                val logs = mutableListOf<String>()
                for (f in candidateFiles) {
                    when (f.extension.lowercase()) {
                        "docx" -> {
                            safeEdit(workspaceId, workspaceDir, f, "batch_format_a4") { w ->
                                KotlinOoxmlEngine.formatDocxA4(w, landscape = landscape, marginsPreset = margins)
                            }
                            touched.add(f)
                            logs.add("OK ${f.name} (DOCX)")
                        }
                        "xlsx" -> {
                            safeEdit(workspaceId, workspaceDir, f, "batch_format_a4") { w ->
                                KotlinOoxmlEngine.formatXlsxA4(w, landscape = landscape, marginsPreset = margins)
                            }
                            touched.add(f)
                            logs.add("OK ${f.name} (XLSX)")
                        }
                        "pdf" -> {
                            safeEdit(workspaceId, workspaceDir, f, "batch_format_a4") { w ->
                                PdfEngine.formatPdfA4(context, w, landscape = landscape)
                            }
                            touched.add(f)
                            logs.add("OK ${f.name} (PDF)")
                        }
                    }
                }
                if (touched.isEmpty()) CliResult(0, "No DOCX/XLSX/PDF files matched for batch format-a4.")
                else CliResult(0, "Batch formatted ${touched.size} file(s) for A4:\n" + logs.joinToString("\n"), touchedFiles = touched)
            }
            "info" -> {
                if (candidateFiles.isEmpty()) return CliResult(0, "No matching files in workspace.")
                val out = candidateFiles.joinToString("\n\n---\n") { f ->
                    cmdInfo(workspaceDir, listOf(f.name)).stdout
                }
                CliResult(0, clipOutput(out, 35_000))
            }
            "audit" -> {
                val xlsxFiles = candidateFiles.filter { it.extension.equals("xlsx", true) }
                if (xlsxFiles.isEmpty()) return CliResult(0, "No XLSX files found for batch audit.")
                val touched = mutableListOf<File>()
                val sb = StringBuilder()
                for (f in xlsxFiles) {
                    val report = XlsxFormulaEngine.auditWorkbook(f, recalculate = true)
                    if (report.recalculatedCount > 0) touched.add(f)
                    sb.appendLine("${f.name}: ${report.totalFormulas} formula(s), ${report.issues.size} issue(s)")
                    report.issues.take(5).forEach { sb.appendLine("  - $it") }
                }
                CliResult(0, sb.toString().trim(), touchedFiles = touched)
            }
            "watermark" -> {
                val wmText = flagString(args, "--text") ?: return CliResult(1, "", "Missing --text for batch watermark")
                val opacity = flagFloat(args, "--opacity") ?: 0.22f
                val angle = flagFloat(args, "--angle") ?: 45f
                val color = flagString(args, "--color") ?: "#DC2626"
                val pdfs = candidateFiles.filter { it.extension.equals("pdf", true) }
                if (pdfs.isEmpty()) return CliResult(0, "No PDF files found for batch watermark.")
                pdfs.forEach { f ->
                    safeEdit(workspaceId, workspaceDir, f, "batch_watermark") { w ->
                        PdfEngine.addWatermark(context, w, w, wmText, opacity, angle, color)
                    }
                }
                CliResult(0, "Watermarked ${pdfs.size} PDF file(s) with '$wmText': ${pdfs.joinToString { it.name }}", touchedFiles = pdfs)
            }
            "merge-pdf" -> {
                val outName = flagString(args, "--out") ?: "batch_merged.pdf"
                val pdfs = candidateFiles.filter { it.extension.equals("pdf", true) && !it.name.equals(outName, true) }
                if (pdfs.size < 2) return CliResult(1, "", "Need at least 2 PDF files to merge.")
                val outFile = resolveSafe(workspaceDir, outName)
                PdfEngine.merge(context, pdfs, outFile)
                CliResult(0, "Batch merged ${pdfs.size} PDFs -> ${outFile.name}.", touchedFiles = listOf(outFile))
            }
            else -> CliResult(1, "", "Unknown batch action '$action'. Use: format-a4|info|audit|watermark|merge-pdf")
        }
    }

    private fun extractTextUnified(file: File): String {
        return when (val ext = file.extension.lowercase()) {
            "pdf" -> PdfEngine.readPages(context, file)
            "txt", "md", "csv", "json", "xml", "log", "html", "htm", "bas", "yml", "yaml" -> file.readText()
            "png", "jpg", "jpeg", "webp", "bmp", "gif" -> {
                val ocr = runCatching { MlKitOcrEngine.ocrImageFile(file) }.getOrDefault("")
                if (ocr.isNotBlank()) {
                    "[Image file: ${file.name}, ${formatBytes(file.length())}]\n[OCR trên thiết bị]\n$ocr"
                } else {
                    "[Image file: ${file.name}, ${formatBytes(file.length())}]"
                }
            }
            else -> {
                NativeOxideBridge.extractText(file.absolutePath).getOrElse {
                    when (ext) {
                        "docx" -> KotlinOoxmlEngine.readDocxText(file)
                        "xlsx" -> KotlinOoxmlEngine.readXlsxMarkdown(file)
                        "pptx" -> KotlinOoxmlEngine.readPptxMarkdown(file)
                        else -> throw IllegalStateException("Reading .$ext requires native JNI build: ${it.message}")
                    }
                }
            }
        }
    }

    private fun inferCellType(value: String): String {
        val v = value.trim()
        return when {
            v.isEmpty() -> "empty"
            v.startsWith("=") -> "formula"
            v.equals("true", true) || v.equals("false", true) -> "bool"
            v.toDoubleOrNull() != null -> "number"
            else -> "string"
        }
    }

    private fun parseRowsFromInput(raw: String): List<List<String>> {
        val normalized = raw.replace("\\n", "\n").lines().filter { it.isNotBlank() }
        if (normalized.isEmpty()) return listOf(listOf("Empty"))
        return if (normalized.first().trim().startsWith("|")) {
            normalized
                .filterNot { it.trim().matches(Regex("""^\|[\s\-:|]+\|$""")) }
                .map { line ->
                    line.trim().trim('|').split('|').map { it.trim() }
                }
        } else {
            normalized.map { line -> line.split(',').map { it.trim() } }
        }
    }

    private fun parseHeadersFlag(raw: String): List<String> {
        val t = raw.trim()
        if (t.startsWith("[")) {
            val arr = runCatching { Json.parseToJsonElement(t).jsonArray }.getOrNull()
            if (arr != null) {
                return arr.map { (it as? JsonPrimitive)?.content ?: it.toString() }
            }
        }
        return t.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun parseJsonRowsInput(rawJson: String, headersFlag: String? = null): List<List<String>> {
        val arr = Json.parseToJsonElement(rawJson.trim()).jsonArray
        val out = mutableListOf<List<String>>()
        if (!headersFlag.isNullOrBlank()) {
            out.add(parseHeadersFlag(headersFlag))
        }
        for (el in arr) {
            val rowArr = el as? JsonArray ?: continue
            out.add(rowArr.map { cell -> (cell as? JsonPrimitive)?.content ?: cell.toString() })
        }
        return out
    }

    private fun positionalArgsAfterCommand(rest: List<String>): List<String> {
        val out = mutableListOf<String>()
        var skipNext = false
        for (tok in rest) {
            if (skipNext) {
                skipNext = false
                continue
            }
            if (tok.startsWith("--")) {
                if (tok !in setOf("--landscape", "--recalc", "--no-page-num")) {
                    skipNext = true
                }
                continue
            }
            out.add(tok)
        }
        return out
    }

    private fun flagString(args: List<String>, flag: String): String? {
        val idx = args.indexOf(flag)
        return if (idx >= 0 && idx + 1 < args.size) args[idx + 1] else null
    }

    private fun flagInt(args: List<String>, flag: String): Int? =
        flagString(args, flag)?.toIntOrNull()

    private fun flagFloat(args: List<String>, flag: String): Float? =
        flagString(args, flag)?.toFloatOrNull()

    private fun clipOutput(text: String, maxChars: Int): String {
        return if (text.length <= maxChars) text
        else text.take(maxChars) + "\n\n... [Truncated at $maxChars of ${text.length} chars]"
    }

    private fun helpText(): String = """
        NexoAI Office CLI (sandboxed to active workspace):
        - office ls | office info <file> | office search <file> <query> | office compare <fileA> <fileB>
        - office markdown <file> | office ocr <image_or_pdf> | office replace <file> <find> <replace>
        - office xlsx sheets|read|set|create|create-book|add-sheet|set-range|append-rows|pivot|audit|format-a4
        - office vba create <out.bas> --code "..." [--module ModuleName]
        - office docx create <out.docx> --md "..." [--preset official|contract|report|modern] (supports ![caption](img.png))
        - office docx append|add-image|format-a4|fill-template|mail-merge
        - office pptx slides|create|add-image|add-slide|replace-slide|delete-slide|render-slides
        - office pdf info|read|ocr|search|extract-blocks|translate-overlay|create|from-images|merge|split|rotate|delete-pages|reorder|page-numbers|format-a4|watermark|stamp-image|render-pages
        - office batch format-a4|info|audit|watermark|merge-pdf
    """.trimIndent()

    companion object {
        fun tokenize(input: String): List<String> {
            val tokens = mutableListOf<String>()
            val current = StringBuilder()
            var quote: Char? = null
            var escaped = false
            for (ch in input) {
                when {
                    escaped -> {
                        if (quote == '"') {
                            when (ch) {
                                '"', '\\' -> current.append(ch)
                                'n' -> current.append("\\n")
                                't' -> current.append("\\t")
                                else -> current.append('\\').append(ch)
                            }
                        } else {
                            current.append(ch)
                        }
                        escaped = false
                    }
                    ch == '\\' && quote != '\'' -> {
                        escaped = true
                    }
                    quote != null -> {
                        if (ch == quote) {
                            quote = null
                        } else {
                            current.append(ch)
                        }
                    }
                    ch == '"' || ch == '\'' -> {
                        quote = ch
                    }
                    ch.isWhitespace() -> {
                        if (current.isNotEmpty()) {
                            tokens.add(current.toString())
                            current.setLength(0)
                        }
                    }
                    else -> current.append(ch)
                }
            }
            if (current.isNotEmpty()) tokens.add(current.toString())
            return tokens
        }

        fun formatBytes(bytes: Long): String = when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
            else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        }
    }
}
