package com.example.office

import android.content.Context
import kotlinx.serialization.json.Json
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

class OfficeCliExecutor(private val context: Context) {

    fun execute(commandLine: String, workspaceDir: File): CliResult {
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
            when (val cmd = args[0].lowercase()) {
                "help", "--help", "-h" -> CliResult(0, helpText())
                "ls", "list" -> cmdList(workspaceDir)
                "info" -> cmdInfo(workspaceDir, args.drop(1))
                "text", "read" -> cmdText(workspaceDir, args.drop(1))
                "markdown", "md" -> cmdMarkdown(workspaceDir, args.drop(1))
                "html" -> cmdHtml(workspaceDir, args.drop(1))
                "ir" -> cmdIr(workspaceDir, args.drop(1))
                "search", "grep" -> cmdSearch(workspaceDir, args.drop(1))
                "replace" -> cmdReplace(workspaceDir, args.drop(1))
                "compare", "diff" -> cmdCompare(workspaceDir, args.drop(1))
                "vba" -> cmdVba(workspaceDir, args.drop(1))
                "xlsx" -> cmdXlsx(workspaceDir, args.drop(1))
                "docx" -> cmdDocx(workspaceDir, args.drop(1))
                "pptx" -> cmdPptx(workspaceDir, args.drop(1))
                "pdf" -> cmdPdf(workspaceDir, args.drop(1))
                else -> CliResult(1, "", "Unknown subcommand '$cmd'. Run 'office help'.")
            }
        } catch (t: Throwable) {
            CliResult(1, "", "Error: ${t.message ?: t::class.simpleName}")
        }
    }

    private fun resolveSafe(workspaceDir: File, rawPath: String): File {
        val clean = rawPath.trim().removePrefix("./")
        val target = File(workspaceDir, clean).canonicalFile
        val base = workspaceDir.canonicalFile
        if (target != base && !target.path.startsWith(base.path + File.separator)) {
            throw SecurityException("Path escapes workspace sandbox: $rawPath")
        }
        return target
    }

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
            "png", "jpg", "jpeg", "webp", "bmp", "gif" -> "[Image file: ${file.name}, ${formatBytes(file.length())}]"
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

    private fun cmdReplace(workspaceDir: File, args: List<String>): CliResult {
        if (args.size < 3) return CliResult(1, "", "Usage: office replace <file> <find> <replace>")
        val file = requireExistingFile(workspaceDir, args[0])
        val find = args[1]
        val replace = args[2]
        val count = NativeOxideBridge.replaceText(file.absolutePath, find, replace).getOrElse {
            when (file.extension.lowercase()) {
                "docx" -> KotlinOoxmlEngine.replaceDocxText(file, find, replace)
                "pptx" -> KotlinOoxmlEngine.replacePptxText(file, find, replace)
                "txt", "md", "csv" -> {
                    val content = file.readText()
                    val hits = content.split(find).size - 1
                    file.writeText(content.replace(find, replace))
                    hits
                }
                else -> throw IllegalArgumentException("Replace unsupported for .${file.extension}")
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

    private fun cmdXlsx(workspaceDir: File, args: List<String>): CliResult {
        val sub = args.firstOrNull()?.lowercase()
            ?: return CliResult(1, "", "Usage: office xlsx <sheets|read|set|create|create-book|add-sheet|set-range|append-rows|audit|format-a4> ...")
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
                if (kind != "formula") {
                    NativeOxideBridge.setXlsxCell(file.absolutePath, sheetIdx, cellRef, value, kind)
                        .getOrElse { KotlinOoxmlEngine.setXlsxCell(file, sheetIdx, cellRef, value, kind) }
                } else {
                    KotlinOoxmlEngine.setXlsxCell(file, sheetIdx, cellRef, value, kind)
                }
                XlsxFormulaEngine.auditWorkbook(file, recalculate = true)
                CliResult(0, "Updated ${file.name} sheet[$sheetIdx] $cellRef = $value ($kind)", touchedFiles = listOf(file))
            }
            "create" -> {
                val outName = args.getOrNull(1) ?: return CliResult(1, "", "Usage: office xlsx create <out.xlsx> --csv \"A,B\\n1,2\" [--sheet Sheet1]")
                val outFile = resolveSafe(workspaceDir, outName)
                val csv = flagString(args, "--csv") ?: flagString(args, "--md")
                    ?: return CliResult(1, "", "Missing --csv or --md content")
                val sheetName = flagString(args, "--sheet") ?: "Sheet1"
                val rows = parseRowsFromInput(csv)
                val audit = XlsxProEngine.createStyledSingleSheet(rows, outFile, sheetName)
                val issueNote = if (audit.issues.isEmpty()) "Formulas OK (${audit.totalFormulas})." else "Formula issues: ${audit.issues.joinToString("; ")}"
                CliResult(0, "Created styled spreadsheet ${outFile.name} (${rows.size} rows). $issueNote", touchedFiles = listOf(outFile))
            }
            "create-book" -> {
                val outName = args.getOrNull(1) ?: return CliResult(1, "", "Usage: office xlsx create-book <out.xlsx> --spec '<json>'")
                val outFile = resolveSafe(workspaceDir, outName)
                val specJson = flagString(args, "--spec")
                    ?: return CliResult(1, "", "Missing --spec JSON")
                val audit = XlsxProEngine.createWorkbookFromJsonSpec(specJson, outFile)
                val issueMsg = if (audit.issues.isEmpty()) "All ${audit.totalFormulas} formula(s) audited & cached cleanly." else "Formula issues: ${audit.issues.joinToString("; ")}"
                CliResult(0, "Created multi-sheet workbook ${outFile.name} (${formatBytes(outFile.length())}). $issueMsg", touchedFiles = listOf(outFile))
            }
            "add-sheet" -> {
                if (args.size < 3) return CliResult(1, "", "Usage: office xlsx add-sheet <file.xlsx> <sheetName> --csv \"Col1,Col2\\nA,1\"")
                val file = requireExistingFile(workspaceDir, args[1])
                val sheetName = args[2]
                val csv = flagString(args, "--csv") ?: flagString(args, "--md")
                    ?: return CliResult(1, "", "Missing --csv or --md")
                val rows = parseRowsFromInput(csv)
                XlsxProEngine.addSheet(file, sheetName, rows)
                XlsxFormulaEngine.auditWorkbook(file, recalculate = true)
                CliResult(0, "Added sheet '$sheetName' (${rows.size} rows) to ${file.name}.", touchedFiles = listOf(file))
            }
            "set-range" -> {
                if (args.size < 4) return CliResult(1, "", "Usage: office xlsx set-range <file.xlsx> <sheet> <startCell> --csv \"A,B\\n1,2\"")
                val file = requireExistingFile(workspaceDir, args[1])
                val sheet = args[2]
                val startCell = args[3]
                val csv = flagString(args, "--csv") ?: flagString(args, "--md")
                    ?: return CliResult(1, "", "Missing --csv or --md")
                val rows = parseRowsFromInput(csv)
                val cells = XlsxProEngine.setRange(file, sheet, startCell, rows)
                val audit = XlsxFormulaEngine.auditWorkbook(file, recalculate = true)
                CliResult(0, "Updated $cells cell(s) in ${file.name} ($sheet!$startCell). Audited ${audit.totalFormulas} formulas.", touchedFiles = listOf(file))
            }
            "append-rows" -> {
                if (args.size < 3) return CliResult(1, "", "Usage: office xlsx append-rows <file.xlsx> <sheet> --csv \"A,1\\nB,2\"")
                val file = requireExistingFile(workspaceDir, args[1])
                val sheet = args[2]
                val csv = flagString(args, "--csv") ?: flagString(args, "--md")
                    ?: return CliResult(1, "", "Missing --csv or --md")
                val rows = parseRowsFromInput(csv)
                val cells = XlsxProEngine.appendRows(file, sheet, rows)
                val audit = XlsxFormulaEngine.auditWorkbook(file, recalculate = true)
                CliResult(0, "Appended ${rows.size} row(s) ($cells cells) to $sheet in ${file.name}. Audited ${audit.totalFormulas} formulas.", touchedFiles = listOf(file))
            }
            "audit" -> {
                val file = requireExistingFile(workspaceDir, args.getOrNull(1) ?: return CliResult(1, "", "Usage: office xlsx audit <file.xlsx> [--recalc]"))
                val recalc = args.any { it.equals("--recalc", true) } || true
                val report = XlsxFormulaEngine.auditWorkbook(file, recalculate = recalc)
                val msg = buildString {
                    appendLine("Audit ${file.name}: ${report.totalFormulas} formula(s), ${report.recalculatedCount} cached value(s) refreshed.")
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
                val sheetCount = KotlinOoxmlEngine.formatXlsxA4(file, landscape = landscape, marginsPreset = margins)
                CliResult(0, "Formatted $sheetCount sheet(s) in ${file.name} in-place for A4 print (${if (landscape) "landscape" else "portrait"}, fitToWidth=1).", touchedFiles = listOf(file))
            }
            else -> CliResult(1, "", "Unknown xlsx subcommand: $sub")
        }
    }

    private fun cmdDocx(workspaceDir: File, args: List<String>): CliResult {
        val sub = args.firstOrNull()?.lowercase()
            ?: return CliResult(1, "", "Usage: office docx <create|append|format-a4|mail-merge> ...")
        return when (sub) {
            "create" -> {
                val outName = args.getOrNull(1) ?: return CliResult(1, "", "Usage: office docx create <out.docx> --md \"# Title...\" [--preset official|contract|report|modern]")
                val outFile = resolveSafe(workspaceDir, outName)
                val md = flagString(args, "--md") ?: flagString(args, "--text")
                    ?: return CliResult(1, "", "Missing --md or --text content")
                val normalized = md.replace("\\n", "\n")
                val preset = flagString(args, "--preset") ?: "modern"
                val margins = flagString(args, "--margins")
                val header = flagString(args, "--header")
                val footer = flagString(args, "--footer")
                val showPageNums = !args.any { it.equals("--no-page-num", true) }
                DocxProEngine.createProDocx(
                    markdown = normalized,
                    outFile = outFile,
                    presetId = preset,
                    marginsOverride = margins,
                    headerText = header,
                    footerText = footer,
                    showPageNumbers = showPageNums,
                )
                CliResult(0, "Created DOCX ${outFile.name} (preset=$preset, ${formatBytes(outFile.length())}).", touchedFiles = listOf(outFile))
            }
            "append" -> {
                val file = requireExistingFile(workspaceDir, args.getOrNull(1) ?: return CliResult(1, "", "Usage: office docx append <file> <text> [--heading 1..3]"))
                val text = args.getOrNull(2) ?: return CliResult(1, "", "Missing paragraph text")
                val heading = flagInt(args, "--heading") ?: 0
                KotlinOoxmlEngine.appendDocxParagraph(file, text.replace("\\n", "\n"), heading)
                CliResult(0, "Appended paragraph to ${file.name}.", touchedFiles = listOf(file))
            }
            "format-a4" -> {
                val file = requireExistingFile(workspaceDir, args.getOrNull(1) ?: return CliResult(1, "", "Usage: office docx format-a4 <file.docx> [--landscape] [--margins standard|narrow|wide|official] [--font-size 11]"))
                val landscape = args.any { it.equals("--landscape", true) }
                val margins = flagString(args, "--margins") ?: "standard"
                val fontSize = flagInt(args, "--font-size") ?: 0
                val summary = KotlinOoxmlEngine.formatDocxA4(file, landscape = landscape, marginsPreset = margins, fontSizePt = fontSize)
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
            else -> CliResult(1, "", "Unknown docx subcommand: $sub")
        }
    }

    private fun cmdPptx(workspaceDir: File, args: List<String>): CliResult {
        val sub = args.firstOrNull()?.lowercase()
            ?: return CliResult(1, "", "Usage: office pptx <slides|create> ...")
        return when (sub) {
            "slides", "read" -> {
                val file = requireExistingFile(workspaceDir, args.getOrNull(1) ?: return CliResult(1, "", "Usage: office pptx slides <file>"))
                CliResult(0, clipOutput(KotlinOoxmlEngine.readPptxMarkdown(file), 35_000))
            }
            "create" -> {
                val outName = args.getOrNull(1) ?: return CliResult(1, "", "Usage: office pptx create <out.pptx> --md \"# Slide 1\\n- Point\\n---\\n# Slide 2\" [--theme navy|minimal|dark|emerald|warm] [--footer \"...\"]")
                val outFile = resolveSafe(workspaceDir, outName)
                val md = (flagString(args, "--md") ?: flagString(args, "--text")
                    ?: return CliResult(1, "", "Missing --md content")).replace("\\n", "\n")
                val theme = flagString(args, "--theme") ?: "navy"
                val footer = flagString(args, "--footer") ?: "NexoAI"
                val slideCount = PptxProEngine.createProPptx(md, outFile, themeId = theme, footerLabel = footer)
                CliResult(0, "Created 16:9 PPTX ${outFile.name} ($slideCount slides, theme=$theme, ${formatBytes(outFile.length())}).", touchedFiles = listOf(outFile))
            }
            else -> CliResult(1, "", "Unknown pptx subcommand: $sub")
        }
    }

    private fun cmdPdf(workspaceDir: File, args: List<String>): CliResult {
        val sub = args.firstOrNull()?.lowercase()
            ?: return CliResult(1, "", "Usage: office pdf <info|read|search|extract-blocks|translate-overlay|create|from-images|merge|split|format-a4> ...")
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
                val pages = PdfEngine.formatPdfA4(context, file, landscape = landscape, marginPt = marginPt)
                CliResult(0, "Scaled $pages PDF page(s) in ${file.name} in-place onto A4 (${if (landscape) "landscape" else "portrait"}).", touchedFiles = listOf(file))
            }
            else -> CliResult(1, "", "Unknown pdf subcommand: $sub")
        }
    }

    private fun extractTextUnified(file: File): String {
        return when (val ext = file.extension.lowercase()) {
            "pdf" -> PdfEngine.readPages(context, file)
            "txt", "md", "csv", "json", "xml", "log", "html", "htm", "bas", "yml", "yaml" -> file.readText()
            "png", "jpg", "jpeg", "webp", "bmp", "gif" -> "[Image file: ${file.name}, ${formatBytes(file.length())}]"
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

    private fun flagString(args: List<String>, flag: String): String? {
        val idx = args.indexOf(flag)
        return if (idx >= 0 && idx + 1 < args.size) args[idx + 1] else null
    }

    private fun flagInt(args: List<String>, flag: String): Int? =
        flagString(args, flag)?.toIntOrNull()

    private fun clipOutput(text: String, maxChars: Int): String {
        return if (text.length <= maxChars) text
        else text.take(maxChars) + "\n\n... [Truncated at $maxChars of ${text.length} chars]"
    }

    private fun helpText(): String = """
        NexoAI Office CLI (sandboxed to active workspace):
        - office ls | office info <file> | office search <file> <query> | office compare <fileA> <fileB>
        - office markdown <file> | office replace <file> <find> <replace>
        - office xlsx sheets|read|set|create|create-book|add-sheet|set-range|append-rows|audit|format-a4
        - office vba create <out.bas> --code "..." [--module ModuleName]
        - office docx create <out.docx> --md "..." [--preset official|contract|report|modern] [--header "..."] [--footer "..."]
        - office docx append <file> "<text>" | office docx format-a4 <file> | office docx mail-merge <tpl.docx> <data.xlsx>
        - office pptx slides <file> | office pptx create <out.pptx> --md "..." [--theme navy|minimal|dark|emerald|warm]
        - office pdf info|read|search|extract-blocks|translate-overlay|create|from-images|merge|split|format-a4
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
                        current.append(ch)
                        escaped = false
                    }
                    ch == '\\' && quote != '\'' -> {
                        if (quote == '"') {
                            current.append(ch)
                        } else {
                            escaped = true
                        }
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
