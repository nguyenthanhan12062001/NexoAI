package com.example.office

import android.content.Context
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
            "txt", "md", "csv", "json", "xml", "log" -> file.readText()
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

    private fun cmdXlsx(workspaceDir: File, args: List<String>): CliResult {
        val sub = args.firstOrNull()?.lowercase()
            ?: return CliResult(1, "", "Usage: office xlsx <sheets|read|set|create> ...")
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
                CliResult(0, "Updated ${file.name} sheet[$sheetIdx] $cellRef = $value ($kind)", touchedFiles = listOf(file))
            }
            "create" -> {
                val outName = args.getOrNull(1) ?: return CliResult(1, "", "Usage: office xlsx create <out.xlsx> --csv \"A,B\\n1,2\" [--sheet Sheet1]")
                val outFile = resolveSafe(workspaceDir, outName)
                val csv = flagString(args, "--csv") ?: flagString(args, "--md")
                    ?: return CliResult(1, "", "Missing --csv or --md content")
                val sheetName = flagString(args, "--sheet") ?: "Sheet1"
                val rows = parseRowsFromInput(csv)
                KotlinOoxmlEngine.createXlsxFromRows(rows, outFile, sheetName)
                CliResult(0, "Created spreadsheet ${outFile.name} (${rows.size} rows).", touchedFiles = listOf(outFile))
            }
            else -> CliResult(1, "", "Unknown xlsx subcommand: $sub")
        }
    }

    private fun cmdDocx(workspaceDir: File, args: List<String>): CliResult {
        val sub = args.firstOrNull()?.lowercase()
            ?: return CliResult(1, "", "Usage: office docx <create|append> ...")
        return when (sub) {
            "create" -> {
                val outName = args.getOrNull(1) ?: return CliResult(1, "", "Usage: office docx create <out.docx> --md \"# Title...\"")
                val outFile = resolveSafe(workspaceDir, outName)
                val md = flagString(args, "--md") ?: flagString(args, "--text")
                    ?: return CliResult(1, "", "Missing --md or --text content")
                val normalized = md.replace("\\n", "\n")
                NativeOxideBridge.createFromMarkdown(normalized, "docx", outFile.absolutePath)
                    .getOrElse { KotlinOoxmlEngine.createDocxFromMarkdown(normalized, outFile) }
                CliResult(0, "Created DOCX ${outFile.name} (${formatBytes(outFile.length())}).", touchedFiles = listOf(outFile))
            }
            "append" -> {
                val file = requireExistingFile(workspaceDir, args.getOrNull(1) ?: return CliResult(1, "", "Usage: office docx append <file> <text> [--heading 1..3]"))
                val text = args.getOrNull(2) ?: return CliResult(1, "", "Missing paragraph text")
                val heading = flagInt(args, "--heading") ?: 0
                KotlinOoxmlEngine.appendDocxParagraph(file, text.replace("\\n", "\n"), heading)
                CliResult(0, "Appended paragraph to ${file.name}.", touchedFiles = listOf(file))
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
                val outName = args.getOrNull(1) ?: return CliResult(1, "", "Usage: office pptx create <out.pptx> --md \"# Slide 1\\n- Point\\n---\\n# Slide 2\"")
                val outFile = resolveSafe(workspaceDir, outName)
                val md = (flagString(args, "--md") ?: flagString(args, "--text")
                    ?: return CliResult(1, "", "Missing --md content")).replace("\\n", "\n")
                NativeOxideBridge.createFromMarkdown(md, "pptx", outFile.absolutePath)
                    .getOrElse { KotlinOoxmlEngine.createPptxFromMarkdown(md, outFile) }
                CliResult(0, "Created PPTX ${outFile.name} (${formatBytes(outFile.length())}).", touchedFiles = listOf(outFile))
            }
            else -> CliResult(1, "", "Unknown pptx subcommand: $sub")
        }
    }

    private fun cmdPdf(workspaceDir: File, args: List<String>): CliResult {
        val sub = args.firstOrNull()?.lowercase()
            ?: return CliResult(1, "", "Usage: office pdf <info|read|search|create|merge|split> ...")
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
            "create" -> {
                val outName = args.getOrNull(1) ?: return CliResult(1, "", "Usage: office pdf create <out.pdf> --md \"# Title...\" [--title \"Title\"]")
                val outFile = resolveSafe(workspaceDir, outName)
                val md = (flagString(args, "--md") ?: flagString(args, "--text")
                    ?: return CliResult(1, "", "Missing --md or --text")).replace("\\n", "\n")
                val title = flagString(args, "--title")
                PdfEngine.createFromText(context, outFile, md, title)
                CliResult(0, "Created PDF ${outFile.name} (${formatBytes(outFile.length())}).", touchedFiles = listOf(outFile))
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
            else -> CliResult(1, "", "Unknown pdf subcommand: $sub")
        }
    }

    private fun extractTextUnified(file: File): String {
        return when (val ext = file.extension.lowercase()) {
            "pdf" -> PdfEngine.readPages(context, file)
            "txt", "md", "csv", "json", "xml", "log" -> file.readText()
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
        - office ls
        - office info <file>
        - office text <file> [--max-chars 30000]
        - office markdown <file> [--max-chars 35000]
        - office search <file> <query>
        - office replace <file> <find> <replace>
        - office xlsx sheets <file>
        - office xlsx read <file> [--sheet 0] [--max-rows 80]
        - office xlsx set <file> <sheetIndex> <cellRef> <value> [--type string|number|bool|formula]
        - office xlsx create <out.xlsx> --csv "Col1,Col2\nA,10" [--sheet Sheet1]
        - office docx create <out.docx> --md "# Title\nContent..."
        - office docx append <file> "<paragraph>" [--heading 1|2|3]
        - office pptx slides <file>
        - office pptx create <out.pptx> --md "# Slide 1\n- Bullet\n---\n# Slide 2"
        - office pdf info|read|search <file> [--from 1 --to 5]
        - office pdf create <out.pdf> --md "# Title\nContent..." [--title "Title"]
        - office pdf merge <a.pdf> <b.pdf> --out <merged.pdf>
        - office pdf split <in.pdf> --from 1 --to 3 --out <part.pdf>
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
