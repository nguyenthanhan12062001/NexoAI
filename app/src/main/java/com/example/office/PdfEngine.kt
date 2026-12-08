package com.example.office

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.example.R
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

object PdfEngine {
    private val initialized = AtomicBoolean(false)

    fun ensureInitialized(context: Context) {
        if (initialized.compareAndSet(false, true)) {
            PDFBoxResourceLoader.init(context.applicationContext)
        }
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

    fun readPages(
        context: Context?,
        file: File,
        startPage: Int = 1,
        endPage: Int? = null,
    ): String {
        if (context != null) ensureInitialized(context)
        PDDocument.load(file).use { doc ->
            val total = doc.numberOfPages
            if (total == 0) return "(PDF has 0 pages)"
            val from = startPage.coerceIn(1, total)
            val to = (endPage ?: total).coerceIn(from, total)
            val sb = StringBuilder()
            val stripper = PDFTextStripper()
            for (page in from..to) {
                stripper.startPage = page
                stripper.endPage = page
                val pageText = stripper.getText(doc).trim()
                sb.appendLine("=== Page $page / $total ===")
                sb.appendLine(if (pageText.isBlank()) "(Trang trống hoặc dạng ảnh scan)" else pageText)
                sb.appendLine()
            }
            return sb.toString().trim()
        }
    }

    fun search(context: Context, file: File, query: String): String {
        ensureInitialized(context)
        if (query.isBlank()) return "Query cannot be empty."
        PDDocument.load(file).use { doc ->
            val total = doc.numberOfPages
            val stripper = PDFTextStripper()
            val matches = mutableListOf<String>()
            for (page in 1..total) {
                stripper.startPage = page
                stripper.endPage = page
                val lines = stripper.getText(doc).lines()
                lines.forEachIndexed { idx, line ->
                    if (line.contains(query, ignoreCase = true)) {
                        matches.add("Page $page (line ${idx + 1}): ${line.trim()}")
                    }
                }
            }
            return if (matches.isEmpty()) {
                "No matches for '$query' in ${file.name}."
            } else {
                "Found ${matches.size} match(es) in ${file.name}:\n" + matches.take(80).joinToString("\n")
            }
        }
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
            val font = context.resources.openRawResource(R.font.plus_jakarta_sans).use { stream ->
                PDType0Font.load(doc, stream)
            }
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
                stream.beginText()
                stream.setFont(font, 9f)
                stream.setNonStrokingColor(100f / 255f, 116f / 255f, 139f / 255f)
                val label = "Trang $pNum"
                val w = runCatching { font.getStringWidth(label) / 1000f * 9f }.getOrDefault(36f)
                stream.newLineAtOffset((pageSize.width - w) / 2f, 26f)
                runCatching { stream.showText(label) }
                stream.endText()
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

            fun wrapTextToWidth(text: String, fontSize: Float, maxW: Float): List<String> {
                val clean = text.replace("\t", "    ")
                if (clean.isEmpty()) return listOf("")
                val words = clean.split(' ')
                val wrapped = mutableListOf<String>()
                var current = StringBuilder()
                for (word in words) {
                    val candidate = if (current.isEmpty()) word else "$current $word"
                    val width = try {
                        font.getStringWidth(candidate) / 1000f * fontSize
                    } catch (_: Throwable) {
                        candidate.length * fontSize * 0.55f
                    }
                    if (width <= maxW || current.isEmpty()) {
                        current = StringBuilder(candidate)
                    } else {
                        wrapped.add(current.toString())
                        current = StringBuilder(word)
                    }
                }
                if (current.isNotEmpty()) wrapped.add(current.toString())
                return wrapped
            }

            fun showTextSafe(text: String, x: Float, y: Float, fontSize: Float) {
                cs.beginText()
                cs.setFont(font, fontSize)
                cs.newLineAtOffset(x, y)
                try {
                    cs.showText(text)
                } catch (_: Throwable) {
                    val asciiFallback = text.map { if (it.code in 32..126) it else '?' }.joinToString("")
                    cs.showText(asciiFallback)
                }
                cs.endText()
            }

            fun drawWrappedLine(rawLine: String, fontSize: Float, leading: Float, extraSpaceAfter: Float = 0f, isHeading: Boolean = false) {
                val clean = rawLine.replace("\t", "    ")
                if (clean.isEmpty()) {
                    cursorY -= leading * 0.65f
                    if (cursorY < bottomMargin + leading) newPage()
                    return
                }
                val wrapped = wrapTextToWidth(clean, fontSize, usableWidth)
                for (line in wrapped) {
                    if (cursorY < bottomMargin + leading) newPage()
                    if (isHeading) cs.setNonStrokingColor(15f / 255f, 23f / 255f, 42f / 255f)
                    else cs.setNonStrokingColor(30f / 255f, 41f / 255f, 59f / 255f)
                    showTextSafe(line, margin, cursorY, fontSize)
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
                    val cellLinesList = (0 until colCount).map { cIdx ->
                        val rawCell = row.getOrElse(cIdx) { "" }.replace("**", "")
                        wrapTextToWidth(rawCell, cellFontSize, (colW - padX * 2).coerceAtLeast(24f))
                    }
                    val maxLines = cellLinesList.maxOf { it.size }.coerceAtLeast(1)
                    val rowH = maxLines * cellLeading + padY * 2
                    if (cursorY - rowH < bottomMargin) {
                        newPage()
                    }

                    val topY = cursorY
                    val botY = topY - rowH

                    // Background fill
                    when {
                        isHeader -> cs.setNonStrokingColor(30f / 255f, 58f / 255f, 138f / 255f)
                        rIdx % 2 == 0 -> cs.setNonStrokingColor(248f / 255f, 250f / 255f, 252f / 255f)
                        else -> cs.setNonStrokingColor(1f, 1f, 1f)
                    }
                    cs.addRect(margin, botY, usableWidth, rowH)
                    cs.fill()

                    // Grid borders
                    cs.setStrokingColor(203f / 255f, 213f / 255f, 225f / 255f)
                    cs.setLineWidth(0.6f)
                    cs.addRect(margin, botY, usableWidth, rowH)
                    for (c in 1 until colCount) {
                        val x = margin + c * colW
                        cs.moveTo(x, botY)
                        cs.lineTo(x, topY)
                    }
                    cs.stroke()

                    // Cell text
                    if (isHeader) cs.setNonStrokingColor(1f, 1f, 1f)
                    else cs.setNonStrokingColor(15f / 255f, 23f / 255f, 42f / 255f)
                    cellLinesList.forEachIndexed { cIdx, cLines ->
                        val cellX = margin + cIdx * colW + padX
                        cLines.forEachIndexed { lIdx, txt ->
                            val textY = topY - padY - cellFontSize - lIdx * cellLeading + 2f
                            showTextSafe(txt, cellX, textY, cellFontSize)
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

    /**
     * Scales and centers every page of an existing PDF file IN-PLACE onto standard A4 pages
     * with clean print margins, then atomically replaces the input file.
     */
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
                val layerUtil = com.tom_roush.pdfbox.multipdf.LayerUtility(target)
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
                        cs.transform(com.tom_roush.pdfbox.util.Matrix.getTranslateInstance(tx, ty))
                        cs.transform(com.tom_roush.pdfbox.util.Matrix.getScaleInstance(scale, scale))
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

    fun renderPreviewPages(file: File, maxPages: Int = 8, targetWidthPx: Int = 1080): List<Bitmap> {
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
