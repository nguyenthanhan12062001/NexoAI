package com.example.data

import com.example.data.db.LocalDatasetEntity
import com.example.data.db.SavedPipelineEntity
import com.example.data.db.ToolEcosystemDao
import com.example.validation.ValidationEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.util.Locale
import java.util.UUID

@Serializable
data class TransformStepSpec(
    val op: String, // clean_missing | deduplicate | filter | sort | group_by | pivot | computed_column | join | append | select_columns | rename_columns
    val mode: String = "drop",
    val column: String? = null,
    val operator: String? = null,
    val value: String? = null,
    val fillValue: String? = null,
    val keyColumns: List<String> = emptyList(),
    val groupBy: List<String> = emptyList(),
    val rowColumns: List<String> = emptyList(),
    val pivotColumn: String? = null,
    val valueColumn: String? = null,
    val aggOp: String = "sum",
    val includeTotals: Boolean = true,
    val aggregations: List<AggSpecInput> = emptyList(),
    val sortBy: List<SortSpecInput> = emptyList(),
    val expression: String? = null,
    val newColumn: String? = null,
    val rightFile: String? = null,
    val rightSheet: String? = null,
    val leftKey: String? = null,
    val rightKey: String? = null,
    val joinType: String? = null,
    val columns: List<String> = emptyList(),
    val renameMap: Map<String, String> = emptyMap(),
)

data class PipelineExecutionResult(
    val dataset: TabularDataset,
    val stepLogs: List<String>,
    val outputFile: File? = null,
)

/**
 * Power Query-style multi-step transformation pipeline & local structured SQL-table repository.
 */
class DataTransformationEngine(
    private val dao: ToolEcosystemDao,
    private val fileVersionRepository: FileVersionRepository,
) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    fun applySteps(
        initial: TabularDataset,
        steps: List<TransformStepSpec>,
        workspaceDir: File? = null,
    ): Pair<TabularDataset, List<String>> {
        var current = initial
        val logs = mutableListOf<String>()
        steps.forEachIndexed { idx, step ->
            val beforeRows = current.rows.size
            current = when (step.op.trim().lowercase(Locale.US)) {
                "clean_missing" -> DataProcessingEngine.cleanMissing(
                    dataset = current,
                    mode = step.mode.ifBlank { "drop" },
                    fillValue = step.fillValue.orEmpty(),
                    targetColumn = step.column,
                )
                "deduplicate", "dedupe" -> DataProcessingEngine.deduplicate(current, step.keyColumns)
                "filter" -> DataProcessingEngine.filter(
                    dataset = current,
                    column = step.column ?: throw IllegalArgumentException("filter step missing 'column'"),
                    op = step.operator ?: "==",
                    value = step.value.orEmpty(),
                )
                "sort" -> DataProcessingEngine.sort(current, step.sortBy)
                "group_by", "aggregate" -> DataProcessingEngine.groupByAndAggregate(
                    dataset = current,
                    groupColumns = step.groupBy,
                    aggregations = step.aggregations,
                )
                "pivot", "crosstab" -> DataProcessingEngine.pivotTable(
                    dataset = current,
                    rowColumns = step.rowColumns.ifEmpty { step.groupBy },
                    pivotColumn = step.pivotColumn ?: step.column ?: throw IllegalArgumentException("pivot step missing 'pivotColumn'"),
                    valueColumn = step.valueColumn ?: "*",
                    aggOp = step.aggOp.ifBlank { "sum" },
                    includeTotals = step.includeTotals,
                )
                "computed_column", "add_column" -> DataProcessingEngine.addComputedColumn(
                    dataset = current,
                    newColumnName = step.newColumn ?: step.column ?: throw IllegalArgumentException("computed_column missing 'newColumn'"),
                    expression = step.expression ?: throw IllegalArgumentException("computed_column missing 'expression'"),
                )
                "join", "merge" -> {
                    val ws = workspaceDir ?: throw IllegalArgumentException("workspaceDir required for join step")
                    val rfName = step.rightFile ?: throw IllegalArgumentException("join step missing 'rightFile'")
                    val rf = ValidationEngine.resolveSandboxedPath(ws, rfName)
                    val rightDs = DataProcessingEngine.loadDataset(rf, step.rightSheet)
                    val lk = step.leftKey ?: step.column ?: throw IllegalArgumentException("join missing 'leftKey'")
                    val rk = step.rightKey ?: lk
                    DataProcessingEngine.mergeJoin(current, rightDs, lk, rk, step.joinType ?: "inner")
                }
                "append", "union" -> {
                    val ws = workspaceDir ?: throw IllegalArgumentException("workspaceDir required for append step")
                    val rfName = step.rightFile ?: throw IllegalArgumentException("append step missing 'rightFile'")
                    val rf = ValidationEngine.resolveSandboxedPath(ws, rfName)
                    val rightDs = DataProcessingEngine.loadDataset(rf, step.rightSheet)
                    DataProcessingEngine.appendDatasets(current, rightDs)
                }
                "select_columns", "select" -> DataProcessingEngine.selectColumns(current, step.columns)
                "rename_columns", "rename" -> DataProcessingEngine.renameColumns(current, step.renameMap)
                else -> throw IllegalArgumentException("Unknown pipeline step op '${step.op}'")
            }
            logs.add("Step ${idx + 1} (${step.op}): $beforeRows -> ${current.rows.size} row(s), ${current.columns.size} col(s)")
        }
        return current to logs
    }

    suspend fun savePipeline(
        workspaceId: String,
        name: String,
        description: String,
        steps: List<TransformStepSpec>,
        kind: String = "data_transform",
    ): SavedPipelineEntity = withContext(Dispatchers.IO) {
        val cleanName = name.trim()
        val existing = dao.getPipelineByName(workspaceId, cleanName)
        val stepsJson = json.encodeToString(steps)
        val entity = SavedPipelineEntity(
            id = existing?.id ?: UUID.randomUUID().toString(),
            workspaceId = workspaceId,
            name = cleanName,
            description = description.trim(),
            kind = kind,
            stepsJson = stepsJson,
            createdAt = existing?.createdAt ?: System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
        )
        dao.upsertPipeline(entity)
        entity
    }

    suspend fun listPipelines(workspaceId: String): List<SavedPipelineEntity> =
        withContext(Dispatchers.IO) { dao.getPipelines(workspaceId) }

    suspend fun runSavedPipeline(
        workspaceId: String,
        workspaceDir: File,
        pipelineName: String,
        inputFileName: String,
        outputFileName: String? = null,
        sheetSelector: String? = null,
    ): PipelineExecutionResult = withContext(Dispatchers.IO) {
        val entity = dao.getPipelineByName(workspaceId, pipelineName.trim())
            ?: throw IllegalArgumentException("Saved pipeline '$pipelineName' not found in workspace.")
        val steps = json.decodeFromString<List<TransformStepSpec>>(entity.stepsJson)
        val inFile = ValidationEngine.resolveSandboxedPath(workspaceDir, inputFileName)
        val initial = DataProcessingEngine.loadDataset(inFile, sheetSelector)
        val (transformed, logs) = applySteps(initial, steps, workspaceDir)

        var writtenFile: File? = null
        if (!outputFileName.isNullOrBlank()) {
            val outFile = ValidationEngine.resolveSandboxedPath(workspaceDir, outputFileName)
            fileVersionRepository.executeSafeEdit(
                workspaceId = workspaceId,
                workspaceDir = workspaceDir,
                targetFile = outFile,
                operation = "pipeline_${entity.name}",
            ) { working ->
                exportByExtension(transformed, working)
            }
            writtenFile = outFile
        }
        dao.upsertPipeline(entity.copy(updatedAt = System.currentTimeMillis()))
        PipelineExecutionResult(transformed, logs, writtenFile)
    }

    suspend fun runAdhocPipeline(
        workspaceId: String,
        workspaceDir: File,
        inputFileName: String,
        steps: List<TransformStepSpec>,
        outputFileName: String? = null,
        sheetSelector: String? = null,
    ): PipelineExecutionResult = withContext(Dispatchers.IO) {
        val inFile = ValidationEngine.resolveSandboxedPath(workspaceDir, inputFileName)
        val initial = DataProcessingEngine.loadDataset(inFile, sheetSelector)
        val (transformed, logs) = applySteps(initial, steps, workspaceDir)
        var writtenFile: File? = null
        if (!outputFileName.isNullOrBlank()) {
            val outFile = ValidationEngine.resolveSandboxedPath(workspaceDir, outputFileName)
            fileVersionRepository.executeSafeEdit(
                workspaceId = workspaceId,
                workspaceDir = workspaceDir,
                targetFile = outFile,
                operation = "data_transform",
            ) { working ->
                exportByExtension(transformed, working)
            }
            writtenFile = outFile
        }
        PipelineExecutionResult(transformed, logs, writtenFile)
    }

    // -------------------------------------------------------------------------
    // Local SQLite Structured Dataset Tables (parameterized, safe schema)
    // -------------------------------------------------------------------------

    suspend fun importFileToLocalTable(
        workspaceId: String,
        workspaceDir: File,
        fileName: String,
        tableName: String,
        sheetSelector: String? = null,
    ): LocalDatasetEntity = withContext(Dispatchers.IO) {
        val file = ValidationEngine.resolveSandboxedPath(workspaceDir, fileName)
        val ds = DataProcessingEngine.loadDataset(file, sheetSelector)
        val cleanTable = tableName.trim().replace(Regex("""[^A-Za-z0-9_]"""), "_").ifBlank { "dataset" }
        val existing = dao.getDatasetByName(workspaceId, cleanTable)
        val entity = LocalDatasetEntity(
            id = existing?.id ?: UUID.randomUUID().toString(),
            workspaceId = workspaceId,
            tableName = cleanTable,
            sourceFile = file.name,
            columnsJson = json.encodeToString(ds.columns),
            rowsJson = json.encodeToString(ds.rows),
            rowCount = ds.rows.size,
            updatedAt = System.currentTimeMillis(),
        )
        dao.upsertDataset(entity)
        entity
    }

    suspend fun listLocalTables(workspaceId: String): List<LocalDatasetEntity> =
        withContext(Dispatchers.IO) { dao.getDatasets(workspaceId) }

    suspend fun queryLocalTable(
        workspaceId: String,
        tableName: String,
        selectColumns: List<String> = emptyList(),
        whereColumn: String? = null,
        whereOp: String? = null,
        whereValue: String? = null,
        groupBy: List<String> = emptyList(),
        aggregations: List<AggSpecInput> = emptyList(),
        orderByColumn: String? = null,
        ascending: Boolean = true,
        limit: Int = 100,
    ): TabularDataset = withContext(Dispatchers.IO) {
        val entity = dao.getDatasetByName(workspaceId, tableName.trim())
            ?: throw IllegalArgumentException("Local table '$tableName' not found.")
        val cols = json.parseToJsonElement(entity.columnsJson).jsonArray.map { it.jsonPrimitive.content }
        val rows = json.parseToJsonElement(entity.rowsJson).jsonArray.map { rEl ->
            rEl.jsonArray.map { it.jsonPrimitive.content }
        }
        var ds = TabularDataset(cols, rows, "table:${entity.tableName}")
        if (!whereColumn.isNullOrBlank()) {
            ds = DataProcessingEngine.filter(ds, whereColumn, whereOp ?: "==", whereValue.orEmpty())
        }
        if (groupBy.isNotEmpty() || aggregations.isNotEmpty()) {
            val aggs = if (aggregations.isNotEmpty()) aggregations else listOf(AggSpecInput("*", "count", "row_count"))
            ds = DataProcessingEngine.groupByAndAggregate(ds, groupBy, aggs)
        } else if (selectColumns.isNotEmpty()) {
            ds = DataProcessingEngine.selectColumns(ds, selectColumns)
        }
        if (!orderByColumn.isNullOrBlank()) {
            ds = DataProcessingEngine.sort(ds, listOf(SortSpecInput(orderByColumn, ascending)))
        }
        val capped = limit.coerceIn(1, 2000)
        ds.copy(rows = ds.rows.take(capped))
    }

    companion object {
        fun exportByExtension(dataset: TabularDataset, outFile: File, titleBanner: String = "") {
            when (outFile.extension.lowercase(Locale.US)) {
                "csv", "tsv" -> DataProcessingEngine.exportToCsv(dataset, outFile)
                "json" -> DataProcessingEngine.exportToJson(dataset, outFile)
                "xlsx" -> DataProcessingEngine.exportToXlsx(dataset, outFile, titleBanner = titleBanner)
                else -> throw IllegalArgumentException("Unsupported export extension '.${outFile.extension}'. Use csv, json, or xlsx.")
            }
        }
    }
}
