package com.example.automation

import com.example.data.DataProcessingEngine
import com.example.data.DataTransformationEngine
import com.example.data.FileVersionRepository
import com.example.data.TransformStepSpec
import com.example.office.KotlinOoxmlEngine
import com.example.office.PdfEngine
import com.example.office.XlsxFormulaEngine
import com.example.validation.ValidationEngine
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class VbaInspectionReport(
    val moduleName: String,
    val procedures: List<String>,
    val referencedSheets: List<String>,
    val referencedRanges: List<String>,
    val desktopOnlyApis: List<String>,
    val suggestedSteps: List<TransformStepSpec>,
    val isDirectlyExecutableOnAndroid: Boolean,
)

object VbaInspector {
    private val procRegex = Regex("""(?im)^\s*(?:Public\s+|Private\s+)?(Sub|Function)\s+([A-Za-z_][A-Za-z0-9_]*)\s*\(([^)]*)\)""")
    private val sheetRegex = Regex("""(?i)(?:Worksheets|Sheets)\s*\(\s*"([^"]+)"\s*\)""")
    private val rangeRegex = Regex("""(?i)Range\s*\(\s*"([^"]+)"\s*\)""")
    private val desktopOnlyMarkers = listOf(
        "CreateObject" to "COM/ActiveX Automation (Windows-only)",
        "GetObject" to "COM/ActiveX Binding (Windows-only)",
        "Application.FileDialog" to "Desktop Excel FileDialog",
        "ExportAsFixedFormat" to "Desktop Office PDF COM Printer",
        "ADODB." to "Windows ActiveX Data Objects",
        "WScript." to "Windows Script Host",
        "Shell(" to "OS Shell Execution",
        "Declare PtrSafe" to "Win32 Native DLL P/Invoke",
        "Declare Function" to "Win32 Native DLL P/Invoke",
        "UserForm" to "VBA Desktop MSForms UI",
    )

    fun inspect(codeOrFileText: String, fallbackModuleName: String = "Module1"): VbaInspectionReport {
        val nameMatch = Regex("""(?im)Attribute\s+VB_Name\s*=\s*"([^"]+)"""").find(codeOrFileText)
        val moduleName = nameMatch?.groupValues?.getOrNull(1)?.ifBlank { fallbackModuleName } ?: fallbackModuleName

        val procedures = procRegex.findAll(codeOrFileText).map {
            "${it.groupValues[1]} ${it.groupValues[2]}(${it.groupValues[3].trim()})"
        }.toList()

        val sheets = sheetRegex.findAll(codeOrFileText).map { it.groupValues[1] }.distinct().toList()
        val ranges = rangeRegex.findAll(codeOrFileText).map { it.groupValues[1] }.distinct().toList()

        val incompatible = desktopOnlyMarkers.mapNotNull { (marker, reason) ->
            if (codeOrFileText.contains(marker, ignoreCase = true)) "$marker -> $reason" else null
        }

        val suggested = mutableListOf<TransformStepSpec>()
        if (codeOrFileText.contains("RemoveDuplicates", ignoreCase = true)) {
            suggested.add(TransformStepSpec(op = "deduplicate"))
        }
        if (codeOrFileText.contains("AutoFilter", ignoreCase = true)) {
            suggested.add(TransformStepSpec(op = "filter", column = "<target_col>", operator = "not_empty"))
        }
        if (codeOrFileText.contains(".Sort", ignoreCase = true)) {
            suggested.add(TransformStepSpec(op = "sort"))
        }

        return VbaInspectionReport(
            moduleName = moduleName,
            procedures = procedures,
            referencedSheets = sheets,
            referencedRanges = ranges,
            desktopOnlyApis = incompatible,
            suggestedSteps = suggested,
            isDirectlyExecutableOnAndroid = false,
        )
    }

    fun formatReport(report: VbaInspectionReport): String = buildString {
        appendLine("VBA Inspection: ${report.moduleName}")
        appendLine("- Direct VBA macro execution on Android: NOT supported (desktop Excel VBA runtime unavailable). Use NexoAI workflows/pipelines instead.")
        appendLine("- Procedures (${report.procedures.size}): ${report.procedures.joinToString().ifBlank { "(none)" }}")
        if (report.referencedSheets.isNotEmpty()) {
            appendLine("- Referenced Sheets: ${report.referencedSheets.joinToString()}")
        }
        if (report.referencedRanges.isNotEmpty()) {
            appendLine("- Referenced Ranges: ${report.referencedRanges.joinToString()}")
        }
        if (report.desktopOnlyApis.isNotEmpty()) {
            appendLine("- Incompatible Desktop/COM APIs:")
            report.desktopOnlyApis.forEach { appendLine("  * $it") }
        }
        if (report.suggestedSteps.isNotEmpty()) {
            appendLine("- Suggested NexoAI Pipeline Equivalents:")
            report.suggestedSteps.forEach { appendLine("  * ${it.op}") }
        }
    }.trim()
}

class AutomationEngine(
    private val context: Context,
    private val transformationEngine: DataTransformationEngine,
    private val fileVersionRepository: FileVersionRepository,
) {
    /**
     * Runs built-in batch office/data automation recipes over matching workspace files.
     */
    suspend fun runBatchRecipe(
        workspaceId: String,
        workspaceDir: File,
        recipe: String, // audit_xlsx | clean_csv_to_xlsx | normalize_a4 | extract_all_text_index | run_pipeline_batch
        extFilter: String = "all",
        pipelineName: String? = null,
    ): String = withContext(Dispatchers.IO) {
        workspaceDir.mkdirs()
        val files = workspaceDir.listFiles()
            ?.filter { it.isFile && !it.name.startsWith(".tmp_") }
            ?.filter { extFilter == "all" || it.extension.equals(extFilter, true) }
            ?.sortedBy { it.name.lowercase(Locale.US) }
            .orEmpty()

        when (recipe.trim().lowercase(Locale.US)) {
            "audit_xlsx" -> {
                val targets = files.filter { it.extension.equals("xlsx", true) }
                if (targets.isEmpty()) return@withContext "No XLSX files found to audit."
                targets.joinToString("\n") { f ->
                    val r = XlsxFormulaEngine.auditWorkbook(f, recalculate = true)
                    "${f.name}: formulas=${r.totalFormulas}, recalc=${r.recalculatedCount}, issues=${r.issues.size}" +
                        if (r.issues.isNotEmpty()) " -> ${r.issues.take(3).joinToString("; ")}" else ""
                }
            }
            "clean_csv_to_xlsx" -> {
                val csvs = files.filter { it.extension.equals("csv", true) || it.extension.equals("tsv", true) }
                if (csvs.isEmpty()) return@withContext "No CSV/TSV files found."
                val outLines = mutableListOf<String>()
                for (csv in csvs) {
                    val ds = DataProcessingEngine.cleanMissing(
                        DataProcessingEngine.deduplicate(DataProcessingEngine.loadDataset(csv)),
                        mode = "drop",
                    )
                    val outXlsx = ValidationEngine.resolveSandboxedPath(workspaceDir, "${csv.nameWithoutExtension}.xlsx")
                    fileVersionRepository.executeSafeEdit(workspaceId, workspaceDir, outXlsx, "batch_csv_to_xlsx") { w ->
                        DataProcessingEngine.exportToXlsx(ds, w, titleBanner = csv.nameWithoutExtension)
                    }
                    outLines.add("${csv.name} -> ${outXlsx.name} (${ds.rows.size} rows)")
                }
                "Converted ${csvs.size} CSV/TSV file(s):\n" + outLines.joinToString("\n")
            }
            "normalize_a4" -> {
                var count = 0
                val logs = mutableListOf<String>()
                for (f in files) {
                    when (f.extension.lowercase(Locale.US)) {
                        "docx" -> {
                            fileVersionRepository.executeSafeEdit(workspaceId, workspaceDir, f, "batch_a4") { w ->
                                KotlinOoxmlEngine.formatDocxA4(w)
                            }
                            count++; logs.add("A4 DOCX: ${f.name}")
                        }
                        "xlsx" -> {
                            fileVersionRepository.executeSafeEdit(workspaceId, workspaceDir, f, "batch_a4") { w ->
                                KotlinOoxmlEngine.formatXlsxA4(w)
                            }
                            count++; logs.add("A4 XLSX: ${f.name}")
                        }
                        "pdf" -> {
                            fileVersionRepository.executeSafeEdit(workspaceId, workspaceDir, f, "batch_a4") { w ->
                                PdfEngine.formatPdfA4(context, w)
                            }
                            count++; logs.add("A4 PDF: ${f.name}")
                        }
                    }
                }
                if (count == 0) "No DOCX/XLSX/PDF files matched." else "Normalized $count file(s) to A4:\n" + logs.joinToString("\n")
            }
            "run_pipeline_batch" -> {
                val pName = pipelineName ?: throw IllegalArgumentException("Missing 'pipelineName' for run_pipeline_batch")
                val dataFiles = files.filter { it.extension.lowercase(Locale.US) in setOf("csv", "tsv", "json", "xlsx") }
                if (dataFiles.isEmpty()) return@withContext "No tabular files matched for batch pipeline '$pName'."
                val results = mutableListOf<String>()
                for (f in dataFiles) {
                    val outName = "${f.nameWithoutExtension}_${pName.replace(Regex("[^A-Za-z0-9_-]"), "_")}.xlsx"
                    val res = transformationEngine.runSavedPipeline(workspaceId, workspaceDir, pName, f.name, outName)
                    results.add("${f.name} -> $outName (${res.dataset.rows.size} rows)")
                }
                "Executed pipeline '$pName' on ${dataFiles.size} file(s):\n" + results.joinToString("\n")
            }
            else -> throw IllegalArgumentException("Unknown batch recipe '$recipe'. Use audit_xlsx|clean_csv_to_xlsx|normalize_a4|run_pipeline_batch.")
        }
    }
}
