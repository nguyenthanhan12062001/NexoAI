package com.example.data

import com.example.office.SheetSpec
import com.example.office.WorkbookSpec
import com.example.office.XlsxAuditReport
import com.example.office.XlsxProEngine
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt

data class TabularDataset(
    val columns: List<String>,
    val rows: List<List<String>>,
    val source: String = "",
)

@Serializable
data class AggSpecInput(
    val column: String,
    val op: String, // sum | avg | mean | min | max | count | median | stdev
    val alias: String = "",
)

@Serializable
data class SortSpecInput(
    val column: String,
    val ascending: Boolean = true,
)

data class ColumnStatsReport(
    val column: String,
    val inferredType: String,
    val totalCount: Int,
    val nonNullCount: Int,
    val missingCount: Int,
    val distinctCount: Int,
    val sum: Double? = null,
    val mean: Double? = null,
    val median: Double? = null,
    val min: Double? = null,
    val max: Double? = null,
    val stdev: Double? = null,
)

data class DatasetInspectionReport(
    val source: String,
    val rowCount: Int,
    val columnCount: Int,
    val duplicateRowCount: Int,
    val columns: List<ColumnStatsReport>,
)

object DataProcessingEngine {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    fun loadDataset(file: File, sheetSelector: String? = null, maxRows: Int = 5000): TabularDataset {
        if (!file.exists() || !file.isFile) {
            throw IllegalArgumentException("Dataset file not found: ${file.name}")
        }
        return when (file.extension.lowercase(Locale.US)) {
            "csv" -> loadFromCsv(file, delimiter = detectDelimiter(file.readText()))
            "tsv" -> loadFromCsv(file, delimiter = '\t')
            "json" -> loadFromJson(file)
            "xlsx", "xlsm" -> loadFromXlsx(file, sheetSelector = sheetSelector, maxRows = maxRows)
            else -> throw IllegalArgumentException("Unsupported dataset format '.${file.extension}'. Use CSV, TSV, JSON, or XLSX.")
        }
    }

    fun loadFromCsv(file: File, delimiter: Char = ','): TabularDataset =
        loadCsvString(file.readText(Charsets.UTF_8), source = file.name, delimiter = delimiter)

    fun loadCsvString(raw: String, source: String = "csv", delimiter: Char? = null): TabularDataset {
        val clean = raw.removePrefix("\uFEFF")
        val sep = delimiter ?: detectDelimiter(clean)
        val parsed = parseDelimitedRecords(clean, sep)
            .filter { row -> row.any { it.isNotEmpty() } }
        if (parsed.isEmpty()) return TabularDataset(emptyList(), emptyList(), source)
        val headers = normalizeHeaders(parsed.first())
        val rows = parsed.drop(1).map { r -> normalizeRow(r, headers.size) }
        return TabularDataset(headers, rows, source)
    }

    fun loadFromJson(file: File): TabularDataset =
        loadJsonString(file.readText(Charsets.UTF_8), source = file.name)

    fun loadJsonString(raw: String, source: String = "json"): TabularDataset {
        val el = json.parseToJsonElement(raw.trim())
        return when (el) {
            is JsonArray -> {
                if (el.isEmpty()) return TabularDataset(emptyList(), emptyList(), source)
                if (el.first() is JsonObject) {
                    val colOrder = LinkedHashSet<String>()
                    el.forEach { item ->
                        (item as? JsonObject)?.keys?.forEach { colOrder.add(it) }
                    }
                    val cols = colOrder.toList()
                    val rows = el.mapNotNull { item ->
                        val obj = item as? JsonObject ?: return@mapNotNull null
                        cols.map { key -> primitiveToString(obj[key]) }
                    }
                    TabularDataset(cols, rows, source)
                } else {
                    val rawRows = el.mapNotNull { item ->
                        (item as? JsonArray)?.map { primitiveToString(it) }
                    }
                    if (rawRows.isEmpty()) TabularDataset(emptyList(), emptyList(), source)
                    else {
                        val headers = normalizeHeaders(rawRows.first())
                        TabularDataset(headers, rawRows.drop(1).map { normalizeRow(it, headers.size) }, source)
                    }
                }
            }
            is JsonObject -> {
                val cols = el["columns"]?.jsonArray?.map { primitiveToString(it) }
                    ?: return loadJsonString(
                        (el["data"] ?: el["rows"] ?: throw IllegalArgumentException("JSON object must contain 'columns' & 'rows' or 'data' array.")).toString(),
                        source,
                    )
                val rows = el["rows"]?.jsonArray?.map { rowEl ->
                    normalizeRow(rowEl.jsonArray.map { primitiveToString(it) }, cols.size)
                }.orEmpty()
                TabularDataset(normalizeHeaders(cols), rows, source)
            }
            else -> throw IllegalArgumentException("JSON dataset must be an array of objects or {columns, rows}.")
        }
    }

    fun loadFromXlsx(file: File, sheetSelector: String? = null, maxRows: Int = 5000): TabularDataset {
        val grid = XlsxProEngine.readSheetAsGrid(file, sheetSelector = sheetSelector, maxRows = maxRows)
            .dropWhile { row -> row.all { it.isBlank() } }
            .dropLastWhile { row -> row.all { it.isBlank() } }
        if (grid.isEmpty()) return TabularDataset(emptyList(), emptyList(), file.name)
        val headers = normalizeHeaders(grid.first())
        val rows = grid.drop(1)
            .filter { row -> row.any { it.isNotBlank() } }
            .map { normalizeRow(it, headers.size) }
        return TabularDataset(headers, rows, "${file.name}${sheetSelector?.let { "#$it" }.orEmpty()}")
    }

    fun inspectDataset(dataset: TabularDataset): DatasetInspectionReport {
        val seen = HashSet<List<String>>()
        var duplicates = 0
        for (row in dataset.rows) {
            if (!seen.add(row)) duplicates++
        }
        val stats = descriptiveStats(dataset)
        return DatasetInspectionReport(
            source = dataset.source,
            rowCount = dataset.rows.size,
            columnCount = dataset.columns.size,
            duplicateRowCount = duplicates,
            columns = stats,
        )
    }

    fun descriptiveStats(
        dataset: TabularDataset,
        columnsFilter: List<String> = emptyList(),
    ): List<ColumnStatsReport> {
        val targetIndices = if (columnsFilter.isEmpty()) {
            dataset.columns.indices.toList()
        } else {
            columnsFilter.map { colIdx(dataset, it) }
        }
        return targetIndices.map { cIdx ->
            val name = dataset.columns[cIdx]
            val values = dataset.rows.map { it.getOrElse(cIdx) { "" }.trim() }
            val nonMissing = values.filter { !isMissing(it) }
            val missingCount = values.size - nonMissing.size
            val distinctCount = nonMissing.toSet().size
            val numbers = nonMissing.mapNotNull { it.toDoubleOrNull() }
            val isNumeric = nonMissing.isNotEmpty() && numbers.size == nonMissing.size
            val isBool = !isNumeric && nonMissing.isNotEmpty() && nonMissing.all {
                it.equals("true", true) || it.equals("false", true)
            }
            val inferredType = when {
                isNumeric -> "numeric"
                isBool -> "boolean"
                else -> "text"
            }
            if (numbers.isNotEmpty() && (isNumeric || numbers.size >= nonMissing.size / 2.0)) {
                val sorted = numbers.sorted()
                val sum = numbers.sum()
                val mean = numbers.average()
                val median = if (sorted.size % 2 == 1) {
                    sorted[sorted.size / 2]
                } else {
                    (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
                }
                val stdev = if (numbers.size >= 2) {
                    val variance = numbers.sumOf { (it - mean) * (it - mean) } / (numbers.size - 1)
                    sqrt(variance)
                } else {
                    0.0
                }
                ColumnStatsReport(
                    column = name,
                    inferredType = inferredType,
                    totalCount = values.size,
                    nonNullCount = nonMissing.size,
                    missingCount = missingCount,
                    distinctCount = distinctCount,
                    sum = sum,
                    mean = mean,
                    median = median,
                    min = sorted.first(),
                    max = sorted.last(),
                    stdev = stdev,
                )
            } else {
                ColumnStatsReport(
                    column = name,
                    inferredType = inferredType,
                    totalCount = values.size,
                    nonNullCount = nonMissing.size,
                    missingCount = missingCount,
                    distinctCount = distinctCount,
                )
            }
        }
    }

    fun cleanMissing(
        dataset: TabularDataset,
        mode: String = "drop", // drop | fill | fill_mean | fill_median
        fillValue: String = "",
        targetColumn: String? = null,
    ): TabularDataset {
        val targetIdx = targetColumn?.takeIf { it.isNotBlank() }?.let { colIdx(dataset, it) }
        return when (mode.lowercase(Locale.US)) {
            "drop" -> {
                val kept = dataset.rows.filter { row ->
                    if (targetIdx != null) {
                        !isMissing(row.getOrElse(targetIdx) { "" })
                    } else {
                        row.none { isMissing(it) }
                    }
                }
                dataset.copy(rows = kept)
            }
            "fill", "fill_mean", "fill_median" -> {
                val indicesToFill = if (targetIdx != null) listOf(targetIdx) else dataset.columns.indices.toList()
                val replacementPerCol = HashMap<Int, String>()
                for (c in indicesToFill) {
                    replacementPerCol[c] = when (mode.lowercase(Locale.US)) {
                        "fill_mean" -> {
                            val nums = dataset.rows.mapNotNull { it.getOrElse(c) { "" }.trim().toDoubleOrNull() }
                            if (nums.isEmpty()) fillValue else formatNum(nums.average())
                        }
                        "fill_median" -> {
                            val nums = dataset.rows.mapNotNull { it.getOrElse(c) { "" }.trim().toDoubleOrNull() }.sorted()
                            if (nums.isEmpty()) fillValue else {
                                val med = if (nums.size % 2 == 1) nums[nums.size / 2] else (nums[nums.size / 2 - 1] + nums[nums.size / 2]) / 2.0
                                formatNum(med)
                            }
                        }
                        else -> fillValue
                    }
                }
                val updated = dataset.rows.map { row ->
                    row.mapIndexed { idx, cell ->
                        if (idx in replacementPerCol && isMissing(cell)) replacementPerCol.getValue(idx) else cell
                    }
                }
                dataset.copy(rows = updated)
            }
            else -> throw IllegalArgumentException("Unsupported cleanMissing mode '$mode'. Use drop|fill|fill_mean|fill_median.")
        }
    }

    fun deduplicate(dataset: TabularDataset, keyColumns: List<String> = emptyList()): TabularDataset {
        val keyIndices = if (keyColumns.isEmpty()) {
            dataset.columns.indices.toList()
        } else {
            keyColumns.map { colIdx(dataset, it) }
        }
        val seen = HashSet<List<String>>()
        val kept = dataset.rows.filter { row ->
            val key = keyIndices.map { idx -> row.getOrElse(idx) { "" }.trim() }
            seen.add(key)
        }
        return dataset.copy(rows = kept)
    }

    fun filter(dataset: TabularDataset, column: String, op: String, value: String = ""): TabularDataset {
        val idx = colIdx(dataset, column)
        val normOp = op.trim().lowercase(Locale.US)
        val numVal = value.trim().toDoubleOrNull()
        val kept = dataset.rows.filter { row ->
            val cell = row.getOrElse(idx) { "" }.trim()
            val numCell = cell.toDoubleOrNull()
            when (normOp) {
                "==", "=", "eq" -> if (numCell != null && numVal != null) abs(numCell - numVal) < 1e-9 else cell.equals(value.trim(), true)
                "!=", "<>", "ne" -> if (numCell != null && numVal != null) abs(numCell - numVal) >= 1e-9 else !cell.equals(value.trim(), true)
                ">", "gt" -> numCell != null && numVal != null && numCell > numVal
                ">=", "gte" -> numCell != null && numVal != null && numCell >= numVal
                "<", "lt" -> numCell != null && numVal != null && numCell < numVal
                "<=", "lte" -> numCell != null && numVal != null && numCell <= numVal
                "contains" -> cell.contains(value, ignoreCase = true)
                "not_contains" -> !cell.contains(value, ignoreCase = true)
                "starts_with", "startswith" -> cell.startsWith(value, ignoreCase = true)
                "is_empty" -> isMissing(cell)
                "not_empty" -> !isMissing(cell)
                else -> throw IllegalArgumentException("Unsupported filter operator: $op")
            }
        }
        return dataset.copy(rows = kept)
    }

    fun sort(dataset: TabularDataset, specs: List<SortSpecInput>): TabularDataset {
        if (specs.isEmpty()) return dataset
        val resolved = specs.map { colIdx(dataset, it.column) to it.ascending }
        val comparator = Comparator<List<String>> { a, b ->
            for ((idx, asc) in resolved) {
                val sa = a.getOrElse(idx) { "" }.trim()
                val sb = b.getOrElse(idx) { "" }.trim()
                val na = sa.toDoubleOrNull()
                val nb = sb.toDoubleOrNull()
                val cmp = if (na != null && nb != null) {
                    na.compareTo(nb)
                } else {
                    sa.compareTo(sb, ignoreCase = true)
                }
                if (cmp != 0) return@Comparator if (asc) cmp else -cmp
            }
            0
        }
        return dataset.copy(rows = dataset.rows.sortedWith(comparator))
    }

    fun groupByAndAggregate(
        dataset: TabularDataset,
        groupColumns: List<String>,
        aggregations: List<AggSpecInput>,
    ): TabularDataset {
        if (aggregations.isEmpty()) throw IllegalArgumentException("At least one aggregation is required.")
        val groupIndices = groupColumns.map { colIdx(dataset, it) }
        val resolvedAggs = aggregations.map { spec ->
            val idx = if (spec.column == "*" && spec.op.equals("count", true)) -1 else colIdx(dataset, spec.column)
            val alias = spec.alias.ifBlank { "${spec.op.lowercase(Locale.US)}_${spec.column}" }
            Triple(idx, spec.op.lowercase(Locale.US), alias)
        }

        val groups = LinkedHashMap<List<String>, MutableList<List<String>>>()
        for (row in dataset.rows) {
            val key = groupIndices.map { row.getOrElse(it) { "" } }
            groups.getOrPut(key) { mutableListOf() }.add(row)
        }

        val outCols = groupIndices.map { dataset.columns[it] } + resolvedAggs.map { it.third }
        val outRows = groups.map { (key, groupRows) ->
            val aggVals = resolvedAggs.map { (cIdx, op, _) ->
                computeAggregation(groupRows, cIdx, op)
            }
            key + aggVals
        }
        return TabularDataset(outCols, outRows, dataset.source)
    }

    fun addComputedColumn(
        dataset: TabularDataset,
        newColumnName: String,
        expression: String,
    ): TabularDataset {
        if (newColumnName.isBlank()) throw IllegalArgumentException("New column name cannot be blank.")
        val outCols = dataset.columns + newColumnName.trim()
        val outRows = dataset.rows.map { row ->
            val rowMap = LinkedHashMap<String, String>(dataset.columns.size)
            dataset.columns.forEachIndexed { i, col ->
                rowMap[col.lowercase(Locale.US)] = row.getOrElse(i) { "" }
            }
            val computed = evaluateRowExpression(expression, rowMap)
            row + computed
        }
        return TabularDataset(outCols, outRows, dataset.source)
    }

    fun mergeJoin(
        left: TabularDataset,
        right: TabularDataset,
        leftKey: String,
        rightKey: String = leftKey,
        joinType: String = "inner", // inner | left
    ): TabularDataset {
        val lIdx = colIdx(left, leftKey)
        val rIdx = colIdx(right, rightKey)
        val rightNonKeyIndices = right.columns.indices.filter { it != rIdx }
        val leftColSet = left.columns.map { it.lowercase(Locale.US) }.toSet()
        val rightOutNames = rightNonKeyIndices.map { i ->
            val raw = right.columns[i]
            if (raw.lowercase(Locale.US) in leftColSet) "${raw}_right" else raw
        }
        val outCols = left.columns + rightOutNames

        val rightIndex = LinkedHashMap<String, MutableList<List<String>>>()
        for (rRow in right.rows) {
            val k = rRow.getOrElse(rIdx) { "" }.trim()
            rightIndex.getOrPut(k) { mutableListOf() }.add(rRow)
        }

        val isLeft = joinType.equals("left", ignoreCase = true)
        val outRows = mutableListOf<List<String>>()
        for (lRow in left.rows) {
            val k = lRow.getOrElse(lIdx) { "" }.trim()
            val matches = rightIndex[k]
            if (!matches.isNullOrEmpty()) {
                for (rRow in matches) {
                    outRows.add(lRow + rightNonKeyIndices.map { rRow.getOrElse(it) { "" } })
                }
            } else if (isLeft) {
                outRows.add(lRow + List(rightNonKeyIndices.size) { "" })
            }
        }
        return TabularDataset(outCols, outRows, "${left.source}+${right.source}")
    }

    fun appendDatasets(first: TabularDataset, second: TabularDataset): TabularDataset {
        val unionCols = LinkedHashSet<String>(first.columns).apply { addAll(second.columns) }.toList()
        fun remap(ds: TabularDataset): List<List<String>> {
            val idxMap = unionCols.map { col -> ds.columns.indexOfFirst { it.equals(col, true) } }
            return ds.rows.map { r -> idxMap.map { idx -> if (idx >= 0) r.getOrElse(idx) { "" } else "" } }
        }
        return TabularDataset(unionCols, remap(first) + remap(second), "${first.source}+${second.source}")
    }

    fun selectColumns(dataset: TabularDataset, columns: List<String>): TabularDataset {
        val indices = columns.map { colIdx(dataset, it) }
        return TabularDataset(
            columns = indices.map { dataset.columns[it] },
            rows = dataset.rows.map { r -> indices.map { r.getOrElse(it) { "" } } },
            source = dataset.source,
        )
    }

    fun renameColumns(dataset: TabularDataset, renameMap: Map<String, String>): TabularDataset {
        val lowerMap = renameMap.entries.associate { it.key.trim().lowercase(Locale.US) to it.value.trim() }
        val newCols = dataset.columns.map { col -> lowerMap[col.lowercase(Locale.US)]?.takeIf { it.isNotEmpty() } ?: col }
        return dataset.copy(columns = newCols)
    }

    fun pivotTable(
        dataset: TabularDataset,
        rowColumns: List<String>,
        pivotColumn: String,
        valueColumn: String,
        aggOp: String = "sum",
        includeTotals: Boolean = true,
    ): TabularDataset {
        if (rowColumns.isEmpty()) throw IllegalArgumentException("Pivot requires at least one row column.")
        val rowIndices = rowColumns.map { colIdx(dataset, it) }
        val pivIdx = colIdx(dataset, pivotColumn)
        val normalizedOp = aggOp.trim().lowercase(Locale.US).ifBlank { "sum" }
        val valIdx = if (valueColumn == "*" && normalizedOp == "count") -1 else colIdx(dataset, valueColumn)

        val pivotKeys = LinkedHashSet<String>()
        val rowGroups = LinkedHashMap<List<String>, MutableList<List<String>>>()
        for (row in dataset.rows) {
            val rk = rowIndices.map { row.getOrElse(it) { "" }.trim() }
            val pk = row.getOrElse(pivIdx) { "" }.trim().ifBlank { "(Blank)" }
            pivotKeys.add(pk)
            rowGroups.getOrPut(rk) { mutableListOf() }.add(row)
        }
        val orderedPivots = pivotKeys.toList()
        val outCols = rowIndices.map { dataset.columns[it] } + orderedPivots +
            (if (includeTotals) listOf("Total") else emptyList())

        val outRows = rowGroups.map { (rKey, gRows) ->
            val pivVals = orderedPivots.map { pk ->
                val matching = gRows.filter { it.getOrElse(pivIdx) { "" }.trim().ifBlank { "(Blank)" } == pk }
                if (matching.isEmpty()) {
                    if (normalizedOp == "sum" || normalizedOp == "count") "0" else ""
                } else {
                    computeAggregation(matching, valIdx, normalizedOp)
                }
            }
            if (includeTotals) {
                val totalVal = computeAggregation(gRows, valIdx, normalizedOp)
                rKey + pivVals + totalVal
            } else {
                rKey + pivVals
            }
        }.toMutableList()

        if (includeTotals && dataset.rows.isNotEmpty()) {
            val firstRowPad = listOf("Total") + List((rowIndices.size - 1).coerceAtLeast(0)) { "" }
            val colTotals = orderedPivots.map { pk ->
                val matching = dataset.rows.filter { it.getOrElse(pivIdx) { "" }.trim().ifBlank { "(Blank)" } == pk }
                if (matching.isEmpty()) "0" else computeAggregation(matching, valIdx, normalizedOp)
            }
            val grandTotal = computeAggregation(dataset.rows, valIdx, normalizedOp)
            outRows.add(firstRowPad + colTotals + grandTotal)
        }

        return TabularDataset(outCols, outRows, dataset.source)
    }

    fun toCsvString(dataset: TabularDataset): String {
        val sb = StringBuilder()
        sb.appendLine(dataset.columns.joinToString(",") { escapeCsv(it) })
        dataset.rows.forEach { row ->
            sb.appendLine((dataset.columns.indices).joinToString(",") { i -> escapeCsv(row.getOrElse(i) { "" }) })
        }
        return sb.toString().trimEnd()
    }

    fun exportToCsv(dataset: TabularDataset, outFile: File) {
        outFile.parentFile?.mkdirs()
        outFile.writeText(toCsvString(dataset) + "\n", Charsets.UTF_8)
    }

    fun toJsonString(dataset: TabularDataset): String {
        val arr = JsonArray(
            dataset.rows.map { row ->
                val map = LinkedHashMap<String, JsonElement>(dataset.columns.size)
                dataset.columns.forEachIndexed { idx, col ->
                    val raw = row.getOrElse(idx) { "" }
                    map[col] = when {
                        raw.equals("true", true) -> JsonPrimitive(true)
                        raw.equals("false", true) -> JsonPrimitive(false)
                        raw.toLongOrNull() != null && !raw.startsWith("0") -> JsonPrimitive(raw.toLong())
                        raw.toDoubleOrNull() != null -> JsonPrimitive(raw.toDouble())
                        else -> JsonPrimitive(raw)
                    }
                }
                JsonObject(map)
            },
        )
        return json.encodeToString(arr)
    }

    fun exportToJson(dataset: TabularDataset, outFile: File) {
        outFile.parentFile?.mkdirs()
        outFile.writeText(toJsonString(dataset) + "\n", Charsets.UTF_8)
    }

    fun exportToXlsx(
        dataset: TabularDataset,
        outFile: File,
        sheetName: String = "Data",
        titleBanner: String = "",
    ): XlsxAuditReport {
        val formats = dataset.columns.indices.map { cIdx ->
            val nonBlank = dataset.rows.map { it.getOrElse(cIdx) { "" }.trim() }.filter { it.isNotEmpty() }
            val nums = nonBlank.mapNotNull { it.toDoubleOrNull() }
            when {
                nonBlank.isNotEmpty() && nums.size == nonBlank.size -> {
                    if (nums.any { it % 1.0 != 0.0 }) "decimal" else "integer"
                }
                else -> "text"
            }
        }
        val jsonRows = dataset.rows.map { row ->
            dataset.columns.indices.map { i ->
                val raw = row.getOrElse(i) { "" }
                val dbl = raw.trim().toDoubleOrNull()
                if (dbl != null && (raw.trim().length <= 15)) JsonPrimitive(dbl) else JsonPrimitive(raw)
            }
        }
        val spec = WorkbookSpec(
            sheets = listOf(
                SheetSpec(
                    name = sheetName.ifBlank { "Data" },
                    columns = dataset.columns,
                    formats = formats,
                    rows = jsonRows,
                    titleBanner = titleBanner,
                    freezeHeader = dataset.columns.isNotEmpty(),
                    autoFilter = dataset.columns.isNotEmpty(),
                ),
            ),
        )
        return XlsxProEngine.createWorkbookFromJsonSpec(
            json.encodeToString(WorkbookSpec.serializer(), spec),
            outFile,
        )
    }

    fun toMarkdownTable(dataset: TabularDataset, maxRows: Int = 40): String {
        if (dataset.columns.isEmpty()) return "(Dataset rỗng)"
        val sb = StringBuilder()
        sb.appendLine("| " + dataset.columns.joinToString(" | ") { it.replace("|", "\\|") } + " |")
        sb.appendLine("| " + dataset.columns.joinToString(" | ") { "---" } + " |")
        dataset.rows.take(maxRows).forEach { row ->
            val cells = dataset.columns.indices.map { i ->
                row.getOrElse(i) { "" }.replace("|", "\\|").replace("\n", " ")
            }
            sb.appendLine("| " + cells.joinToString(" | ") + " |")
        }
        if (dataset.rows.size > maxRows) {
            sb.appendLine("*(Showing $maxRows of ${dataset.rows.size} rows)*")
        }
        return sb.toString().trim()
    }

    private fun computeAggregation(rows: List<List<String>>, colIdx: Int, op: String): String {
        if (op == "count") {
            return if (colIdx < 0) rows.size.toString()
            else rows.count { !isMissing(it.getOrElse(colIdx) { "" }) }.toString()
        }
        val nums = rows.mapNotNull { it.getOrElse(colIdx) { "" }.trim().toDoubleOrNull() }
        if (nums.isEmpty()) return "0"
        val res = when (op) {
            "sum" -> nums.sum()
            "avg", "mean" -> nums.average()
            "min" -> nums.min()
            "max" -> nums.max()
            "median" -> {
                val sorted = nums.sorted()
                if (sorted.size % 2 == 1) sorted[sorted.size / 2]
                else (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
            }
            "stdev" -> {
                if (nums.size < 2) 0.0
                else {
                    val m = nums.average()
                    sqrt(nums.sumOf { (it - m) * (it - m) } / (nums.size - 1))
                }
            }
            else -> throw IllegalArgumentException("Unsupported aggregation op '$op'. Use sum|avg|min|max|count|median|stdev.")
        }
        return formatNum(res)
    }

    private fun evaluateRowExpression(expr: String, rowMap: Map<String, String>): String {
        var pos = 0
        fun skipWs() {
            while (pos < expr.length && expr[pos].isWhitespace()) pos++
        }

        fun match(ch: Char): Boolean {
            skipWs()
            if (pos < expr.length && expr[pos] == ch) {
                pos++
                return true
            }
            return false
        }

        lateinit var parseExpr: () -> Double
        fun parseFactor(): Double {
            skipWs()
            if (match('+')) return parseFactor()
            if (match('-')) return -parseFactor()
            if (match('(')) {
                val v = parseExpr()
                if (!match(')')) throw IllegalArgumentException("Unbalanced '(' in expression: $expr")
                return v
            }
            if (pos < expr.length && (expr[pos].isDigit() || expr[pos] == '.')) {
                val start = pos
                while (pos < expr.length && (expr[pos].isDigit() || expr[pos] == '.')) pos++
                return expr.substring(start, pos).toDoubleOrNull() ?: 0.0
            }
            val start = pos
            while (pos < expr.length && (expr[pos].isLetterOrDigit() || expr[pos] == '_')) pos++
            val ident = expr.substring(start, pos).trim()
            if (ident.isEmpty()) throw IllegalArgumentException("Unexpected token in expression '$expr' at pos $pos")
            return rowMap[ident.lowercase(Locale.US)]?.trim()?.toDoubleOrNull() ?: 0.0
        }

        fun parseTerm(): Double {
            var left = parseFactor()
            while (true) {
                left = when {
                    match('*') -> left * parseFactor()
                    match('/') -> {
                        val r = parseFactor()
                        if (r == 0.0) Double.NaN else left / r
                    }
                    else -> return left
                }
            }
        }

        parseExpr = {
            var left = parseTerm()
            var running = true
            while (running) {
                when {
                    match('+') -> left += parseTerm()
                    match('-') -> left -= parseTerm()
                    else -> running = false
                }
            }
            left
        }

        val value = parseExpr()
        skipWs()
        if (pos < expr.length) {
            throw IllegalArgumentException("Unexpected trailing characters in expression '$expr'")
        }
        return if (value.isNaN() || value.isInfinite()) "0" else formatNum(value)
    }

    private fun colIdx(dataset: TabularDataset, column: String): Int {
        val clean = column.trim()
        val idx = dataset.columns.indexOfFirst { it.equals(clean, ignoreCase = true) }
        if (idx < 0) {
            throw IllegalArgumentException("Column '$column' not found. Available: ${dataset.columns.joinToString()}")
        }
        return idx
    }

    private fun isMissing(raw: String): Boolean {
        val t = raw.trim()
        return t.isEmpty() || t.equals("null", true) || t.equals("na", true) || t.equals("nan", true)
    }

    private fun formatNum(v: Double): String =
        if (v % 1.0 == 0.0 && abs(v) < 1e14) v.toLong().toString()
        else String.format(Locale.US, "%.4f", v).trimEnd('0').trimEnd('.')

    private fun normalizeHeaders(raw: List<String>): List<String> {
        val seen = HashMap<String, Int>()
        return raw.mapIndexed { idx, h ->
            val base = h.trim().ifBlank { "col_${idx + 1}" }
            val count = seen.getOrDefault(base.lowercase(Locale.US), 0) + 1
            seen[base.lowercase(Locale.US)] = count
            if (count == 1) base else "${base}_$count"
        }
    }

    private fun normalizeRow(raw: List<String>, targetSize: Int): List<String> =
        (0 until targetSize).map { i -> raw.getOrElse(i) { "" } }

    private fun escapeCsv(raw: String): String {
        val needsQuotes = raw.contains(',') || raw.contains('"') || raw.contains('\n') || raw.contains('\r')
        return if (!needsQuotes) raw else "\"" + raw.replace("\"", "\"\"") + "\""
    }

    private fun detectDelimiter(text: String): Char {
        val firstLine = text.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
        val tabs = firstLine.count { it == '\t' }
        val semis = firstLine.count { it == ';' }
        val commas = firstLine.count { it == ',' }
        return when {
            tabs > commas && tabs >= semis -> '\t'
            semis > commas && semis > tabs -> ';'
            else -> ','
        }
    }

    private fun parseDelimitedRecords(input: String, delimiter: Char): List<List<String>> {
        val records = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < input.length && input[i + 1] == '"') {
                        field.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> inQuotes = true
                    delimiter -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                    }
                    '\r' -> Unit
                    '\n' -> {
                        currentRow.add(field.toString())
                        records.add(currentRow.toList())
                        currentRow.clear()
                        field.setLength(0)
                    }
                    else -> field.append(ch)
                }
            }
            i++
        }
        if (field.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(field.toString())
            records.add(currentRow.toList())
        }
        return records
    }

    private fun primitiveToString(el: JsonElement?): String {
        if (el == null || el is JsonNull) return ""
        val p = el as? JsonPrimitive ?: return el.toString()
        if (p.isString) return p.content
        p.booleanOrNull?.let { return if (it) "true" else "false" }
        p.doubleOrNull?.let { return formatNum(it) }
        return p.content
    }
}
