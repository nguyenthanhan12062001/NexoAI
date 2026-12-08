package com.example.office

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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

data class DocxPresetConfig(
    val id: String,
    val fontName: String,
    val bodyHalfPts: Int,
    val headingColorHex: String,
    val tableHeaderFillHex: String,
    val tableHeaderTextHex: String,
    val marginsTwips: List<Int>, // top, right, bottom, left
    val defaultJustify: Boolean,
)

object DocxProEngine {

    private val PRESETS = mapOf(
        "official" to DocxPresetConfig(
            id = "official",
            fontName = "Times New Roman",
            bodyHalfPts = 26, // 13pt (Nghị định 30/2020)
            headingColorHex = "0F172A",
            tableHeaderFillHex = "E2E8F0",
            tableHeaderTextHex = "0F172A",
            marginsTwips = listOf(1134, 850, 1134, 1701), // Top 2cm, Right 1.5cm, Bottom 2cm, Left 3cm
            defaultJustify = true,
        ),
        "contract" to DocxPresetConfig(
            id = "contract",
            fontName = "Times New Roman",
            bodyHalfPts = 24, // 12pt
            headingColorHex = "111827",
            tableHeaderFillHex = "E2E8F0",
            tableHeaderTextHex = "111827",
            marginsTwips = listOf(1134, 1134, 1134, 1418), // Top/Bottom/Right 2cm, Left 2.5cm
            defaultJustify = true,
        ),
        "report" to DocxPresetConfig(
            id = "report",
            fontName = "Calibri",
            bodyHalfPts = 22, // 11pt
            headingColorHex = "1E3A8A",
            tableHeaderFillHex = "1E3A8A",
            tableHeaderTextHex = "FFFFFF",
            marginsTwips = listOf(1134, 1134, 1134, 1418),
            defaultJustify = true,
        ),
        "modern" to DocxPresetConfig(
            id = "modern",
            fontName = "Arial",
            bodyHalfPts = 22,
            headingColorHex = "0F172A",
            tableHeaderFillHex = "0F172A",
            tableHeaderTextHex = "FFFFFF",
            marginsTwips = listOf(1134, 1134, 1134, 1134),
            defaultJustify = false,
        ),
    )

    private data class PreparedDocxImage(
        val rId: String,
        val zipPath: String,
        val targetRelPath: String,
        val ext: String,
        val bytes: ByteArray,
        val docPrId: Int,
        val cxEmu: Long,
        val cyEmu: Long,
        val caption: String,
    )

    private class DocxMediaCollector(
        private val workspaceDir: File?,
        private val maxWidthEmu: Long,
    ) {
        val items = mutableListOf<PreparedDocxImage>()

        fun tryPrepare(rawPath: String, caption: String, widthCmOverride: Float? = null): PreparedDocxImage? {
            val dir = workspaceDir ?: return null
            val clean = rawPath.trim().removePrefix("./")
            val candidate = runCatching { File(dir, clean).canonicalFile }.getOrNull() ?: return null
            val base = runCatching { dir.canonicalFile }.getOrNull() ?: return null
            if (candidate != base && !candidate.path.startsWith(base.path + File.separator)) return null
            if (!candidate.exists() || !candidate.isFile) return null
            val payload = encodeImagePayload(candidate) ?: return null
            val idx = items.size + 1
            val rId = "rIdImg$idx"
            val ext = payload.ext
            val targetRelPath = "media/img_$idx.$ext"
            val zipPath = "word/$targetRelPath"
            val desiredMaxEmu = if (widthCmOverride != null) {
                (widthCmOverride.coerceIn(2f, 18f) * 360_000f).toLong()
            } else {
                maxWidthEmu
            }
            val (cx, cy) = computeFittedEmu(payload.widthPx, payload.heightPx, desiredMaxEmu, maxHeightEmu = 6_480_000L)
            val item = PreparedDocxImage(
                rId = rId,
                zipPath = zipPath,
                targetRelPath = targetRelPath,
                ext = ext,
                bytes = payload.bytes,
                docPrId = 100 + idx,
                cxEmu = cx,
                cyEmu = cy,
                caption = caption,
            )
            items.add(item)
            return item
        }
    }

    private data class ImagePayload(
        val ext: String,
        val mime: String,
        val bytes: ByteArray,
        val widthPx: Int,
        val heightPx: Int,
    )

    private fun encodeImagePayload(file: File): ImagePayload? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return null

        val rawExt = file.extension.lowercase()
        return when (rawExt) {
            "png" -> ImagePayload("png", "image/png", file.readBytes(), w, h)
            "jpg", "jpeg" -> ImagePayload("jpg", "image/jpeg", file.readBytes(), w, h)
            else -> {
                val bmp = BitmapFactory.decodeFile(file.absolutePath) ?: return null
                try {
                    val baos = ByteArrayOutputStream()
                    bmp.compress(Bitmap.CompressFormat.PNG, 95, baos)
                    ImagePayload("png", "image/png", baos.toByteArray(), bmp.width, bmp.height)
                } finally {
                    bmp.recycle()
                }
            }
        }
    }

    private fun computeFittedEmu(
        widthPx: Int,
        heightPx: Int,
        maxWidthEmu: Long,
        maxHeightEmu: Long,
    ): Pair<Long, Long> {
        val natW = (widthPx.coerceAtLeast(1) * 9525L) // 1 px ~ 9525 EMU @ 96 DPI
        val natH = (heightPx.coerceAtLeast(1) * 9525L)
        val scaleW = maxWidthEmu.toDouble() / natW.toDouble()
        val scaleH = maxHeightEmu.toDouble() / natH.toDouble()
        val scale = minOf(scaleW, scaleH, 1.35)
        val cx = (natW * scale).toLong().coerceAtLeast(360_000L)
        val cy = (natH * scale).toLong().coerceAtLeast(360_000L)
        return cx to cy
    }

    fun createProDocx(
        markdown: String,
        outFile: File,
        presetId: String = "modern",
        marginsOverride: String? = null,
        headerText: String? = null,
        footerText: String? = null,
        showPageNumbers: Boolean = true,
        workspaceDir: File? = null,
    ) {
        val preset = PRESETS[presetId.lowercase()] ?: PRESETS.getValue("modern")
        val margins = when (marginsOverride?.lowercase()) {
            "narrow" -> listOf(720, 720, 720, 720)
            "wide" -> listOf(1440, 1800, 1440, 1800)
            "official" -> listOf(1134, 850, 1134, 1701)
            "standard" -> listOf(1134, 1134, 1134, 1418)
            else -> preset.marginsTwips
        }
        val pageW = 11906
        val pageH = 16838
        val printableTwips = (pageW - margins[1] - margins[3]).coerceAtLeast(4000)
        val maxImgWidthEmu = minOf(printableTwips * 635L, 5_400_000L) // ~15cm cap
        val mediaCollector = DocxMediaCollector(workspaceDir ?: outFile.parentFile, maxImgWidthEmu)

        val bodyXml = buildBodyXml(markdown, preset, printableTwips, mediaCollector)

        val hasHeader = !headerText.isNullOrBlank()
        val hasFooter = !footerText.isNullOrBlank() || showPageNumbers

        val sectRefs = buildString {
            if (hasHeader) append("""<w:headerReference w:type="default" r:id="rIdHeader1"/>""")
            if (hasFooter) append("""<w:footerReference w:type="default" r:id="rIdFooter1"/>""")
        }

        val documentXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture">
  <w:body>
    $bodyXml
    <w:sectPr>
      $sectRefs
      <w:pgSz w:w="$pageW" w:h="$pageH"/>
      <w:pgMar w:top="${margins[0]}" w:right="${margins[1]}" w:bottom="${margins[2]}" w:left="${margins[3]}" w:header="720" w:footer="720"/>
    </w:sectPr>
  </w:body>
</w:document>"""

        val entries = LinkedHashMap<String, ByteArray>()
        entries["word/document.xml"] = documentXml.toByteArray(Charsets.UTF_8)

        val contentOverrides = StringBuilder(
            """<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>""",
        )
        val docRels = StringBuilder()

        if (hasHeader) {
            val headerXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:hdr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:p><w:pPr><w:jc w:val="right"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii="${preset.fontName}" w:hAnsi="${preset.fontName}" w:cs="${preset.fontName}"/><w:i/><w:sz w:val="18"/><w:color w:val="64748B"/></w:rPr><w:t xml:space="preserve">${xmlEscape(headerText!!)}</w:t></w:r></w:p>
</w:hdr>"""
            entries["word/header1.xml"] = headerXml.toByteArray(Charsets.UTF_8)
            contentOverrides.append("""<Override PartName="/word/header1.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.header+xml"/>""")
            docRels.append("""<Relationship Id="rIdHeader1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/header" Target="header1.xml"/>""")
        }

        if (hasFooter) {
            val leftFooter = footerText.orEmpty().trim()
            val footerInner = buildString {
                if (leftFooter.isNotEmpty()) {
                    append("""<w:r><w:rPr><w:rFonts w:ascii="${preset.fontName}" w:hAnsi="${preset.fontName}" w:cs="${preset.fontName}"/><w:sz w:val="18"/><w:color w:val="64748B"/></w:rPr><w:t xml:space="preserve">${xmlEscape(leftFooter)}    </w:t></w:r>""")
                }
                if (showPageNumbers) {
                    append("""<w:r><w:rPr><w:rFonts w:ascii="${preset.fontName}" w:hAnsi="${preset.fontName}" w:cs="${preset.fontName}"/><w:sz w:val="18"/><w:color w:val="64748B"/></w:rPr><w:t xml:space="preserve">Trang </w:t></w:r>""")
                    append("""<w:fldSimple w:instr="PAGE"><w:r><w:rPr><w:sz w:val="18"/><w:color w:val="64748B"/></w:rPr><w:t>1</w:t></w:r></w:fldSimple>""")
                    append("""<w:r><w:rPr><w:sz w:val="18"/><w:color w:val="64748B"/></w:rPr><w:t xml:space="preserve"> / </w:t></w:r>""")
                    append("""<w:fldSimple w:instr="NUMPAGES"><w:r><w:rPr><w:sz w:val="18"/><w:color w:val="64748B"/></w:rPr><w:t>1</w:t></w:r></w:fldSimple>""")
                }
            }
            val footerXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:ftr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:p><w:pPr><w:jc w:val="center"/></w:pPr>$footerInner</w:p>
</w:ftr>"""
            entries["word/footer1.xml"] = footerXml.toByteArray(Charsets.UTF_8)
            contentOverrides.append("""<Override PartName="/word/footer1.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.footer+xml"/>""")
            docRels.append("""<Relationship Id="rIdFooter1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/footer" Target="footer1.xml"/>""")
        }

        val addedExts = HashSet<String>()
        for (img in mediaCollector.items) {
            entries[img.zipPath] = img.bytes
            docRels.append("""<Relationship Id="${img.rId}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="${img.targetRelPath}"/>""")
            if (addedExts.add(img.ext)) {
                val mime = if (img.ext == "png") "image/png" else "image/jpeg"
                contentOverrides.append("""<Default Extension="${img.ext}" ContentType="$mime"/>""")
            }
        }

        if (docRels.isNotEmpty()) {
            entries["word/_rels/document.xml.rels"] = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  $docRels
</Relationships>""".toByteArray(Charsets.UTF_8)
        }

        entries["[Content_Types].xml"] = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  $contentOverrides
</Types>""".toByteArray(Charsets.UTF_8)

        entries["_rels/.rels"] = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>""".toByteArray(Charsets.UTF_8)

        writeZip(outFile, entries)
    }

    fun addImageToDocx(
        docxFile: File,
        imageFile: File,
        widthCm: Float = 13f,
        caption: String? = null,
        align: String = "center",
    ) {
        val payload = encodeImagePayload(imageFile)
            ?: throw IllegalArgumentException("Không thể đọc tệp ảnh: ${imageFile.name}")
        val entries = readZip(docxFile)
        val docBytes = entries["word/document.xml"]
            ?: throw IllegalStateException("Tệp DOCX thiếu word/document.xml")

        val relsPath = "word/_rels/document.xml.rels"
        val relsXml = entries[relsPath]?.toString(Charsets.UTF_8)
            ?: """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"></Relationships>"""

        val existingRelIds = Regex("""Id="(rId\d+)"""").findAll(relsXml).map { it.groupValues[1] }.toSet()
        var nextNum = existingRelIds.size + 10
        while ("rId$nextNum" in existingRelIds) nextNum++
        val rId = "rId$nextNum"
        val mediaName = "nexo_img_${System.currentTimeMillis()}.${payload.ext}"
        val targetRel = "media/$mediaName"
        entries["word/$targetRel"] = payload.bytes

        val newRelTag = """<Relationship Id="$rId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="$targetRel"/></Relationships>"""
        entries[relsPath] = relsXml.replace("</Relationships>", newRelTag).toByteArray(Charsets.UTF_8)

        val ctXml = entries["[Content_Types].xml"]?.toString(Charsets.UTF_8).orEmpty()
        if (ctXml.isNotBlank() && !ctXml.contains("""Extension="${payload.ext}"""", ignoreCase = true)) {
            val defaultTag = """<Default Extension="${payload.ext}" ContentType="${payload.mime}"/></Types>"""
            entries["[Content_Types].xml"] = ctXml.replace("</Types>", defaultTag).toByteArray(Charsets.UTF_8)
        }

        val maxEmu = (widthCm.coerceIn(2f, 18f) * 360_000f).toLong()
        val (cx, cy) = computeFittedEmu(payload.widthPx, payload.heightPx, maxEmu, maxHeightEmu = 6_480_000L)
        val jc = when (align.lowercase()) {
            "left" -> "left"
            "right" -> "right"
            else -> "center"
        }
        val drawingPara = drawingParagraphXml(
            rId = rId,
            docPrId = nextNum + 500,
            name = imageFile.name,
            cxEmu = cx,
            cyEmu = cy,
            align = jc,
            caption = caption,
            preset = PRESETS.getValue("modern"),
        )

        var docXml = docBytes.toString(Charsets.UTF_8)
        docXml = ensureWordDrawingNamespaces(docXml)
        docXml = when {
            docXml.contains("<w:sectPr") -> docXml.replaceFirst("<w:sectPr", "$drawingPara<w:sectPr")
            docXml.contains("</w:body>") -> docXml.replaceFirst("</w:body>", "$drawingPara</w:body>")
            else -> throw IllegalStateException("Không tìm thấy thẻ </w:body> trong document.xml")
        }
        entries["word/document.xml"] = docXml.toByteArray(Charsets.UTF_8)
        writeZip(docxFile, entries)
    }

    private fun ensureWordDrawingNamespaces(docXml: String): String {
        val openTagEnd = docXml.indexOf('>', docXml.indexOf("<w:document"))
        if (openTagEnd < 0) return docXml
        val header = docXml.substring(0, openTagEnd)
        val add = StringBuilder()
        if (!header.contains("xmlns:r=")) add.append(""" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"""")
        if (!header.contains("xmlns:wp=")) add.append(""" xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"""")
        if (!header.contains("xmlns:a=")) add.append(""" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"""")
        if (!header.contains("xmlns:pic=")) add.append(""" xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture"""")
        if (add.isEmpty()) return docXml
        return docXml.substring(0, openTagEnd) + add.toString() + docXml.substring(openTagEnd)
    }

    private fun drawingParagraphXml(
        rId: String,
        docPrId: Int,
        name: String,
        cxEmu: Long,
        cyEmu: Long,
        align: String,
        caption: String?,
        preset: DocxPresetConfig,
    ): String {
        val escapedName = xmlEscape(name)
        val imgPara = """<w:p><w:pPr><w:spacing w:before="120" w:after="${if (caption.isNullOrBlank()) 140 else 60}"/><w:jc w:val="$align"/></w:pPr><w:r><w:drawing><wp:inline distT="0" distB="0" distL="0" distR="0"><wp:extent cx="$cxEmu" cy="$cyEmu"/><wp:effectExtent l="0" t="0" r="0" b="0"/><wp:docPr id="$docPrId" name="$escapedName"/><wp:cNvGraphicFramePr><a:graphicFrameLocks xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" noChangeAspect="1"/></wp:cNvGraphicFramePr><a:graphic xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture"><pic:pic xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture"><pic:nvPicPr><pic:cNvPr id="$docPrId" name="$escapedName"/><pic:cNvPicPr/></pic:nvPicPr><pic:blipFill><a:blip r:embed="$rId"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill><pic:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="$cxEmu" cy="$cyEmu"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></pic:spPr></pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>"""
        val capPara = if (!caption.isNullOrBlank()) {
            """<w:p><w:pPr><w:spacing w:after="140"/><w:jc w:val="$align"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii="${preset.fontName}" w:hAnsi="${preset.fontName}" w:cs="${preset.fontName}"/><w:i/><w:sz w:val="20"/><w:color w:val="475569"/></w:rPr><w:t xml:space="preserve">${xmlEscape(caption)}</w:t></w:r></w:p>"""
        } else {
            ""
        }
        return imgPara + capPara
    }

    private fun buildBodyXml(
        markdown: String,
        preset: DocxPresetConfig,
        printableTwips: Int,
        mediaCollector: DocxMediaCollector,
    ): String {
        val imgRegex = Regex("""^!\[([^\]]*)\]\(([^)]+)\)$""")
        val sb = StringBuilder()
        val lines = markdown.lines()
        var i = 0
        while (i < lines.size) {
            val raw = lines[i].trimEnd()
            val trimmed = raw.trim()

            // 1. KPI strip `[[KPI: 1.2B | Doanh thu || +18% | Tăng trưởng]]` or Two-column borderless block `[[ left || right ]]`
            if (trimmed.startsWith("[[")) {
                val blockBuf = StringBuilder(trimmed.removePrefix("[["))
                while (!blockBuf.contains("]]") && i + 1 < lines.size) {
                    i++
                    blockBuf.append("\n").append(lines[i])
                }
                val inner = blockBuf.toString().substringBefore("]]").trim()
                if (inner.startsWith("KPI:", ignoreCase = true)) {
                    val cards = inner.removeRange(0, 4).split("||").mapNotNull { seg ->
                        val kv = seg.split("|", limit = 2)
                        val v = kv.getOrNull(0)?.trim().orEmpty()
                        val l = kv.getOrNull(1)?.trim().orEmpty()
                        if (v.isNotEmpty()) v to l else null
                    }
                    if (cards.isNotEmpty()) {
                        sb.append(kpiStripTableXml(cards.take(4), preset, printableTwips))
                    }
                } else {
                    val parts = inner.split("||", limit = 2)
                    val leftLines = parts.getOrElse(0) { "" }.trim().lines()
                    val rightLines = parts.getOrElse(1) { "" }.trim().lines()
                    sb.append(twoColBorderlessTableXml(leftLines, rightLines, preset, printableTwips))
                }
                i++
                continue
            }

            // 2. Markdown table `| col1 | col2 |`
            if (trimmed.startsWith("|") && trimmed.endsWith("|")) {
                val tableLines = mutableListOf<String>()
                while (i < lines.size && lines[i].trim().startsWith("|") && lines[i].trim().endsWith("|")) {
                    tableLines.add(lines[i].trim())
                    i++
                }
                val parsedRows = tableLines
                    .filterNot { it.matches(Regex("""^\|[\s\-:|]+\|$""")) }
                    .map { row -> row.trim('|').split('|').map { it.trim() } }
                if (parsedRows.isNotEmpty()) {
                    sb.append(styledTableXml(parsedRows, preset, printableTwips))
                }
                continue
            }

            // 3. Embedded image `![caption](path_in_workspace)`
            val (align, content) = extractAlignment(trimmed, defaultJustify = preset.defaultJustify)
            val imgMatch = imgRegex.find(content)
            if (imgMatch != null) {
                val caption = imgMatch.groupValues[1].trim()
                val imgPath = imgMatch.groupValues[2].trim()
                val prepared = mediaCollector.tryPrepare(imgPath, caption)
                if (prepared != null) {
                    val imgAlign = if (trimmed.startsWith("[")) align else "center"
                    sb.append(
                        drawingParagraphXml(
                            rId = prepared.rId,
                            docPrId = prepared.docPrId,
                            name = prepared.targetRelPath,
                            cxEmu = prepared.cxEmu,
                            cyEmu = prepared.cyEmu,
                            align = imgAlign,
                            caption = caption.ifBlank { null },
                            preset = preset,
                        ),
                    )
                    i++
                    continue
                }
            }

            // 4. Standard lines, callout boxes, page breaks, numbered & bulleted lists
            val numberedMatch = Regex("""^(\d+)\.\s+(.+)$""").find(content)
            when {
                content.isBlank() -> sb.append("<w:p><w:pPr><w:spacing w:after=\"80\"/></w:pPr></w:p>")
                content.equals("[pagebreak]", ignoreCase = true) -> {
                    sb.append("""<w:p><w:r><w:br w:type="page"/></w:r></w:p>""")
                }
                content.startsWith("> ") -> {
                    val quoteLines = mutableListOf(content.removePrefix("> ").trim())
                    while (i + 1 < lines.size && lines[i + 1].trim().startsWith("> ")) {
                        i++
                        quoteLines.add(lines[i].trim().removePrefix("> ").trim())
                    }
                    sb.append(calloutBoxXml(quoteLines, preset, printableTwips))
                }
                content == "---" || content == "***" -> {
                    sb.append("""<w:p><w:pPr><w:pBdr><w:bottom w:val="single" w:sz="6" w:space="4" w:color="94A3B8"/></w:pBdr><w:spacing w:before="80" w:after="120"/></w:pPr></w:p>""")
                }
                content.startsWith("# ") -> {
                    val hAlign = if (trimmed.startsWith("[")) align else if (preset.id == "official" || preset.id == "contract") "center" else "left"
                    sb.append(
                        paragraphXml(
                            content.removePrefix("# ").trim(),
                            preset,
                            sizeHalfPts = preset.bodyHalfPts + 10,
                            align = hAlign,
                            forceBold = true,
                            colorHex = preset.headingColorHex,
                            spaceBefore = 180,
                            spaceAfter = 140,
                        ),
                    )
                }
                content.startsWith("## ") -> {
                    sb.append(
                        paragraphXml(
                            content.removePrefix("## ").trim(),
                            preset,
                            sizeHalfPts = preset.bodyHalfPts + 4,
                            align = if (trimmed.startsWith("[")) align else "left",
                            forceBold = true,
                            colorHex = preset.headingColorHex,
                            spaceBefore = 160,
                            spaceAfter = 100,
                        ),
                    )
                }
                content.startsWith("### ") -> {
                    sb.append(
                        paragraphXml(
                            content.removePrefix("### ").trim(),
                            preset,
                            sizeHalfPts = preset.bodyHalfPts + 2,
                            align = if (trimmed.startsWith("[")) align else "left",
                            forceBold = true,
                            colorHex = preset.headingColorHex,
                            spaceBefore = 120,
                            spaceAfter = 80,
                        ),
                    )
                }
                numberedMatch != null -> {
                    sb.append(
                        paragraphXml(
                            "${numberedMatch.groupValues[1]}. ${numberedMatch.groupValues[2].trim()}",
                            preset,
                            sizeHalfPts = preset.bodyHalfPts,
                            align = align,
                            leftIndent = 360,
                            spaceAfter = 90,
                        ),
                    )
                }
                content.startsWith("- ") || content.startsWith("* ") -> {
                    sb.append(
                        paragraphXml(
                            "• " + content.drop(2).trim(),
                            preset,
                            sizeHalfPts = preset.bodyHalfPts,
                            align = align,
                            leftIndent = 360,
                            spaceAfter = 90,
                        ),
                    )
                }
                else -> {
                    sb.append(
                        paragraphXml(
                            content,
                            preset,
                            sizeHalfPts = preset.bodyHalfPts,
                            align = align,
                            spaceAfter = 120,
                        ),
                    )
                }
            }
            i++
        }
        return sb.toString()
    }

    private fun calloutBoxXml(
        quoteLines: List<String>,
        preset: DocxPresetConfig,
        printableTwips: Int,
    ): String {
        val innerP = quoteLines.joinToString("") { q ->
            paragraphXml(
                text = q,
                preset = preset,
                sizeHalfPts = preset.bodyHalfPts,
                align = "left",
                colorHex = "1E293B",
                spaceBefore = 20,
                spaceAfter = 40,
            )
        }
        return """<w:tbl>
  <w:tblPr>
    <w:tblW w:w="$printableTwips" w:type="dxa"/>
    <w:tblBorders>
      <w:top w:val="none"/><w:bottom w:val="none"/><w:right w:val="none"/>
      <w:left w:val="single" w:sz="24" w:space="0" w:color="${preset.headingColorHex}"/>
    </w:tblBorders>
    <w:tblCellMar><w:top w:w="100" w:type="dxa"/><w:left w:w="180" w:type="dxa"/><w:bottom w:w="100" w:type="dxa"/><w:right w:w="140" w:type="dxa"/></w:tblCellMar>
  </w:tblPr>
  <w:tblGrid><w:gridCol w:w="$printableTwips"/></w:tblGrid>
  <w:tr><w:tc><w:tcPr><w:tcW w:w="$printableTwips" w:type="dxa"/><w:shd w:val="clear" w:color="auto" w:fill="EFF6FF"/></w:tcPr>$innerP</w:tc></w:tr>
</w:tbl>
<w:p><w:pPr><w:spacing w:after="100"/></w:pPr></w:p>"""
    }

    private fun kpiStripTableXml(
        cards: List<Pair<String, String>>,
        preset: DocxPresetConfig,
        printableTwips: Int,
    ): String {
        val colW = printableTwips / cards.size.coerceAtLeast(1)
        val grid = cards.joinToString("") { """<w:gridCol w:w="$colW"/>""" }
        val cells = cards.joinToString("") { (value, label) ->
            val valP = paragraphXml(value, preset, preset.bodyHalfPts + 6, align = "center", forceBold = true, colorHex = preset.headingColorHex, spaceAfter = 20)
            val lblP = paragraphXml(label, preset, (preset.bodyHalfPts - 4).coerceAtLeast(16), align = "center", colorHex = "475569", spaceAfter = 20)
            """<w:tc><w:tcPr><w:tcW w:w="$colW" w:type="dxa"/><w:shd w:val="clear" w:color="auto" w:fill="F1F5F9"/></w:tcPr>$valP$lblP</w:tc>"""
        }
        return """<w:tbl>
  <w:tblPr>
    <w:tblW w:w="$printableTwips" w:type="dxa"/>
    <w:tblBorders>
      <w:top w:val="single" w:sz="6" w:space="0" w:color="CBD5E1"/>
      <w:bottom w:val="single" w:sz="6" w:space="0" w:color="CBD5E1"/>
      <w:left w:val="single" w:sz="6" w:space="0" w:color="CBD5E1"/>
      <w:right w:val="single" w:sz="6" w:space="0" w:color="CBD5E1"/>
      <w:insideV w:val="single" w:sz="8" w:space="0" w:color="FFFFFF"/>
    </w:tblBorders>
    <w:tblCellMar><w:top w:w="100" w:type="dxa"/><w:left w:w="100" w:type="dxa"/><w:bottom w:w="100" w:type="dxa"/><w:right w:w="100" w:type="dxa"/></w:tblCellMar>
  </w:tblPr>
  <w:tblGrid>$grid</w:tblGrid>
  <w:tr>$cells</w:tr>
</w:tbl>
<w:p><w:pPr><w:spacing w:after="120"/></w:pPr></w:p>"""
    }

    private fun extractAlignment(line: String, defaultJustify: Boolean): Pair<String, String> {
        val prefixes = listOf(
            "[center]" to "center",
            "[right]" to "right",
            "[left]" to "left",
            "[justify]" to "both",
        )
        for ((tag, jc) in prefixes) {
            if (line.startsWith(tag, ignoreCase = true)) {
                return jc to line.substring(tag.length).trim()
            }
        }
        return (if (defaultJustify) "both" else "left") to line
    }

    private fun twoColBorderlessTableXml(
        leftLines: List<String>,
        rightLines: List<String>,
        preset: DocxPresetConfig,
        printableTwips: Int,
    ): String {
        val colW = printableTwips / 2
        fun cellParagraphs(cellLines: List<String>): String = cellLines.joinToString("") { raw ->
            val clean = raw.trim()
            if (clean == "---") {
                """<w:p><w:pPr><w:jc w:val="center"/><w:spacing w:after="60"/></w:pPr><w:r><w:rPr><w:rFonts w:ascii="${preset.fontName}" w:hAnsi="${preset.fontName}" w:cs="${preset.fontName}"/><w:sz w:val="${preset.bodyHalfPts}"/></w:rPr><w:t>────────────</w:t></w:r></w:p>"""
            } else {
                paragraphXml(
                    text = clean.ifBlank { " " },
                    preset = preset,
                    sizeHalfPts = preset.bodyHalfPts,
                    align = "center",
                    spaceAfter = 60,
                )
            }
        }.ifBlank { "<w:p/>" }

        return """<w:tbl>
  <w:tblPr>
    <w:tblW w:w="$printableTwips" w:type="dxa"/>
    <w:tblBorders>
      <w:top w:val="none"/><w:left w:val="none"/><w:bottom w:val="none"/><w:right w:val="none"/>
      <w:insideH w:val="none"/><w:insideV w:val="none"/>
    </w:tblBorders>
  </w:tblPr>
  <w:tblGrid><w:gridCol w:w="$colW"/><w:gridCol w:w="$colW"/></w:tblGrid>
  <w:tr>
    <w:tc><w:tcPr><w:tcW w:w="$colW" w:type="dxa"/></w:tcPr>${cellParagraphs(leftLines)}</w:tc>
    <w:tc><w:tcPr><w:tcW w:w="$colW" w:type="dxa"/></w:tcPr>${cellParagraphs(rightLines)}</w:tc>
  </w:tr>
</w:tbl>
<w:p><w:pPr><w:spacing w:after="100"/></w:pPr></w:p>"""
    }

    private fun styledTableXml(
        rows: List<List<String>>,
        preset: DocxPresetConfig,
        printableTwips: Int,
    ): String {
        val cols = rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
        val colW = printableTwips / cols
        val grid = (0 until cols).joinToString("") { """<w:gridCol w:w="$colW"/>""" }
        val trs = rows.mapIndexed { rIdx, row ->
            val isHeader = rIdx == 0
            val fill = if (isHeader) preset.tableHeaderFillHex else if (rIdx % 2 == 0) "F8FAFC" else "FFFFFF"
            val textColor = if (isHeader) preset.tableHeaderTextHex else null
            val cells = (0 until cols).joinToString("") { cIdx ->
                val raw = row.getOrElse(cIdx) { "" }
                val cleanNum = raw.replace(",", "").replace(".", "").trim()
                val isNumCell = !isHeader && raw.isNotBlank() && cleanNum.all { it.isDigit() || it == '-' || it == '%' }
                val cellAlign = if (isHeader) "center" else if (isNumCell) "right" else "left"
                val pXml = paragraphXml(
                    text = raw,
                    preset = preset,
                    sizeHalfPts = (preset.bodyHalfPts - 2).coerceAtLeast(18),
                    align = cellAlign,
                    forceBold = isHeader,
                    colorHex = textColor,
                    spaceAfter = 40,
                )
                """<w:tc><w:tcPr><w:tcW w:w="$colW" w:type="dxa"/><w:shd w:val="clear" w:color="auto" w:fill="$fill"/></w:tcPr>$pXml</w:tc>"""
            }
            """<w:tr>$cells</w:tr>"""
        }.joinToString("")

        return """<w:tbl>
  <w:tblPr>
    <w:tblW w:w="$printableTwips" w:type="dxa"/>
    <w:tblBorders>
      <w:top w:val="single" w:sz="4" w:space="0" w:color="94A3B8"/>
      <w:left w:val="single" w:sz="4" w:space="0" w:color="94A3B8"/>
      <w:bottom w:val="single" w:sz="4" w:space="0" w:color="94A3B8"/>
      <w:right w:val="single" w:sz="4" w:space="0" w:color="94A3B8"/>
      <w:insideH w:val="single" w:sz="4" w:space="0" w:color="CBD5E1"/>
      <w:insideV w:val="single" w:sz="4" w:space="0" w:color="CBD5E1"/>
    </w:tblBorders>
    <w:tblCellMar>
      <w:top w:w="80" w:type="dxa"/><w:left w:w="120" w:type="dxa"/>
      <w:bottom w:w="80" w:type="dxa"/><w:right w:w="120" w:type="dxa"/>
    </w:tblCellMar>
  </w:tblPr>
  <w:tblGrid>$grid</w:tblGrid>
  $trs
</w:tbl>
<w:p><w:pPr><w:spacing w:after="100"/></w:pPr></w:p>"""
    }

    private fun paragraphXml(
        text: String,
        preset: DocxPresetConfig,
        sizeHalfPts: Int,
        align: String = "left",
        forceBold: Boolean = false,
        colorHex: String? = null,
        leftIndent: Int = 0,
        spaceBefore: Int = 0,
        spaceAfter: Int = 100,
    ): String {
        val indAttr = if (leftIndent > 0) """<w:ind w:left="$leftIndent"/>""" else ""
        val pPr = """<w:pPr><w:spacing w:before="$spaceBefore" w:after="$spaceAfter" w:line="288" w:lineRule="auto"/>$indAttr<w:jc w:val="$align"/></w:pPr>"""
        val runs = parseInlineRuns(text, forceBold).joinToString("") { seg ->
            val rPr = buildString {
                append("""<w:rFonts w:ascii="${preset.fontName}" w:hAnsi="${preset.fontName}" w:cs="${preset.fontName}"/>""")
                if (seg.bold) append("<w:b/>")
                if (seg.italic) append("<w:i/>")
                if (seg.underline) append("<w:u w:val=\"single\"/>")
                append("""<w:sz w:val="$sizeHalfPts"/><w:szCs w:val="$sizeHalfPts"/>""")
                if (!colorHex.isNullOrBlank()) append("""<w:color w:val="$colorHex"/>""")
            }
            """<w:r><w:rPr>$rPr</w:rPr><w:t xml:space="preserve">${xmlEscape(seg.text)}</w:t></w:r>"""
        }
        return "<w:p>$pPr$runs</w:p>"
    }

    private data class InlineRun(
        val text: String,
        val bold: Boolean = false,
        val italic: Boolean = false,
        val underline: Boolean = false,
    )

    private fun parseInlineRuns(input: String, forceBold: Boolean): List<InlineRun> {
        val tokenRegex = Regex("""(\*\*[^*]+\*\*|__[^_]+__|\*[^*]+\*)""")
        val out = mutableListOf<InlineRun>()
        var idx = 0
        for (m in tokenRegex.findAll(input)) {
            if (m.range.first > idx) {
                out.add(InlineRun(input.substring(idx, m.range.first), bold = forceBold))
            }
            val raw = m.value
            when {
                raw.startsWith("**") && raw.endsWith("**") ->
                    out.add(InlineRun(raw.removeSurrounding("**"), bold = true))
                raw.startsWith("__") && raw.endsWith("__") ->
                    out.add(InlineRun(raw.removeSurrounding("__"), bold = forceBold, underline = true))
                raw.startsWith("*") && raw.endsWith("*") ->
                    out.add(InlineRun(raw.removeSurrounding("*"), bold = forceBold, italic = true))
            }
            idx = m.range.last + 1
        }
        if (idx < input.length) {
            out.add(InlineRun(input.substring(idx), bold = forceBold))
        }
        return if (out.isEmpty()) listOf(InlineRun(input, bold = forceBold)) else out
    }

    /**
     * Mail Merge: reads rows from an Excel spreadsheet (row 1 = placeholder keys),
     * replaces {{Key}}, {Key}, or [Key] cleanly across document.xml, headers, and footers
     * even when Word splits placeholder tokens across multiple XML runs.
     */
    fun mailMerge(
        templateDocx: File,
        dataXlsx: File,
        workspaceDir: File,
        sheetSelector: String? = null,
        outPrefix: String = "merged",
        maxRows: Int = 50,
    ): List<File> {
        val grid = XlsxProEngine.readSheetAsGrid(dataXlsx, sheetSelector)
        if (grid.size < 2) {
            throw IllegalArgumentException("Spreadsheet must contain header row + at least 1 data row.")
        }
        val headers = grid.first().map { it.trim() }
        val dataRows = grid.drop(1).filter { row -> row.any { it.isNotBlank() } }.take(maxRows)
        if (dataRows.isEmpty()) {
            throw IllegalArgumentException("No non-empty data rows found in spreadsheet.")
        }

        val baseEntries = readZip(templateDocx)
        val xmlTargets = baseEntries.keys.filter {
            it == "word/document.xml" || it.matches(Regex("""word/(header|footer)\d+\.xml"""))
        }

        val generated = mutableListOf<File>()
        dataRows.forEachIndexed { idx, row ->
            val replacements = LinkedHashMap<String, String>()
            headers.forEachIndexed { cIdx, key ->
                if (key.isNotBlank()) {
                    val value = row.getOrElse(cIdx) { "" }
                    replacements["{{$key}}"] = value
                    replacements["{$key}"] = value
                    replacements["[$key]"] = value
                }
            }
            val suffixRaw = row.firstOrNull { it.isNotBlank() }.orEmpty()
                .replace(Regex("""[^\p{L}\p{N}_-]+"""), "_")
                .trim('_')
                .take(24)
            val numStr = String.format("%02d", idx + 1)
            val fileName = if (suffixRaw.isNotEmpty()) "${outPrefix}_${numStr}_${suffixRaw}.docx" else "${outPrefix}_${numStr}.docx"
            val outFile = File(workspaceDir, fileName)

            val cloned = LinkedHashMap<String, ByteArray>(baseEntries.size)
            for ((k, v) in baseEntries) {
                cloned[k] = if (k in xmlTargets) {
                    replacePlaceholdersInWordXml(v, replacements)
                } else {
                    v
                }
            }
            writeZip(outFile, cloned)
            generated.add(outFile)
        }
        return generated
    }

    private fun replacePlaceholdersInWordXml(xmlBytes: ByteArray, replacements: Map<String, String>): ByteArray {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val doc: Document = factory.newDocumentBuilder().parse(ByteArrayInputStream(xmlBytes))
        val paragraphs = doc.getElementsByTagNameNS("*", "p")
        for (i in 0 until paragraphs.length) {
            val p = paragraphs.item(i) as? Element ?: continue
            val tNodes = (0 until p.getElementsByTagNameNS("*", "t").length).mapNotNull {
                p.getElementsByTagNameNS("*", "t").item(it) as? Element
            }
            if (tNodes.isEmpty()) continue
            val combined = tNodes.joinToString("") { it.textContent.orEmpty() }
            if (replacements.keys.none { combined.contains(it, ignoreCase = false) }) continue

            // First try per-run replacement; if placeholder spanned multiple runs, consolidate cleanly
            var perRunHit = false
            for (t in tNodes) {
                var text = t.textContent ?: continue
                var changed = false
                for ((k, v) in replacements) {
                    if (text.contains(k)) {
                        text = text.replace(k, v)
                        changed = true
                    }
                }
                if (changed) {
                    t.textContent = text
                    perRunHit = true
                }
            }
            if (!perRunHit) {
                var replaced = combined
                for ((k, v) in replacements) {
                    replaced = replaced.replace(k, v)
                }
                tNodes.first().textContent = replaced
                tNodes.drop(1).forEach { it.textContent = "" }
            }
        }
        val transformer = TransformerFactory.newInstance().newTransformer().apply {
            setOutputProperty(OutputKeys.ENCODING, "UTF-8")
            setOutputProperty(OutputKeys.STANDALONE, "yes")
        }
        val out = ByteArrayOutputStream()
        transformer.transform(DOMSource(doc), StreamResult(out))
        return out.toByteArray()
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

    private fun xmlEscape(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
