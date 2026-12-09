package com.example.office

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

@Serializable
data class WorkbookSpec(
    val theme: String = "navy", // navy | emerald | royal | slate | burgundy
    val sheets: List<SheetSpec> = emptyList(),
    val namedRanges: Map<String, String> = emptyMap(),
)

@Serializable
data class SheetKpiSpec(
    val label: String,
    val value: JsonPrimitive,
    val format: String = "vnd", // text | vnd | vnd_symbol | usd | integer | decimal | percent
)

@Serializable
data class SheetSpec(
    val name: String,
    val columns: List<String> = emptyList(),
    val formats: List<String> = emptyList(), // text | currency | vnd | vnd_symbol | usd | integer | decimal | percent | date
    val colWidths: List<Int> = emptyList(),
    val colAlignments: List<String> = emptyList(), // optional: left | center | right
    val rows: List<List<JsonPrimitive>> = emptyList(),
    val kpis: List<SheetKpiSpec> = emptyList(),
    val titleBanner: String = "",
    val subtitle: String = "",
    val tabColor: String = "",
    val boldRows: List<Int> = emptyList(),
    val merges: List<String> = emptyList(),
    val freezeHeader: Boolean = true,
    val autoFilter: Boolean = true,
    val landscape: Boolean = false,
    val showGridLines: Boolean = true,
    val validations: List<ValidationSpec> = emptyList(),
    val alerts: List<AlertRuleSpec> = emptyList(),
    val chart: ChartSpec? = null,
    val charts: List<ChartSpec> = emptyList(),
)

@Serializable
data class ValidationSpec(
    val range: String,
    val formula: String, // e.g. "=Danh_Muc!$A$2:$A$100" or "\"A,B,C\""
)

@Serializable
data class AlertRuleSpec(
    val range: String,
    val type: String = "cellIs", // cellIs | dataBar | colorScale | top10
    val operator: String = "lessThanOrEqual",
    val formula: String = "0",
    val style: String = "red", // red | green | amber | blue (aliases: danger | success | warning | info)
    val color: String = "", // optional hex for dataBar e.g. "#2563EB"
)

@Serializable
data class ChartSeriesSpec(
    val name: String,
    val valuesRange: String,
    val color: String = "", // optional 6-hex RGB e.g. "2563EB"
)

@Serializable
data class ChartSpec(
    val type: String = "bar", // bar | hbar | line | area | pie | doughnut
    val title: String = "Chart",
    val categoriesRange: String = "", // e.g. "A2:A10"
    val valuesRange: String = "", // e.g. "B2:B10"
    val seriesName: String = "Value",
    val series: List<ChartSeriesSpec> = emptyList(),
    val showDataLabels: Boolean = false,
)

data class XlsxChartSeriesData(
    val name: String,
    val values: List<Double>,
)

data class XlsxChartPreviewData(
    val sheetName: String,
    val chartType: String, // bar | hbar | line | area | pie | doughnut
    val title: String,
    val seriesName: String,
    val categories: List<String>,
    val values: List<Double>,
    val extraSeries: List<XlsxChartSeriesData> = emptyList(),
)

private data class XlsxThemePalette(
    val primaryDarkHex: String,   // Title banner bg
    val headerFillHex: String,    // Column header fill
    val zebraFillHex: String,     // Zebra row fill
    val totalFillHex: String,     // Total row fill
    val sectionFillHex: String,   // Section divider fill
    val sectionTextHex: String,   // Section text
    val chartPaletteHex: List<String>,
)

object XlsxProEngine {
    private val json = Json { ignoreUnknownKeys = true }

    private val THEMES = mapOf(
        "navy" to XlsxThemePalette(
            primaryDarkHex = "FF0F172A",
            headerFillHex = "FF1E3A8A",
            zebraFillHex = "FFF8FAFC",
            totalFillHex = "FFE2E8F0",
            sectionFillHex = "FFDBEAFE",
            sectionTextHex = "FF1E3A8A",
            chartPaletteHex = listOf("1E3A8A", "2563EB", "059669", "D97706", "7C3AED", "DC2626"),
        ),
        "emerald" to XlsxThemePalette(
            primaryDarkHex = "FF064E3B",
            headerFillHex = "FF047857",
            zebraFillHex = "FFF0FDF4",
            totalFillHex = "FFD1FAE5",
            sectionFillHex = "FFA7F3D0",
            sectionTextHex = "FF064E3B",
            chartPaletteHex = listOf("047857", "10B981", "2563EB", "D97706", "0F766E", "6366F1"),
        ),
        "royal" to XlsxThemePalette(
            primaryDarkHex = "FF1E1B4B",
            headerFillHex = "FF4338CA",
            zebraFillHex = "FFF5F3FF",
            totalFillHex = "FFE0E7FF",
            sectionFillHex = "FFC7D2FE",
            sectionTextHex = "FF312E81",
            chartPaletteHex = listOf("4338CA", "7C3AED", "0EA5E9", "10B981", "F59E0B", "EC4899"),
        ),
        "slate" to XlsxThemePalette(
            primaryDarkHex = "FF0F172A",
            headerFillHex = "FF334155",
            zebraFillHex = "FFF8FAFC",
            totalFillHex = "FFE2E8F0",
            sectionFillHex = "FFCBD5E1",
            sectionTextHex = "FF0F172A",
            chartPaletteHex = listOf("334155", "2563EB", "0D9488", "EA580C", "6366F1", "64748B"),
        ),
        "burgundy" to XlsxThemePalette(
            primaryDarkHex = "FF4C0519",
            headerFillHex = "FF9F1239",
            zebraFillHex = "FFFFF1F2",
            totalFillHex = "FFFFE4E6",
            sectionFillHex = "FFFECDD3",
            sectionTextHex = "FF881337",
            chartPaletteHex = listOf("9F1239", "E11D48", "0284C7", "059669", "D97706", "7C3AED"),
        ),
    )

    fun readSheetAsGrid(file: File, sheetSelector: String? = null, maxRows: Int = 300): List<List<String>> {
        val entries = readZip(file)
        val shared = loadSharedStrings(entries)
        val sheets = KotlinOoxmlEngine.listXlsxSheets(file)
        val sheet = if (sheetSelector.isNullOrBlank()) {
            sheets.firstOrNull()
        } else {
            val idx = sheetSelector.toIntOrNull()
            sheets.firstOrNull { (idx != null && it.index == idx) || it.name.equals(sheetSelector, true) }
        } ?: throw IllegalArgumentException("Sheet not found: ${sheetSelector ?: "0"}")

        val bytes = entries[sheet.path] ?: return emptyList()
        val doc = parseXml(bytes)
        val rows = doc.getElementsByTagNameNS("*", "row")
        val parsed = mutableListOf<Map<Int, String>>()
        var maxCol = 0
        for (r in 0 until rows.length.coerceAtMost(maxRows)) {
            val rowEl = rows.item(r) as? Element ?: continue
            val cells = rowEl.getElementsByTagNameNS("*", "c")
            val map = LinkedHashMap<Int, String>()
            for (c in 0 until cells.length) {
                val cel = cells.item(c) as? Element ?: continue
                val rc = XlsxFormulaEngine.parseCellRef(cel.getAttribute("r")) ?: continue
                maxCol = maxOf(maxCol, rc.second)
                map[rc.second] = readDisplayValue(cel, shared)
            }
            parsed.add(map)
        }
        val colCount = (maxCol + 1).coerceAtLeast(1)
        return parsed.map { m -> (0 until colCount).map { c -> m[c].orEmpty() } }
    }

    private fun normalizeChartObj(chEl: JsonObject): JsonObject {
        val cMap = LinkedHashMap<String, JsonElement>(chEl)
        if (!cMap.containsKey("categoriesRange") && cMap.containsKey("catRange")) {
            cMap["categoriesRange"] = cMap.getValue("catRange")
        }
        if (!cMap.containsKey("valuesRange") && cMap.containsKey("valRange")) {
            cMap["valuesRange"] = cMap.getValue("valRange")
        }
        if (!cMap.containsKey("seriesName") && cMap.containsKey("series") && cMap["series"] is JsonPrimitive) {
            val prim = cMap.remove("series") as JsonPrimitive
            cMap["seriesName"] = prim
        }
        // Normalize series array aliases: valRange -> valuesRange
        cMap["series"]?.let { sEl ->
            if (sEl is JsonArray) {
                val normSeries = sEl.map { item ->
                    val sObj = item.jsonObject
                    val sMap = LinkedHashMap<String, JsonElement>(sObj)
                    if (!sMap.containsKey("valuesRange") && sMap.containsKey("valRange")) {
                        sMap["valuesRange"] = sMap.getValue("valRange")
                    }
                    JsonObject(sMap)
                }
                cMap["series"] = JsonArray(normSeries)
            }
        }
        return JsonObject(cMap)
    }

    private fun normalizeWorkbookJson(specJson: String): WorkbookSpec {
        val rootEl = json.parseToJsonElement(specJson.trim())
        val rawSheets: JsonArray = when (rootEl) {
            is JsonArray -> rootEl
            is JsonObject -> rootEl["sheets"]?.jsonArray
                ?: throw IllegalArgumentException("Workbook JSON must contain 'sheets' array.")
            else -> throw IllegalArgumentException("Invalid Workbook JSON root.")
        }
        val normalizedSheets = rawSheets.mapIndexed { idx, el ->
            val obj = el.jsonObject
            val map = LinkedHashMap<String, JsonElement>(obj)
            if (!map.containsKey("columns") && map.containsKey("headers")) {
                map["columns"] = map.getValue("headers")
            }
            if (!map.containsKey("name")) {
                map["name"] = JsonPrimitive("Sheet${idx + 1}")
            }
            if (!map.containsKey("freezeHeader") && map.containsKey("freeze")) {
                map["freezeHeader"] = map.getValue("freeze")
            }
            map["autoFilter"]?.let { af ->
                if (af is JsonPrimitive && af.isString) {
                    map["autoFilter"] = JsonPrimitive(af.content.isNotBlank() && !af.content.equals("false", true))
                }
            }
            if (!map.containsKey("alerts") && map.containsKey("conditionalRules")) {
                map["alerts"] = map.getValue("conditionalRules")
            }
            map["alerts"]?.let { aEl ->
                if (aEl is JsonArray) {
                    val normAlerts = aEl.map { item ->
                        val aObj = item.jsonObject
                        val aMap = LinkedHashMap<String, JsonElement>(aObj)
                        if (!aMap.containsKey("style") && aMap.containsKey("tone")) {
                            aMap["style"] = aMap.getValue("tone")
                        }
                        JsonObject(aMap)
                    }
                    map["alerts"] = JsonArray(normAlerts)
                }
            }
            map["validations"]?.let { valEl ->
                if (valEl is JsonArray) {
                    val normVals = valEl.map { item ->
                        val vObj = item.jsonObject
                        val vMap = LinkedHashMap<String, JsonElement>(vObj)
                        if (!vMap.containsKey("formula") && vMap.containsKey("list")) {
                            val listEl = vMap.getValue("list")
                            val csv = if (listEl is JsonArray) {
                                listEl.joinToString(",") { it.jsonPrimitive.content }
                            } else {
                                listEl.jsonPrimitive.content
                            }
                            vMap["formula"] = JsonPrimitive("\"$csv\"")
                        }
                        JsonObject(vMap)
                    }
                    map["validations"] = JsonArray(normVals)
                }
            }
            map["chart"]?.let { chEl ->
                if (chEl is JsonObject) {
                    map["chart"] = normalizeChartObj(chEl)
                }
            }
            map["charts"]?.let { chArr ->
                if (chArr is JsonArray) {
                    map["charts"] = JsonArray(chArr.map { normalizeChartObj(it.jsonObject) })
                }
            }
            JsonObject(map)
        }
        val rootMap = LinkedHashMap<String, JsonElement>()
        rootMap["sheets"] = JsonArray(normalizedSheets)
        if (rootEl is JsonObject) {
            rootEl["namedRanges"]?.let { rootMap["namedRanges"] = it }
            rootEl["theme"]?.let { rootMap["theme"] = it }
        }
        return json.decodeFromJsonElement(WorkbookSpec.serializer(), JsonObject(rootMap))
    }

    fun createWorkbookFromJsonSpec(specJson: String, outFile: File): XlsxAuditReport {
        val spec = normalizeWorkbookJson(specJson)
        if (spec.sheets.isEmpty()) throw IllegalArgumentException("Workbook spec must contain at least 1 sheet.")
        val theme = THEMES[spec.theme.lowercase()] ?: THEMES.getValue("navy")

        val entries = LinkedHashMap<String, ByteArray>()
        entries["xl/styles.xml"] = buildRichStylesXml(theme).toByteArray(Charsets.UTF_8)

        val contentOverrides = StringBuilder(
            """<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""",
        )
        val sheetsEl = StringBuilder()
        val wbRels = StringBuilder()
        var drawingCounter = 0
        var chartCounter = 0

        spec.sheets.forEachIndexed { idx, sheet ->
            val num = idx + 1
            val safeSheetName = sheet.name.take(31).replace(Regex("""[:\\/?*\[\]]"""), "_")
            val sheetCharts = buildList {
                sheet.chart?.let { add(it) }
                addAll(sheet.charts)
            }
            val drawingIdx = if (sheetCharts.isNotEmpty()) ++drawingCounter else 0

            entries["xl/worksheets/sheet$num.xml"] = buildSheetXml(sheet, drawingIdx).toByteArray(Charsets.UTF_8)
            contentOverrides.append("""<Override PartName="/xl/worksheets/sheet$num.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""")
            sheetsEl.append("""<sheet name="${xmlEscape(safeSheetName)}" sheetId="$num" r:id="rId$num"/>""")
            wbRels.append("""<Relationship Id="rId$num" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet$num.xml"/>""")

            if (sheetCharts.isNotEmpty()) {
                entries["xl/worksheets/_rels/sheet$num.xml.rels"] = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/drawing" Target="../drawings/drawing$drawingIdx.xml"/>
</Relationships>""".toByteArray(Charsets.UTF_8)

                val anchorCol = (sheet.columns.size.coerceAtLeast(4) + 1)
                val chartRels = StringBuilder()
                val assignedChartIds = mutableListOf<Pair<String, Int>>()
                sheetCharts.forEachIndexed { localIdx, cSpec ->
                    val globalChartNum = ++chartCounter
                    val rId = "rId${localIdx + 1}"
                    assignedChartIds.add(rId to globalChartNum)
                    entries["xl/charts/chart$globalChartNum.xml"] = buildChartXml(safeSheetName, cSpec, theme).toByteArray(Charsets.UTF_8)
                    contentOverrides.append("""<Override PartName="/xl/charts/chart$globalChartNum.xml" ContentType="application/vnd.openxmlformats-officedocument.drawingml.chart+xml"/>""")
                    chartRels.append("""<Relationship Id="$rId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/chart" Target="../charts/chart$globalChartNum.xml"/>""")
                }

                entries["xl/drawings/drawing$drawingIdx.xml"] =
                    buildDrawingXml(anchorCol, sheetCharts.indices.map { "rId${it + 1}" }).toByteArray(Charsets.UTF_8)
                entries["xl/drawings/_rels/drawing$drawingIdx.xml.rels"] = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  $chartRels
</Relationships>""".toByteArray(Charsets.UTF_8)
                contentOverrides.append("""<Override PartName="/xl/drawings/drawing$drawingIdx.xml" ContentType="application/vnd.openxmlformats-officedocument.drawing+xml"/>""")
            }
        }

        val stylesRelId = "rId${spec.sheets.size + 1}"
        wbRels.append("""<Relationship Id="$stylesRelId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""")

        val definedNamesXml = if (spec.namedRanges.isNotEmpty()) {
            val items = spec.namedRanges.entries.joinToString("") { (name, formulaRef) ->
                val cleanName = name.trim().replace(Regex("""[^A-Za-z0-9_.]"""), "_")
                val cleanRef = formulaRef.trim().removePrefix("=")
                """<definedName name="${xmlEscape(cleanName)}">${xmlEscape(cleanRef)}</definedName>"""
            }
            "\n  <definedNames>$items</definedNames>"
        } else {
            ""
        }

        entries["xl/workbook.xml"] = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>$sheetsEl</sheets>$definedNamesXml
</workbook>""".toByteArray(Charsets.UTF_8)

        entries["xl/_rels/workbook.xml.rels"] = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  $wbRels
</Relationships>""".toByteArray(Charsets.UTF_8)

        entries["_rels/.rels"] = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>""".toByteArray(Charsets.UTF_8)

        entries["[Content_Types].xml"] = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  $contentOverrides
</Types>""".toByteArray(Charsets.UTF_8)

        writeZip(outFile, entries)
        return XlsxFormulaEngine.auditWorkbook(outFile, recalculate = true)
    }

    fun createStyledSingleSheet(rows: List<List<String>>, outFile: File, sheetName: String = "Sheet1"): XlsxAuditReport {
        val header = rows.firstOrNull().orEmpty()
        val data = rows.drop(1).map { r -> r.map { JsonPrimitive(it) } }
        val spec = WorkbookSpec(
            sheets = listOf(
                SheetSpec(
                    name = sheetName,
                    columns = header,
                    rows = data,
                    freezeHeader = header.isNotEmpty(),
                    autoFilter = header.isNotEmpty(),
                ),
            ),
        )
        return createWorkbookFromJsonSpec(json.encodeToString(WorkbookSpec.serializer(), spec), outFile)
    }

    fun createPivotWorkbook(
        columns: List<String>,
        rows: List<List<String>>,
        rowColumn: String,
        pivotColumn: String?,
        valueColumn: String,
        aggOp: String = "sum",
        outFile: File,
        rawSheetName: String = "RawData",
        pivotSheetName: String = "Pivot",
        theme: String = "navy",
        chartType: String = "bar",
    ): XlsxAuditReport {
        require(columns.isNotEmpty() && rows.isNotEmpty()) { "Dữ liệu nguồn rỗng, không thể tạo Pivot." }
        val rowColIdx = columns.indexOfFirst { it.equals(rowColumn.trim(), true) }
        require(rowColIdx >= 0) { "Không tìm thấy cột nhóm dòng '$rowColumn'. Các cột: ${columns.joinToString()}" }

        val op = aggOp.trim().lowercase().ifBlank { "sum" }
        val pivotColIdx = pivotColumn?.trim()?.takeIf { it.isNotBlank() }?.let { pc ->
            columns.indexOfFirst { it.equals(pc, true) }.also {
                if (it < 0) throw IllegalArgumentException("Không tìm thấy cột phân nhóm '$pc'. Các cột: ${columns.joinToString()}")
            }
        }
        val valColIdx = if (valueColumn == "*" && op == "count") -1 else {
            columns.indexOfFirst { it.equals(valueColumn.trim(), true) }.also {
                if (it < 0) throw IllegalArgumentException("Không tìm thấy cột giá trị '$valueColumn'. Các cột: ${columns.joinToString()}")
            }
        }

        val cleanRaw = rawSheetName.take(31).replace(Regex("""[:\\/?*\[\]]"""), "_").ifBlank { "RawData" }
        val cleanPivot = pivotSheetName.take(31).replace(Regex("""[:\\/?*\[\]]"""), "_").ifBlank { "Pivot" }
            .let { if (it.equals(cleanRaw, true)) "${it.take(25)}_Pivot" else it }

        val rawFormats = columns.indices.map { cIdx ->
            val nonBlank = rows.map { it.getOrElse(cIdx) { "" }.trim() }.filter { it.isNotEmpty() }
            val nums = nonBlank.mapNotNull { it.toDoubleOrNull() }
            when {
                nonBlank.isNotEmpty() && nums.size == nonBlank.size ->
                    if (nums.any { it % 1.0 != 0.0 }) "decimal" else "integer"
                else -> "text"
            }
        }
        val rawJsonRows = rows.map { row ->
            columns.indices.map { cIdx ->
                val raw = row.getOrElse(cIdx) { "" }
                val dbl = raw.trim().toDoubleOrNull()
                if (dbl != null && raw.trim().length <= 15) JsonPrimitive(dbl) else JsonPrimitive(raw)
            }
        }
        val rawSheet = SheetSpec(
            name = cleanRaw,
            columns = columns,
            formats = rawFormats,
            rows = rawJsonRows,
            freezeHeader = true,
            autoFilter = true,
            tabColor = "64748B",
        )

        val lastDataRow = rows.size + 1
        val rawRef = "'${cleanRaw.replace("'", "''")}'"
        val rowColLet = colIndexToLetters(rowColIdx)
        val valColLet = colIndexToLetters(if (valColIdx >= 0) valColIdx else rowColIdx)
        val rowCritRange = "$rawRef!$${rowColLet}$2:$${rowColLet}$$lastDataRow"
        val valSumRange = "$rawRef!$${valColLet}$2:$${valColLet}$$lastDataRow"

        val rowKeys = rows.map { it.getOrElse(rowColIdx) { "" }.trim() }.filter { it.isNotEmpty() }.distinct()
        require(rowKeys.isNotEmpty()) { "Cột '$rowColumn' không có giá trị hợp lệ." }

        val numFmt = if (op == "count") "integer" else "decimal"
        val pivotStartRow = 4 // Row 1: titleBanner, Row 2: subtitle, Row 3: columns header, Row 4+: data

        val pivotSpec = if (pivotColIdx != null) {
            val pivColLet = colIndexToLetters(pivotColIdx)
            val pivCritRange = "$rawRef!$${pivColLet}$2:$${pivColLet}$$lastDataRow"
            val pivKeys = rows.map { it.getOrElse(pivotColIdx) { "" }.trim() }.filter { it.isNotEmpty() }.distinct()
            val pivotCols = listOf(columns[rowColIdx]) + pivKeys + listOf("Tổng cộng")
            val pivotFormats = listOf("text") + List(pivKeys.size + 1) { numFmt }
            val totalColLet = colIndexToLetters(1 + pivKeys.size)
            val firstValColLet = colIndexToLetters(1)
            val lastValColLet = colIndexToLetters(pivKeys.size.coerceAtLeast(1))

            val pivotRows = rowKeys.mapIndexed { rIdx, rKey ->
                val rNum = pivotStartRow + rIdx
                val cells = mutableListOf(JsonPrimitive(rKey))
                pivKeys.forEachIndexed { pIdx, _ ->
                    val cLet = colIndexToLetters(1 + pIdx)
                    val formula = when (op) {
                        "count" -> "=COUNTIFS($rowCritRange, A$rNum, $pivCritRange, ${cLet}$3)"
                        "avg", "mean" -> "=IFERROR(AVERAGEIFS($valSumRange, $rowCritRange, A$rNum, $pivCritRange, ${cLet}$3), 0)"
                        "min" -> "=IFERROR(MINIFS($valSumRange, $rowCritRange, A$rNum, $pivCritRange, ${cLet}$3), 0)"
                        "max" -> "=IFERROR(MAXIFS($valSumRange, $rowCritRange, A$rNum, $pivCritRange, ${cLet}$3), 0)"
                        else -> "=SUMIFS($valSumRange, $rowCritRange, A$rNum, $pivCritRange, ${cLet}$3)"
                    }
                    cells.add(JsonPrimitive(formula))
                }
                val rowTotalFormula = if (pivKeys.isNotEmpty()) {
                    when (op) {
                        "avg", "mean" -> "=IFERROR(AVERAGEIF($rowCritRange, A$rNum, $valSumRange), 0)"
                        "min" -> "=MIN(${firstValColLet}$rNum:${lastValColLet}$rNum)"
                        "max" -> "=MAX(${firstValColLet}$rNum:${lastValColLet}$rNum)"
                        else -> "=SUM(${firstValColLet}$rNum:${lastValColLet}$rNum)"
                    }
                } else {
                    JsonPrimitive("0").content
                }
                cells.add(JsonPrimitive(rowTotalFormula))
                cells.toList()
            }.toMutableList()

            val lastPivotDataRow = pivotStartRow + rowKeys.size - 1
            val totalRow = mutableListOf(JsonPrimitive("Tổng cộng"))
            for (cIdx in 1..pivKeys.size + 1) {
                val cLet = colIndexToLetters(cIdx)
                val f = when (op) {
                    "avg", "mean" -> "=AVERAGE(${cLet}$pivotStartRow:${cLet}$lastPivotDataRow)"
                    "min" -> "=MIN(${cLet}$pivotStartRow:${cLet}$lastPivotDataRow)"
                    "max" -> "=MAX(${cLet}$pivotStartRow:${cLet}$lastPivotDataRow)"
                    else -> "=SUM(${cLet}$pivotStartRow:${cLet}$lastPivotDataRow)"
                }
                totalRow.add(JsonPrimitive(f))
            }
            pivotRows.add(totalRow)

            SheetSpec(
                name = cleanPivot,
                columns = pivotCols,
                formats = pivotFormats,
                rows = pivotRows,
                titleBanner = "Báo cáo Pivot: ${valueColumn.ifBlank { "Số lượng" }} theo ${columns[rowColIdx]} × ${columns[pivotColIdx]}",
                subtitle = "Công thức động (${op.uppercase()}) liên kết trực tiếp tới $cleanRaw",
                tabColor = "2563EB",
                boldRows = listOf(pivotRows.lastIndex),
                freezeHeader = true,
                autoFilter = false,
                chart = if (chartType.lowercase() != "none") {
                    ChartSpec(
                        type = chartType.lowercase(),
                        title = "Tổng hợp theo ${columns[rowColIdx]}",
                        categoriesRange = "A$pivotStartRow:A$lastPivotDataRow",
                        valuesRange = "${totalColLet}$pivotStartRow:${totalColLet}$lastPivotDataRow",
                        seriesName = "Tổng (${op.uppercase()})",
                    )
                } else null,
            )
        } else {
            val metricTitle = if (op == "count") "Số lượng" else "${op.uppercase()} (${columns.getOrElse(valColIdx) { valueColumn }})"
            val pivotCols = listOf(columns[rowColIdx], metricTitle, "Tỷ trọng %")
            val pivotFormats = listOf("text", numFmt, "percent")
            val lastPivotDataRow = pivotStartRow + rowKeys.size - 1
            val grandTotalRowNum = lastPivotDataRow + 1

            val pivotRows = rowKeys.mapIndexed { rIdx, rKey ->
                val rNum = pivotStartRow + rIdx
                val metricFormula = when (op) {
                    "count" -> "=COUNTIF($rowCritRange, A$rNum)"
                    "avg", "mean" -> "=IFERROR(AVERAGEIF($rowCritRange, A$rNum, $valSumRange), 0)"
                    "min" -> "=IFERROR(MINIFS($valSumRange, $rowCritRange, A$rNum), 0)"
                    "max" -> "=IFERROR(MAXIFS($valSumRange, $rowCritRange, A$rNum), 0)"
                    else -> "=SUMIF($rowCritRange, A$rNum, $valSumRange)"
                }
                val shareFormula = "=IFERROR(B$rNum/\$B$$grandTotalRowNum, 0)"
                listOf(JsonPrimitive(rKey), JsonPrimitive(metricFormula), JsonPrimitive(shareFormula))
            }.toMutableList()

            val totalMetricFormula = when (op) {
                "avg", "mean" -> "=AVERAGE(B$pivotStartRow:B$lastPivotDataRow)"
                "min" -> "=MIN(B$pivotStartRow:B$lastPivotDataRow)"
                "max" -> "=MAX(B$pivotStartRow:B$lastPivotDataRow)"
                else -> "=SUM(B$pivotStartRow:B$lastPivotDataRow)"
            }
            pivotRows.add(listOf(JsonPrimitive("Tổng cộng"), JsonPrimitive(totalMetricFormula), JsonPrimitive("=SUM(C$pivotStartRow:C$lastPivotDataRow)")))

            SheetSpec(
                name = cleanPivot,
                columns = pivotCols,
                formats = pivotFormats,
                rows = pivotRows,
                titleBanner = "Báo cáo Tổng hợp: $metricTitle theo ${columns[rowColIdx]}",
                subtitle = "Công thức động (${op.uppercase()}) liên kết trực tiếp tới $cleanRaw",
                tabColor = "2563EB",
                boldRows = listOf(pivotRows.lastIndex),
                freezeHeader = true,
                autoFilter = false,
                chart = if (chartType.lowercase() != "none") {
                    ChartSpec(
                        type = chartType.lowercase(),
                        title = "$metricTitle theo ${columns[rowColIdx]}",
                        categoriesRange = "A$pivotStartRow:A$lastPivotDataRow",
                        valuesRange = "B$pivotStartRow:B$lastPivotDataRow",
                        seriesName = metricTitle,
                    )
                } else null,
            )
        }

        val wbSpec = WorkbookSpec(
            theme = theme,
            sheets = listOf(pivotSpec, rawSheet),
        )
        return createWorkbookFromJsonSpec(json.encodeToString(WorkbookSpec.serializer(), wbSpec), outFile)
    }

    fun addSheet(file: File, sheetName: String, rows: List<List<String>>) {
        val entries = readZip(file)
        val wbBytes = entries["xl/workbook.xml"] ?: throw IllegalArgumentException("Invalid XLSX workbook")
        val wbDoc = parseXml(wbBytes)
        val existingSheets = KotlinOoxmlEngine.listXlsxSheets(file)
        val newNum = existingSheets.size + 1
        val cleanName = sheetName.take(31).replace(Regex("""[:\\/?*\[\]]"""), "_")
        if (existingSheets.any { it.name.equals(cleanName, true) }) {
            throw IllegalArgumentException("Sheet '$cleanName' already exists.")
        }

        val header = rows.firstOrNull().orEmpty()
        val spec = SheetSpec(
            name = cleanName,
            columns = header,
            rows = rows.drop(1).map { r -> r.map { JsonPrimitive(it) } },
        )
        val newPath = "xl/worksheets/sheet$newNum.xml"
        entries[newPath] = buildSheetXml(spec, drawingIdx = 0).toByteArray(Charsets.UTF_8)

        val sheetsNode = wbDoc.getElementsByTagNameNS("*", "sheets").item(0) as Element
        val ns = sheetsNode.namespaceURI ?: "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
        val rNs = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        val relId = "rIdSheet$newNum"
        val sheetEl = wbDoc.createElementNS(ns, "sheet")
        sheetEl.setAttribute("name", cleanName)
        sheetEl.setAttribute("sheetId", newNum.toString())
        sheetEl.setAttributeNS(rNs, "r:id", relId)
        sheetsNode.appendChild(sheetEl)
        entries["xl/workbook.xml"] = serializeXml(wbDoc)

        val relBytes = entries["xl/_rels/workbook.xml.rels"]
            ?: """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"/>""".toByteArray()
        val relDoc = parseXml(relBytes)
        val relRoot = relDoc.documentElement
        val relNode = relDoc.createElementNS(relRoot.namespaceURI, "Relationship")
        relNode.setAttribute("Id", relId)
        relNode.setAttribute("Type", "http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet")
        relNode.setAttribute("Target", "worksheets/sheet$newNum.xml")
        relRoot.appendChild(relNode)
        entries["xl/_rels/workbook.xml.rels"] = serializeXml(relDoc)

        entries["[Content_Types].xml"]?.let { ctBytes ->
            val ctDoc = parseXml(ctBytes)
            val ov = ctDoc.createElementNS(ctDoc.documentElement.namespaceURI, "Override")
            ov.setAttribute("PartName", "/$newPath")
            ov.setAttribute("ContentType", "application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml")
            ctDoc.documentElement.appendChild(ov)
            entries["[Content_Types].xml"] = serializeXml(ctDoc)
        }

        writeZip(file, entries)
    }

    fun setRange(file: File, sheetSelector: String, startCellRef: String, rows: List<List<String>>): Int {
        val rc = XlsxFormulaEngine.parseCellRef(startCellRef)
            ?: throw IllegalArgumentException("Invalid start cell: $startCellRef")
        val sheets = KotlinOoxmlEngine.listXlsxSheets(file)
        val idx = sheetSelector.toIntOrNull()
        val sheet = sheets.firstOrNull { (idx != null && it.index == idx) || it.name.equals(sheetSelector, true) }
            ?: throw IllegalArgumentException("Sheet not found: $sheetSelector")
        return writeGridRows(file, sheet.path, rc.first, rc.second, rows)
    }

    fun appendRows(file: File, sheetSelector: String, rows: List<List<String>>): Int {
        val sheets = KotlinOoxmlEngine.listXlsxSheets(file)
        val idx = sheetSelector.toIntOrNull()
        val sheet = sheets.firstOrNull { (idx != null && it.index == idx) || it.name.equals(sheetSelector, true) }
            ?: throw IllegalArgumentException("Sheet not found: $sheetSelector")
        val entries = readZip(file)
        val doc = parseXml(entries[sheet.path] ?: throw IllegalArgumentException("Missing sheet XML"))
        val rowNodes = doc.getElementsByTagNameNS("*", "row")
        var maxRow = 0
        for (i in 0 until rowNodes.length) {
            val r = (rowNodes.item(i) as? Element)?.getAttribute("r")?.toIntOrNull() ?: 0
            if (r > maxRow) maxRow = r
        }
        return writeGridRows(file, sheet.path, maxRow + 1, 0, rows)
    }

    fun writeVbaModule(outFile: File, moduleName: String, vbaCode: String) {
        outFile.parentFile?.mkdirs()
        val cleanName = moduleName.replace(Regex("""[^A-Za-z0-9_]"""), "_").ifBlank { "NexoMacro" }
        val normalized = if (vbaCode.trimStart().startsWith("Attribute VB_Name", true)) {
            vbaCode
        } else {
            "Attribute VB_Name = \"$cleanName\"\r\nOption Explicit\r\n\r\n${vbaCode.trim()}\r\n"
        }
        outFile.writeText(normalized, Charsets.UTF_8)
    }

    private fun writeGridRows(file: File, sheetPath: String, startRow: Int, startCol: Int, rows: List<List<String>>): Int {
        val entries = readZip(file)
        val doc = parseXml(entries[sheetPath] ?: throw IllegalArgumentException("Missing sheet XML"))
        val ns = doc.documentElement.namespaceURI ?: "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
        val sheetData = doc.getElementsByTagNameNS("*", "sheetData").item(0) as Element

        var writtenCells = 0
        rows.forEachIndexed { rOff, rowVals ->
            val rNum = startRow + rOff
            var rowEl = findRowElement(sheetData, rNum)
            if (rowEl == null) {
                rowEl = doc.createElementNS(ns, "row").apply { setAttribute("r", rNum.toString()) }
                sheetData.appendChild(rowEl)
            }
            rowVals.forEachIndexed { cOff, rawVal ->
                val ref = "${colIndexToLetters(startCol + cOff)}$rNum"
                val cellEl = findOrCreateCellElement(doc, ns, rowEl, ref)
                populateCellElement(doc, ns, cellEl, rawVal)
                writtenCells++
            }
        }
        entries[sheetPath] = serializeXml(doc)
        writeZip(file, entries)
        return writtenCells
    }

    private fun findRowElement(sheetData: Element, rowNum: Int): Element? {
        val nodes = sheetData.getElementsByTagNameNS("*", "row")
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as? Element ?: continue
            if (el.getAttribute("r").toIntOrNull() == rowNum) return el
        }
        return null
    }

    private fun findOrCreateCellElement(doc: Document, ns: String, rowEl: Element, ref: String): Element {
        val cells = rowEl.getElementsByTagNameNS("*", "c")
        for (i in 0 until cells.length) {
            val c = cells.item(i) as? Element ?: continue
            if (c.getAttribute("r").equals(ref, true)) return c
        }
        return doc.createElementNS(ns, "c").apply {
            setAttribute("r", ref)
            rowEl.appendChild(this)
        }
    }

    private fun populateCellElement(doc: Document, ns: String, cellEl: Element, rawVal: String) {
        while (cellEl.firstChild != null) cellEl.removeChild(cellEl.firstChild)
        cellEl.removeAttribute("t")
        val trimmed = rawVal.trim()
        val num = trimmed.toDoubleOrNull()
        when {
            trimmed.isEmpty() -> Unit
            trimmed.startsWith("=") -> {
                val f = doc.createElementNS(ns, "f")
                f.textContent = trimmed.removePrefix("=")
                cellEl.appendChild(f)
            }
            num != null -> {
                val v = doc.createElementNS(ns, "v")
                v.textContent = trimmed
                cellEl.appendChild(v)
            }
            trimmed.equals("true", true) || trimmed.equals("false", true) -> {
                cellEl.setAttribute("t", "b")
                val v = doc.createElementNS(ns, "v")
                v.textContent = if (trimmed.equals("true", true)) "1" else "0"
                cellEl.appendChild(v)
            }
            else -> {
                cellEl.setAttribute("t", "inlineStr")
                val isEl = doc.createElementNS(ns, "is")
                val tEl = doc.createElementNS(ns, "t")
                tEl.textContent = rawVal
                isEl.appendChild(tEl)
                cellEl.appendChild(isEl)
            }
        }
    }

    private fun buildSheetXml(spec: SheetSpec, drawingIdx: Int): String {
        val kpiColsMin = if (spec.kpis.isNotEmpty()) (spec.kpis.size.coerceAtMost(6) * 2).coerceAtMost(8) else 0
        val allColsCount = maxOf(
            spec.columns.size,
            spec.colWidths.size,
            kpiColsMin,
            spec.rows.maxOfOrNull { it.size } ?: 0,
        ).coerceAtLeast(1)
        val colWidths = IntArray(allColsCount) { 14 }
        spec.columns.forEachIndexed { c, h -> colWidths[c] = maxOf(colWidths[c], (h.length + 5).coerceIn(12, 42)) }
        spec.rows.forEach { row ->
            row.forEachIndexed { c, cell ->
                if (c < allColsCount) {
                    val fmt = spec.formats.getOrNull(c)?.lowercase().orEmpty()
                    val isMoneyFmt = fmt in listOf("currency", "vnd", "vnd_symbol", "usd", "decimal", "integer")
                    val estLen = if (cell.content.startsWith("=")) (if (isMoneyFmt) 18 else 14) else cell.content.length + 4
                    colWidths[c] = maxOf(colWidths[c], estLen.coerceIn(12, 42))
                }
            }
        }
        spec.colWidths.forEachIndexed { c, w ->
            if (c < allColsCount && w > 0) colWidths[c] = w.coerceIn(6, 60)
        }
        val colsXml = (0 until allColsCount).joinToString("") { c ->
            """<col min="${c + 1}" max="${c + 1}" width="${colWidths[c]}" customWidth="1"/>"""
        }

        val lastCol = colIndexToLetters(allColsCount - 1)
        val sheetData = StringBuilder()
        val merges = linkedSetOf<String>()
        var currentRow = 1

        if (spec.titleBanner.isNotBlank()) {
            sheetData.append("""<row r="$currentRow" ht="32" customHeight="1">""")
            sheetData.append("""<c r="A$currentRow" s="11" t="inlineStr"><is><t>${xmlEscape(spec.titleBanner)}</t></is></c>""")
            for (c in 1 until allColsCount) {
                sheetData.append("""<c r="${colIndexToLetters(c)}$currentRow" s="11"/>""")
            }
            sheetData.append("</row>")
            if (allColsCount > 1) merges.add("A$currentRow:$lastCol$currentRow")
            currentRow++
        }

        if (spec.subtitle.isNotBlank()) {
            sheetData.append("""<row r="$currentRow" ht="20" customHeight="1">""")
            sheetData.append("""<c r="A$currentRow" s="12" t="inlineStr"><is><t>${xmlEscape(spec.subtitle)}</t></is></c>""")
            for (c in 1 until allColsCount) {
                sheetData.append("""<c r="${colIndexToLetters(c)}$currentRow" s="12"/>""")
            }
            sheetData.append("</row>")
            if (allColsCount > 1) merges.add("A$currentRow:$lastCol$currentRow")
            currentRow++
        }

        if (spec.kpis.isNotEmpty()) {
            val cards = spec.kpis.take(4)
            val spanPerCard = (allColsCount / cards.size).coerceAtLeast(1)
            val labelRow = currentRow
            val valueRow = currentRow + 1

            sheetData.append("""<row r="$labelRow" ht="18" customHeight="1">""")
            cards.forEachIndexed { kIdx, kpi ->
                val startC = kIdx * spanPerCard
                val endC = if (kIdx == cards.lastIndex) (allColsCount - 1) else ((kIdx + 1) * spanPerCard - 1).coerceAtMost(allColsCount - 1)
                if (startC < allColsCount) {
                    val startRef = "${colIndexToLetters(startC)}$labelRow"
                    sheetData.append("""<c r="$startRef" s="19" t="inlineStr"><is><t>${xmlEscape(kpi.label)}</t></is></c>""")
                    for (c in (startC + 1)..endC) {
                        sheetData.append("""<c r="${colIndexToLetters(c)}$labelRow" s="19"/>""")
                    }
                    if (endC > startC) merges.add("$startRef:${colIndexToLetters(endC)}$labelRow")
                }
            }
            sheetData.append("</row>")

            sheetData.append("""<row r="$valueRow" ht="28" customHeight="1">""")
            cards.forEachIndexed { kIdx, kpi ->
                val startC = kIdx * spanPerCard
                val endC = if (kIdx == cards.lastIndex) (allColsCount - 1) else ((kIdx + 1) * spanPerCard - 1).coerceAtMost(allColsCount - 1)
                if (startC < allColsCount) {
                    val startRef = "${colIndexToLetters(startC)}$valueRow"
                    val valStyle = when (kpi.format.lowercase()) {
                        "percent" -> 21
                        "usd" -> 22
                        "vnd_symbol" -> 23
                        "text" -> 24
                        else -> 20
                    }
                    val raw = kpi.value.content
                    val num = if (kpi.value.isString) raw.toDoubleOrNull() else kpi.value.doubleOrNull
                    when {
                        raw.startsWith("=") ->
                            sheetData.append("""<c r="$startRef" s="$valStyle"><f>${xmlEscape(raw.removePrefix("="))}</f></c>""")
                        num != null ->
                            sheetData.append("""<c r="$startRef" s="$valStyle"><v>$raw</v></c>""")
                        else ->
                            sheetData.append("""<c r="$startRef" s="$valStyle" t="inlineStr"><is><t>${xmlEscape(raw)}</t></is></c>""")
                    }
                    for (c in (startC + 1)..endC) {
                        sheetData.append("""<c r="${colIndexToLetters(c)}$valueRow" s="$valStyle"/>""")
                    }
                    if (endC > startC) merges.add("$startRef:${colIndexToLetters(endC)}$valueRow")
                }
            }
            sheetData.append("</row>")
            // Blank spacer row
            sheetData.append("""<row r="${currentRow + 2}" ht="10" customHeight="1"/>""")
            currentRow += 3
        }

        val headerRowNum = currentRow
        if (spec.columns.isNotEmpty()) {
            sheetData.append("""<row r="$headerRowNum" ht="26" customHeight="1">""")
            spec.columns.forEachIndexed { cIdx, title ->
                val ref = "${colIndexToLetters(cIdx)}$headerRowNum"
                sheetData.append("""<c r="$ref" s="1" t="inlineStr"><is><t>${xmlEscape(title)}</t></is></c>""")
            }
            sheetData.append("</row>")
            currentRow++
        }

        spec.rows.forEachIndexed { rIdx, row ->
            val rNum = currentRow + rIdx
            val isZebra = rIdx % 2 == 1
            val firstText = row.firstOrNull()?.content?.trim().orEmpty()
            val isSectionRow = firstText.startsWith("## ")
            val isTotalRow = !isSectionRow && (
                rIdx in spec.boldRows ||
                    firstText.contains("Tổng", true) ||
                    firstText.contains("Total", true) ||
                    firstText.contains("Cộng", true)
                )
            val rowHt = if (isTotalRow || isSectionRow) 24 else 21
            sheetData.append("""<row r="$rNum" ht="$rowHt" customHeight="1">""")
            row.forEachIndexed { cIdx, prim ->
                val ref = "${colIndexToLetters(cIdx)}$rNum"
                val fmt = spec.formats.getOrNull(cIdx)?.lowercase().orEmpty()
                val alignOverride = spec.colAlignments.getOrNull(cIdx)?.lowercase().orEmpty()
                val raw = if (isSectionRow && cIdx == 0) prim.content.trim().removePrefix("## ").trim() else prim.content
                val num = if (prim.isString) raw.toDoubleOrNull() else prim.doubleOrNull
                val boolVal = if (!prim.isString) prim.booleanOrNull else null

                val styleId = when {
                    isSectionRow -> 15
                    isTotalRow -> when {
                        fmt == "percent" -> 17
                        fmt == "usd" -> 18
                        fmt == "vnd_symbol" -> 27
                        num != null || raw.startsWith("=") || fmt in listOf("currency", "vnd", "decimal", "integer", "int") -> 16
                        else -> 9
                    }
                    fmt == "usd" -> 13
                    fmt == "vnd_symbol" -> if (isZebra) 26 else 25
                    fmt == "currency" || fmt == "vnd" || fmt == "integer" || fmt == "int" -> if (isZebra) 8 else 3
                    fmt == "decimal" -> 4
                    fmt == "percent" -> 5
                    fmt == "date" -> 6
                    num != null || raw.startsWith("=") -> if (isZebra) 8 else 3
                    alignOverride == "center" -> if (isZebra) 29 else 28
                    else -> if (isZebra) 7 else 2
                }
                when {
                    raw.startsWith("=") -> {
                        sheetData.append("""<c r="$ref" s="$styleId"><f>${xmlEscape(raw.removePrefix("="))}</f></c>""")
                    }
                    boolVal != null -> {
                        sheetData.append("""<c r="$ref" s="$styleId" t="b"><v>${if (boolVal) 1 else 0}</v></c>""")
                    }
                    num != null -> {
                        sheetData.append("""<c r="$ref" s="$styleId"><v>$raw</v></c>""")
                    }
                    else -> {
                        sheetData.append("""<c r="$ref" s="$styleId" t="inlineStr"><is><t>${xmlEscape(raw)}</t></is></c>""")
                    }
                }
            }
            sheetData.append("</row>")
        }

        spec.merges.forEach { m ->
            val cleanM = m.trim()
            if (cleanM.contains(":")) merges.add(cleanM)
        }

        val cleanTabHex = spec.tabColor.trim().removePrefix("#").uppercase().takeIf { it.matches(Regex("^[0-9A-F]{6}$")) }
        val sheetPrXml = if (cleanTabHex != null) {
            """<sheetPr><tabColor rgb="FF$cleanTabHex"/><pageSetUpPr fitToPage="1"/></sheetPr>"""
        } else {
            """<sheetPr><pageSetUpPr fitToPage="1"/></sheetPr>"""
        }

        val gridAttr = if (spec.showGridLines) "1" else "0"
        val sheetViews = if (spec.freezeHeader && spec.columns.isNotEmpty()) {
            """<sheetViews><sheetView showGridLines="$gridAttr" workbookViewId="0"><pane ySplit="$headerRowNum" topLeftCell="A${headerRowNum + 1}" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>"""
        } else {
            """<sheetViews><sheetView showGridLines="$gridAttr" workbookViewId="0"/></sheetViews>"""
        }

        val lastRow = (currentRow + spec.rows.size - 1).coerceAtLeast(headerRowNum)
        val autoFilterXml = if (spec.autoFilter && spec.columns.isNotEmpty()) {
            """<autoFilter ref="A$headerRowNum:$lastCol$lastRow"/>"""
        } else {
            ""
        }
        val mergeCellsXml = if (merges.isNotEmpty()) {
            """<mergeCells count="${merges.size}">${merges.joinToString("") { """<mergeCell ref="${xmlEscape(it)}"/>""" }}</mergeCells>"""
        } else {
            ""
        }

        val cfXml = spec.alerts.mapIndexed { idx, alert ->
            val prio = idx + 1
            val sqref = xmlEscape(alert.range)
            when (alert.type.lowercase()) {
                "databar" -> {
                    val barColor = alert.color.trim().removePrefix("#").uppercase()
                        .takeIf { it.matches(Regex("^[0-9A-F]{6}$")) } ?: "2563EB"
                    """<conditionalFormatting sqref="$sqref"><cfRule type="dataBar" priority="$prio"><dataBar><cfvo type="min"/><cfvo type="max"/><color rgb="FF$barColor"/></dataBar></cfRule></conditionalFormatting>"""
                }
                "colorscale" -> {
                    """<conditionalFormatting sqref="$sqref"><cfRule type="colorScale" priority="$prio"><colorScale><cfvo type="min"/><cfvo type="percentile" val="50"/><cfvo type="max"/><color rgb="FFFEE2E2"/><color rgb="FFFEF3C7"/><color rgb="FFDCFCE7"/></colorScale></cfRule></conditionalFormatting>"""
                }
                "top10" -> {
                    val rank = alert.formula.toIntOrNull()?.coerceIn(1, 100) ?: 3
                    """<conditionalFormatting sqref="$sqref"><cfRule type="top10" dxfId="1" priority="$prio" rank="$rank"/></conditionalFormatting>"""
                }
                else -> {
                    val dxfId = when (alert.style.lowercase()) {
                        "green", "success", "positive" -> 1
                        "amber", "yellow", "warning" -> 2
                        "blue", "info" -> 3
                        else -> 0
                    }
                    """<conditionalFormatting sqref="$sqref"><cfRule type="cellIs" dxfId="$dxfId" priority="$prio" operator="${xmlEscape(alert.operator)}"><formula>${xmlEscape(alert.formula)}</formula></cfRule></conditionalFormatting>"""
                }
            }
        }.joinToString("")

        val dvXml = if (spec.validations.isNotEmpty()) {
            val inner = spec.validations.joinToString("") { dv ->
                """<dataValidation type="list" allowBlank="1" showDropDown="0" sqref="${xmlEscape(dv.range)}"><formula1>${xmlEscape(dv.formula)}</formula1></dataValidation>"""
            }
            """<dataValidations count="${spec.validations.size}">$inner</dataValidations>"""
        } else {
            ""
        }

        val orientation = if (spec.landscape) "landscape" else "portrait"
        val drawingXml = if (drawingIdx > 0) """<drawing r:id="rId1"/>""" else ""

        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  $sheetPrXml
  $sheetViews
  <cols>$colsXml</cols>
  <sheetData>$sheetData</sheetData>
  $autoFilterXml
  $mergeCellsXml
  $cfXml
  $dvXml
  <pageMargins left="0.5" right="0.5" top="0.7" bottom="0.7" header="0.3" footer="0.3"/>
  <pageSetup paperSize="9" orientation="$orientation" fitToWidth="1" fitToHeight="0"/>
  $drawingXml
</worksheet>"""
    }

    private fun buildRichStylesXml(t: XlsxThemePalette): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <numFmts count="5">
    <numFmt numFmtId="164" formatCode="#,##0"/>
    <numFmt numFmtId="165" formatCode="#,##0.00"/>
    <numFmt numFmtId="166" formatCode="yyyy-mm-dd"/>
    <numFmt numFmtId="167" formatCode="${'$'}#,##0.00"/>
    <numFmt numFmtId="168" formatCode="#,##0&quot; ₫&quot;"/>
  </numFmts>
  <fonts count="9">
    <font><sz val="11"/><name val="Calibri"/></font>
    <font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
    <font><b/><sz val="11"/><color rgb="FF0F172A"/><name val="Calibri"/></font>
    <font><b/><sz val="11"/><color rgb="FF991B1B"/><name val="Calibri"/></font>
    <font><b/><sz val="14"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
    <font><i/><sz val="10"/><color rgb="FF475569"/><name val="Calibri"/></font>
    <font><b/><sz val="11"/><color rgb="${t.sectionTextHex}"/><name val="Calibri"/></font>
    <font><b/><sz val="9"/><color rgb="FF475569"/><name val="Calibri"/></font>
    <font><b/><sz val="13"/><color rgb="${t.headerFillHex}"/><name val="Calibri"/></font>
  </fonts>
  <fills count="9">
    <fill><patternFill patternType="none"/></fill>
    <fill><patternFill patternType="gray125"/></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="${t.headerFillHex}"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="${t.zebraFillHex}"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="${t.totalFillHex}"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFFEE2E2"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="${t.primaryDarkHex}"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="${t.sectionFillHex}"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFF1F5F9"/></patternFill></fill>
  </fills>
  <borders count="4">
    <border><left/><right/><top/><bottom/><diagonal/></border>
    <border>
      <left style="thin"><color rgb="FFCBD5E1"/></left>
      <right style="thin"><color rgb="FFCBD5E1"/></right>
      <top style="thin"><color rgb="FFCBD5E1"/></top>
      <bottom style="thin"><color rgb="FFCBD5E1"/></bottom>
      <diagonal/>
    </border>
    <border>
      <left style="thin"><color rgb="FF94A3B8"/></left>
      <right style="thin"><color rgb="FF94A3B8"/></right>
      <top style="thin"><color rgb="${t.headerFillHex}"/></top>
      <bottom style="double"><color rgb="${t.headerFillHex}"/></bottom>
      <diagonal/>
    </border>
    <border>
      <left style="medium"><color rgb="${t.headerFillHex}"/></left>
      <right style="thin"><color rgb="FFCBD5E1"/></right>
      <top style="thin"><color rgb="FFCBD5E1"/></top>
      <bottom style="thin"><color rgb="FFCBD5E1"/></bottom>
      <diagonal/>
    </border>
  </borders>
  <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
  <cellXfs count="30">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
    <xf numFmtId="0" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1"><alignment horizontal="left" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="164" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="165" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="10" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="166" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="0" fontId="0" fillId="3" borderId="1" xfId="0" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="left" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="164" fontId="0" fillId="3" borderId="1" xfId="0" applyNumberFormat="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="0" fontId="2" fillId="4" borderId="2" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="left" vertical="center"/></xf>
    <xf numFmtId="164" fontId="3" fillId="5" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="0" fontId="4" fillId="6" borderId="0" xfId="0" applyFont="1" applyFill="1" applyAlignment="1"><alignment horizontal="left" vertical="center"/></xf>
    <xf numFmtId="0" fontId="5" fillId="3" borderId="0" xfId="0" applyFont="1" applyFill="1" applyAlignment="1"><alignment horizontal="left" vertical="center"/></xf>
    <xf numFmtId="167" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="164" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="0" fontId="6" fillId="7" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="left" vertical="center"/></xf>
    <xf numFmtId="164" fontId="2" fillId="4" borderId="2" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="10" fontId="2" fillId="4" borderId="2" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="167" fontId="2" fillId="4" borderId="2" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="0" fontId="7" fillId="8" borderId="3" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="164" fontId="8" fillId="8" borderId="3" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="10" fontId="8" fillId="8" borderId="3" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="167" fontId="8" fillId="8" borderId="3" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="168" fontId="8" fillId="8" borderId="3" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="0" fontId="8" fillId="8" borderId="3" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="168" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="168" fontId="0" fillId="3" borderId="1" xfId="0" applyNumberFormat="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="168" fontId="2" fillId="4" borderId="2" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="0" fillId="3" borderId="1" xfId="0" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
  </cellXfs>
  <dxfs count="4">
    <dxf><font><b/><color rgb="FF991B1B"/></font><fill><patternFill patternType="solid"><bgColor rgb="FFFEE2E2"/></patternFill></fill></dxf>
    <dxf><font><b/><color rgb="FF166534"/></font><fill><patternFill patternType="solid"><bgColor rgb="FFDCFCE7"/></patternFill></fill></dxf>
    <dxf><font><b/><color rgb="FF92400E"/></font><fill><patternFill patternType="solid"><bgColor rgb="FFFEF3C7"/></patternFill></fill></dxf>
    <dxf><font><b/><color rgb="FF1E40AF"/></font><fill><patternFill patternType="solid"><bgColor rgb="FFDBEAFE"/></patternFill></fill></dxf>
  </dxfs>
</styleSheet>"""

    private fun buildDrawingXml(anchorCol: Int, chartRelIds: List<String>): String {
        val anchors = chartRelIds.mapIndexed { idx, rId ->
            val fromRow = 1 + idx * 18
            val toRow = fromRow + 16
            """<xdr:twoCellAnchor>
    <xdr:from><xdr:col>$anchorCol</xdr:col><xdr:colOff>0</xdr:colOff><xdr:row>$fromRow</xdr:row><xdr:rowOff>0</xdr:rowOff></xdr:from>
    <xdr:to><xdr:col>${anchorCol + 8}</xdr:col><xdr:colOff>0</xdr:colOff><xdr:row>$toRow</xdr:row><xdr:rowOff>0</xdr:rowOff></xdr:to>
    <xdr:graphicFrame macro="">
      <xdr:nvGraphicFramePr><xdr:cNvPr id="${idx + 2}" name="Chart ${idx + 1}"/><xdr:cNvGraphicFramePr/></xdr:nvGraphicFramePr>
      <xdr:xfrm><a:off x="0" y="0"/><a:ext cx="0" cy="0"/></xdr:xfrm>
      <a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/chart">
        <c:chart xmlns:c="http://schemas.openxmlformats.org/drawingml/2006/chart" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" r:id="$rId"/>
      </a:graphicData></a:graphic>
    </xdr:graphicFrame>
    <xdr:clientData/>
  </xdr:twoCellAnchor>"""
        }.joinToString("\n  ")
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<xdr:wsDr xmlns:xdr="http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
  $anchors
</xdr:wsDr>"""
    }

    private fun buildChartXml(sheetName: String, cSpec: ChartSpec, theme: XlsxThemePalette): String {
        fun qualRef(raw: String): String =
            if (raw.contains("!")) raw else "'$sheetName'!$raw"

        val catRef = qualRef(cSpec.categoriesRange)
        val effectiveSeries = if (cSpec.series.isNotEmpty()) {
            cSpec.series
        } else {
            listOf(ChartSeriesSpec(name = cSpec.seriesName, valuesRange = cSpec.valuesRange))
        }
        val dLblXml = if (cSpec.showDataLabels) {
            """<c:dLbls><c:showVal val="1"/><c:showCatName val="0"/><c:showSerName val="0"/></c:dLbls>"""
        } else {
            ""
        }
        val isPieLike = cSpec.type.lowercase() in setOf("pie", "doughnut")
        val seriesBody = effectiveSeries.mapIndexed { sIdx, ser ->
            val valRef = qualRef(ser.valuesRange)
            val colorHex = ser.color.trim().removePrefix("#").uppercase()
                .takeIf { it.matches(Regex("^[0-9A-F]{6}$")) }
                ?: theme.chartPaletteHex[sIdx % theme.chartPaletteHex.size]
            val spPrXml = if (!isPieLike) {
                """<c:spPr><a:solidFill><a:srgbClr val="$colorHex"/></a:solidFill></c:spPr>"""
            } else {
                ""
            }
            """<c:ser><c:idx val="$sIdx"/><c:order val="$sIdx"/><c:tx><c:v>${xmlEscape(ser.name)}</c:v></c:tx>$spPrXml<c:cat><c:strRef><c:f>${xmlEscape(catRef)}</c:f></c:strRef></c:cat><c:val><c:numRef><c:f>${xmlEscape(valRef)}</c:f></c:numRef></c:val></c:ser>"""
        }.joinToString("")

        val axesXml = """<c:catAx><c:axId val="1"/><c:scaling><c:orientation val="minMax"/></c:scaling><c:axPos val="b"/><c:crossAx val="2"/></c:catAx><c:valAx><c:axId val="2"/><c:scaling><c:orientation val="minMax"/></c:scaling><c:majorGridlines/><c:axPos val="l"/><c:crossAx val="1"/></c:valAx>"""
        val chartInner = when (cSpec.type.lowercase()) {
            "line" -> """<c:lineChart><c:grouping val="standard"/>$seriesBody$dLblXml<c:axId val="1"/><c:axId val="2"/></c:lineChart>$axesXml"""
            "area" -> """<c:areaChart><c:grouping val="standard"/>$seriesBody$dLblXml<c:axId val="1"/><c:axId val="2"/></c:areaChart>$axesXml"""
            "pie" -> """<c:pieChart><c:varyColors val="1"/>$seriesBody$dLblXml</c:pieChart>"""
            "doughnut" -> """<c:doughnutChart><c:varyColors val="1"/>$seriesBody$dLblXml<c:holeSize val="55"/></c:doughnutChart>"""
            "hbar" -> """<c:barChart><c:barDir val="bar"/><c:grouping val="clustered"/>$seriesBody$dLblXml<c:axId val="1"/><c:axId val="2"/></c:barChart>$axesXml"""
            else -> """<c:barChart><c:barDir val="col"/><c:grouping val="clustered"/>$seriesBody$dLblXml<c:axId val="1"/><c:axId val="2"/></c:barChart>$axesXml"""
        }
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<c:chartSpace xmlns:c="http://schemas.openxmlformats.org/drawingml/2006/chart" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
  <c:chart>
    <c:title><c:tx><c:rich><a:bodyPr/><a:lstStyle/><a:p><a:r><a:t>${xmlEscape(cSpec.title)}</a:t></a:r></a:p></c:rich></c:tx></c:title>
    <c:plotArea><c:layout/>$chartInner</c:plotArea>
    <c:legend><c:legendPos val="b"/></c:legend>
  </c:chart>
</c:chartSpace>"""
    }

    private fun readDisplayValue(cellEl: Element, sharedStrings: List<String>): String {
        val type = cellEl.getAttribute("t")
        val fNode = cellEl.getElementsByTagNameNS("*", "f").item(0)
        val vText = cellEl.getElementsByTagNameNS("*", "v").item(0)?.textContent.orEmpty()
        return when (type) {
            "s" -> sharedStrings.getOrNull(vText.toIntOrNull() ?: -1) ?: vText
            "inlineStr" -> {
                val ts = cellEl.getElementsByTagNameNS("*", "t")
                (0 until ts.length).joinToString("") { ts.item(it).textContent.orEmpty() }
            }
            "b" -> if (vText == "1") "TRUE" else "FALSE"
            else -> if (vText.isNotEmpty()) vText else if (fNode != null) "=${fNode.textContent.orEmpty()}" else ""
        }
    }

    private fun loadSharedStrings(entries: Map<String, ByteArray>): List<String> {
        val bytes = entries["xl/sharedStrings.xml"] ?: return emptyList()
        val doc = parseXml(bytes)
        val items = doc.getElementsByTagNameNS("*", "si")
        return (0 until items.length).map { i ->
            val si = items.item(i) as Element
            val ts = si.getElementsByTagNameNS("*", "t")
            (0 until ts.length).joinToString("") { ts.item(it).textContent.orEmpty() }
        }
    }

    private fun colIndexToLetters(index: Int): String {
        var n = index
        val sb = StringBuilder()
        while (n >= 0) {
            sb.append(('A' + (n % 26)))
            n = (n / 26) - 1
        }
        return sb.reverse().toString()
    }

    private fun readZip(file: File): LinkedHashMap<String, ByteArray> {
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

    private fun writeZip(file: File, entries: Map<String, ByteArray>) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, ".tmp_${file.name}_${System.currentTimeMillis()}")
        ZipOutputStream(temp.outputStream().buffered()).use { zos ->
            for ((name, bytes) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        if (file.exists()) file.delete()
        if (!temp.renameTo(file)) {
            temp.copyTo(file, overwrite = true)
            temp.delete()
        }
    }

    private fun parseXml(bytes: ByteArray): Document =
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(ByteArrayInputStream(bytes))

    private fun serializeXml(doc: Document): ByteArray {
        val out = ByteArrayOutputStream()
        TransformerFactory.newInstance().newTransformer().apply {
            setOutputProperty(OutputKeys.ENCODING, "UTF-8")
            setOutputProperty(OutputKeys.STANDALONE, "yes")
        }.transform(DOMSource(doc), StreamResult(out))
        return out.toByteArray()
    }

    fun parseChartsForPreview(file: File): List<XlsxChartPreviewData> {
        val entries = runCatching { readZip(file) }.getOrNull() ?: return emptyList()
        val chartEntries = entries.keys
            .filter { it.matches(Regex("""xl/charts/chart\d+\.xml""")) }
            .sortedBy { it.removePrefix("xl/charts/chart").removeSuffix(".xml").toIntOrNull() ?: 0 }
        if (chartEntries.isEmpty()) return emptyList()

        val gridsBySheet = HashMap<String, List<List<String>>>()
        val sheetList = runCatching { KotlinOoxmlEngine.listXlsxSheets(file) }.getOrDefault(emptyList())

        fun readSheetRangeStrings(sheetName: String, rangePart: String): List<String> {
            val grid = gridsBySheet.getOrPut(sheetName) {
                runCatching { readSheetAsGrid(file, sheetName, maxRows = 400) }.getOrDefault(emptyList())
            }
            if (grid.isEmpty()) return emptyList()
            val clean = rangePart.replace("$", "").trim()
            val parts = clean.split(":", limit = 2)
            val sRc = XlsxFormulaEngine.parseCellRef(parts.getOrNull(0).orEmpty()) ?: return emptyList()
            val eRc = parts.getOrNull(1)?.let { XlsxFormulaEngine.parseCellRef(it) } ?: sRc
            val out = mutableListOf<String>()
            for (r in minOf(sRc.first, eRc.first)..maxOf(sRc.first, eRc.first)) {
                for (c in minOf(sRc.second, eRc.second)..maxOf(sRc.second, eRc.second)) {
                    val v = grid.getOrNull(r - 1)?.getOrNull(c).orEmpty()
                    out.add(v)
                }
            }
            return out
        }

        val defaultSheet = sheetList.firstOrNull()?.name ?: "Sheet1"
        fun splitRef(f: String): Pair<String, String> {
            val bang = f.indexOf('!')
            return if (bang >= 0) {
                f.substring(0, bang).trim().trim('\'') to f.substring(bang + 1).trim()
            } else {
                defaultSheet to f.trim()
            }
        }

        return chartEntries.mapNotNull { path ->
            runCatching {
                val doc = parseXml(entries[path]!!)
                val barDirEl = doc.getElementsByTagNameNS("*", "barDir").item(0) as? Element
                val isHorizontalBar = barDirEl?.getAttribute("val").equals("bar", true)
                val chartType = when {
                    doc.getElementsByTagNameNS("*", "doughnutChart").length > 0 -> "doughnut"
                    doc.getElementsByTagNameNS("*", "pieChart").length > 0 ||
                        doc.getElementsByTagNameNS("*", "pie3DChart").length > 0 -> "pie"
                    doc.getElementsByTagNameNS("*", "areaChart").length > 0 -> "area"
                    doc.getElementsByTagNameNS("*", "lineChart").length > 0 ||
                        doc.getElementsByTagNameNS("*", "line3DChart").length > 0 -> "line"
                    isHorizontalBar -> "hbar"
                    else -> "bar"
                }
                val titleNodes = doc.getElementsByTagNameNS("*", "title")
                val title = if (titleNodes.length > 0) {
                    val ts = (titleNodes.item(0) as Element).getElementsByTagNameNS("*", "t")
                    (0 until ts.length).joinToString("") { ts.item(it).textContent.orEmpty() }.trim()
                } else ""

                val serNodes = doc.getElementsByTagNameNS("*", "ser")
                if (serNodes.length == 0) return@runCatching null

                var primaryCats = emptyList<String>()
                var primarySheet = defaultSheet
                val parsedSeries = mutableListOf<XlsxChartSeriesData>()

                for (sIdx in 0 until serNodes.length) {
                    val serNode = serNodes.item(sIdx) as? Element ?: continue
                    val txNode = serNode.getElementsByTagNameNS("*", "tx").item(0) as? Element
                    val sName = txNode?.getElementsByTagNameNS("*", "v")?.item(0)?.textContent?.trim().orEmpty()
                        .ifBlank { "Series ${sIdx + 1}" }
                    val catNode = serNode.getElementsByTagNameNS("*", "cat").item(0) as? Element
                    val valNode = serNode.getElementsByTagNameNS("*", "val").item(0) as? Element

                    if (primaryCats.isEmpty() && catNode != null) {
                        val catFormula = catNode.getElementsByTagNameNS("*", "f").item(0)?.textContent?.trim().orEmpty()
                        val (catSheet, catRange) = splitRef(catFormula)
                        var cats = if (catRange.isNotBlank()) readSheetRangeStrings(catSheet, catRange) else emptyList()
                        if (cats.isEmpty()) {
                            val pts = catNode.getElementsByTagNameNS("*", "v")
                            cats = (0 until pts.length).map { pts.item(it).textContent.orEmpty() }
                        }
                        primaryCats = cats
                    }

                    val valFormula = valNode?.getElementsByTagNameNS("*", "f")?.item(0)?.textContent?.trim().orEmpty()
                    val (valSheet, valRange) = splitRef(valFormula)
                    if (sIdx == 0) primarySheet = valSheet
                    var rawVals = if (valRange.isNotBlank()) readSheetRangeStrings(valSheet, valRange) else emptyList()
                    if (rawVals.isEmpty() && valNode != null) {
                        val pts = valNode.getElementsByTagNameNS("*", "v")
                        rawVals = (0 until pts.length).map { pts.item(it).textContent.orEmpty() }
                    }
                    val nums = rawVals.map { raw ->
                        raw.replace(",", "").replace("$", "").replace("₫", "").replace("%", "").trim().toDoubleOrNull() ?: 0.0
                    }
                    if (nums.isNotEmpty()) {
                        parsedSeries.add(XlsxChartSeriesData(sName, nums))
                    }
                }

                val firstSeries = parsedSeries.firstOrNull() ?: return@runCatching null
                val count = minOf(firstSeries.values.size, if (primaryCats.isEmpty()) firstSeries.values.size else primaryCats.size)
                val finalCats = (0 until count).map { i -> primaryCats.getOrNull(i)?.ifBlank { "#${i + 1}" } ?: "#${i + 1}" }
                val finalVals = firstSeries.values.take(count)
                val extras = parsedSeries.drop(1).map { s -> s.copy(values = s.values.take(count)) }

                XlsxChartPreviewData(
                    sheetName = primarySheet,
                    chartType = chartType,
                    title = title.ifBlank { firstSeries.name },
                    seriesName = firstSeries.name,
                    categories = finalCats,
                    values = finalVals,
                    extraSeries = extras,
                )
            }.getOrNull()
        }
    }

    data class SheetInspection(
        val name: String,
        val rowCount: Int,
        val formulaCount: Int,
        val dataValidationCount: Int,
        val conditionalFormattingCount: Int,
        val hasAutoFilter: Boolean,
        val hasFrozenHeader: Boolean,
    )

    data class WorkbookInspection(
        val fileName: String,
        val sheets: List<SheetInspection>,
        val chartCount: Int,
        val namedRanges: Map<String, String>,
    )

    fun inspectWorkbookStructure(file: File): WorkbookInspection {
        val entries = readZip(file)
        val sheetMetas = KotlinOoxmlEngine.listXlsxSheets(file)
        val sheetInspections = sheetMetas.map { meta ->
            val bytes = entries[meta.path]
            if (bytes == null) {
                SheetInspection(meta.name, 0, 0, 0, 0, false, false)
            } else {
                val doc = parseXml(bytes)
                val rows = doc.getElementsByTagNameNS("*", "row").length
                val formulas = doc.getElementsByTagNameNS("*", "f").length
                val dvs = doc.getElementsByTagNameNS("*", "dataValidation").length
                val cfs = doc.getElementsByTagNameNS("*", "cfRule").length
                val hasAf = doc.getElementsByTagNameNS("*", "autoFilter").length > 0
                val hasFreeze = doc.getElementsByTagNameNS("*", "pane").length > 0
                SheetInspection(meta.name, rows, formulas, dvs, cfs, hasAf, hasFreeze)
            }
        }
        val charts = entries.keys.count { it.matches(Regex("""xl/charts/chart\d+\.xml""")) }
        val named = linkedMapOf<String, String>()
        entries["xl/workbook.xml"]?.let { wbBytes ->
            val doc = parseXml(wbBytes)
            val nodes = doc.getElementsByTagNameNS("*", "definedName")
            for (i in 0 until nodes.length) {
                val el = nodes.item(i) as? Element ?: continue
                val n = el.getAttribute("name").trim()
                if (n.isNotEmpty()) named[n] = el.textContent.orEmpty().trim()
            }
        }
        return WorkbookInspection(
            fileName = file.name,
            sheets = sheetInspections,
            chartCount = charts,
            namedRanges = named,
        )
    }

    private fun xmlEscape(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
