package com.example.office

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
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
    val sheets: List<SheetSpec> = emptyList(),
)

@Serializable
data class SheetSpec(
    val name: String,
    val columns: List<String> = emptyList(),
    val formats: List<String> = emptyList(), // text | currency | decimal | percent | date
    val rows: List<List<JsonPrimitive>> = emptyList(),
    val freezeHeader: Boolean = true,
    val autoFilter: Boolean = true,
    val validations: List<ValidationSpec> = emptyList(),
    val alerts: List<AlertRuleSpec> = emptyList(),
    val chart: ChartSpec? = null,
)

@Serializable
data class ValidationSpec(
    val range: String,
    val formula: String, // e.g. "=Danh_Muc!$A$2:$A$100" or "\"A,B,C\""
)

@Serializable
data class AlertRuleSpec(
    val range: String,
    val operator: String = "lessThanOrEqual",
    val formula: String = "0",
)

@Serializable
data class ChartSpec(
    val type: String = "bar", // bar | line | pie
    val title: String = "Chart",
    val categoriesRange: String, // e.g. "A2:A10"
    val valuesRange: String, // e.g. "B2:B10"
    val seriesName: String = "Value",
)

object XlsxProEngine {
    private val json = Json { ignoreUnknownKeys = true }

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

    fun createWorkbookFromJsonSpec(specJson: String, outFile: File): XlsxAuditReport {
        val spec = json.decodeFromString<WorkbookSpec>(specJson)
        if (spec.sheets.isEmpty()) throw IllegalArgumentException("Workbook spec must contain at least 1 sheet.")

        val entries = LinkedHashMap<String, ByteArray>()
        entries["xl/styles.xml"] = buildRichStylesXml().toByteArray(Charsets.UTF_8)

        val contentOverrides = StringBuilder(
            """<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""",
        )
        val sheetsEl = StringBuilder()
        val wbRels = StringBuilder()
        var chartCounter = 0

        spec.sheets.forEachIndexed { idx, sheet ->
            val num = idx + 1
            val safeSheetName = sheet.name.take(31).replace(Regex("""[:\\/?*\[\]]"""), "_")
            val hasChart = sheet.chart != null
            val chartIndex = if (hasChart) ++chartCounter else 0

            entries["xl/worksheets/sheet$num.xml"] = buildSheetXml(sheet, chartIndex).toByteArray(Charsets.UTF_8)
            contentOverrides.append("""<Override PartName="/xl/worksheets/sheet$num.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""")
            sheetsEl.append("""<sheet name="${xmlEscape(safeSheetName)}" sheetId="$num" r:id="rId$num"/>""")
            wbRels.append("""<Relationship Id="rId$num" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet$num.xml"/>""")

            if (hasChart && sheet.chart != null) {
                val cSpec = sheet.chart
                entries["xl/worksheets/_rels/sheet$num.xml.rels"] = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/drawing" Target="../drawings/drawing$chartIndex.xml"/>
</Relationships>""".toByteArray(Charsets.UTF_8)

                val anchorCol = (sheet.columns.size.coerceAtLeast(4) + 1)
                entries["xl/drawings/drawing$chartIndex.xml"] = buildDrawingXml(anchorCol).toByteArray(Charsets.UTF_8)
                entries["xl/drawings/_rels/drawing$chartIndex.xml.rels"] = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/chart" Target="../charts/chart$chartIndex.xml"/>
</Relationships>""".toByteArray(Charsets.UTF_8)
                entries["xl/charts/chart$chartIndex.xml"] = buildChartXml(safeSheetName, cSpec).toByteArray(Charsets.UTF_8)

                contentOverrides.append("""<Override PartName="/xl/drawings/drawing$chartIndex.xml" ContentType="application/vnd.openxmlformats-officedocument.drawing+xml"/>""")
                contentOverrides.append("""<Override PartName="/xl/charts/chart$chartIndex.xml" ContentType="application/vnd.openxmlformats-officedocument.drawingml.chart+xml"/>""")
            }
        }

        val stylesRelId = "rId${spec.sheets.size + 1}"
        wbRels.append("""<Relationship Id="$stylesRelId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""")

        entries["xl/workbook.xml"] = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>$sheetsEl</sheets>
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
        entries[newPath] = buildSheetXml(spec, chartIdx = 0).toByteArray(Charsets.UTF_8)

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

    private fun buildSheetXml(spec: SheetSpec, chartIdx: Int): String {
        val allColsCount = maxOf(spec.columns.size, spec.rows.maxOfOrNull { it.size } ?: 0).coerceAtLeast(1)
        val colWidths = IntArray(allColsCount) { 14 }
        spec.columns.forEachIndexed { c, h -> colWidths[c] = maxOf(colWidths[c], (h.length + 5).coerceIn(12, 42)) }
        spec.rows.forEach { row ->
            row.forEachIndexed { c, cell ->
                if (c < allColsCount && !cell.content.startsWith("=")) {
                    colWidths[c] = maxOf(colWidths[c], (cell.content.length + 4).coerceIn(12, 42))
                }
            }
        }
        val colsXml = (0 until allColsCount).joinToString("") { c ->
            """<col min="${c + 1}" max="${c + 1}" width="${colWidths[c]}" customWidth="1"/>"""
        }

        val sheetData = StringBuilder()
        var currentRow = 1
        if (spec.columns.isNotEmpty()) {
            sheetData.append("""<row r="1" ht="24" customHeight="1">""")
            spec.columns.forEachIndexed { cIdx, title ->
                val ref = "${colIndexToLetters(cIdx)}1"
                sheetData.append("""<c r="$ref" s="1" t="inlineStr"><is><t>${xmlEscape(title)}</t></is></c>""")
            }
            sheetData.append("</row>")
            currentRow = 2
        }

        spec.rows.forEachIndexed { rIdx, row ->
            val rNum = currentRow + rIdx
            val isZebra = rIdx % 2 == 1
            val isTotalRow = row.firstOrNull()?.content?.contains("Tổng", true) == true ||
                row.firstOrNull()?.content?.contains("Total", true) == true
            sheetData.append("""<row r="$rNum" ht="20" customHeight="1">""")
            row.forEachIndexed { cIdx, prim ->
                val ref = "${colIndexToLetters(cIdx)}$rNum"
                val fmt = spec.formats.getOrNull(cIdx)?.lowercase().orEmpty()
                val raw = prim.content
                val num = if (prim.isString) raw.toDoubleOrNull() else prim.doubleOrNull
                val boolVal = if (!prim.isString) prim.booleanOrNull else null

                val styleId = when {
                    isTotalRow -> 9
                    fmt == "currency" -> if (isZebra) 8 else 3
                    fmt == "decimal" -> 4
                    fmt == "percent" -> 5
                    fmt == "date" -> 6
                    num != null -> if (isZebra) 8 else 3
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

        val sheetViews = if (spec.freezeHeader && spec.columns.isNotEmpty()) {
            """<sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>"""
        } else {
            ""
        }

        val lastCol = colIndexToLetters(allColsCount - 1)
        val lastRow = (currentRow + spec.rows.size - 1).coerceAtLeast(1)
        val autoFilterXml = if (spec.autoFilter && spec.columns.isNotEmpty()) {
            """<autoFilter ref="A1:$lastCol$lastRow"/>"""
        } else {
            ""
        }

        val cfXml = spec.alerts.joinToString("") { alert ->
            """<conditionalFormatting sqref="${xmlEscape(alert.range)}"><cfRule type="cellIs" dxfId="0" priority="1" operator="${xmlEscape(alert.operator)}"><formula>${xmlEscape(alert.formula)}</formula></cfRule></conditionalFormatting>"""
        }

        val dvXml = if (spec.validations.isNotEmpty()) {
            val inner = spec.validations.joinToString("") { dv ->
                """<dataValidation type="list" allowBlank="1" showDropDown="0" sqref="${xmlEscape(dv.range)}"><formula1>${xmlEscape(dv.formula)}</formula1></dataValidation>"""
            }
            """<dataValidations count="${spec.validations.size}">$inner</dataValidations>"""
        } else {
            ""
        }

        val drawingXml = if (chartIdx > 0) """<drawing r:id="rId1"/>""" else ""

        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheetPr><pageSetUpPr fitToPage="1"/></sheetPr>
  $sheetViews
  <cols>$colsXml</cols>
  <sheetData>$sheetData</sheetData>
  $autoFilterXml
  $cfXml
  $dvXml
  <pageMargins left="0.5" right="0.5" top="0.7" bottom="0.7" header="0.3" footer="0.3"/>
  <pageSetup paperSize="9" orientation="portrait" fitToWidth="1" fitToHeight="0"/>
  $drawingXml
</worksheet>"""
    }

    private fun buildRichStylesXml(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <numFmts count="3">
    <numFmt numFmtId="164" formatCode="#,##0"/>
    <numFmt numFmtId="165" formatCode="#,##0.00"/>
    <numFmt numFmtId="166" formatCode="yyyy-mm-dd"/>
  </numFmts>
  <fonts count="4">
    <font><sz val="11"/><name val="Calibri"/></font>
    <font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
    <font><b/><sz val="11"/><color rgb="FF0F172A"/><name val="Calibri"/></font>
    <font><b/><sz val="11"/><color rgb="FF991B1B"/><name val="Calibri"/></font>
  </fonts>
  <fills count="6">
    <fill><patternFill patternType="none"/></fill>
    <fill><patternFill patternType="gray125"/></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FF1E3A8A"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFF8FAFC"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFE2E8F0"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFFEE2E2"/></patternFill></fill>
  </fills>
  <borders count="2">
    <border><left/><right/><top/><bottom/><diagonal/></border>
    <border>
      <left style="thin"><color rgb="FFCBD5E1"/></left>
      <right style="thin"><color rgb="FFCBD5E1"/></right>
      <top style="thin"><color rgb="FFCBD5E1"/></top>
      <bottom style="thin"><color rgb="FFCBD5E1"/></bottom>
      <diagonal/>
    </border>
  </borders>
  <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
  <cellXfs count="11">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
    <xf numFmtId="0" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1"><alignment horizontal="left" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="164" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="165" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="10" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="166" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="0" fontId="0" fillId="3" borderId="1" xfId="0" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="left" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="164" fontId="0" fillId="3" borderId="1" xfId="0" applyNumberFormat="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="164" fontId="2" fillId="4" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="164" fontId="3" fillId="5" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
  </cellXfs>
  <dxfs count="1">
    <dxf><font><b/><color rgb="FF991B1B"/></font><fill><patternFill patternType="solid"><bgColor rgb="FFFEE2E2"/></patternFill></fill></dxf>
  </dxfs>
</styleSheet>"""

    private fun buildDrawingXml(anchorCol: Int): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<xdr:wsDr xmlns:xdr="http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
  <xdr:twoCellAnchor>
    <xdr:from><xdr:col>$anchorCol</xdr:col><xdr:colOff>0</xdr:colOff><xdr:row>1</xdr:row><xdr:rowOff>0</xdr:rowOff></xdr:from>
    <xdr:to><xdr:col>${anchorCol + 8}</xdr:col><xdr:colOff>0</xdr:colOff><xdr:row>18</xdr:row><xdr:rowOff>0</xdr:rowOff></xdr:to>
    <xdr:graphicFrame macro="">
      <xdr:nvGraphicFramePr><xdr:cNvPr id="2" name="Chart 1"/><xdr:cNvGraphicFramePr/></xdr:nvGraphicFramePr>
      <xdr:xfrm><a:off x="0" y="0"/><a:ext cx="0" cy="0"/></xdr:xfrm>
      <a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/chart">
        <c:chart xmlns:c="http://schemas.openxmlformats.org/drawingml/2006/chart" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" r:id="rId1"/>
      </a:graphicData></a:graphic>
    </xdr:graphicFrame>
    <xdr:clientData/>
  </xdr:twoCellAnchor>
</xdr:wsDr>"""

    private fun buildChartXml(sheetName: String, cSpec: ChartSpec): String {
        val catRef = if (cSpec.categoriesRange.contains("!")) cSpec.categoriesRange else "'$sheetName'!${cSpec.categoriesRange}"
        val valRef = if (cSpec.valuesRange.contains("!")) cSpec.valuesRange else "'$sheetName'!${cSpec.valuesRange}"
        val seriesBody = """<c:ser><c:idx val="0"/><c:order val="0"/><c:tx><c:v>${xmlEscape(cSpec.seriesName)}</c:v></c:tx><c:cat><c:strRef><c:f>${xmlEscape(catRef)}</c:f></c:strRef></c:cat><c:val><c:numRef><c:f>${xmlEscape(valRef)}</c:f></c:numRef></c:val></c:ser>"""
        val chartInner = when (cSpec.type.lowercase()) {
            "line" -> """<c:lineChart><c:grouping val="standard"/>$seriesBody<c:axId val="1"/><c:axId val="2"/></c:lineChart><c:catAx><c:axId val="1"/><c:scaling><c:orientation val="minMax"/></c:scaling><c:axPos val="b"/><c:crossAx val="2"/></c:catAx><c:valAx><c:axId val="2"/><c:scaling><c:orientation val="minMax"/></c:scaling><c:axPos val="l"/><c:crossAx val="1"/></c:valAx>"""
            "pie" -> """<c:pieChart><c:varyColors val="1"/>$seriesBody</c:pieChart>"""
            else -> """<c:barChart><c:barDir val="col"/><c:grouping val="clustered"/>$seriesBody<c:axId val="1"/><c:axId val="2"/></c:barChart><c:catAx><c:axId val="1"/><c:scaling><c:orientation val="minMax"/></c:scaling><c:axPos val="b"/><c:crossAx val="2"/></c:catAx><c:valAx><c:axId val="2"/><c:scaling><c:orientation val="minMax"/></c:scaling><c:axPos val="l"/><c:crossAx val="1"/></c:valAx>"""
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

    private fun xmlEscape(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
