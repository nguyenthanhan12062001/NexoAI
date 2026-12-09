package com.example.office

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.media.ExifInterface
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.example.R
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.multipdf.LayerUtility
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import com.tom_roush.pdfbox.util.Matrix
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

data class PdfTextBlock(
    val id: String,
    val page: Int,
    val x: Float,
    val topY: Float,
    val width: Float,
    val height: Float,
    val fontSize: Float,
    val isBold: Boolean,
    val lineCount: Int,
    val text: String,
)

enum class ScanFilterMode {
    ORIGINAL,
    DOCUMENT_ENHANCE,
    BW_SCAN,
}

object PdfEngine {
    private val initialized = AtomicBoolean(false)

    fun ensureInitialized(context: Context) {
        if (initialized.compareAndSet(false, true)) {
            PDFBoxResourceLoader.init(context.applicationContext)
        }
    }

    private fun loadUnicodeFonts(context: Context, doc: PDDocument): Pair<PDType0Font, PDType0Font> {
        val regular = runCatching {
            context.assets.open("fonts/DejaVuSans.ttf").use { PDType0Font.load(doc, it) }
        }.getOrElse {
            context.resources.openRawResource(R.font.be_vietnam_pro).use { PDType0Font.load(doc, it) }
        }
        val bold = runCatching {
            context.assets.open("fonts/DejaVuSans-Bold.ttf").use { PDType0Font.load(doc, it) }
        }.getOrElse { regular }
        return regular to bold
    }

    private fun normalizePdfString(raw: String): String {
        return raw
            .replace("\r", "")
            .replace('\u00A0', ' ')
            .replace('\u202F', ' ')
            .replace("\u200B", "")
            .replace("\uFEFF", "")
            .replace("\t", "    ")
    }

    private fun buildEncodableSanitizer(font: PDType0Font): (String) -> String {
        val cache = HashMap<Char, Boolean>()
        return { input ->
            val normalized = normalizePdfString(input)
            val sb = StringBuilder(normalized.length)
            for (ch in normalized) {
                if (ch.code < 32 && ch != '\n') continue
                val ok = cache.getOrPut(ch) {
                    runCatching {
                        font.encode(ch.toString())
                        true
                    }.getOrDefault(false)
                }
                if (ok) {
                    sb.append(ch)
                } else {
                    when (ch) {
                        '“', '”', '„' -> sb.append('"')
                        '‘', '’' -> sb.append('\'')
                        '–', '—', '−' -> sb.append('-')
                        '…' -> sb.append("...")
                        '•', '◦', '▪', '●' -> sb.append('-')
                        else -> if (!ch.isSurrogate()) sb.append(' ')
                    }
                }
            }
            sb.toString()
        }
    }

    private fun measureTextWidth(font: PDType0Font, sanitize: (String) -> String, text: String, fontSize: Float): Float {
        val clean = sanitize(text)
        if (clean.isEmpty()) return 0f
        return runCatching { font.getStringWidth(clean) / 1000f * fontSize }
            .getOrElse { clean.length * fontSize * 0.52f }
    }

    private fun wrapTextToWidth(
        font: PDType0Font,
        sanitize: (String) -> String,
        text: String,
        fontSize: Float,
        maxW: Float,
    ): List<String> {
        val cleanParagraphs = normalizePdfString(text).split('\n')
        val out = mutableListOf<String>()
        for (para in cleanParagraphs) {
            if (para.isBlank()) {
                out.add("")
                continue
            }
            val words = para.split(Regex("""\s+""")).filter { it.isNotEmpty() }
            var current = StringBuilder()
            for (word in words) {
                val candidate = if (current.isEmpty()) word else "$current $word"
                val w = measureTextWidth(font, sanitize, candidate, fontSize)
                if (w <= maxW || current.isEmpty()) {
                    if (w > maxW && current.isEmpty()) {
                        // Break oversized single token safely so it never overflows the box
                        var chunk = StringBuilder()
                        for (c in word) {
                            val next = chunk.toString() + c
                            if (measureTextWidth(font, sanitize, next, fontSize) > maxW && chunk.isNotEmpty()) {
                                out.add(chunk.toString())
                                chunk = StringBuilder(c.toString())
                            } else {
                                chunk.append(c)
                            }
                        }
                        current = chunk
                    } else {
                        current = StringBuilder(candidate)
                    }
                } else {
                    out.add(current.toString())
                    current = StringBuilder(word)
                }
            }
            if (current.isNotEmpty()) out.add(current.toString())
        }
        return out.ifEmpty { listOf("") }
    }

    private fun showTextSafe(
        cs: PDPageContentStream,
        font: PDType0Font,
        sanitize: (String) -> String,
        text: String,
        x: Float,
        y: Float,
        fontSize: Float,
    ) {
        val clean = sanitize(text)
        if (clean.isEmpty()) return
        cs.beginText()
        cs.setFont(font, fontSize)
        cs.newLineAtOffset(x, y)
        try {
            cs.showText(clean)
        } catch (_: Throwable) {
            // Per-character rescue so one bad glyph never destroys Vietnamese diacritics on the line
            val perChar = clean.map { ch ->
                if (runCatching { font.encode(ch.toString()) }.isSuccess) ch else ' '
            }.joinToString("")
            runCatching { cs.showText(perChar) }
        }
        cs.endText()
    }

    fun getInfo(context: Context, file: File): String {
        ensureInitialized(context)
        PDDocument.load(file).use { doc ->
            val info = doc.documentInformation
            return buildString {
                appendLine("File: ${file.name}")
                appendLine("Format: PDF")
                appendLine("Pages: ${doc.numberOfPages}")
                if (!info.title.isNullOrBlank()) appendLine("Title: ${info.title}")
                if (!info.author.isNullOrBlank()) appendLine("Author: ${info.author}")
                if (!info.subject.isNullOrBlank()) appendLine("Subject: ${info.subject}")
                appendLine("Encrypted: ${doc.isEncrypted}")
            }.trim()
        }
    }

    fun getPageCount(file: File): Int {
        val renderedCount = runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { it.pageCount }
            }
        }.getOrDefault(0)
        if (renderedCount > 0) return renderedCount
        return runCatching {
            PDDocument.load(file).use { it.numberOfPages }
        }.getOrDefault(0)
    }

    fun readPages(
        context: Context?,
        file: File,
        startPage: Int = 1,
        endPage: Int? = null,
        enableOcrFallback: Boolean = true,
    ): String {
        if (context != null) ensureInitialized(context)
        val rawByPage = LinkedHashMap<Int, String>()
        var total = 0
        PDDocument.load(file).use { doc ->
            total = doc.numberOfPages
            if (total == 0) return "(PDF has 0 pages)"
            val from = startPage.coerceIn(1, total)
            val to = (endPage ?: total).coerceIn(from, total)
            val stripper = PDFTextStripper()
            for (page in from..to) {
                stripper.startPage = page
                stripper.endPage = page
                rawByPage[page] = stripper.getText(doc).trim()
            }
        }

        val blankPages = rawByPage.filterValues { it.isBlank() }.keys.sorted()
        val ocrResults = if (enableOcrFallback && blankPages.isNotEmpty()) {
            // Cap automatic OCR fallback to 12 blank pages per read call for fast responsiveness
            val targetPages = blankPages.take(12)
            val collected = LinkedHashMap<Int, String>()
            val chunkFirst = targetPages.first()
            val chunkLast = targetPages.last()
            val rawOcr = MlKitOcrEngine.ocrPdfPages(file, chunkFirst, chunkLast)
            for (p in targetPages) {
                rawOcr[p]?.takeIf { it.isNotBlank() }?.let { collected[p] = it }
            }
            collected
        } else {
            emptyMap()
        }

        val sb = StringBuilder()
        for ((page, pageText) in rawByPage) {
            sb.appendLine("=== Page $page / $total ===")
            when {
                pageText.isNotBlank() -> sb.appendLine(pageText)
                !ocrResults[page].isNullOrBlank() -> {
                    sb.appendLine("[OCR trên thiết bị]")
                    sb.appendLine(ocrResults.getValue(page))
                }
                else -> sb.appendLine("(Trang trống hoặc dạng ảnh scan)")
            }
            sb.appendLine()
        }
        return sb.toString().trim()
    }

    fun ocrPages(
        file: File,
        startPage: Int = 1,
        endPage: Int? = null,
    ): String {
        val total = getPageCount(file)
        if (total == 0) return "(PDF has 0 pages or cannot render pages)"
        val from = startPage.coerceIn(1, total)
        val to = (endPage ?: minOf(from + 11, total)).coerceIn(from, total)
        val ocrMap = MlKitOcrEngine.ocrPdfPages(file, from, to)
        val sb = StringBuilder()
        for (page in from..to) {
            val txt = ocrMap[page].orEmpty().trim()
            sb.appendLine("=== Page $page / $total (OCR) ===")
            sb.appendLine(if (txt.isBlank()) "(Không nhận diện được chữ trên trang này)" else txt)
            sb.appendLine()
        }
        return sb.toString().trim()
    }

    fun search(context: Context, file: File, query: String): String {
        ensureInitialized(context)
        if (query.isBlank()) return "Query cannot be empty."
        val matches = mutableListOf<String>()
        val blankPages = mutableListOf<Int>()
        PDDocument.load(file).use { doc ->
            val total = doc.numberOfPages
            val stripper = PDFTextStripper()
            for (page in 1..total) {
                stripper.startPage = page
                stripper.endPage = page
                val raw = stripper.getText(doc)
                if (raw.isBlank()) {
                    blankPages.add(page)
                } else {
                    raw.lines().forEachIndexed { idx, line ->
                        if (line.contains(query, ignoreCase = true)) {
                            matches.add("Page $page (line ${idx + 1}): ${line.trim()}")
                        }
                    }
                }
            }
        }
        if (blankPages.isNotEmpty()) {
            val ocrTargets = blankPages.take(12)
            val ocrMap = MlKitOcrEngine.ocrPdfPages(file, ocrTargets.first(), ocrTargets.last())
            for (p in ocrTargets) {
                val ocrText = ocrMap[p].orEmpty()
                if (ocrText.isNotBlank()) {
                    ocrText.lines().forEachIndexed { idx, line ->
                        if (line.contains(query, ignoreCase = true)) {
                            matches.add("Page $p [OCR] (line ${idx + 1}): ${line.trim()}")
                        }
                    }
                }
            }
        }
        return if (matches.isEmpty()) {
            "No matches for '$query' in ${file.name}."
        } else {
            "Found ${matches.size} match(es) in ${file.name}:\n" + matches.take(80).joinToString("\n")
        }
    }

    private data class RawLineSpan(
        val page: Int,
        val text: String,
        val leftX: Float,
        val rightX: Float,
        val baselineTopY: Float,
        val fontSize: Float,
        val isBold: Boolean,
    )

    fun extractTextBlocks(
        context: Context,
        file: File,
        startPage: Int = 1,
        endPage: Int? = null,
    ): List<PdfTextBlock> {
        ensureInitialized(context)
        PDDocument.load(file).use { doc ->
            val total = doc.numberOfPages
            if (total == 0) return emptyList()
            val from = startPage.coerceIn(1, total)
            val to = (endPage ?: total).coerceIn(from, total)
            val blocks = mutableListOf<PdfTextBlock>()

            for (pageNum in from..to) {
                val spans = mutableListOf<RawLineSpan>()
                val stripper = object : PDFTextStripper() {
                    init {
                        sortByPosition = true
                        this.startPage = pageNum
                        this.endPage = pageNum
                    }

                    override fun writeString(text: String, textPositions: List<TextPosition>) {
                        if (text.isBlank() || textPositions.isEmpty()) return
                        val left = textPositions.minOf { it.xDirAdj }
                        val right = textPositions.maxOf { it.xDirAdj + it.widthDirAdj }
                        val baseY = textPositions.map { it.yDirAdj }.average().toFloat()
                        val fontSize = textPositions
                            .map { maxOf(it.fontSizeInPt, it.heightDir) }
                            .filter { it > 0.5f }
                            .average()
                            .let { if (it.isNaN()) 11.0 else it }
                            .toFloat()
                            .coerceIn(6f, 48f)
                        val bold = textPositions.any {
                            val name = it.font?.name.orEmpty()
                            name.contains("Bold", ignoreCase = true) || name.contains("Black", ignoreCase = true)
                        }
                        spans.add(
                            RawLineSpan(
                                page = pageNum,
                                text = text.trim(),
                                leftX = left,
                                rightX = right,
                                baselineTopY = baseY,
                                fontSize = fontSize,
                                isBold = bold,
                            ),
                        )
                    }
                }
                stripper.getText(doc)
                if (spans.isEmpty()) continue

                // Sort top-to-bottom, left-to-right, and cluster into paragraphs / table cells
                val sorted = spans.sortedWith(compareBy<RawLineSpan> { it.baselineTopY }.thenBy { it.leftX })
                val grouped = mutableListOf<MutableList<RawLineSpan>>()

                for (span in sorted) {
                    val lastGroup = grouped.lastOrNull()
                    if (lastGroup == null) {
                        grouped.add(mutableListOf(span))
                        continue
                    }
                    val prev = lastGroup.last()
                    val avgSize = (prev.fontSize + span.fontSize) / 2f
                    val sameLine = abs(span.baselineTopY - prev.baselineTopY) <= avgSize * 0.45f
                    val vertGap = span.baselineTopY - prev.baselineTopY

                    val shouldMergeSameLine = sameLine &&
                        (span.leftX - prev.rightX) <= avgSize * 2.0f &&
                        (span.leftX >= prev.leftX - avgSize)

                    val groupMinX = lastGroup.minOf { it.leftX }
                    val groupMaxX = lastGroup.maxOf { it.rightX }
                    val similarFontSize = abs(span.fontSize - prev.fontSize) <= maxOf(2.5f, avgSize * 0.25f)
                    val horizOverlap = minOf(groupMaxX, span.rightX) - maxOf(groupMinX, span.leftX)
                    val alignedParagraph = !sameLine &&
                        vertGap in 0f..(avgSize * 1.85f) &&
                        similarFontSize &&
                        (abs(span.leftX - groupMinX) <= 38f || horizOverlap > 18f)

                    if (shouldMergeSameLine || alignedParagraph) {
                        lastGroup.add(span)
                    } else {
                        grouped.add(mutableListOf(span))
                    }
                }

                grouped.forEachIndexed { idx, list ->
                    // Join spans cleanly respecting line breaks vs same-line fragments
                    val linesOrdered = list.sortedWith(compareBy<RawLineSpan> { it.baselineTopY }.thenBy { it.leftX })
                    val textSb = StringBuilder()
                    var prevLineY = Float.NaN
                    var lineCount = 0
                    for (s in linesOrdered) {
                        if (prevLineY.isNaN()) {
                            textSb.append(s.text)
                            prevLineY = s.baselineTopY
                            lineCount = 1
                        } else if (abs(s.baselineTopY - prevLineY) <= s.fontSize * 0.45f) {
                            textSb.append(' ').append(s.text)
                        } else {
                            textSb.append(' ').append(s.text)
                            prevLineY = s.baselineTopY
                            lineCount++
                        }
                    }
                    val joined = textSb.toString().replace(Regex("""\s+"""), " ").trim()
                    if (joined.isNotBlank()) {
                        val minX = linesOrdered.minOf { it.leftX }
                        val maxX = linesOrdered.maxOf { it.rightX }
                        val avgFontSize = linesOrdered.map { it.fontSize }.average().toFloat()
                        val firstBaseline = linesOrdered.minOf { it.baselineTopY }
                        val lastBaseline = linesOrdered.maxOf { it.baselineTopY }
                        val topY = (firstBaseline - avgFontSize * 0.9f).coerceAtLeast(0f)
                        val bottomY = lastBaseline + avgFontSize * 0.35f
                        blocks.add(
                            PdfTextBlock(
                                id = "p${pageNum}_b${idx + 1}",
                                page = pageNum,
                                x = minX,
                                topY = topY,
                                width = (maxX - minX).coerceAtLeast(24f),
                                height = (bottomY - topY).coerceAtLeast(avgFontSize * 1.3f),
                                fontSize = avgFontSize,
                                isBold = linesOrdered.count { it.isBold } >= (linesOrdered.size + 1) / 2,
                                lineCount = lineCount,
                                text = joined,
                            ),
                        )
                    }
                }
            }
            return blocks
        }
    }

    /**
     * Translates/edits text IN-PLACE on top of the original PDF pages while keeping covers,
     * illustrations, photos, circular avatars, logos, headers, and vector borders completely intact.
     */
    fun applyOverlayTranslations(
        context: Context,
        sourceFile: File,
        outFile: File,
        translations: Map<String, String>,
    ): Int {
        ensureInitialized(context)
        if (translations.isEmpty()) {
            sourceFile.copyTo(outFile, overwrite = true)
            return 0
        }

        val allBlocks = extractTextBlocks(context, sourceFile)
        val matchedBlocks = allBlocks.filter { translations.containsKey(it.id) }
        if (matchedBlocks.isEmpty()) {
            throw IllegalArgumentException("No matching block IDs found. Call 'office pdf extract-blocks' first to inspect valid IDs like p2_b1.")
        }

        outFile.parentFile?.mkdirs()
        val temp = File(outFile.parentFile, ".tmp_overlay_${System.currentTimeMillis()}_${outFile.name}")
        var updatedCount = 0

        PDDocument.load(sourceFile).use { doc ->
            val (regularFont, boldFont) = loadUnicodeFonts(context, doc)
            val sanitizeRegular = buildEncodableSanitizer(regularFont)
            val sanitizeBold = buildEncodableSanitizer(boldFont)

            val byPage = matchedBlocks.groupBy { it.page }
            for ((pageNum, pageBlocks) in byPage) {
                val page = doc.getPage(pageNum - 1)
                val cropBox = page.cropBox ?: page.mediaBox ?: PDRectangle.A4
                val rotation = ((page.rotation % 360) + 360) % 360
                val pageW = if (rotation == 90 || rotation == 270) cropBox.height else cropBox.width
                val pageH = if (rotation == 90 || rotation == 270) cropBox.width else cropBox.height

                PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                    cs.saveGraphicsState()
                    // Map unrotated visual space (origin bottom-left of rendered rotated page)
                    when (rotation) {
                        90 -> {
                            cs.transform(Matrix(0f, 1f, -1f, 0f, cropBox.lowerLeftX + cropBox.width, cropBox.lowerLeftY))
                        }
                        180 -> {
                            cs.transform(Matrix(-1f, 0f, 0f, -1f, cropBox.lowerLeftX + cropBox.width, cropBox.lowerLeftY + cropBox.height))
                        }
                        270 -> {
                            cs.transform(Matrix(0f, -1f, 1f, 0f, cropBox.lowerLeftX, cropBox.lowerLeftY + cropBox.height))
                        }
                        else -> {
                            if (cropBox.lowerLeftX != 0f || cropBox.lowerLeftY != 0f) {
                                cs.transform(Matrix.getTranslateInstance(cropBox.lowerLeftX, cropBox.lowerLeftY))
                            }
                        }
                    }

                    for (blk in pageBlocks) {
                        val translatedRaw = translations[blk.id]?.trim() ?: continue
                        val font = if (blk.isBold) boldFont else regularFont
                        val sanitize = if (blk.isBold) sanitizeBold else sanitizeRegular

                        val drawX = blk.x.coerceIn(6f, (pageW - 40f).coerceAtLeast(6f))
                        val boxWidth = blk.width.coerceIn(32f, (pageW - drawX - 12f).coerceAtLeast(32f))

                        // Auto-fit font size so translated text fits cleanly inside original bounding height
                        var fitFont = blk.fontSize.coerceIn(6.5f, 38f)
                        val minFitFont = maxOf(6f, fitFont * 0.60f)
                        var wrappedLines = wrapTextToWidth(font, sanitize, translatedRaw, fitFont, boxWidth)
                        val allowedHeight = blk.height + blk.fontSize * 0.65f

                        while (wrappedLines.size * (fitFont * 1.24f) > allowedHeight && fitFont > minFitFont) {
                            fitFont = (fitFont - 0.5f).coerceAtLeast(minFitFont)
                            wrappedLines = wrapTextToWidth(font, sanitize, translatedRaw, fitFont, boxWidth)
                        }

                        val leading = fitFont * 1.24f
                        val renderedHeight = maxOf(blk.height, wrappedLines.size * leading)
                        val padX = 2.5f
                        val padTop = 2f
                        val padBottom = 3f

                        val pdfTopY = pageH - blk.topY
                        val wipeBottomY = (pdfTopY - renderedHeight - padBottom).coerceAtLeast(4f)
                        val wipeHeight = (renderedHeight + padTop + padBottom).coerceAtMost(pageH - wipeBottomY)

                        // White-out original text bbox cleanly without touching surrounding illustrations
                        cs.setNonStrokingColor(1f, 1f, 1f)
                        cs.addRect(
                            (drawX - padX).coerceAtLeast(0f),
                            wipeBottomY,
                            (boxWidth + padX * 2f).coerceAtMost(pageW),
                            wipeHeight,
                        )
                        cs.fill()

                        // Draw translated text using full-Unicode embedded font
                        cs.setNonStrokingColor(20f / 255f, 24f / 255f, 35f / 255f)
                        wrappedLines.forEachIndexed { idx, line ->
                            val baselineY = pdfTopY - fitFont * 0.9f - idx * leading
                            if (baselineY >= 6f) {
                                showTextSafe(cs, font, sanitize, line, drawX, baselineY, fitFont)
                            }
                        }
                        updatedCount++
                    }
                    cs.restoreGraphicsState()
                }
            }
            doc.save(temp)
        }

        if (outFile.exists()) outFile.delete()
        if (!temp.renameTo(outFile)) {
            temp.copyTo(outFile, overwrite = true)
            temp.delete()
        }
        return updatedCount
    }

    fun createFromText(
        context: Context,
        outFile: File,
        markdownOrText: String,
        title: String? = null,
    ) {
        ensureInitialized(context)
        outFile.parentFile?.mkdirs()
        PDDocument().use { doc ->
            if (!title.isNullOrBlank()) {
                doc.documentInformation.title = title
            }
            val (regularFont, boldFont) = loadUnicodeFonts(context, doc)
            val sanitizeRegular = buildEncodableSanitizer(regularFont)
            val sanitizeBold = buildEncodableSanitizer(boldFont)

            val pageSize = PDRectangle.A4
            val margin = 48f
            val bottomMargin = 54f
            val usableWidth = pageSize.width - margin * 2f
            val startY = pageSize.height - margin

            var page = PDPage(pageSize)
            doc.addPage(page)
            var cs = PDPageContentStream(doc, page)
            var cursorY = startY
            var pageNum = 1

            fun drawFooter(stream: PDPageContentStream, pNum: Int) {
                stream.setNonStrokingColor(100f / 255f, 116f / 255f, 139f / 255f)
                val label = "Trang $pNum"
                val w = measureTextWidth(regularFont, sanitizeRegular, label, 9f)
                showTextSafe(stream, regularFont, sanitizeRegular, label, (pageSize.width - w) / 2f, 26f, 9f)
                stream.setNonStrokingColor(0f, 0f, 0f)
            }

            fun newPage() {
                drawFooter(cs, pageNum)
                cs.close()
                pageNum++
                page = PDPage(pageSize)
                doc.addPage(page)
                cs = PDPageContentStream(doc, page)
                cursorY = startY
            }

            fun drawWrappedLine(rawLine: String, fontSize: Float, leading: Float, extraSpaceAfter: Float = 0f, isHeading: Boolean = false) {
                val clean = normalizePdfString(rawLine)
                if (clean.isBlank()) {
                    cursorY -= leading * 0.65f
                    if (cursorY < bottomMargin + leading) newPage()
                    return
                }
                val font = if (isHeading) boldFont else regularFont
                val sanitize = if (isHeading) sanitizeBold else sanitizeRegular
                val wrapped = wrapTextToWidth(font, sanitize, clean, fontSize, usableWidth)
                for (line in wrapped) {
                    if (cursorY < bottomMargin + leading) newPage()
                    if (isHeading) cs.setNonStrokingColor(15f / 255f, 23f / 255f, 42f / 255f)
                    else cs.setNonStrokingColor(30f / 255f, 41f / 255f, 59f / 255f)
                    showTextSafe(cs, font, sanitize, line, margin, cursorY, fontSize)
                    cursorY -= leading
                }
                cursorY -= extraSpaceAfter
            }

            fun drawTable(rows: List<List<String>>) {
                val colCount = rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: return
                val colW = usableWidth / colCount
                val cellFontSize = if (colCount > 5) 8.5f else 9.5f
                val cellLeading = cellFontSize + 3.5f
                val padX = 5f
                val padY = 5f

                rows.forEachIndexed { rIdx, row ->
                    val isHeader = rIdx == 0
                    val font = if (isHeader) boldFont else regularFont
                    val sanitize = if (isHeader) sanitizeBold else sanitizeRegular
                    val cellLinesList = (0 until colCount).map { cIdx ->
                        val rawCell = row.getOrElse(cIdx) { "" }.replace("**", "")
                        wrapTextToWidth(font, sanitize, rawCell, cellFontSize, (colW - padX * 2).coerceAtLeast(24f))
                    }
                    val maxLines = cellLinesList.maxOf { it.size }.coerceAtLeast(1)
                    val rowH = maxLines * cellLeading + padY * 2
                    if (cursorY - rowH < bottomMargin) {
                        newPage()
                    }

                    val topY = cursorY
                    val botY = topY - rowH

                    when {
                        isHeader -> cs.setNonStrokingColor(30f / 255f, 58f / 255f, 138f / 255f)
                        rIdx % 2 == 0 -> cs.setNonStrokingColor(248f / 255f, 250f / 255f, 252f / 255f)
                        else -> cs.setNonStrokingColor(1f, 1f, 1f)
                    }
                    cs.addRect(margin, botY, usableWidth, rowH)
                    cs.fill()

                    cs.setStrokingColor(203f / 255f, 213f / 255f, 225f / 255f)
                    cs.setLineWidth(0.6f)
                    cs.addRect(margin, botY, usableWidth, rowH)
                    for (c in 1 until colCount) {
                        val x = margin + c * colW
                        cs.moveTo(x, botY)
                        cs.lineTo(x, topY)
                    }
                    cs.stroke()

                    if (isHeader) cs.setNonStrokingColor(1f, 1f, 1f)
                    else cs.setNonStrokingColor(15f / 255f, 23f / 255f, 42f / 255f)
                    cellLinesList.forEachIndexed { cIdx, cLines ->
                        val cellX = margin + cIdx * colW + padX
                        cLines.forEachIndexed { lIdx, txt ->
                            val textY = topY - padY - cellFontSize - lIdx * cellLeading + 2f
                            showTextSafe(cs, font, sanitize, txt, cellX, textY, cellFontSize)
                        }
                    }
                    cursorY = botY
                }
                cursorY -= 8f
            }

            if (!title.isNullOrBlank()) {
                drawWrappedLine(title, fontSize = 18f, leading = 24f, extraSpaceAfter = 8f, isHeading = true)
            }

            val allLines = markdownOrText.lines()
            var idx = 0
            while (idx < allLines.size) {
                val trimmed = allLines[idx].trimEnd()
                val t = trimmed.trim()
                if (t.startsWith("|") && t.endsWith("|")) {
                    val tblLines = mutableListOf<String>()
                    while (idx < allLines.size && allLines[idx].trim().startsWith("|") && allLines[idx].trim().endsWith("|")) {
                        tblLines.add(allLines[idx].trim())
                        idx++
                    }
                    val parsedRows = tblLines
                        .filterNot { it.matches(Regex("""^\|[\s\-:|]+\|$""")) }
                        .map { it.trim('|').split('|').map { cell -> cell.trim() } }
                    if (parsedRows.isNotEmpty()) drawTable(parsedRows)
                    continue
                }
                when {
                    trimmed.startsWith("# ") ->
                        drawWrappedLine(trimmed.removePrefix("# ").trim(), 16f, 22f, 6f, isHeading = true)
                    trimmed.startsWith("## ") ->
                        drawWrappedLine(trimmed.removePrefix("## ").trim(), 13.5f, 19f, 4f, isHeading = true)
                    trimmed.startsWith("### ") ->
                        drawWrappedLine(trimmed.removePrefix("### ").trim(), 12f, 17f, 2f, isHeading = true)
                    trimmed.startsWith("- ") || trimmed.startsWith("* ") ->
                        drawWrappedLine("• " + trimmed.drop(2).replace("**", ""), 11f, 15.5f)
                    else ->
                        drawWrappedLine(trimmed.replace("**", ""), 11f, 15.5f)
                }
                idx++
            }
            drawFooter(cs, pageNum)
            cs.close()
            doc.save(outFile)
        }
    }

    /**
     * Converts a list of image files (with optional per-page rotation degrees and scan filter)
     * into a clean multi-page A4 PDF document.
     */
    fun createPdfFromImages(
        context: Context,
        imageFiles: List<File>,
        outFile: File,
        rotationsDeg: List<Int> = emptyList(),
        filterMode: ScanFilterMode = ScanFilterMode.DOCUMENT_ENHANCE,
        fitA4: Boolean = true,
        marginPt: Float = 16f,
    ): Int {
        ensureInitialized(context)
        if (imageFiles.isEmpty()) throw IllegalArgumentException("No images provided")
        outFile.parentFile?.mkdirs()

        PDDocument().use { doc ->
            var count = 0
            imageFiles.forEachIndexed { idx, imgFile ->
                val userRot = rotationsDeg.getOrElse(idx) { 0 }
                val bmp = decodeAndProcessScanBitmap(
                    file = imgFile,
                    extraRotateDeg = userRot,
                    filterMode = filterMode,
                    maxDim = 2048,
                ) ?: return@forEachIndexed
                try {
                    val pageSize = if (fitA4) {
                        if (bmp.width > bmp.height * 1.1f) {
                            PDRectangle(PDRectangle.A4.height, PDRectangle.A4.width)
                        } else {
                            PDRectangle.A4
                        }
                    } else {
                        PDRectangle(bmp.width.toFloat(), bmp.height.toFloat())
                    }
                    val page = PDPage(pageSize)
                    doc.addPage(page)

                    val pdImg = JPEGFactory.createFromImage(doc, bmp, 0.87f)
                    val margin = if (fitA4) marginPt.coerceIn(0f, 48f) else 0f
                    val availW = (pageSize.width - margin * 2f).coerceAtLeast(50f)
                    val availH = (pageSize.height - margin * 2f).coerceAtLeast(50f)
                    val scale = minOf(availW / bmp.width.coerceAtLeast(1), availH / bmp.height.coerceAtLeast(1))
                    val drawW = bmp.width * scale
                    val drawH = bmp.height * scale
                    val x = (pageSize.width - drawW) / 2f
                    val y = (pageSize.height - drawH) / 2f

                    PDPageContentStream(doc, page).use { cs ->
                        cs.drawImage(pdImg, x, y, drawW, drawH)
                    }
                    count++
                } finally {
                    bmp.recycle()
                }
            }
            if (count == 0) throw IllegalStateException("Could not decode any of the selected images")
            doc.save(outFile)
            return count
        }
    }

    fun decodeAndProcessScanBitmap(
        file: File,
        extraRotateDeg: Int = 0,
        filterMode: ScanFilterMode = ScanFilterMode.ORIGINAL,
        maxDim: Int = 1800,
    ): Bitmap? {
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        while (bounds.outWidth / sample > maxDim * 2 || bounds.outHeight / sample > maxDim * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null

        val exifDeg = runCatching {
            when (ExifInterface(file.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        }.getOrDefault(0)

        val totalRot = ((exifDeg + extraRotateDeg) % 360 + 360) % 360
        val scale = minOf(maxDim.toFloat() / decoded.width.coerceAtLeast(1), maxDim.toFloat() / decoded.height.coerceAtLeast(1), 1f)

        val oriented = if (totalRot != 0 || scale < 0.99f) {
            val m = android.graphics.Matrix().apply {
                if (scale < 0.99f) postScale(scale, scale)
                if (totalRot != 0) postRotate(totalRot.toFloat())
            }
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else {
            decoded
        }

        if (filterMode == ScanFilterMode.ORIGINAL) return oriented

        val filtered = Bitmap.createBitmap(oriented.width, oriented.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(filtered)
        val cm = when (filterMode) {
            ScanFilterMode.DOCUMENT_ENHANCE -> {
                val c = 1.32f
                val t = (-0.5f * c + 0.5f) * 255f + 14f
                ColorMatrix(
                    floatArrayOf(
                        c, 0f, 0f, 0f, t,
                        0f, c, 0f, 0f, t,
                        0f, 0f, c, 0f, t,
                        0f, 0f, 0f, 1f, 0f,
                    ),
                )
            }
            ScanFilterMode.BW_SCAN -> {
                val gray = ColorMatrix().apply { setSaturation(0f) }
                val c = 1.65f
                val t = (-0.5f * c + 0.5f) * 255f + 18f
                val contrast = ColorMatrix(
                    floatArrayOf(
                        c, 0f, 0f, 0f, t,
                        0f, c, 0f, 0f, t,
                        0f, 0f, c, 0f, t,
                        0f, 0f, 0f, 1f, 0f,
                    ),
                )
                gray.postConcat(contrast)
                gray
            }
            ScanFilterMode.ORIGINAL -> ColorMatrix()
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(cm)
        }
        canvas.drawBitmap(oriented, 0f, 0f, paint)
        oriented.recycle()
        return filtered
    }

    fun merge(context: Context, inputs: List<File>, outFile: File) {
        ensureInitialized(context)
        outFile.parentFile?.mkdirs()
        val merger = PDFMergerUtility()
        merger.destinationFileName = outFile.absolutePath
        inputs.forEach { merger.addSource(it) }
        merger.mergeDocuments(null)
    }

    fun split(
        context: Context,
        input: File,
        startPage: Int,
        endPage: Int,
        outFile: File,
    ) {
        ensureInitialized(context)
        outFile.parentFile?.mkdirs()
        PDDocument.load(input).use { source ->
            val total = source.numberOfPages
            val from = startPage.coerceIn(1, total)
            val to = endPage.coerceIn(from, total)
            PDDocument().use { target ->
                for (p in from..to) {
                    target.addPage(source.getPage(p - 1))
                }
                target.save(outFile)
            }
        }
    }

    fun formatPdfA4(
        context: Context,
        file: File,
        landscape: Boolean = false,
        marginPt: Float = 24f,
    ): Int {
        ensureInitialized(context)
        val temp = File(file.parentFile, ".tmp_a4_${System.currentTimeMillis()}_${file.name}")
        val a4 = if (landscape) {
            PDRectangle(PDRectangle.A4.height, PDRectangle.A4.width)
        } else {
            PDRectangle.A4
        }
        val cleanMargin = marginPt.coerceIn(0f, 72f)
        val availW = (a4.width - cleanMargin * 2f).coerceAtLeast(100f)
        val availH = (a4.height - cleanMargin * 2f).coerceAtLeast(100f)

        var count = 0
        PDDocument.load(file).use { source ->
            count = source.numberOfPages
            PDDocument().use { target ->
                val layerUtil = LayerUtility(target)
                for (i in 0 until count) {
                    val srcPage = source.getPage(i)
                    val srcBox = srcPage.cropBox ?: srcPage.mediaBox ?: a4
                    val srcW = srcBox.width.coerceAtLeast(1f)
                    val srcH = srcBox.height.coerceAtLeast(1f)
                    val scale = minOf(availW / srcW, availH / srcH)
                    val drawW = srcW * scale
                    val drawH = srcH * scale
                    val tx = (a4.width - drawW) / 2f - srcBox.lowerLeftX * scale
                    val ty = (a4.height - drawH) / 2f - srcBox.lowerLeftY * scale

                    val dstPage = PDPage(a4)
                    target.addPage(dstPage)
                    val form = layerUtil.importPageAsForm(source, i)
                    PDPageContentStream(target, dstPage).use { cs ->
                        cs.saveGraphicsState()
                        cs.transform(Matrix.getTranslateInstance(tx, ty))
                        cs.transform(Matrix.getScaleInstance(scale, scale))
                        cs.drawForm(form)
                        cs.restoreGraphicsState()
                    }
                }
                target.save(temp)
            }
        }
        if (file.exists()) file.delete()
        if (!temp.renameTo(file)) {
            temp.copyTo(file, overwrite = true)
            temp.delete()
        }
        return count
    }

    fun addWatermark(
        context: Context,
        sourceFile: File,
        outFile: File,
        text: String,
        opacity: Float = 0.22f,
        angleDeg: Float = 45f,
        hexColor: String = "#DC2626",
        fontSize: Float = 52f,
    ): Int {
        ensureInitialized(context)
        if (text.isBlank()) throw IllegalArgumentException("Watermark text cannot be empty")
        outFile.parentFile?.mkdirs()
        val temp = File(outFile.parentFile, ".tmp_wm_${System.currentTimeMillis()}_${outFile.name}")
        val (r, g, b) = parseHexColorRgb(hexColor)
        val cleanAlpha = opacity.coerceIn(0.05f, 0.90f)
        val cleanSize = fontSize.coerceIn(14f, 120f)
        val radians = Math.toRadians(angleDeg.toDouble())

        var pageCount = 0
        PDDocument.load(sourceFile).use { doc ->
            val (_, boldFont) = loadUnicodeFonts(context, doc)
            val sanitize = buildEncodableSanitizer(boldFont)
            val cleanText = sanitize(text.trim())
            val textW = measureTextWidth(boldFont, sanitize, cleanText, cleanSize)
            val extState = PDExtendedGraphicsState().apply {
                nonStrokingAlphaConstant = cleanAlpha
            }
            pageCount = doc.numberOfPages
            for (i in 0 until pageCount) {
                val page = doc.getPage(i)
                val box = page.cropBox ?: page.mediaBox ?: PDRectangle.A4
                val cx = box.lowerLeftX + box.width / 2f
                val cy = box.lowerLeftY + box.height / 2f
                PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                    cs.saveGraphicsState()
                    cs.setGraphicsStateParameters(extState)
                    cs.setNonStrokingColor(r, g, b)
                    cs.beginText()
                    cs.setFont(boldFont, cleanSize)
                    val m = Matrix.getTranslateInstance(cx, cy)
                    m.concatenate(Matrix.getRotateInstance(radians, 0f, 0f))
                    m.concatenate(Matrix.getTranslateInstance(-textW / 2f, -cleanSize * 0.35f))
                    cs.setTextMatrix(m)
                    runCatching { cs.showText(cleanText) }
                    cs.endText()
                    cs.restoreGraphicsState()
                }
            }
            doc.save(temp)
        }
        if (outFile.exists()) outFile.delete()
        if (!temp.renameTo(outFile)) {
            temp.copyTo(outFile, overwrite = true)
            temp.delete()
        }
        return pageCount
    }

    fun stampImage(
        context: Context,
        sourceFile: File,
        outFile: File,
        imageFile: File,
        pageSpec: String = "last",
        xPt: Float? = null,
        yPt: Float? = null,
        widthPt: Float = 110f,
    ): Int {
        ensureInitialized(context)
        if (!imageFile.exists()) throw IllegalArgumentException("Không tìm thấy tệp ảnh: ${imageFile.name}")
        val bmp = BitmapFactory.decodeFile(imageFile.absolutePath)
            ?: throw IllegalArgumentException("Không thể đọc ảnh: ${imageFile.name}")
        outFile.parentFile?.mkdirs()
        val temp = File(outFile.parentFile, ".tmp_stamp_${System.currentTimeMillis()}_${outFile.name}")

        var stampedPages = 0
        try {
            PDDocument.load(sourceFile).use { doc ->
                val total = doc.numberOfPages
                if (total == 0) throw IllegalStateException("PDF có 0 trang")
                val targetPages = resolvePageIndices(pageSpec, total)
                val pdImg = runCatching { LosslessFactory.createFromImage(doc, bmp) }
                    .getOrElse { JPEGFactory.createFromImage(doc, bmp, 0.92f) }
                val drawW = widthPt.coerceIn(24f, 500f)
                val drawH = (drawW * bmp.height.coerceAtLeast(1) / bmp.width.coerceAtLeast(1).toFloat())

                for (pageIdx in targetPages) {
                    val page = doc.getPage(pageIdx)
                    val box = page.cropBox ?: page.mediaBox ?: PDRectangle.A4
                    val drawX = box.lowerLeftX + (xPt ?: (box.width - drawW - 56f).coerceAtLeast(16f))
                    val drawY = box.lowerLeftY + (yPt ?: 52f)
                    PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                        cs.drawImage(pdImg, drawX, drawY, drawW, drawH)
                    }
                    stampedPages++
                }
                doc.save(temp)
            }
        } finally {
            bmp.recycle()
        }
        if (outFile.exists()) outFile.delete()
        if (!temp.renameTo(outFile)) {
            temp.copyTo(outFile, overwrite = true)
            temp.delete()
        }
        return stampedPages
    }

    fun renderPagesToFiles(
        file: File,
        outDir: File,
        fromPage: Int = 1,
        toPage: Int? = null,
        prefix: String = file.nameWithoutExtension,
        targetWidthPx: Int = 1440,
    ): List<File> {
        outDir.mkdirs()
        val outFiles = mutableListOf<File>()
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val total = renderer.pageCount
                if (total == 0) return emptyList()
                val start = fromPage.coerceIn(1, total)
                val end = (toPage ?: minOf(start + 9, total)).coerceIn(start, minOf(start + 14, total))
                val safePrefix = prefix.replace(Regex("""[^\p{L}\p{N}_-]+"""), "_").trim('_').ifBlank { "page" }
                for (p in start..end) {
                    renderer.openPage(p - 1).use { page ->
                        val scale = targetWidthPx.toFloat() / page.width.coerceAtLeast(1)
                        val h = (page.height * scale).toInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(targetWidthPx, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(android.graphics.Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        val outFile = File(outDir, "${safePrefix}_p${p}.png")
                        outFile.outputStream().buffered().use { os ->
                            bmp.compress(Bitmap.CompressFormat.PNG, 92, os)
                        }
                        bmp.recycle()
                        outFiles.add(outFile)
                    }
                }
            }
        }
        return outFiles
    }

    private fun resolvePageIndices(spec: String, total: Int): List<Int> {
        val clean = spec.trim().lowercase()
        return when {
            clean == "all" || clean == "*" -> (0 until total).toList()
            clean == "first" -> listOf(0)
            clean == "last" || clean.isBlank() -> listOf(total - 1)
            else -> {
                val out = LinkedHashSet<Int>()
                for (part in clean.split(',')) {
                    val p = part.trim()
                    if (p.contains('-')) {
                        val bounds = p.split('-', limit = 2)
                        val a = bounds.getOrNull(0)?.toIntOrNull()?.coerceIn(1, total) ?: continue
                        val b = bounds.getOrNull(1)?.toIntOrNull()?.coerceIn(a, total) ?: a
                        for (num in a..b) out.add(num - 1)
                    } else {
                        p.toIntOrNull()?.coerceIn(1, total)?.let { out.add(it - 1) }
                    }
                }
                if (out.isEmpty()) listOf(total - 1) else out.toList()
            }
        }
    }

    private fun parseHexColorRgb(rawHex: String): Triple<Float, Float, Float> {
        val hex = rawHex.trim().removePrefix("#")
        if (hex.length == 6) {
            val r = hex.substring(0, 2).toIntOrNull(16)
            val g = hex.substring(2, 4).toIntOrNull(16)
            val b = hex.substring(4, 6).toIntOrNull(16)
            if (r != null && g != null && b != null) {
                return Triple(r / 255f, g / 255f, b / 255f)
            }
        }
        return Triple(220f / 255f, 38f / 255f, 38f / 255f)
    }

    fun rotatePages(
        context: Context,
        sourceFile: File,
        outFile: File,
        pageSpec: String = "all",
        degrees: Int = 90,
    ): Int {
        ensureInitialized(context)
        val normDeg = ((degrees % 360) + 360) % 360
        if (normDeg % 90 != 0) {
            throw IllegalArgumentException("Rotation degrees must be a multiple of 90 (got $degrees).")
        }
        outFile.parentFile?.mkdirs()
        val temp = File(outFile.parentFile, ".tmp_rot_${System.currentTimeMillis()}_${outFile.name}")
        var rotatedCount = 0
        PDDocument.load(sourceFile).use { doc ->
            val total = doc.numberOfPages
            if (total == 0) throw IllegalStateException("PDF has 0 pages")
            val targets = resolvePageIndices(pageSpec, total)
            for (idx in targets) {
                val page = doc.getPage(idx)
                page.rotation = ((page.rotation + normDeg) % 360 + 360) % 360
                rotatedCount++
            }
            doc.save(temp)
        }
        if (outFile.exists()) outFile.delete()
        if (!temp.renameTo(outFile)) {
            temp.copyTo(outFile, overwrite = true)
            temp.delete()
        }
        return rotatedCount
    }

    fun deletePages(
        context: Context,
        sourceFile: File,
        outFile: File,
        pageSpec: String,
    ): Int {
        ensureInitialized(context)
        if (pageSpec.isBlank()) throw IllegalArgumentException("pageSpec cannot be empty")
        outFile.parentFile?.mkdirs()
        val temp = File(outFile.parentFile, ".tmp_del_${System.currentTimeMillis()}_${outFile.name}")
        var removedCount = 0
        PDDocument.load(sourceFile).use { doc ->
            val total = doc.numberOfPages
            if (total == 0) throw IllegalStateException("PDF has 0 pages")
            val targets = resolvePageIndices(pageSpec, total).toSet()
            if (targets.size >= total) {
                throw IllegalArgumentException("Cannot delete all $total page(s) from PDF.")
            }
            targets.sortedDescending().forEach { idx ->
                doc.removePage(idx)
                removedCount++
            }
            doc.save(temp)
        }
        if (outFile.exists()) outFile.delete()
        if (!temp.renameTo(outFile)) {
            temp.copyTo(outFile, overwrite = true)
            temp.delete()
        }
        return removedCount
    }

    fun reorderPages(
        context: Context,
        sourceFile: File,
        outFile: File,
        pageOrder: List<Int>,
    ): Int {
        ensureInitialized(context)
        if (pageOrder.isEmpty()) throw IllegalArgumentException("pageOrder cannot be empty")
        outFile.parentFile?.mkdirs()
        val temp = File(outFile.parentFile, ".tmp_reorder_${System.currentTimeMillis()}_${outFile.name}")
        PDDocument.load(sourceFile).use { source ->
            val total = source.numberOfPages
            if (total == 0) throw IllegalStateException("PDF has 0 pages")
            for (p in pageOrder) {
                if (p !in 1..total) {
                    throw IllegalArgumentException("Page number $p out of bounds (1..$total).")
                }
            }
            PDDocument().use { target ->
                for (p in pageOrder) {
                    target.addPage(source.getPage(p - 1))
                }
                target.save(temp)
            }
        }
        if (outFile.exists()) outFile.delete()
        if (!temp.renameTo(outFile)) {
            temp.copyTo(outFile, overwrite = true)
            temp.delete()
        }
        return pageOrder.size
    }

    fun addPageNumbers(
        context: Context,
        sourceFile: File,
        outFile: File,
        format: String = "Trang {page} / {total}",
        position: String = "bottom_center",
        startNumber: Int = 1,
        fontSize: Float = 10f,
    ): Int {
        ensureInitialized(context)
        outFile.parentFile?.mkdirs()
        val temp = File(outFile.parentFile, ".tmp_pnum_${System.currentTimeMillis()}_${outFile.name}")
        val cleanSize = fontSize.coerceIn(7f, 20f)
        val normPos = position.trim().lowercase()
        var totalPages = 0
        PDDocument.load(sourceFile).use { doc ->
            totalPages = doc.numberOfPages
            if (totalPages == 0) throw IllegalStateException("PDF has 0 pages")
            val (regularFont, _) = loadUnicodeFonts(context, doc)
            val sanitize = buildEncodableSanitizer(regularFont)
            for (i in 0 until totalPages) {
                val page = doc.getPage(i)
                val cropBox = page.cropBox ?: page.mediaBox ?: PDRectangle.A4
                val rotation = ((page.rotation % 360) + 360) % 360
                val pageW = if (rotation == 90 || rotation == 270) cropBox.height else cropBox.width
                val pageH = if (rotation == 90 || rotation == 270) cropBox.width else cropBox.height

                val label = format
                    .replace("{page}", (startNumber + i).toString())
                    .replace("{total}", (startNumber + totalPages - 1).toString())
                val textW = measureTextWidth(regularFont, sanitize, label, cleanSize)
                val marginX = 36f
                val x = when {
                    normPos.endsWith("left") -> marginX
                    normPos.endsWith("right") -> (pageW - marginX - textW).coerceAtLeast(marginX)
                    else -> ((pageW - textW) / 2f).coerceAtLeast(marginX)
                }
                val y = if (normPos.startsWith("top")) (pageH - 28f).coerceAtLeast(20f) else 22f

                PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                    cs.saveGraphicsState()
                    when (rotation) {
                        90 -> cs.transform(Matrix(0f, 1f, -1f, 0f, cropBox.lowerLeftX + cropBox.width, cropBox.lowerLeftY))
                        180 -> cs.transform(Matrix(-1f, 0f, 0f, -1f, cropBox.lowerLeftX + cropBox.width, cropBox.lowerLeftY + cropBox.height))
                        270 -> cs.transform(Matrix(0f, -1f, 1f, 0f, cropBox.lowerLeftX, cropBox.lowerLeftY + cropBox.height))
                        else -> if (cropBox.lowerLeftX != 0f || cropBox.lowerLeftY != 0f) {
                            cs.transform(Matrix.getTranslateInstance(cropBox.lowerLeftX, cropBox.lowerLeftY))
                        }
                    }
                    cs.setNonStrokingColor(90f / 255f, 102f / 255f, 122f / 255f)
                    showTextSafe(cs, regularFont, sanitize, label, x, y, cleanSize)
                    cs.restoreGraphicsState()
                }
            }
            doc.save(temp)
        }
        if (outFile.exists()) outFile.delete()
        if (!temp.renameTo(outFile)) {
            temp.copyTo(outFile, overwrite = true)
            temp.delete()
        }
        return totalPages
    }

    fun renderPreviewPages(file: File, maxPages: Int = 20, targetWidthPx: Int = 1080): List<Bitmap> {
        val bitmaps = mutableListOf<Bitmap>()
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                val count = renderer.pageCount.coerceAtMost(maxPages)
                for (i in 0 until count) {
                    renderer.openPage(i).use { page ->
                        val scale = targetWidthPx.toFloat() / page.width.coerceAtLeast(1)
                        val height = (page.height * scale).toInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(targetWidthPx, height, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(android.graphics.Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bitmaps.add(bmp)
                    }
                }
            }
        }
        return bitmaps
    }
}
