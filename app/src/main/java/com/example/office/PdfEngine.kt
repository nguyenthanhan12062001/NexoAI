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
        context: Context,
        file: File,
        startPage: Int = 1,
        endPage: Int? = null,
    ): String {
        ensureInitialized(context)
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
            val margin = 52f
            val usableWidth = pageSize.width - margin * 2f
            val startY = pageSize.height - margin

            var page = PDPage(pageSize)
            doc.addPage(page)
            var cs = PDPageContentStream(doc, page)
            var cursorY = startY

            fun newPage() {
                cs.close()
                page = PDPage(pageSize)
                doc.addPage(page)
                cs = PDPageContentStream(doc, page)
                cursorY = startY
            }

            fun drawWrappedLine(rawLine: String, fontSize: Float, leading: Float, extraSpaceAfter: Float = 0f) {
                val clean = rawLine.replace("\t", "    ")
                if (clean.isEmpty()) {
                    cursorY -= leading * 0.7f
                    if (cursorY < margin + leading) newPage()
                    return
                }
                val words = clean.split(' ')
                val wrapped = mutableListOf<String>()
                var current = StringBuilder()
                for (word in words) {
                    val candidate = if (current.isEmpty()) word else "${current} $word"
                    val width = try {
                        font.getStringWidth(candidate) / 1000f * fontSize
                    } catch (_: Throwable) {
                        candidate.length * fontSize * 0.55f
                    }
                    if (width <= usableWidth || current.isEmpty()) {
                        current = StringBuilder(candidate)
                    } else {
                        wrapped.add(current.toString())
                        current = StringBuilder(word)
                    }
                }
                if (current.isNotEmpty()) wrapped.add(current.toString())

                for (line in wrapped) {
                    if (cursorY < margin + leading) {
                        newPage()
                    }
                    cs.beginText()
                    cs.setFont(font, fontSize)
                    cs.newLineAtOffset(margin, cursorY)
                    try {
                        cs.showText(line)
                    } catch (_: Throwable) {
                        val asciiFallback = line.map { if (it.code in 32..126) it else '?' }.joinToString("")
                        cs.showText(asciiFallback)
                    }
                    cs.endText()
                    cursorY -= leading
                }
                cursorY -= extraSpaceAfter
            }

            if (!title.isNullOrBlank()) {
                drawWrappedLine(title, fontSize = 18f, leading = 24f, extraSpaceAfter = 8f)
            }

            for (raw in markdownOrText.lines()) {
                val trimmed = raw.trimEnd()
                when {
                    trimmed.startsWith("# ") -> {
                        drawWrappedLine(trimmed.removePrefix("# ").trim(), 16f, 22f, 6f)
                    }
                    trimmed.startsWith("## ") -> {
                        drawWrappedLine(trimmed.removePrefix("## ").trim(), 13.5f, 19f, 4f)
                    }
                    trimmed.startsWith("### ") -> {
                        drawWrappedLine(trimmed.removePrefix("### ").trim(), 12f, 17f, 2f)
                    }
                    trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                        drawWrappedLine("• " + trimmed.drop(2).replace("**", ""), 11f, 15.5f)
                    }
                    else -> {
                        drawWrappedLine(trimmed.replace("**", ""), 11f, 15.5f)
                    }
                }
            }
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
