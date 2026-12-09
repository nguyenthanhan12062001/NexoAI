package com.example.office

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

/**
 * Pure Kotlin OOXML (DOCX / XLSX / PPTX) reader, creator, and editor.
 * Used for rich editing/inspection and as an automatic runtime fallback when
 * liboffice_oxide_jni.so is not bundled (e.g. direct studio builds).
 */
object KotlinOoxmlEngine {

    private fun readZipEntries(file: File): LinkedHashMap<String, ByteArray> {
        val map = LinkedHashMap<String, ByteArray>()
        ZipInputStream(file.inputStream().buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    map[entry.name] = zis.readBytes()
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return map
    }

    private fun writeZipEntries(file: File, entries: Map<String, ByteArray>) {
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

    private fun parseXml(bytes: ByteArray): Document {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }
        return factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
    }

    private fun serializeXml(doc: Document): ByteArray {
        val transformer = TransformerFactory.newInstance().newTransformer().apply {
            setOutputProperty(OutputKeys.ENCODING, "UTF-8")
            setOutputProperty(OutputKeys.STANDALONE, "yes")
        }
        val out = ByteArrayOutputStream()
        transformer.transform(DOMSource(doc), StreamResult(out))
        return out.toByteArray()
    }

    private fun xmlEscape(text: String): String = DocxProEngine.sanitizeXmlChars(text)
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    // -------------------------------------------------------------------------
    // DOCX
    // -------------------------------------------------------------------------

    fun readDocxText(file: File): String {
        val entries = readZipEntries(file)
        val docBytes = entries["word/document.xml"]
            ?: throw IllegalArgumentException("Not a valid DOCX file: missing word/document.xml")
        val doc = parseXml(docBytes)
        val sb = StringBuilder()
        val paragraphs = doc.getElementsByTagNameNS("*", "p")
        for (i in 0 until paragraphs.length) {
            val p = paragraphs.item(i) as? Element ?: continue
            val texts = p.getElementsByTagNameNS("*", "t")
            val line = StringBuilder()
            for (j in 0 until texts.length) {
                line.append(texts.item(j).textContent ?: "")
            }
            if (line.isNotBlank()) {
                sb.appendLine(line.toString())
            } else {
                sb.appendLine()
            }
        }
        return sb.toString().trim()
    }

    fun readDocxMarkdown(file: File): String {
        val entries = readZipEntries(file)
        val docBytes = entries["word/document.xml"]
            ?: throw IllegalArgumentException("Not a valid DOCX file: missing word/document.xml")
        val doc = parseXml(docBytes)
        val sb = StringBuilder()
        val body = doc.getElementsByTagNameNS("*", "body").item(0) ?: return ""
        val children = body.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i) as? Element ?: continue
            when (node.localName) {
                "p" -> {
                    val style = findDocxParagraphStyle(node)
                    val text = collectDocxRunText(node).trim()
                    if (text.isNotEmpty()) {
                        when {
                            style.contains("Heading1", ignoreCase = true) -> sb.appendLine("# $text")
                            style.contains("Heading2", ignoreCase = true) -> sb.appendLine("## $text")
                            style.contains("Heading3", ignoreCase = true) -> sb.appendLine("### $text")
                            node.getElementsByTagNameNS("*", "numPr").length > 0 -> sb.appendLine("- $text")
                            else -> sb.appendLine(text)
                        }
                        sb.appendLine()
                    }
                }
                "tbl" -> {
                    val rows = node.getElementsByTagNameNS("*", "tr")
                    val tableRows = mutableListOf<List<String>>()
                    for (r in 0 until rows.length) {
                        val rowEl = rows.item(r) as? Element ?: continue
                        val cells = rowEl.getElementsByTagNameNS("*", "tc")
                        val rowValues = mutableListOf<String>()
                        for (c in 0 until cells.length) {
                            val cellEl = cells.item(c) as? Element ?: continue
                            rowValues.add(collectDocxRunText(cellEl).replace("\n", " ").trim())
                        }
                        if (rowValues.isNotEmpty()) tableRows.add(rowValues)
                    }
                    if (tableRows.isNotEmpty()) {
                        val cols = tableRows.maxOf { it.size }.coerceAtLeast(1)
                        tableRows.forEachIndexed { rIdx, row ->
                            val padded = (0 until cols).map { idx -> row.getOrElse(idx) { "" } }
                            sb.appendLine("| " + padded.joinToString(" | ") + " |")
                            if (rIdx == 0) {
                                sb.appendLine("| " + (0 until cols).joinToString(" | ") { "---" } + " |")
                            }
                        }
                        sb.appendLine()
                    }
                }
            }
        }
        return sb.toString().trim()
    }

    private fun findDocxParagraphStyle(p: Element): String {
        val styles = p.getElementsByTagNameNS("*", "pStyle")
        if (styles.length > 0) {
            val el = styles.item(0) as? Element
            return el?.getAttribute("w:val").orEmpty().ifEmpty { el?.getAttribute("val").orEmpty() }
        }
        return ""
    }

    private fun collectDocxRunText(el: Element): String {
        val texts = el.getElementsByTagNameNS("*", "t")
        val sb = StringBuilder()
        for (i in 0 until texts.length) {
            sb.append(texts.item(i).textContent ?: "")
        }
        return sb.toString()
    }

    fun replaceDocxText(file: File, find: String, replace: String): Int {
        if (find.isEmpty()) throw IllegalArgumentException("find must not be empty")
        val entries = readZipEntries(file)
        if (!entries.containsKey("word/document.xml")) {
            throw IllegalArgumentException("Not a valid DOCX file")
        }
        val xmlTargets = entries.keys.filter {
            it == "word/document.xml" || it.matches(Regex("""word/(header|footer)\d+\.xml"""))
        }
        var totalCount = 0
        for (targetPath in xmlTargets) {
            val docBytes = entries[targetPath] ?: continue
            val doc = parseXml(docBytes)
            var partCount = 0
            val paragraphs = doc.getElementsByTagNameNS("*", "p")
            for (i in 0 until paragraphs.length) {
                val p = paragraphs.item(i) as? Element ?: continue
                val tList = p.getElementsByTagNameNS("*", "t")
                val tNodes = (0 until tList.length).mapNotNull { tList.item(it) as? Element }
                if (tNodes.isEmpty()) continue
                val combined = tNodes.joinToString("") { it.textContent.orEmpty() }
                if (!combined.contains(find)) continue

                for (node in tNodes) {
                    val original = node.textContent ?: continue
                    if (original.contains(find)) {
                        partCount += original.split(find).size - 1
                        node.textContent = original.replace(find, replace)
                    }
                }
                val afterPerRun = tNodes.joinToString("") { it.textContent.orEmpty() }
                if (afterPerRun.contains(find)) {
                    partCount += afterPerRun.split(find).size - 1
                    tNodes.first().textContent = afterPerRun.replace(find, replace)
                    tNodes.drop(1).forEach { it.textContent = "" }
                }
            }
            if (partCount > 0) {
                entries[targetPath] = serializeXml(doc)
                totalCount += partCount
            }
        }
        if (totalCount > 0) {
            writeZipEntries(file, entries)
        }
        return totalCount
    }

    fun appendDocxParagraph(file: File, text: String, headingLevel: Int = 0) {
        val entries = readZipEntries(file)
        val docBytes = entries["word/document.xml"]
            ?: throw IllegalArgumentException("Not a valid DOCX file")
        val doc = parseXml(docBytes)
        val body = doc.getElementsByTagNameNS("*", "body").item(0) as? Element
            ?: throw IllegalArgumentException("Invalid DOCX body")
        val ns = body.namespaceURI ?: "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
        val p = doc.createElementNS(ns, "w:p")
        if (headingLevel in 1..3) {
            val pPr = doc.createElementNS(ns, "w:pPr")
            val pStyle = doc.createElementNS(ns, "w:pStyle")
            pStyle.setAttribute("w:val", "Heading$headingLevel")
            pPr.appendChild(pStyle)
            p.appendChild(pPr)
        }
        val r = doc.createElementNS(ns, "w:r")
        val t = doc.createElementNS(ns, "w:t")
        t.setAttribute("xml:space", "preserve")
        t.textContent = DocxProEngine.sanitizeXmlChars(text)
        r.appendChild(t)
        p.appendChild(r)

        val sectPr = (0 until body.childNodes.length)
            .map { body.childNodes.item(it) }
            .firstOrNull { it.nodeType == Node.ELEMENT_NODE && (it as Element).localName == "sectPr" }
        if (sectPr != null) {
            body.insertBefore(p, sectPr)
        } else {
            body.appendChild(p)
        }
        entries["word/document.xml"] = serializeXml(doc)
        writeZipEntries(file, entries)
    }

    fun createDocxFromMarkdown(markdown: String, outFile: File) {
        val bodyXml = StringBuilder()
        for (raw in markdown.lines()) {
            val line = raw.trimEnd()
            when {
                line.isBlank() -> {
                    bodyXml.append("<w:p/>")
                }
                line.startsWith("# ") -> {
                    bodyXml.append(docxParagraphXml(line.removePrefix("# ").trim(), bold = true, sizeHalfPts = 36))
                }
                line.startsWith("## ") -> {
                    bodyXml.append(docxParagraphXml(line.removePrefix("## ").trim(), bold = true, sizeHalfPts = 28))
                }
                line.startsWith("### ") -> {
                    bodyXml.append(docxParagraphXml(line.removePrefix("### ").trim(), bold = true, sizeHalfPts = 24))
                }
                line.startsWith("- ") || line.startsWith("* ") -> {
                    bodyXml.append(docxParagraphXml("• " + line.drop(2).replace("**", ""), bold = false, sizeHalfPts = 22))
                }
                else -> {
                    bodyXml.append(docxParagraphXml(line.replace("**", ""), bold = false, sizeHalfPts = 22))
                }
            }
        }
        val documentXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:body>
    $bodyXml
    <w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"/></w:sectPr>
  </w:body>
</w:document>"""

        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
</Types>"""

        val rels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""

        writeZipEntries(
            outFile,
            mapOf(
                "[Content_Types].xml" to contentTypes.toByteArray(Charsets.UTF_8),
                "_rels/.rels" to rels.toByteArray(Charsets.UTF_8),
                "word/document.xml" to documentXml.toByteArray(Charsets.UTF_8),
            ),
        )
    }

    private fun docxParagraphXml(text: String, bold: Boolean, sizeHalfPts: Int): String {
        val boldTag = if (bold) "<w:b/>" else ""
        return """<w:p><w:r><w:rPr>$boldTag<w:sz w:val="$sizeHalfPts"/></w:rPr><w:t xml:space="preserve">${xmlEscape(text)}</w:t></w:r></w:p>"""
    }

    /**
     * Format an existing DOCX file IN-PLACE for clean A4 print layout:
     * - Sets A4 page size (portrait 11906x16838 or landscape 16838x11906 twips)
     * - Configures print margins (standard, narrow, wide, or official VN decree 30/2020)
     * - Normalizes table widths & thin borders so tables do not overflow A4 margins
     * - Preserves existing images, media, styles, headers/footers, and relationships
     */
    fun formatDocxA4(
        file: File,
        landscape: Boolean = false,
        marginsPreset: String = "standard",
        fontSizePt: Int = 0,
    ): String {
        val entries = readZipEntries(file)
        val docBytes = entries["word/document.xml"]
            ?: throw IllegalArgumentException("Not a valid DOCX file: missing word/document.xml")
        val doc = parseXml(docBytes)
        val body = doc.getElementsByTagNameNS("*", "body").item(0) as? Element
            ?: throw IllegalArgumentException("Invalid DOCX body")
        val ns = body.namespaceURI ?: "http://schemas.openxmlformats.org/wordprocessingml/2006/main"

        val pageW = if (landscape) 16838 else 11906
        val pageH = if (landscape) 11906 else 16838
        val (mTop, mRight, mBottom, mLeft) = when (marginsPreset.lowercase()) {
            "narrow" -> listOf(720, 720, 720, 720)
            "wide" -> listOf(1440, 1800, 1440, 1800)
            "official" -> listOf(1134, 850, 1134, 1701) // Top 2cm, Right 1.5cm, Bottom 2cm, Left 3cm
            else -> listOf(1134, 1134, 1134, 1418) // Top/Right/Bottom 2cm, Left 2.5cm
        }
        val printableTwips = (pageW - mLeft - mRight).coerceAtLeast(4000)

        var sectPr = (0 until body.childNodes.length)
            .map { body.childNodes.item(it) }
            .firstOrNull { it.nodeType == Node.ELEMENT_NODE && (it as Element).localName == "sectPr" } as? Element
        if (sectPr == null) {
            sectPr = doc.createElementNS(ns, "w:sectPr")
            body.appendChild(sectPr)
        }

        val pgSz = (0 until sectPr.childNodes.length)
            .map { sectPr.childNodes.item(it) }
            .firstOrNull { it.nodeType == Node.ELEMENT_NODE && (it as Element).localName == "pgSz" } as? Element
            ?: doc.createElementNS(ns, "w:pgSz").also { sectPr.appendChild(it) }
        pgSz.setAttribute("w:w", pageW.toString())
        pgSz.setAttribute("w:h", pageH.toString())
        if (landscape) pgSz.setAttribute("w:orient", "landscape") else pgSz.removeAttribute("w:orient")

        val pgMar = (0 until sectPr.childNodes.length)
            .map { sectPr.childNodes.item(it) }
            .firstOrNull { it.nodeType == Node.ELEMENT_NODE && (it as Element).localName == "pgMar" } as? Element
            ?: doc.createElementNS(ns, "w:pgMar").also { sectPr.appendChild(it) }
        pgMar.setAttribute("w:top", mTop.toString())
        pgMar.setAttribute("w:right", mRight.toString())
        pgMar.setAttribute("w:bottom", mBottom.toString())
        pgMar.setAttribute("w:left", mLeft.toString())
        if (!pgMar.hasAttribute("w:header")) pgMar.setAttribute("w:header", "720")
        if (!pgMar.hasAttribute("w:footer")) pgMar.setAttribute("w:footer", "720")

        // Normalize tables to fit A4 printable width & ensure readable borders
        val tables = body.getElementsByTagNameNS("*", "tbl")
        var tablesFormatted = 0
        for (i in 0 until tables.length) {
            val tbl = tables.item(i) as? Element ?: continue
            var tblPr = (0 until tbl.childNodes.length)
                .map { tbl.childNodes.item(it) }
                .firstOrNull { it.nodeType == Node.ELEMENT_NODE && (it as Element).localName == "tblPr" } as? Element
            if (tblPr == null) {
                tblPr = doc.createElementNS(ns, "w:tblPr")
                tbl.insertBefore(tblPr, tbl.firstChild)
            }
            val tblW = (0 until tblPr.childNodes.length)
                .map { tblPr.childNodes.item(it) }
                .firstOrNull { it.nodeType == Node.ELEMENT_NODE && (it as Element).localName == "tblW" } as? Element
                ?: doc.createElementNS(ns, "w:tblW").also { tblPr.appendChild(it) }
            tblW.setAttribute("w:w", printableTwips.toString())
            tblW.setAttribute("w:type", "dxa")

            val hasBorders = (0 until tblPr.childNodes.length).any {
                val n = tblPr.childNodes.item(it)
                n.nodeType == Node.ELEMENT_NODE && (n as Element).localName == "tblBorders"
            }
            if (!hasBorders) {
                val borders = doc.createElementNS(ns, "w:tblBorders")
                listOf("top", "left", "bottom", "right", "insideH", "insideV").forEach { edge ->
                    val b = doc.createElementNS(ns, "w:$edge")
                    b.setAttribute("w:val", "single")
                    b.setAttribute("w:sz", "4")
                    b.setAttribute("w:space", "0")
                    b.setAttribute("w:color", "CBD5E1")
                    borders.appendChild(b)
                }
                tblPr.appendChild(borders)
            }
            tablesFormatted++
        }

        // Normalize paragraph line spacing if unset & optional body font size
        val paragraphs = body.getElementsByTagNameNS("*", "p")
        for (i in 0 until paragraphs.length) {
            val p = paragraphs.item(i) as? Element ?: continue
            var pPr = (0 until p.childNodes.length)
                .map { p.childNodes.item(it) }
                .firstOrNull { it.nodeType == Node.ELEMENT_NODE && (it as Element).localName == "pPr" } as? Element
            if (pPr == null) {
                pPr = doc.createElementNS(ns, "w:pPr")
                p.insertBefore(pPr, p.firstChild)
            }
            val hasSpacing = (0 until pPr.childNodes.length).any {
                val n = pPr.childNodes.item(it)
                n.nodeType == Node.ELEMENT_NODE && (n as Element).localName == "spacing"
            }
            if (!hasSpacing) {
                val spacing = doc.createElementNS(ns, "w:spacing")
                spacing.setAttribute("w:after", "120")
                spacing.setAttribute("w:line", "276")
                spacing.setAttribute("w:lineRule", "auto")
                pPr.appendChild(spacing)
            }
        }

        if (fontSizePt in 8..24) {
            val halfPts = (fontSizePt * 2).toString()
            val runs = body.getElementsByTagNameNS("*", "r")
            for (i in 0 until runs.length) {
                val r = runs.item(i) as? Element ?: continue
                var rPr = (0 until r.childNodes.length)
                    .map { r.childNodes.item(it) }
                    .firstOrNull { it.nodeType == Node.ELEMENT_NODE && (it as Element).localName == "rPr" } as? Element
                if (rPr == null) {
                    rPr = doc.createElementNS(ns, "w:rPr")
                    r.insertBefore(rPr, r.firstChild)
                }
                val sz = (0 until rPr.childNodes.length)
                    .map { rPr.childNodes.item(it) }
                    .firstOrNull { it.nodeType == Node.ELEMENT_NODE && (it as Element).localName == "sz" } as? Element
                    ?: doc.createElementNS(ns, "w:sz").also { rPr.appendChild(it) }
                sz.setAttribute("w:val", halfPts)
            }
        }

        entries["word/document.xml"] = serializeXml(doc)
        writeZipEntries(file, entries)
        val orient = if (landscape) "landscape" else "portrait"
        return "Formatted ${file.name} in-place for A4 ($orient, margins=$marginsPreset, $tablesFormatted table(s) normalized)."
    }

    // -------------------------------------------------------------------------
    // XLSX
    // -------------------------------------------------------------------------

    data class XlsxSheetMeta(val index: Int, val name: String, val path: String)

    fun listXlsxSheets(file: File): List<XlsxSheetMeta> {
        val entries = readZipEntries(file)
        val wbBytes = entries["xl/workbook.xml"] ?: return emptyList()
        val wbDoc = parseXml(wbBytes)
        val relsBytes = entries["xl/_rels/workbook.xml.rels"]
        val relMap = mutableMapOf<String, String>()
        if (relsBytes != null) {
            val relDoc = parseXml(relsBytes)
            val relNodes = relDoc.getElementsByTagNameNS("*", "Relationship")
            for (i in 0 until relNodes.length) {
                val el = relNodes.item(i) as? Element ?: continue
                val id = el.getAttribute("Id")
                val target = el.getAttribute("Target").trimStart('/')
                val full = if (target.startsWith("xl/")) target else "xl/$target"
                relMap[id] = full
            }
        }
        val sheets = wbDoc.getElementsByTagNameNS("*", "sheet")
        val result = mutableListOf<XlsxSheetMeta>()
        for (i in 0 until sheets.length) {
            val el = sheets.item(i) as? Element ?: continue
            val name = el.getAttribute("name").ifBlank { "Sheet${i + 1}" }
            val rId = el.getAttributeNS("http://schemas.openxmlformats.org/officeDocument/2006/relationships", "id")
                .ifBlank { el.getAttribute("r:id") }
            val path = relMap[rId] ?: "xl/worksheets/sheet${i + 1}.xml"
            result.add(XlsxSheetMeta(i, name, path))
        }
        return result
    }

    private fun loadSharedStrings(entries: Map<String, ByteArray>): List<String> {
        val bytes = entries["xl/sharedStrings.xml"] ?: return emptyList()
        val doc = parseXml(bytes)
        val items = doc.getElementsByTagNameNS("*", "si")
        val list = ArrayList<String>(items.length)
        for (i in 0 until items.length) {
            val si = items.item(i) as? Element ?: continue
            val ts = si.getElementsByTagNameNS("*", "t")
            val sb = StringBuilder()
            for (j in 0 until ts.length) {
                sb.append(ts.item(j).textContent ?: "")
            }
            list.add(sb.toString())
        }
        return list
    }

    fun readXlsxMarkdown(
        file: File,
        sheetSelector: String? = null,
        maxRows: Int = 80,
    ): String {
        val entries = readZipEntries(file)
        val sharedStrings = loadSharedStrings(entries)
        val sheets = listXlsxSheets(file)
        if (sheets.isEmpty()) return "(Workbook has no sheets)"

        val selected = if (sheetSelector.isNullOrBlank()) {
            sheets
        } else {
            val idx = sheetSelector.toIntOrNull()
            sheets.filter {
                (idx != null && it.index == idx) || it.name.equals(sheetSelector, ignoreCase = true)
            }.ifEmpty {
                throw IllegalArgumentException("Sheet '$sheetSelector' not found")
            }
        }

        val sb = StringBuilder()
        for (sheet in selected) {
            val bytes = entries[sheet.path] ?: continue
            val doc = parseXml(bytes)
            sb.appendLine("## Sheet: ${sheet.name} (index ${sheet.index})")
            val rows = doc.getElementsByTagNameNS("*", "row")
            val parsedRows = mutableListOf<Pair<Int, Map<Int, String>>>()
            var maxCol = 0
            for (r in 0 until rows.length.coerceAtMost(maxRows)) {
                val rowEl = rows.item(r) as? Element ?: continue
                val rNum = rowEl.getAttribute("r").toIntOrNull() ?: (r + 1)
                val cells = rowEl.getElementsByTagNameNS("*", "c")
                val rowMap = LinkedHashMap<Int, String>()
                for (c in 0 until cells.length) {
                    val cellEl = cells.item(c) as? Element ?: continue
                    val ref = cellEl.getAttribute("r")
                    val colIdx = colLettersToIndex(ref.takeWhile { it.isLetter() }).coerceAtLeast(0)
                    maxCol = maxOf(maxCol, colIdx)
                    rowMap[colIdx] = readXlsxCellDisplay(cellEl, sharedStrings)
                }
                parsedRows.add(rNum to rowMap)
            }
            if (parsedRows.isEmpty()) {
                sb.appendLine("(Empty sheet)")
            } else {
                val colCount = (maxCol + 1).coerceIn(1, 20)
                val headers = (0 until colCount).map { colIndexToLetters(it) }
                sb.appendLine("| Row | " + headers.joinToString(" | ") + " |")
                sb.appendLine("| --- | " + headers.joinToString(" | ") { "---" } + " |")
                for ((rowNum, rowMap) in parsedRows) {
                    val vals = (0 until colCount).map { col ->
                        (rowMap[col] ?: "").replace("|", "\\|").replace("\n", " ")
                    }
                    sb.appendLine("| $rowNum | " + vals.joinToString(" | ") + " |")
                }
                if (rows.length > maxRows) {
                    sb.appendLine("*(Showing $maxRows of ${rows.length} rows)*")
                }
            }
            sb.appendLine()
        }
        return sb.toString().trim()
    }

    data class SpreadsheetSheetPreview(
        val name: String,
        val rows: List<List<String>>,
        val totalRowsInSheet: Int = rows.size,
    )

    fun readXlsxStructured(
        file: File,
        sheetSelector: String? = null,
        maxRows: Int = 200,
    ): List<SpreadsheetSheetPreview> {
        val entries = readZipEntries(file)
        val sharedStrings = loadSharedStrings(entries)
        val sheets = listXlsxSheets(file)
        if (sheets.isEmpty()) return emptyList()

        val selected = if (sheetSelector.isNullOrBlank()) {
            sheets
        } else {
            val idx = sheetSelector.toIntOrNull()
            sheets.filter {
                (idx != null && it.index == idx) || it.name.equals(sheetSelector, ignoreCase = true)
            }.ifEmpty { sheets }
        }

        val out = mutableListOf<SpreadsheetSheetPreview>()
        for (sheet in selected) {
            val bytes = entries[sheet.path] ?: continue
            val doc = parseXml(bytes)
            val rows = doc.getElementsByTagNameNS("*", "row")
            val parsedRows = mutableListOf<Map<Int, String>>()
            var maxCol = 0
            for (r in 0 until rows.length.coerceAtMost(maxRows)) {
                val rowEl = rows.item(r) as? Element ?: continue
                val cells = rowEl.getElementsByTagNameNS("*", "c")
                val rowMap = LinkedHashMap<Int, String>()
                for (c in 0 until cells.length) {
                    val cellEl = cells.item(c) as? Element ?: continue
                    val ref = cellEl.getAttribute("r")
                    val colIdx = colLettersToIndex(ref.takeWhile { it.isLetter() }).coerceAtLeast(0)
                    maxCol = maxOf(maxCol, colIdx)
                    rowMap[colIdx] = readXlsxCellDisplay(cellEl, sharedStrings)
                }
                parsedRows.add(rowMap)
            }
            val colCount = (maxCol + 1).coerceIn(1, 32)
            val grid = parsedRows.map { rowMap ->
                (0 until colCount).map { col -> rowMap[col] ?: "" }
            }
            out.add(SpreadsheetSheetPreview(name = sheet.name, rows = grid, totalRowsInSheet = rows.length))
        }
        return out
    }

    private fun readXlsxCellDisplay(cellEl: Element, sharedStrings: List<String>): String {
        val type = cellEl.getAttribute("t")
        val fNode = cellEl.getElementsByTagNameNS("*", "f").item(0)
        val vNode = cellEl.getElementsByTagNameNS("*", "v").item(0)
        val vText = vNode?.textContent.orEmpty()
        return when (type) {
            "s" -> {
                val idx = vText.toIntOrNull()
                if (idx != null && idx in sharedStrings.indices) sharedStrings[idx] else vText
            }
            "inlineStr" -> {
                val ts = cellEl.getElementsByTagNameNS("*", "t")
                (0 until ts.length).joinToString("") { ts.item(it).textContent.orEmpty() }
            }
            "b" -> if (vText == "1") "TRUE" else "FALSE"
            else -> {
                if (vText.isNotEmpty()) vText
                else if (fNode != null) "=${fNode.textContent.orEmpty()}"
                else ""
            }
        }
    }

    fun setXlsxCell(
        file: File,
        sheetIndex: Int,
        cellRef: String,
        value: String,
        kind: String,
    ) {
        val normalizedRef = cellRef.trim().uppercase()
        val rowNum = normalizedRef.dropWhile { it.isLetter() }.toIntOrNull()
            ?: throw IllegalArgumentException("Invalid cell reference: $cellRef")
        val entries = readZipEntries(file)
        val sheets = listXlsxSheets(file)
        val sheet = sheets.getOrNull(sheetIndex)
            ?: throw IllegalArgumentException("Sheet index $sheetIndex out of range")
        val sheetBytes = entries[sheet.path]
            ?: throw IllegalArgumentException("Worksheet XML missing at ${sheet.path}")
        val doc = parseXml(sheetBytes)
        val ns = doc.documentElement.namespaceURI
            ?: "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
        val sheetData = doc.getElementsByTagNameNS("*", "sheetData").item(0) as? Element
            ?: throw IllegalArgumentException("Missing sheetData")

        var targetRow: Element? = null
        val rows = sheetData.getElementsByTagNameNS("*", "row")
        for (i in 0 until rows.length) {
            val r = rows.item(i) as? Element ?: continue
            if (r.getAttribute("r").toIntOrNull() == rowNum) {
                targetRow = r
                break
            }
        }
        if (targetRow == null) {
            targetRow = doc.createElementNS(ns, "row").apply {
                setAttribute("r", rowNum.toString())
            }
            sheetData.appendChild(targetRow)
        }

        var targetCell: Element? = null
        val cells = targetRow.getElementsByTagNameNS("*", "c")
        for (i in 0 until cells.length) {
            val c = cells.item(i) as? Element ?: continue
            if (c.getAttribute("r").equals(normalizedRef, ignoreCase = true)) {
                targetCell = c
                break
            }
        }
        if (targetCell == null) {
            targetCell = doc.createElementNS(ns, "c").apply {
                setAttribute("r", normalizedRef)
            }
            targetRow.appendChild(targetCell)
        }

        while (targetCell.firstChild != null) {
            targetCell.removeChild(targetCell.firstChild)
        }
        targetCell.removeAttribute("t")

        when (kind.lowercase()) {
            "empty" -> Unit
            "number" -> {
                val num = value.trim().toDoubleOrNull()
                    ?: throw IllegalArgumentException("Invalid number: $value")
                val v = doc.createElementNS(ns, "v")
                v.textContent = if (num % 1.0 == 0.0) num.toLong().toString() else num.toString()
                targetCell.appendChild(v)
            }
            "bool", "boolean" -> {
                targetCell.setAttribute("t", "b")
                val v = doc.createElementNS(ns, "v")
                v.textContent = if (value.trim().equals("true", true) || value.trim() == "1") "1" else "0"
                targetCell.appendChild(v)
            }
            "formula" -> {
                val f = doc.createElementNS(ns, "f")
                f.textContent = value.trim().removePrefix("=")
                targetCell.appendChild(f)
            }
            else -> {
                targetCell.setAttribute("t", "inlineStr")
                val isEl = doc.createElementNS(ns, "is")
                val tEl = doc.createElementNS(ns, "t")
                tEl.textContent = value
                isEl.appendChild(tEl)
                targetCell.appendChild(isEl)
            }
        }
        entries[sheet.path] = serializeXml(doc)
        writeZipEntries(file, entries)
    }

    fun createXlsxFromRows(rows: List<List<String>>, outFile: File, sheetName: String = "Sheet1") {
        val sheetData = StringBuilder()
        rows.forEachIndexed { rIdx, row ->
            val rNum = rIdx + 1
            sheetData.append("""<row r="$rNum">""")
            row.forEachIndexed { cIdx, rawVal ->
                val ref = "${colIndexToLetters(cIdx)}$rNum"
                val trimmed = rawVal.trim()
                val num = trimmed.toDoubleOrNull()
                when {
                    trimmed.startsWith("=") -> {
                        sheetData.append("""<c r="$ref"><f>${xmlEscape(trimmed.removePrefix("="))}</f></c>""")
                    }
                    num != null -> {
                        sheetData.append("""<c r="$ref"><v>$trimmed</v></c>""")
                    }
                    else -> {
                        sheetData.append("""<c r="$ref" t="inlineStr"><is><t>${xmlEscape(rawVal)}</t></is></c>""")
                    }
                }
            }
            sheetData.append("</row>")
        }
        val worksheetXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <sheetData>$sheetData</sheetData>
</worksheet>"""
        val workbookXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets><sheet name="${xmlEscape(sheetName)}" sheetId="1" r:id="rId1"/></sheets>
</workbook>"""
        val wbRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
</Relationships>"""
        val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""
        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
</Types>"""
        writeZipEntries(
            outFile,
            mapOf(
                "[Content_Types].xml" to contentTypes.toByteArray(Charsets.UTF_8),
                "_rels/.rels" to rootRels.toByteArray(Charsets.UTF_8),
                "xl/workbook.xml" to workbookXml.toByteArray(Charsets.UTF_8),
                "xl/_rels/workbook.xml.rels" to wbRels.toByteArray(Charsets.UTF_8),
                "xl/worksheets/sheet1.xml" to worksheetXml.toByteArray(Charsets.UTF_8),
            ),
        )
    }

    /**
     * Format all worksheets in an existing XLSX workbook IN-PLACE for clean A4 print layout:
     * - Enables fitToPage on <sheetPr><pageSetUpPr fitToPage="1"/>
     * - Sets clean print <pageMargins>
     * - Sets <pageSetup paperSize="9" orientation="portrait|landscape" fitToWidth="1" fitToHeight="0"/>
     *   (PaperSize 9 = ISO A4 210x297mm)
     */
    fun formatXlsxA4(
        file: File,
        landscape: Boolean = false,
        marginsPreset: String = "standard",
    ): Int {
        val entries = readZipEntries(file)
        val sheets = listXlsxSheets(file)
        if (sheets.isEmpty()) throw IllegalArgumentException("Workbook has no sheets")

        val (lrMargin, tbMargin) = when (marginsPreset.lowercase()) {
            "narrow" -> "0.25" to "0.35"
            "wide" -> "0.9" to "1.0"
            else -> "0.5" to "0.7"
        }

        var updatedCount = 0
        for (sheet in sheets) {
            val bytes = entries[sheet.path] ?: continue
            val doc = parseXml(bytes)
            val root = doc.documentElement
            val ns = root.namespaceURI ?: "http://schemas.openxmlformats.org/spreadsheetml/2006/main"

            // 1. Ensure <sheetPr><pageSetUpPr fitToPage="1"/></sheetPr> is first child in <worksheet>
            var sheetPr = (0 until root.childNodes.length)
                .map { root.childNodes.item(it) }
                .firstOrNull { it.nodeType == Node.ELEMENT_NODE && (it as Element).localName == "sheetPr" } as? Element
            if (sheetPr == null) {
                sheetPr = doc.createElementNS(ns, "sheetPr")
                root.insertBefore(sheetPr, root.firstChild)
            }
            val pageSetUpPr = (0 until sheetPr.childNodes.length)
                .map { sheetPr.childNodes.item(it) }
                .firstOrNull { it.nodeType == Node.ELEMENT_NODE && (it as Element).localName == "pageSetUpPr" } as? Element
                ?: doc.createElementNS(ns, "pageSetUpPr").also { sheetPr.appendChild(it) }
            pageSetUpPr.setAttribute("fitToPage", "1")

            // Remove existing pageMargins / pageSetup so we place them cleanly at end in valid OOXML order
            val toRemove = (0 until root.childNodes.length)
                .map { root.childNodes.item(it) }
                .filter {
                    it.nodeType == Node.ELEMENT_NODE &&
                        ((it as Element).localName == "pageMargins" || it.localName == "pageSetup")
                }
            toRemove.forEach { root.removeChild(it) }

            val margins = doc.createElementNS(ns, "pageMargins").apply {
                setAttribute("left", lrMargin)
                setAttribute("right", lrMargin)
                setAttribute("top", tbMargin)
                setAttribute("bottom", tbMargin)
                setAttribute("header", "0.3")
                setAttribute("footer", "0.3")
            }
            val pageSetup = doc.createElementNS(ns, "pageSetup").apply {
                setAttribute("paperSize", "9") // A4
                setAttribute("orientation", if (landscape) "landscape" else "portrait")
                setAttribute("fitToWidth", "1")
                setAttribute("fitToHeight", "0")
            }

            // Insert before trailing extension lists/drawings if present, else append
            val extLst = (0 until root.childNodes.length)
                .map { root.childNodes.item(it) }
                .firstOrNull {
                    it.nodeType == Node.ELEMENT_NODE &&
                        ((it as Element).localName == "drawing" || it.localName == "extLst" || it.localName == "tableParts")
                }
            if (extLst != null) {
                root.insertBefore(margins, extLst)
                root.insertBefore(pageSetup, extLst)
            } else {
                root.appendChild(margins)
                root.appendChild(pageSetup)
            }

            entries[sheet.path] = serializeXml(doc)
            updatedCount++
        }
        writeZipEntries(file, entries)
        return updatedCount
    }

    private fun colLettersToIndex(letters: String): Int {
        var acc = 0
        for (ch in letters.uppercase()) {
            acc = acc * 26 + (ch - 'A' + 1)
        }
        return acc - 1
    }

    fun colIndexToLetters(index: Int): String {
        var n = index
        val sb = StringBuilder()
        while (n >= 0) {
            sb.append(('A' + (n % 26)))
            n = (n / 26) - 1
        }
        return sb.reverse().toString()
    }

    // -------------------------------------------------------------------------
    // PPTX
    // -------------------------------------------------------------------------

    fun readPptxMarkdown(file: File): String {
        val entries = readZipEntries(file)
        val slides = entries.keys
            .filter { it.matches(Regex("""ppt/slides/slide\d+\.xml""")) }
            .sortedBy { it.removePrefix("ppt/slides/slide").removeSuffix(".xml").toIntOrNull() ?: 0 }
        if (slides.isEmpty()) return "(Presentation has no slides)"
        val sb = StringBuilder()
        for (slidePath in slides) {
            val slideNum = slidePath.removePrefix("ppt/slides/slide").removeSuffix(".xml")
            val doc = parseXml(entries[slidePath]!!)
            sb.appendLine("## Slide $slideNum")
            val paragraphs = doc.getElementsByTagNameNS("*", "p")
            for (i in 0 until paragraphs.length) {
                val p = paragraphs.item(i) as? Element ?: continue
                val ts = p.getElementsByTagNameNS("*", "t")
                val line = (0 until ts.length).joinToString("") { ts.item(it).textContent.orEmpty() }.trim()
                if (line.isNotEmpty()) sb.appendLine("- $line")
            }
            sb.appendLine()
        }
        return sb.toString().trim()
    }

    fun replacePptxText(file: File, find: String, replace: String): Int {
        if (find.isEmpty()) throw IllegalArgumentException("find must not be empty")
        val entries = readZipEntries(file)
        var count = 0
        val slides = entries.keys.filter { it.matches(Regex("""ppt/slides/slide\d+\.xml""")) }
        for (slidePath in slides) {
            val doc = parseXml(entries[slidePath]!!)
            var modified = false
            val texts = doc.getElementsByTagNameNS("*", "t")
            for (i in 0 until texts.length) {
                val node = texts.item(i)
                val original = node.textContent ?: continue
                if (original.contains(find)) {
                    count += original.split(find).size - 1
                    node.textContent = original.replace(find, replace)
                    modified = true
                }
            }
            if (modified) {
                entries[slidePath] = serializeXml(doc)
            }
        }
        if (count > 0) writeZipEntries(file, entries)
        return count
    }

    fun createPptxFromMarkdown(markdown: String, outFile: File) {
        val rawSlides = markdown.split(Regex("""(?m)^---\s*$"""))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty { listOf(markdown.ifBlank { "# Presentation" }) }

        val entries = LinkedHashMap<String, ByteArray>()
        val slideOverrides = StringBuilder()
        val sldIdLst = StringBuilder()
        val presRels = StringBuilder()

        rawSlides.forEachIndexed { idx, block ->
            val slideNum = idx + 1
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val title = lines.firstOrNull()?.removePrefix("#")?.removePrefix("#")?.trim() ?: "Slide $slideNum"
            val bullets = lines.drop(1).map { it.removePrefix("- ").removePrefix("* ").replace("**", "") }
            val bulletParagraphs = bullets.joinToString("") { b ->
                """<a:p><a:r><a:rPr lang="vi-VN" sz="2000"/><a:t>• ${xmlEscape(b)}</a:t></a:r></a:p>"""
            }.ifEmpty { """<a:p><a:r><a:rPr lang="vi-VN" sz="2000"/><a:t></a:t></a:r></a:p>""" }

            val slideXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sld xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
  <p:cSld><p:spTree>
    <p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>
    <p:grpSpPr/>
    <p:sp>
      <p:nvSpPr><p:cNvPr id="2" name="Title"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr>
      <p:spPr><a:xfrm><a:off x="685800" y="457200"/><a:ext cx="7772400" cy="1143000"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr>
      <p:txBody><a:bodyPr/><a:lstStyle/><a:p><a:r><a:rPr lang="vi-VN" sz="3200" b="1"/><a:t>${xmlEscape(title)}</a:t></a:r></a:p></p:txBody>
    </p:sp>
    <p:sp>
      <p:nvSpPr><p:cNvPr id="3" name="Content"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr>
      <p:spPr><a:xfrm><a:off x="685800" y="1828800"/><a:ext cx="7772400" cy="4572000"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr>
      <p:txBody><a:bodyPr/><a:lstStyle/>$bulletParagraphs</p:txBody>
    </p:sp>
  </p:spTree></p:cSld>
</p:sld>"""
            entries["ppt/slides/slide$slideNum.xml"] = slideXml.toByteArray(Charsets.UTF_8)
            slideOverrides.append("""<Override PartName="/ppt/slides/slide$slideNum.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slide+xml"/>""")
            val relId = "rId$slideNum"
            sldIdLst.append("""<p:sldId id="${255 + slideNum}" r:id="$relId"/>""")
            presRels.append("""<Relationship Id="$relId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide$slideNum.xml"/>""")
        }

        entries["[Content_Types].xml"] = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/ppt/presentation.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml"/>
  $slideOverrides
</Types>""".toByteArray(Charsets.UTF_8)

        entries["_rels/.rels"] = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="ppt/presentation.xml"/>
</Relationships>""".toByteArray(Charsets.UTF_8)

        entries["ppt/presentation.xml"] = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:presentation xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
  <p:sldIdLst>$sldIdLst</p:sldIdLst>
  <p:sldSz cx="9144000" cy="6858000" type="screen4x3"/>
  <p:notesSz cx="6858000" cy="9144000"/>
</p:presentation>""".toByteArray(Charsets.UTF_8)

        entries["ppt/_rels/presentation.xml.rels"] = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  $presRels
</Relationships>""".toByteArray(Charsets.UTF_8)

        writeZipEntries(outFile, entries)
    }
}
