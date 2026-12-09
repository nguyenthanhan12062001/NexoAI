package com.example.office

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import org.w3c.dom.Document
import org.w3c.dom.Element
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

data class PptxTheme(
    val id: String,
    val bgHex: String,
    val coverBgHex: String,
    val accentHex: String,
    val accentSoftHex: String,
    val titleHex: String,
    val coverTitleHex: String,
    val bodyHex: String,
    val cardFillHex: String,
    val cardBorderHex: String,
    val mutedHex: String,
    val secondaryAccentHex: String = "059669",
)

data class SlideBentoCard(
    val title: String,
    val bullets: List<String>,
)

data class SlidePreviewCard(
    val slideNumber: Int,
    val title: String,
    val subtitle: String = "",
    val layoutHint: String = "content", // cover | section | quote | kpi | two_col | bento | table | chart | content
    val themeId: String = "navy",
    val bullets: List<String> = emptyList(),
    val rightBullets: List<String> = emptyList(),
    val kpis: List<Pair<String, String>> = emptyList(),
    val tableRows: List<List<String>> = emptyList(),
    val bentoCards: List<SlideBentoCard> = emptyList(),
    val chartData: XlsxChartPreviewData? = null,
    val speakerNotes: String = "",
)

object PptxProEngine {

    private val THEMES = mapOf(
        "navy" to PptxTheme(
            id = "navy",
            bgHex = "F8FAFC",
            coverBgHex = "0F172A",
            accentHex = "2563EB",
            accentSoftHex = "DBEAFE",
            titleHex = "0F172A",
            coverTitleHex = "FFFFFF",
            bodyHex = "334155",
            cardFillHex = "FFFFFF",
            cardBorderHex = "CBD5E1",
            mutedHex = "64748B",
            secondaryAccentHex = "059669",
        ),
        "minimal" to PptxTheme(
            id = "minimal",
            bgHex = "FFFFFF",
            coverBgHex = "18181B",
            accentHex = "4F46E5",
            accentSoftHex = "EEF2FF",
            titleHex = "111827",
            coverTitleHex = "FFFFFF",
            bodyHex = "374151",
            cardFillHex = "F9FAFB",
            cardBorderHex = "E5E7EB",
            mutedHex = "6B7280",
            secondaryAccentHex = "0EA5E9",
        ),
        "dark" to PptxTheme(
            id = "dark",
            bgHex = "0F172A",
            coverBgHex = "090D16",
            accentHex = "38BDF8",
            accentSoftHex = "1E293B",
            titleHex = "F8FAFC",
            coverTitleHex = "FFFFFF",
            bodyHex = "CBD5E1",
            cardFillHex = "1E293B",
            cardBorderHex = "334155",
            mutedHex = "94A3B8",
            secondaryAccentHex = "34D399",
        ),
        "emerald" to PptxTheme(
            id = "emerald",
            bgHex = "F0FDF4",
            coverBgHex = "064E3B",
            accentHex = "059669",
            accentSoftHex = "D1FAE5",
            titleHex = "064E3B",
            coverTitleHex = "FFFFFF",
            bodyHex = "1F2937",
            cardFillHex = "FFFFFF",
            cardBorderHex = "A7F3D0",
            mutedHex = "4B5563",
            secondaryAccentHex = "0284C7",
        ),
        "warm" to PptxTheme(
            id = "warm",
            bgHex = "FFFBEB",
            coverBgHex = "7C2D12",
            accentHex = "EA580C",
            accentSoftHex = "FFEDD5",
            titleHex = "431407",
            coverTitleHex = "FFFFFF",
            bodyHex = "44403C",
            cardFillHex = "FFFFFF",
            cardBorderHex = "FED7AA",
            mutedHex = "78716C",
            secondaryAccentHex = "D97706",
        ),
        "midnight" to PptxTheme(
            id = "midnight",
            bgHex = "0B0F19",
            coverBgHex = "05070E",
            accentHex = "8B5CF6",
            accentSoftHex = "1E1B4B",
            titleHex = "F8FAFC",
            coverTitleHex = "FFFFFF",
            bodyHex = "CBD5E1",
            cardFillHex = "13192B",
            cardBorderHex = "2E2A4F",
            mutedHex = "94A3B8",
            secondaryAccentHex = "06B6D4",
        ),
        "corporate" to PptxTheme(
            id = "corporate",
            bgHex = "F8FAFC",
            coverBgHex = "4C0519",
            accentHex = "9F1239",
            accentSoftHex = "FFE4E6",
            titleHex = "1E293B",
            coverTitleHex = "FFFFFF",
            bodyHex = "334155",
            cardFillHex = "FFFFFF",
            cardBorderHex = "FECDD3",
            mutedHex = "64748B",
            secondaryAccentHex = "0F172A",
        ),
        "ocean" to PptxTheme(
            id = "ocean",
            bgHex = "F0FDFA",
            coverBgHex = "134E4A",
            accentHex = "0F766E",
            accentSoftHex = "CCFBF1",
            titleHex = "134E4A",
            coverTitleHex = "FFFFFF",
            bodyHex = "1E293B",
            cardFillHex = "FFFFFF",
            cardBorderHex = "99F6E4",
            mutedHex = "475569",
            secondaryAccentHex = "2563EB",
        ),
    )

    private sealed class SlideLayout {
        abstract val notes: String

        data class Cover(
            val title: String,
            val subtitle: String,
            val footer: String,
            override val notes: String = "",
        ) : SlideLayout()

        data class SectionDivider(
            val sectionNum: String,
            val title: String,
            val subtitle: String,
            override val notes: String = "",
        ) : SlideLayout()

        data class QuoteSlide(
            val title: String,
            val quote: String,
            val author: String,
            override val notes: String = "",
        ) : SlideLayout()

        data class TwoCol(
            val title: String,
            val leftHeading: String,
            val leftBullets: List<String>,
            val rightHeading: String,
            val rightBullets: List<String>,
            override val notes: String = "",
        ) : SlideLayout()

        data class BentoGrid(
            val title: String,
            val subtitle: String,
            val cards: List<SlideBentoCard>,
            override val notes: String = "",
        ) : SlideLayout()

        data class Kpi(
            val title: String,
            val kpis: List<Pair<String, String>>,
            val bullets: List<String>,
            override val notes: String = "",
        ) : SlideLayout()

        data class TableSlide(
            val title: String,
            val rows: List<List<String>>,
            val bullets: List<String>,
            override val notes: String = "",
        ) : SlideLayout()

        data class ChartSlide(
            val title: String,
            val subtitle: String,
            val chartType: String, // bar | hbar | line | area | pie | doughnut
            val seriesName: String,
            val categories: List<String>,
            val values: List<Double>,
            val insights: List<String>,
            override val notes: String = "",
        ) : SlideLayout()

        data class Content(
            val title: String,
            val subtitle: String,
            val bullets: List<String>,
            override val notes: String = "",
        ) : SlideLayout()

        data class ImageSlide(
            val title: String,
            val subtitle: String,
            val imagePath: String,
            val caption: String,
            val bullets: List<String>,
            override val notes: String = "",
        ) : SlideLayout()

        data class StepsSlide(
            val title: String,
            val subtitle: String,
            val steps: List<Pair<String, String>>,
            override val notes: String = "",
        ) : SlideLayout()
    }

    private data class PptxImagePayload(
        val ext: String,
        val mime: String,
        val bytes: ByteArray,
        val widthPx: Int,
        val heightPx: Int,
    )

    private fun decodePptxImage(file: File): PptxImagePayload? {
        if (!file.exists() || !file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return null
        return when (file.extension.lowercase()) {
            "png" -> PptxImagePayload("png", "image/png", file.readBytes(), w, h)
            "jpg", "jpeg" -> PptxImagePayload("jpg", "image/jpeg", file.readBytes(), w, h)
            else -> {
                val bmp = BitmapFactory.decodeFile(file.absolutePath) ?: return null
                try {
                    val baos = ByteArrayOutputStream()
                    bmp.compress(Bitmap.CompressFormat.PNG, 95, baos)
                    PptxImagePayload("png", "image/png", baos.toByteArray(), bmp.width, bmp.height)
                } finally {
                    bmp.recycle()
                }
            }
        }
    }

    private fun resolveWorkspaceImage(workspaceDir: File?, rawPath: String): File? {
        val dir = workspaceDir ?: return null
        val clean = rawPath.trim().removePrefix("./")
        val target = runCatching { File(dir, clean).canonicalFile }.getOrNull() ?: return null
        val base = runCatching { dir.canonicalFile }.getOrNull() ?: return null
        if (target != base && !target.path.startsWith(base.path + File.separator)) return null
        return target.takeIf { it.exists() && it.isFile }
    }

    fun createProPptx(
        markdown: String,
        outFile: File,
        themeId: String = "navy",
        footerLabel: String = "NexoAI Presentation",
        workspaceDir: File? = null,
    ): Int {
        val theme = THEMES[themeId.lowercase()] ?: THEMES.getValue("navy")
        val rawBlocks = markdown.split(Regex("""(?m)^---\s*$"""))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty { listOf("# Presentation") }

        val slides = rawBlocks.mapIndexed { idx, block -> parseSlideBlock(idx, rawBlocks.size, block, footerLabel) }

        val entries = LinkedHashMap<String, ByteArray>()
        val slideOverrides = StringBuilder()
        val sldIdLst = StringBuilder()
        val presRels = StringBuilder()
        val imgExts = HashSet<String>()
        val mediaRoot = workspaceDir ?: outFile.parentFile
        var chartCounter = 0
        var notesCounter = 0

        slides.forEachIndexed { idx, layout ->
            val num = idx + 1
            var slideImgPayload: PptxImagePayload? = null
            var slideChartRelId: String? = null
            val slideRels = StringBuilder()

            if (layout is SlideLayout.ImageSlide) {
                val imgFile = resolveWorkspaceImage(mediaRoot, layout.imagePath)
                if (imgFile != null) {
                    slideImgPayload = decodePptxImage(imgFile)
                    if (slideImgPayload != null) {
                        val mediaName = "slide_${num}_img.${slideImgPayload.ext}"
                        entries["ppt/media/$mediaName"] = slideImgPayload.bytes
                        slideRels.append(
                            """<Relationship Id="rIdImg1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="../media/$mediaName"/>""",
                        )
                        imgExts.add(slideImgPayload.ext)
                    }
                }
            }

            if (layout is SlideLayout.ChartSlide) {
                val cNum = ++chartCounter
                val cRelId = "rIdChart1"
                slideChartRelId = cRelId
                entries["ppt/charts/chart$cNum.xml"] = buildSlideChartXml(layout, theme).toByteArray(Charsets.UTF_8)
                slideOverrides.append(
                    """<Override PartName="/ppt/charts/chart$cNum.xml" ContentType="application/vnd.openxmlformats-officedocument.drawingml.chart+xml"/>""",
                )
                slideRels.append(
                    """<Relationship Id="$cRelId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/chart" Target="../charts/chart$cNum.xml"/>""",
                )
            }

            if (layout.notes.isNotBlank()) {
                val nNum = ++notesCounter
                entries["ppt/notesSlides/notesSlide$nNum.xml"] = buildNotesSlideXml(layout.notes).toByteArray(Charsets.UTF_8)
                entries["ppt/notesSlides/_rels/notesSlide$nNum.xml.rels"] = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="../slides/slide$num.xml"/>
</Relationships>""".toByteArray(Charsets.UTF_8)
                slideOverrides.append(
                    """<Override PartName="/ppt/notesSlides/notesSlide$nNum.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.notesSlide+xml"/>""",
                )
                slideRels.append(
                    """<Relationship Id="rIdNotes1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/notesSlide" Target="../notesSlides/notesSlide$nNum.xml"/>""",
                )
            }

            if (slideRels.isNotEmpty()) {
                entries["ppt/slides/_rels/slide$num.xml.rels"] = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  $slideRels
</Relationships>""".toByteArray(Charsets.UTF_8)
            }

            val xml = renderSlideXml(
                num = num,
                total = slides.size,
                layout = layout,
                t = theme,
                footerLabel = footerLabel,
                slideImage = slideImgPayload,
                chartRelId = slideChartRelId,
            )
            entries["ppt/slides/slide$num.xml"] = xml.toByteArray(Charsets.UTF_8)
            slideOverrides.append(
                """<Override PartName="/ppt/slides/slide$num.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slide+xml"/>""",
            )
            val relId = "rId$num"
            sldIdLst.append("""<p:sldId id="${255 + num}" r:id="$relId"/>""")
            presRels.append(
                """<Relationship Id="$relId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide$num.xml"/>""",
            )
        }

        val mediaDefaults = imgExts.joinToString("\n  ") { ext ->
            val mime = if (ext == "png") "image/png" else "image/jpeg"
            """<Default Extension="$ext" ContentType="$mime"/>"""
        }

        entries["[Content_Types].xml"] = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  $mediaDefaults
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
  <p:sldSz cx="12192000" cy="6858000" type="screen16x9"/>
  <p:notesSz cx="6858000" cy="9144000"/>
</p:presentation>""".toByteArray(Charsets.UTF_8)

        entries["ppt/_rels/presentation.xml.rels"] = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  $presRels
</Relationships>""".toByteArray(Charsets.UTF_8)

        writeZip(outFile, entries)
        return slides.size
    }

    fun addImageToPptx(
        pptxFile: File,
        slideNumber: Int,
        imageFile: File,
        xCm: Float = 17.5f,
        yCm: Float = 4.2f,
        widthCm: Float = 11.5f,
    ) {
        val payload = decodePptxImage(imageFile)
            ?: throw IllegalArgumentException("Không thể đọc tệp ảnh: ${imageFile.name}")

        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(pptxFile.inputStream().buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) entries[entry.name] = zis.readBytes()
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val slidePath = "ppt/slides/slide$slideNumber.xml"
        val slideXml = entries[slidePath]?.toString(Charsets.UTF_8)
            ?: throw IllegalArgumentException("Không tìm thấy Slide $slideNumber trong ${pptxFile.name}")

        val relsPath = "ppt/slides/_rels/slide$slideNumber.xml.rels"
        val relsXml = entries[relsPath]?.toString(Charsets.UTF_8)
            ?: """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"></Relationships>"""

        val existingIds = Regex("""Id="(rId\d+)"""").findAll(relsXml).map { it.groupValues[1] }.toSet()
        var nextNum = existingIds.size + 10
        while ("rId$nextNum" in existingIds) nextNum++
        val rId = "rId$nextNum"

        val mediaName = "nexo_slide${slideNumber}_${System.currentTimeMillis()}.${payload.ext}"
        entries["ppt/media/$mediaName"] = payload.bytes
        entries[relsPath] = relsXml.replace(
            "</Relationships>",
            """<Relationship Id="$rId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="../media/$mediaName"/></Relationships>""",
        ).toByteArray(Charsets.UTF_8)

        val ctXml = entries["[Content_Types].xml"]?.toString(Charsets.UTF_8).orEmpty()
        if (ctXml.isNotBlank() && !ctXml.contains("""Extension="${payload.ext}"""", ignoreCase = true)) {
            entries["[Content_Types].xml"] = ctXml.replace(
                "</Types>",
                """<Default Extension="${payload.ext}" ContentType="${payload.mime}"/></Types>""",
            ).toByteArray(Charsets.UTF_8)
        }

        val xEmu = (xCm.coerceIn(0.5f, 30f) * 360_000f).toLong()
        val yEmu = (yCm.coerceIn(0.5f, 17f) * 360_000f).toLong()
        val targetW = (widthCm.coerceIn(2f, 30f) * 360_000f).toLong()
        val aspect = payload.heightPx.toDouble() / payload.widthPx.coerceAtLeast(1).toDouble()
        val targetH = (targetW * aspect).toLong().coerceIn(360_000L, 5_600_000L)

        val maxExistingSpId = Regex("""<p:cNvPr\s+id="(\d+)"""").findAll(slideXml)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .maxOrNull() ?: 50
        val picXml = pictureShape(
            id = maxExistingSpId + 1,
            name = imageFile.name,
            rId = rId,
            x = xEmu,
            y = yEmu,
            cx = targetW,
            cy = targetH,
        )
        entries[slidePath] = slideXml.replace("</p:spTree>", "$picXml</p:spTree>").toByteArray(Charsets.UTF_8)
        writeZip(pptxFile, entries)
    }

    private fun parseSlideBlock(index: Int, total: Int, raw: String, defaultFooter: String): SlideLayout {
        val allLines = raw.lines().map { it.trim() }.filter { it.isNotEmpty() }

        // Extract optional ::notes section at bottom of slide (supports both `::notes` block and `::notes inline text`)
        val notesIdx = allLines.indexOfFirst {
            it.equals("::notes", true) || it.lowercase().startsWith("::notes ") || it.lowercase().startsWith("::notes:")
        }
        val notesText = if (notesIdx >= 0) {
            val inlineNote = allLines[notesIdx].substringAfter("::notes", "").trimStart(':', ' ').trim()
            (listOfNotNull(inlineNote.takeIf { it.isNotBlank() }) + allLines.drop(notesIdx + 1))
                .joinToString("\n").trim()
        } else {
            ""
        }
        val lines = if (notesIdx >= 0) allLines.take(notesIdx) else allLines

        val isCoverTag = lines.any { it.equals("[cover]", true) || it.equals("[closing]", true) }
        val sectionTagLine = lines.firstOrNull {
            it.equals("[section]", true) || it.lowercase().startsWith("[section] ")
        }
        val isSectionTag = sectionTagLine != null
        val isQuoteTag = lines.any { it.equals("[quote]", true) }
        val filtered = lines.filterNot {
            it.equals("[cover]", true) || it.equals("[closing]", true) ||
                it.equals("[section]", true) || it.lowercase().startsWith("[section] ") ||
                it.equals("[quote]", true)
        }

        val title = filtered.firstOrNull()?.removePrefix("###")?.removePrefix("##")?.removePrefix("#")?.trim()
            ?: "Slide ${index + 1}"
        val body = filtered.drop(1)

        // 0a. Section Divider Slide
        if (isSectionTag) {
            val tagHintNum = sectionTagLine.orEmpty().substringAfter("]", "").trim()
            val secMatch = Regex("""^(?:(\d{1,2})\s*[-–:|.]\s*)?(.+)$""").find(title)
            val secNum = tagHintNum.ifBlank {
                secMatch?.groupValues?.getOrNull(1)?.ifBlank { String.format("%02d", index + 1) }
                    ?: String.format("%02d", index + 1)
            }
            val secTitle = secMatch?.groupValues?.getOrNull(2)?.trim().orEmpty().ifBlank { title }
            val sub = body.joinToString("\n") { it.removePrefix("## ").removePrefix("> ").trim() }
            return SlideLayout.SectionDivider(secNum, secTitle, sub, notes = notesText)
        }

        // 0b. Executive Quote Slide
        if (isQuoteTag || (body.isNotEmpty() && body.all { it.startsWith(">") } && body.size <= 4)) {
            val quoteCandidates = if (isQuoteTag && body.isEmpty()) listOf(title) else body
            val quoteLines = quoteCandidates.map { it.removePrefix(">").trim() }.filter { it.isNotBlank() }
            val last = quoteLines.lastOrNull().orEmpty()
            val (quoteBody, author) = if (quoteLines.size >= 2 && (last.startsWith("—") || last.startsWith("--") || last.startsWith("- "))) {
                quoteLines.dropLast(1).joinToString(" ") to last.trimStart('—', '-', ' ')
            } else {
                quoteLines.joinToString(" ") to ""
            }
            if (quoteBody.isNotBlank()) {
                val displayTitle = if (isQuoteTag && quoteLines.isNotEmpty() && quoteBody == title) "Quote" else title
                return SlideLayout.QuoteSlide(displayTitle, quoteBody, author, notes = notesText)
            }
        }

        // 0c. Native OOXML Vector Chart Slide (`::chart [type] | [seriesName]`)
        val chartIdx = body.indexOfFirst { it.lowercase().startsWith("::chart") }
        if (chartIdx >= 0) {
            val headerSpec = body[chartIdx].substringAfter("::chart", "").trim()
            val headerParts = headerSpec.split("|").map { it.trim() }
            val chartType = headerParts.getOrNull(0)?.lowercase()?.takeIf {
                it in setOf("bar", "hbar", "line", "area", "pie", "doughnut")
            } ?: "bar"
            val seriesName = headerParts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "Giá trị"
            val subtitle = body.take(chartIdx).firstOrNull()?.removePrefix("## ")?.removePrefix("> ")?.trim().orEmpty()
            val tail = body.drop(chartIdx + 1)
            val insightsIdx = tail.indexOfFirst { it.equals("::insights", true) || it.equals("::notes_box", true) }
            val chartRowsRaw = if (insightsIdx >= 0) tail.take(insightsIdx) else tail
            val insightsRaw = if (insightsIdx >= 0) tail.drop(insightsIdx + 1) else emptyList()

            val cats = mutableListOf<String>()
            val vals = mutableListOf<Double>()
            for (r in chartRowsRaw) {
                val cleaned = cleanBullet(r)
                val kv = cleaned.split("|", limit = 2)
                if (kv.size == 2) {
                    val vNum = kv[1].replace(",", "").replace("%", "").replace("₫", "").replace("$", "").trim().toDoubleOrNull()
                    if (vNum != null) {
                        cats.add(kv[0].trim())
                        vals.add(vNum)
                    }
                }
            }
            if (cats.isNotEmpty()) {
                return SlideLayout.ChartSlide(
                    title = title,
                    subtitle = subtitle,
                    chartType = chartType,
                    seriesName = seriesName,
                    categories = cats,
                    values = vals,
                    insights = insightsRaw.map { cleanBullet(it) }.filter { it.isNotBlank() },
                    notes = notesText,
                )
            }
        }

        // 1. Check Table
        val tableLines = body.filter { it.startsWith("|") && it.endsWith("|") }
        if (tableLines.size >= 2) {
            val rows = tableLines
                .filterNot { it.matches(Regex("""^\|[\s\-:|]+\|$""")) }
                .map { line -> line.trim('|').split('|').map { it.trim() } }
            val notes = body.filterNot { it.startsWith("|") }.map { cleanBullet(it) }.filter { it.isNotBlank() }
            if (rows.isNotEmpty()) {
                return SlideLayout.TableSlide(title, rows, notes, notes = notesText)
            }
        }

        // 2. Check KPI cards ([KPI: value | label])
        val kpiRegex = Regex("""^\[KPI:\s*([^|\]]+)\|\s*([^\]]+)\]$""", RegexOption.IGNORE_CASE)
        val kpis = mutableListOf<Pair<String, String>>()
        val nonKpis = mutableListOf<String>()
        for (line in body) {
            val m = kpiRegex.find(line)
            if (m != null) {
                kpis.add(m.groupValues[1].trim() to m.groupValues[2].trim())
            } else {
                nonKpis.add(line)
            }
        }
        if (kpis.size >= 2) {
            return SlideLayout.Kpi(title, kpis.take(4), nonKpis.map { cleanBullet(it) }.filter { it.isNotBlank() }, notes = notesText)
        }

        // 3. Check Bento Grid (3 or 4 `###` or `##` subheadings, or `::grid`)
        val h3Indices = body.mapIndexedNotNull { i, s -> if (s.startsWith("### ") || s.startsWith("## ")) i else null }
        if (h3Indices.size in 3..4) {
            val firstSub = if (h3Indices.first() > 0) {
                body.take(h3Indices.first()).firstOrNull()?.removePrefix("> ")?.trim().orEmpty()
            } else ""
            val cards = h3Indices.mapIndexed { idx, startPos ->
                val endPos = h3Indices.getOrElse(idx + 1) { body.size }
                val cardTitle = body[startPos].removePrefix("### ").removePrefix("## ").trim()
                val cardBullets = body.subList(startPos + 1, endPos).map { cleanBullet(it) }.filter { it.isNotBlank() }
                SlideBentoCard(cardTitle, cardBullets)
            }
            return SlideLayout.BentoGrid(title, firstSub, cards, notes = notesText)
        }

        // 4. Check Two-Column (::left / ::right or two ## subheadings)
        val leftIdx = body.indexOfFirst { it.equals("::left", true) }
        val rightIdx = body.indexOfFirst { it.equals("::right", true) }
        if (leftIdx >= 0 && rightIdx > leftIdx) {
            val leftRaw = body.subList(leftIdx + 1, rightIdx)
            val rightRaw = body.subList(rightIdx + 1, body.size)
            val lh = leftRaw.firstOrNull()?.takeIf { it.startsWith("##") }?.removePrefix("###")?.removePrefix("##")?.trim() ?: ""
            val rh = rightRaw.firstOrNull()?.takeIf { it.startsWith("##") }?.removePrefix("###")?.removePrefix("##")?.trim() ?: ""
            val lb = (if (lh.isNotEmpty()) leftRaw.drop(1) else leftRaw).map { cleanBullet(it) }.filter { it.isNotBlank() }
            val rb = (if (rh.isNotEmpty()) rightRaw.drop(1) else rightRaw).map { cleanBullet(it) }.filter { it.isNotBlank() }
            return SlideLayout.TwoCol(title, lh, lb, rh, rb, notes = notesText)
        }
        val subHeadIndices = body.mapIndexedNotNull { i, s -> if (s.startsWith("## ")) i else null }
        if (subHeadIndices.size == 2) {
            val i1 = subHeadIndices[0]
            val i2 = subHeadIndices[1]
            val lh = body[i1].removePrefix("## ").trim()
            val rh = body[i2].removePrefix("## ").trim()
            val lb = body.subList(i1 + 1, i2).map { cleanBullet(it) }.filter { it.isNotBlank() }
            val rb = body.subList(i2 + 1, body.size).map { cleanBullet(it) }.filter { it.isNotBlank() }
            return SlideLayout.TwoCol(title, lh, lb, rh, rb, notes = notesText)
        }

        // 5. Check Horizontal Process / Timeline Steps (::steps)
        val stepsIdx = body.indexOfFirst { it.equals("::steps", true) }
        if (stepsIdx >= 0) {
            val subtitle = body.take(stepsIdx).firstOrNull()?.removePrefix("## ")?.removePrefix("> ")?.trim().orEmpty()
            val stepItems = body.drop(stepsIdx + 1).mapNotNull { rawLine ->
                val cleaned = cleanBullet(rawLine)
                if (cleaned.isBlank()) return@mapNotNull null
                val pipeParts = cleaned.split("|", limit = 2)
                if (pipeParts.size == 2) {
                    pipeParts[0].trim() to pipeParts[1].trim()
                } else {
                    val colonParts = cleaned.split(Regex("""\s*[:–—-]\s+"""), limit = 2)
                    if (colonParts.size == 2) colonParts[0].replace("**", "").trim() to colonParts[1].trim()
                    else cleaned.replace("**", "").trim() to ""
                }
            }.take(5)
            if (stepItems.size >= 2) {
                return SlideLayout.StepsSlide(title, subtitle, stepItems, notes = notesText)
            }
        }

        // 6. Check Image slide (`![caption](file.png)`)
        val imgRegex = Regex("""^!\[([^\]]*)\]\(([^)]+)\)$""")
        val imgLine = body.firstOrNull { imgRegex.matches(it) }
        if (imgLine != null) {
            val m = imgRegex.find(imgLine)!!
            val caption = m.groupValues[1].trim()
            val path = m.groupValues[2].trim()
            val remain = body.filter { it != imgLine }
            val sub = remain.firstOrNull()?.takeIf { it.startsWith("## ") || it.startsWith("> ") }
                ?.removePrefix("## ")?.removePrefix("> ")?.trim().orEmpty()
            val bullets = (if (sub.isNotEmpty()) remain.drop(1) else remain).map { cleanBullet(it) }.filter { it.isNotBlank() }
            return SlideLayout.ImageSlide(title, sub, path, caption, bullets, notes = notesText)
        }

        // 7. Cover / Closing
        val hasBullets = body.any { it.startsWith("- ") || it.startsWith("* ") || it.matches(Regex("""^\d+\.\s+.*""")) }
        if (isCoverTag || ((index == 0 || index == total - 1) && !hasBullets && body.size <= 3)) {
            val sub = body.joinToString("\n") { it.removePrefix("## ").removePrefix("> ").trim() }
            return SlideLayout.Cover(title, sub, defaultFooter, notes = notesText)
        }

        // 8. Standard content
        val firstSub = body.firstOrNull()?.takeIf { it.startsWith("## ") || it.startsWith("> ") }
            ?.removePrefix("## ")?.removePrefix("> ")?.trim().orEmpty()
        val bulletsSrc = if (firstSub.isNotEmpty()) body.drop(1) else body
        return SlideLayout.Content(
            title = title,
            subtitle = firstSub,
            bullets = bulletsSrc.map { cleanBullet(it) }.filter { it.isNotBlank() },
            notes = notesText,
        )
    }

    private fun cleanBullet(raw: String): String =
        raw.trim().removePrefix("- ").removePrefix("* ").replace(Regex("""^\d+\.\s+"""), "").trim()

    private fun renderSlideXml(
        num: Int,
        total: Int,
        layout: SlideLayout,
        t: PptxTheme,
        footerLabel: String,
        slideImage: PptxImagePayload? = null,
        chartRelId: String? = null,
    ): String {
        val shapes = StringBuilder()
        var shapeId = 2
        fun nextId(): Int = shapeId++

        when (layout) {
            is SlideLayout.Cover -> {
                // Soft decorative geometry on top-right
                shapes.append(ellipseShape(nextId(), "DecorCircle1", 9200000, -1200000, 4600000, 4600000, t.accentHex, alphaPct = 18))
                shapes.append(ellipseShape(nextId(), "DecorCircle2", 10200000, 3800000, 3200000, 3200000, t.secondaryAccentHex, alphaPct = 14))
                shapes.append(rectShape(nextId(), "AccentStripe", 0, 0, 260000, 6858000, t.accentHex, null))
                shapes.append(rectShape(nextId(), "CenterLine", 1200000, 3950000, 2400000, 65000, t.accentHex, null, rounded = true))
                shapes.append(
                    textShape(
                        id = nextId(),
                        name = "CoverTitle",
                        x = 1200000, y = 1700000, cx = 9200000, cy = 2050000,
                        paragraphsXml = richParagraphs(listOf(layout.title), 4000, t.coverTitleHex, boldDefault = true, align = "l"),
                    ),
                )
                if (layout.subtitle.isNotBlank()) {
                    shapes.append(
                        textShape(
                            id = nextId(),
                            name = "CoverSubtitle",
                            x = 1200000, y = 4200000, cx = 9200000, cy = 1400000,
                            paragraphsXml = richParagraphs(layout.subtitle.lines(), 1900, t.accentSoftHex, boldDefault = false, align = "l"),
                        ),
                    )
                }
                shapes.append(
                    textShape(
                        id = nextId(),
                        name = "CoverFooter",
                        x = 1200000, y = 6150000, cx = 9800000, cy = 400000,
                        paragraphsXml = richParagraphs(listOf("${layout.footer}  •  $num / $total"), 1200, t.mutedHex, boldDefault = false, align = "l"),
                    ),
                )
            }

            is SlideLayout.SectionDivider -> {
                shapes.append(ellipseShape(nextId(), "SectionDecor", 8800000, 1200000, 4800000, 4800000, t.accentHex, alphaPct = 15))
                shapes.append(rectShape(nextId(), "SectionBadge", 1200000, 1650000, 1200000, 640000, t.accentHex, null, rounded = true))
                shapes.append(
                    textShape(
                        nextId(), "SectionNum", 1200000, 1730000, 1200000, 500000,
                        richParagraphs(listOf(layout.sectionNum), 2600, "FFFFFF", boldDefault = true, align = "ctr"),
                    ),
                )
                shapes.append(
                    textShape(
                        nextId(), "SectionTitle", 1200000, 2500000, 9600000, 1600000,
                        richParagraphs(listOf(layout.title), 3600, t.coverTitleHex, boldDefault = true, align = "l"),
                    ),
                )
                if (layout.subtitle.isNotBlank()) {
                    shapes.append(
                        textShape(
                            nextId(), "SectionSubtitle", 1200000, 4200000, 9200000, 1200000,
                            richParagraphs(layout.subtitle.lines(), 1800, t.accentSoftHex, boldDefault = false, align = "l"),
                        ),
                    )
                }
                shapes.append(
                    textShape(
                        nextId(), "CoverFooter", 1200000, 6150000, 9800000, 400000,
                        richParagraphs(listOf("$footerLabel  •  $num / $total"), 1200, t.mutedHex, boldDefault = false, align = "l"),
                    ),
                )
            }

            is SlideLayout.QuoteSlide -> {
                shapes.append(headerBar(nextId(), nextId(), layout.title, "", t))
                shapes.append(rectShape(nextId(), "QuoteCard", 900000, 1680000, 10392000, 4150000, t.cardFillHex, t.cardBorderHex, rounded = true))
                shapes.append(rectShape(nextId(), "QuoteBar", 900000, 1680000, 140000, 4150000, t.accentHex, null))
                shapes.append(
                    textShape(
                        nextId(), "QuoteMark", 1320000, 1850000, 900000, 900000,
                        richParagraphs(listOf("“"), 5200, t.accentHex, boldDefault = true),
                    ),
                )
                shapes.append(
                    textShape(
                        nextId(), "QuoteBody", 1450000, 2550000, 9350000, 2200000,
                        richParagraphs(listOf(layout.quote), 2400, t.titleHex, boldDefault = false, align = "l"),
                    ),
                )
                if (layout.author.isNotBlank()) {
                    shapes.append(
                        textShape(
                            nextId(), "QuoteAuthor", 1450000, 5000000, 9350000, 500000,
                            richParagraphs(listOf("— ${layout.author}"), 1600, t.accentHex, boldDefault = true, align = "r"),
                        ),
                    )
                }
                shapes.append(footerShape(nextId(), footerLabel, num, total, t))
            }

            is SlideLayout.TwoCol -> {
                shapes.append(headerBar(nextId(), nextId(), layout.title, "", t))
                shapes.append(rectShape(nextId(), "LeftCard", 600000, 1450000, 5350000, 4700000, t.cardFillHex, t.cardBorderHex, rounded = true))
                shapes.append(rectShape(nextId(), "LeftTopBar", 600000, 1450000, 5350000, 90000, t.accentHex, null))
                if (layout.leftHeading.isNotBlank()) {
                    shapes.append(
                        textShape(
                            nextId(), "LeftTitle", 820000, 1650000, 4900000, 520000,
                            richParagraphs(listOf(layout.leftHeading), 2000, t.accentHex, boldDefault = true),
                        ),
                    )
                }
                val lStartY = if (layout.leftHeading.isNotBlank()) 2220000L else 1700000L
                shapes.append(
                    textShape(
                        nextId(), "LeftBody", 820000, lStartY, 4900000, 3800000,
                        bulletParagraphs(layout.leftBullets, 1600, t.bodyHex, t.accentHex),
                    ),
                )
                shapes.append(rectShape(nextId(), "RightCard", 6242000, 1450000, 5350000, 4700000, t.cardFillHex, t.cardBorderHex, rounded = true))
                shapes.append(rectShape(nextId(), "RightTopBar", 6242000, 1450000, 5350000, 90000, t.secondaryAccentHex, null))
                if (layout.rightHeading.isNotBlank()) {
                    shapes.append(
                        textShape(
                            nextId(), "RightTitle", 6462000, 1650000, 4900000, 520000,
                            richParagraphs(listOf(layout.rightHeading), 2000, t.secondaryAccentHex, boldDefault = true),
                        ),
                    )
                }
                val rStartY = if (layout.rightHeading.isNotBlank()) 2220000L else 1700000L
                shapes.append(
                    textShape(
                        nextId(), "RightBody", 6462000, rStartY, 4900000, 3800000,
                        bulletParagraphs(layout.rightBullets, 1600, t.bodyHex, t.secondaryAccentHex),
                    ),
                )
                shapes.append(footerShape(nextId(), footerLabel, num, total, t))
            }

            is SlideLayout.BentoGrid -> {
                shapes.append(headerBar(nextId(), nextId(), layout.title, layout.subtitle, t))
                val startY = if (layout.subtitle.isNotBlank()) 1650000L else 1420000L
                val totalH = 6180000L - startY
                val cards = layout.cards.take(4)
                val paletteCycle = listOf(t.accentHex, t.secondaryAccentHex, t.accentHex, t.secondaryAccentHex)
                if (cards.size <= 3) {
                    val gap = 220000L
                    val totalW = 10992000L
                    val cardW = (totalW - gap * (cards.size - 1)) / cards.size.coerceAtLeast(1)
                    cards.forEachIndexed { idx, card ->
                        val x = 600000L + idx * (cardW + gap)
                        val accent = paletteCycle[idx % paletteCycle.size]
                        shapes.append(rectShape(nextId(), "BentoCard$idx", x, startY, cardW, totalH, t.cardFillHex, t.cardBorderHex, rounded = true))
                        shapes.append(rectShape(nextId(), "BentoBar$idx", x, startY, cardW, 90000L, accent, null))
                        shapes.append(
                            textShape(
                                nextId(), "BentoTitle$idx", x + 160000L, startY + 180000L, cardW - 320000L, 520000L,
                                richParagraphs(listOf(card.title), 1850, accent, boldDefault = true),
                            ),
                        )
                        shapes.append(
                            textShape(
                                nextId(), "BentoBody$idx", x + 160000L, startY + 720000L, cardW - 320000L, totalH - 840000L,
                                bulletParagraphs(card.bullets, 1450, t.bodyHex, accent),
                            ),
                        )
                    }
                } else {
                    // 2x2 Quadrant Bento Matrix (ideal for SWOT, Matrix, 4 Pillars)
                    val gapX = 240000L
                    val gapY = 200000L
                    val cardW = (10992000L - gapX) / 2L
                    val cardH = (totalH - gapY) / 2L
                    cards.forEachIndexed { idx, card ->
                        val col = idx % 2
                        val row = idx / 2
                        val x = 600000L + col * (cardW + gapX)
                        val y = startY + row * (cardH + gapY)
                        val accent = paletteCycle[idx % paletteCycle.size]
                        shapes.append(rectShape(nextId(), "BentoCard$idx", x, y, cardW, cardH, t.cardFillHex, t.cardBorderHex, rounded = true))
                        shapes.append(rectShape(nextId(), "BentoBar$idx", x, y, cardW, 75000L, accent, null))
                        shapes.append(
                            textShape(
                                nextId(), "BentoTitle$idx", x + 160000L, y + 130000L, cardW - 320000L, 420000L,
                                richParagraphs(listOf(card.title), 1700, accent, boldDefault = true),
                            ),
                        )
                        shapes.append(
                            textShape(
                                nextId(), "BentoBody$idx", x + 160000L, y + 560000L, cardW - 320000L, cardH - 640000L,
                                bulletParagraphs(card.bullets, 1350, t.bodyHex, accent),
                            ),
                        )
                    }
                }
                shapes.append(footerShape(nextId(), footerLabel, num, total, t))
            }

            is SlideLayout.Kpi -> {
                shapes.append(headerBar(nextId(), nextId(), layout.title, "", t))
                val count = layout.kpis.size.coerceIn(1, 4)
                val gap = 260000L
                val totalW = 10992000L
                val cardW = (totalW - gap * (count - 1)) / count
                layout.kpis.take(count).forEachIndexed { idx, (value, label) ->
                    val x = 600000L + idx * (cardW + gap)
                    val accent = if (idx % 2 == 0) t.accentHex else t.secondaryAccentHex
                    shapes.append(rectShape(nextId(), "KpiCard$idx", x, 1600000, cardW, 2400000, t.cardFillHex, t.cardBorderHex, rounded = true))
                    shapes.append(rectShape(nextId(), "KpiAccent$idx", x, 1600000, cardW, 95000, accent, null))
                    shapes.append(
                        textShape(
                            nextId(), "KpiVal$idx", x + 140000, 1950000, cardW - 280000, 950000,
                            richParagraphs(listOf(value), 3400, accent, boldDefault = true, align = "ctr"),
                        ),
                    )
                    shapes.append(
                        textShape(
                            nextId(), "KpiLbl$idx", x + 140000, 2980000, cardW - 280000, 820000,
                            richParagraphs(listOf(label), 1500, t.bodyHex, boldDefault = false, align = "ctr"),
                        ),
                    )
                }
                if (layout.bullets.isNotEmpty()) {
                    shapes.append(rectShape(nextId(), "NotesCard", 600000, 4250000, 10992000, 1900000, t.accentSoftHex, t.cardBorderHex, rounded = true))
                    shapes.append(
                        textShape(
                            nextId(), "NotesBody", 820000, 4420000, 10552000, 1600000,
                            bulletParagraphs(layout.bullets, 1550, t.titleHex, t.accentHex),
                        ),
                    )
                }
                shapes.append(footerShape(nextId(), footerLabel, num, total, t))
            }

            is SlideLayout.TableSlide -> {
                shapes.append(headerBar(nextId(), nextId(), layout.title, "", t))
                val tableH = if (layout.bullets.isEmpty()) 4700000L else 3600000L
                shapes.append(nativeTableShape(nextId(), 600000, 1480000, 10992000, tableH, layout.rows, t))
                if (layout.bullets.isNotEmpty()) {
                    shapes.append(
                        textShape(
                            nextId(), "TableNotes", 600000, 5240000, 10992000, 950000,
                            bulletParagraphs(layout.bullets, 1450, t.bodyHex, t.accentHex),
                        ),
                    )
                }
                shapes.append(footerShape(nextId(), footerLabel, num, total, t))
            }

            is SlideLayout.ChartSlide -> {
                shapes.append(headerBar(nextId(), nextId(), layout.title, layout.subtitle, t))
                val bodyY = if (layout.subtitle.isNotBlank()) 1650000L else 1420000L
                val bodyH = 6200000L - bodyY
                if (layout.insights.isNotEmpty() && chartRelId != null) {
                    shapes.append(rectShape(nextId(), "ChartCard", 600000, bodyY, 6800000, bodyH, t.cardFillHex, t.cardBorderHex, rounded = true))
                    shapes.append(chartGraphicFrame(nextId(), chartRelId, 740000, bodyY + 120000, 6520000, bodyH - 240000))
                    shapes.append(rectShape(nextId(), "InsightsCard", 7640000, bodyY, 3952000, bodyH, t.accentSoftHex, t.cardBorderHex, rounded = true))
                    shapes.append(rectShape(nextId(), "InsightsBar", 7640000, bodyY, 3952000, 85000, t.accentHex, null))
                    shapes.append(
                        textShape(
                            nextId(), "InsightsTitle", 7840000, bodyY + 160000, 3552000, 420000,
                            richParagraphs(listOf("Điểm nổi bật"), 1800, t.accentHex, boldDefault = true),
                        ),
                    )
                    shapes.append(
                        textShape(
                            nextId(), "InsightsBody", 7840000, bodyY + 620000, 3552000, bodyH - 760000,
                            bulletParagraphs(layout.insights, 1450, t.titleHex, t.accentHex),
                        ),
                    )
                } else if (chartRelId != null) {
                    shapes.append(rectShape(nextId(), "ChartCard", 600000, bodyY, 10992000, bodyH, t.cardFillHex, t.cardBorderHex, rounded = true))
                    shapes.append(chartGraphicFrame(nextId(), chartRelId, 820000, bodyY + 120000, 10552000, bodyH - 240000))
                }
                shapes.append(footerShape(nextId(), footerLabel, num, total, t))
            }

            is SlideLayout.Content -> {
                shapes.append(headerBar(nextId(), nextId(), layout.title, layout.subtitle, t))
                val bodyY = if (layout.subtitle.isNotBlank()) 1650000L else 1420000L
                val bodyH = 6200000L - bodyY
                shapes.append(rectShape(nextId(), "ContentCard", 600000, bodyY, 10992000, bodyH, t.cardFillHex, t.cardBorderHex, rounded = true))
                shapes.append(rectShape(nextId(), "ContentLeftAccent", 600000, bodyY, 90000, bodyH, t.accentHex, null))
                shapes.append(
                    textShape(
                        nextId(), "ContentBody", 900000, bodyY + 220000, 10400000, bodyH - 400000,
                        bulletParagraphs(layout.bullets, 1800, t.bodyHex, t.accentHex),
                    ),
                )
                shapes.append(footerShape(nextId(), footerLabel, num, total, t))
            }

            is SlideLayout.ImageSlide -> {
                shapes.append(headerBar(nextId(), nextId(), layout.title, layout.subtitle, t))
                val bodyY = if (layout.subtitle.isNotBlank()) 1650000L else 1420000L
                val bodyH = 6200000L - bodyY
                if (layout.bullets.isNotEmpty()) {
                    shapes.append(rectShape(nextId(), "LeftCard", 600000, bodyY, 5350000, bodyH, t.cardFillHex, t.cardBorderHex, rounded = true))
                    shapes.append(
                        textShape(
                            nextId(), "LeftBody", 820000, bodyY + 200000, 4900000, bodyH - 360000,
                            bulletParagraphs(layout.bullets, 1600, t.bodyHex, t.accentHex),
                        ),
                    )
                    shapes.append(rectShape(nextId(), "RightImgCard", 6242000, bodyY, 5350000, bodyH, t.cardFillHex, t.cardBorderHex, rounded = true))
                    if (slideImage != null) {
                        val capH = if (layout.caption.isNotBlank()) 420000L else 0L
                        val maxW = 4950000L
                        val maxH = (bodyH - 360000L - capH).coerceAtLeast(1_000_000L)
                        val (cx, cy) = fitBoxEmu(slideImage.widthPx, slideImage.heightPx, maxW, maxH)
                        val imgX = 6242000L + (5350000L - cx) / 2L
                        val imgY = bodyY + 180000L + (maxH - cy) / 2L
                        shapes.append(pictureShape(nextId(), layout.imagePath, "rIdImg1", imgX, imgY, cx, cy))
                    } else {
                        shapes.append(
                            textShape(
                                nextId(), "ImgFallback", 6462000, bodyY + 1400000, 4900000, 1200000,
                                richParagraphs(listOf("[Hình ảnh: ${layout.imagePath}]"), 1500, t.mutedHex, boldDefault = false, align = "ctr"),
                            ),
                        )
                    }
                    if (layout.caption.isNotBlank()) {
                        shapes.append(
                            textShape(
                                nextId(), "ImgCaption", 6362000, bodyY + bodyH - 420000L, 5110000, 360000,
                                richParagraphs(listOf(layout.caption), 1200, t.mutedHex, boldDefault = false, align = "ctr"),
                            ),
                        )
                    }
                } else {
                    shapes.append(rectShape(nextId(), "ImageCard", 600000, bodyY, 10992000, bodyH, t.cardFillHex, t.cardBorderHex, rounded = true))
                    if (slideImage != null) {
                        val capH = if (layout.caption.isNotBlank()) 440000L else 0L
                        val maxW = 10400000L
                        val maxH = (bodyH - 340000L - capH).coerceAtLeast(1_200_000L)
                        val (cx, cy) = fitBoxEmu(slideImage.widthPx, slideImage.heightPx, maxW, maxH)
                        val imgX = 600000L + (10992000L - cx) / 2L
                        val imgY = bodyY + 160000L + (maxH - cy) / 2L
                        shapes.append(pictureShape(nextId(), layout.imagePath, "rIdImg1", imgX, imgY, cx, cy))
                    } else {
                        shapes.append(
                            textShape(
                                nextId(), "ImgFallback", 900000, bodyY + 1400000, 10392000, 1200000,
                                richParagraphs(listOf("[Hình ảnh: ${layout.imagePath}]"), 1800, t.mutedHex, boldDefault = false, align = "ctr"),
                            ),
                        )
                    }
                    if (layout.caption.isNotBlank()) {
                        shapes.append(
                            textShape(
                                nextId(), "ImgCaption", 900000, bodyY + bodyH - 440000L, 10392000, 360000,
                                richParagraphs(listOf(layout.caption), 1300, t.mutedHex, boldDefault = false, align = "ctr"),
                            ),
                        )
                    }
                }
                shapes.append(footerShape(nextId(), footerLabel, num, total, t))
            }

            is SlideLayout.StepsSlide -> {
                shapes.append(headerBar(nextId(), nextId(), layout.title, layout.subtitle, t))
                val count = layout.steps.size.coerceIn(2, 5)
                val gap = 200000L
                val totalW = 10992000L
                val cardW = (totalW - gap * (count - 1)) / count
                val startY = if (layout.subtitle.isNotBlank()) 1820000L else 1580000L
                val cardH = 6100000L - startY
                shapes.append(rectShape(nextId(), "StepTrack", 600000L + cardW / 2, startY + 340000L, totalW - cardW, 50000L, t.accentSoftHex, null))
                layout.steps.take(count).forEachIndexed { idx, (stepTitle, stepDesc) ->
                    val x = 600000L + idx * (cardW + gap)
                    val badgeColor = if (idx % 2 == 0) t.accentHex else t.secondaryAccentHex
                    shapes.append(rectShape(nextId(), "StepCard$idx", x, startY + 620000L, cardW, cardH - 620000L, t.cardFillHex, t.cardBorderHex, rounded = true))
                    shapes.append(rectShape(nextId(), "StepBadge$idx", x + (cardW - 680000L) / 2, startY, 680000L, 680000L, badgeColor, null, rounded = true))
                    shapes.append(
                        textShape(
                            nextId(), "StepNum$idx", x + (cardW - 680000L) / 2, startY + 120000L, 680000L, 450000L,
                            richParagraphs(listOf(String.format("%02d", idx + 1)), 2200, "FFFFFF", boldDefault = true, align = "ctr"),
                        ),
                    )
                    shapes.append(
                        textShape(
                            nextId(), "StepTitle$idx", x + 120000L, startY + 840000L, cardW - 240000L, 760000L,
                            richParagraphs(listOf(stepTitle), 1700, t.titleHex, boldDefault = true, align = "ctr"),
                        ),
                    )
                    if (stepDesc.isNotBlank()) {
                        shapes.append(
                            textShape(
                                nextId(), "StepDesc$idx", x + 120000L, startY + 1650000L, cardW - 240000L, cardH - 1800000L,
                                richParagraphs(listOf(stepDesc), 1350, t.bodyHex, boldDefault = false, align = "ctr"),
                            ),
                        )
                    }
                }
                shapes.append(footerShape(nextId(), footerLabel, num, total, t))
            }
        }

        val slideBg = if (layout is SlideLayout.Cover || layout is SlideLayout.SectionDivider) t.coverBgHex else t.bgHex
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sld xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
  <p:cSld>
    <p:bg><p:bgPr><a:solidFill><a:srgbClr val="$slideBg"/></a:solidFill><a:effectLst/></p:bgPr></p:bg>
    <p:spTree>
      <p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>
      <p:grpSpPr/>
      $shapes
    </p:spTree>
  </p:cSld>
</p:sld>"""
    }

    private fun buildNotesSlideXml(notesText: String): String {
        val paras = notesText.lines().joinToString("") { line ->
            """<a:p><a:r><a:rPr lang="vi-VN" sz="1200"/><a:t>${xmlEscape(line)}</a:t></a:r></a:p>"""
        }.ifBlank { "<a:p/>" }
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:notes xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
  <p:cSld>
    <p:spTree>
      <p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>
      <p:grpSpPr/>
      <p:sp>
        <p:nvSpPr><p:cNvPr id="2" name="Notes"/><p:cNvSpPr txBox="1"/><p:nvPr><p:ph type="body" idx="1"/></p:nvPr></p:nvSpPr>
        <p:spPr/>
        <p:txBody><a:bodyPr/><a:lstStyle/>$paras</p:txBody>
      </p:sp>
    </p:spTree>
  </p:cSld>
</p:notes>"""
    }

    private fun buildSlideChartXml(layout: SlideLayout.ChartSlide, t: PptxTheme): String {
        val catPts = layout.categories.mapIndexed { idx, cat ->
            """<c:pt idx="$idx"><c:v>${xmlEscape(cat)}</c:v></c:pt>"""
        }.joinToString("")
        val valPts = layout.values.mapIndexed { idx, v ->
            """<c:pt idx="$idx"><c:v>$v</c:v></c:pt>"""
        }.joinToString("")

        val isPieLike = layout.chartType in setOf("pie", "doughnut")
        val spPr = if (!isPieLike) """<c:spPr><a:solidFill><a:srgbClr val="${t.accentHex}"/></a:solidFill></c:spPr>""" else ""
        val serXml = """<c:ser><c:idx val="0"/><c:order val="0"/><c:tx><c:v>${xmlEscape(layout.seriesName)}</c:v></c:tx>$spPr<c:cat><c:strLit><c:ptCount val="${layout.categories.size}"/>$catPts</c:strLit></c:cat><c:val><c:numLit><c:formatCode>General</c:formatCode><c:ptCount val="${layout.values.size}"/>$valPts</c:numLit></c:val></c:ser>"""
        val dLbls = """<c:dLbls><c:showVal val="1"/><c:showCatName val="0"/><c:showSerName val="0"/></c:dLbls>"""
        val axes = """<c:catAx><c:axId val="1"/><c:scaling><c:orientation val="minMax"/></c:scaling><c:axPos val="b"/><c:crossAx val="2"/></c:catAx><c:valAx><c:axId val="2"/><c:scaling><c:orientation val="minMax"/></c:scaling><c:majorGridlines/><c:axPos val="l"/><c:crossAx val="1"/></c:valAx>"""

        val plotBody = when (layout.chartType) {
            "line" -> """<c:lineChart><c:grouping val="standard"/>$serXml$dLbls<c:axId val="1"/><c:axId val="2"/></c:lineChart>$axes"""
            "area" -> """<c:areaChart><c:grouping val="standard"/>$serXml$dLbls<c:axId val="1"/><c:axId val="2"/></c:areaChart>$axes"""
            "pie" -> """<c:pieChart><c:varyColors val="1"/>$serXml$dLbls</c:pieChart>"""
            "doughnut" -> """<c:doughnutChart><c:varyColors val="1"/>$serXml$dLbls<c:holeSize val="55"/></c:doughnutChart>"""
            "hbar" -> """<c:barChart><c:barDir val="bar"/><c:grouping val="clustered"/>$serXml$dLbls<c:axId val="1"/><c:axId val="2"/></c:barChart>$axes"""
            else -> """<c:barChart><c:barDir val="col"/><c:grouping val="clustered"/>$serXml$dLbls<c:axId val="1"/><c:axId val="2"/></c:barChart>$axes"""
        }

        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<c:chartSpace xmlns:c="http://schemas.openxmlformats.org/drawingml/2006/chart" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
  <c:chart>
    <c:title><c:tx><c:rich><a:bodyPr/><a:lstStyle/><a:p><a:r><a:t>${xmlEscape(layout.seriesName)}</a:t></a:r></a:p></c:rich></c:tx></c:title>
    <c:plotArea><c:layout/>$plotBody</c:plotArea>
    <c:legend><c:legendPos val="b"/></c:legend>
  </c:chart>
</c:chartSpace>"""
    }

    private fun chartGraphicFrame(
        id: Int,
        relId: String,
        x: Long,
        y: Long,
        cx: Long,
        cy: Long,
    ): String = """<p:graphicFrame>
  <p:nvGraphicFramePr><p:cNvPr id="$id" name="Chart"/><p:cNvGraphicFramePr><a:graphicFrameLocks noGrp="1"/></p:cNvGraphicFramePr><p:nvPr/></p:nvGraphicFramePr>
  <p:xfrm><a:off x="$x" y="$y"/><a:ext cx="$cx" cy="$cy"/></p:xfrm>
  <a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/chart">
    <c:chart xmlns:c="http://schemas.openxmlformats.org/drawingml/2006/chart" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" r:id="$relId"/>
  </a:graphicData></a:graphic>
</p:graphicFrame>"""

    private fun headerBar(accentId: Int, titleId: Int, title: String, subtitle: String, t: PptxTheme): String {
        val bar = rectShape(accentId, "TopAccent", 0, 0, 12192000, 110000, t.accentHex, null)
        val subXml = if (subtitle.isNotBlank()) {
            """<a:p><a:pPr marL="0"/><a:r><a:rPr lang="vi-VN" sz="1500"><a:solidFill><a:srgbClr val="${t.mutedHex}"/></a:solidFill></a:rPr><a:t>${xmlEscape(subtitle)}</a:t></a:r></a:p>"""
        } else {
            ""
        }
        val titleShape = textShape(
            id = titleId,
            name = "SlideTitle",
            x = 600000, y = 300000, cx = 10992000, cy = if (subtitle.isNotBlank()) 1150000 else 920000,
            paragraphsXml = richParagraphs(listOf(title), 2800, t.titleHex, boldDefault = true) + subXml,
        )
        return bar + titleShape
    }

    private fun footerShape(id: Int, footerLabel: String, num: Int, total: Int, t: PptxTheme): String =
        textShape(
            id = id,
            name = "Footer",
            x = 600000, y = 6360000, cx = 10992000, cy = 340000,
            paragraphsXml = richParagraphs(listOf("$footerLabel    |    $num / $total"), 1100, t.mutedHex, boldDefault = false, align = "r"),
        )

    private fun ellipseShape(
        id: Int,
        name: String,
        x: Long,
        y: Long,
        cx: Long,
        cy: Long,
        fillHex: String,
        alphaPct: Int = 20,
    ): String {
        val alpha = (alphaPct.coerceIn(5, 100) * 1000)
        return """<p:sp>
  <p:nvSpPr><p:cNvPr id="$id" name="${xmlEscape(name)}"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr>
  <p:spPr>
    <a:xfrm><a:off x="$x" y="$y"/><a:ext cx="$cx" cy="$cy"/></a:xfrm>
    <a:prstGeom prst="ellipse"><a:avLst/></a:prstGeom>
    <a:solidFill><a:srgbClr val="$fillHex"><a:alpha val="$alpha"/></a:srgbClr></a:solidFill>
    <a:ln><a:noFill/></a:ln>
  </p:spPr>
</p:sp>"""
    }

    private fun rectShape(
        id: Int,
        name: String,
        x: Long,
        y: Long,
        cx: Long,
        cy: Long,
        fillHex: String,
        borderHex: String?,
        rounded: Boolean = false,
    ): String {
        val geom = if (rounded) "roundRect" else "rect"
        val avLst = if (rounded) """<a:avLst><a:gd name="adj" fmla="val 4500"/></a:avLst>""" else "<a:avLst/>"
        val ln = if (borderHex != null) {
            """<a:ln w="12700"><a:solidFill><a:srgbClr val="$borderHex"/></a:solidFill></a:ln>"""
        } else {
            """<a:ln><a:noFill/></a:ln>"""
        }
        return """<p:sp>
  <p:nvSpPr><p:cNvPr id="$id" name="${xmlEscape(name)}"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr>
  <p:spPr>
    <a:xfrm><a:off x="$x" y="$y"/><a:ext cx="$cx" cy="$cy"/></a:xfrm>
    <a:prstGeom prst="$geom">$avLst</a:prstGeom>
    <a:solidFill><a:srgbClr val="$fillHex"/></a:solidFill>
    $ln
  </p:spPr>
</p:sp>"""
    }

    private fun textShape(
        id: Int,
        name: String,
        x: Long,
        y: Long,
        cx: Long,
        cy: Long,
        paragraphsXml: String,
    ): String = """<p:sp>
  <p:nvSpPr><p:cNvPr id="$id" name="${xmlEscape(name)}"/><p:cNvSpPr txBox="1"/><p:nvPr/></p:nvSpPr>
  <p:spPr>
    <a:xfrm><a:off x="$x" y="$y"/><a:ext cx="$cx" cy="$cy"/></a:xfrm>
    <a:prstGeom prst="rect"><a:avLst/></a:prstGeom>
    <a:noFill/>
  </p:spPr>
  <p:txBody><a:bodyPr wrap="square" lIns="60000" tIns="40000" rIns="60000" bIns="40000"/><a:lstStyle/>$paragraphsXml</p:txBody>
</p:sp>"""

    private fun fitBoxEmu(widthPx: Int, heightPx: Int, maxW: Long, maxH: Long): Pair<Long, Long> {
        val aspect = widthPx.coerceAtLeast(1).toDouble() / heightPx.coerceAtLeast(1).toDouble()
        var w = maxW
        var h = (w / aspect).toLong()
        if (h > maxH) {
            h = maxH
            w = (h * aspect).toLong()
        }
        return w.coerceAtLeast(360_000L) to h.coerceAtLeast(360_000L)
    }

    private fun pictureShape(
        id: Int,
        name: String,
        rId: String,
        x: Long,
        y: Long,
        cx: Long,
        cy: Long,
    ): String = """<p:pic>
  <p:nvPicPr><p:cNvPr id="$id" name="${xmlEscape(name)}"/><p:cNvPicPr><a:picLocks noChangeAspect="1"/></p:cNvPicPr><p:nvPr/></p:nvPicPr>
  <p:blipFill><a:blip r:embed="$rId"/><a:stretch><a:fillRect/></a:stretch></p:blipFill>
  <p:spPr><a:xfrm><a:off x="$x" y="$y"/><a:ext cx="$cx" cy="$cy"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr>
</p:pic>"""

    private fun nativeTableShape(
        id: Int,
        x: Long,
        y: Long,
        cx: Long,
        cy: Long,
        rows: List<List<String>>,
        t: PptxTheme,
    ): String {
        val colCount = rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
        val colW = cx / colCount
        val rowH = (cy / rows.size.coerceAtLeast(1)).coerceIn(380000, 680000)
        val gridCols = (0 until colCount).joinToString("") { """<a:gridCol w="$colW"/>""" }
        val trXml = rows.mapIndexed { rIdx, row ->
            val isHeader = rIdx == 0
            val fill = when {
                isHeader -> t.accentHex
                rIdx % 2 == 1 -> t.cardFillHex
                else -> t.accentSoftHex
            }
            val textHex = if (isHeader) "FFFFFF" else t.bodyHex
            val cells = (0 until colCount).joinToString("") { cIdx ->
                val valText = row.getOrElse(cIdx) { "" }.replace("**", "")
                val boldAttr = if (isHeader) """ b="1"""" else ""
                """<a:tc>
  <a:txBody><a:bodyPr/><a:lstStyle/><a:p><a:r><a:rPr lang="vi-VN" sz="1400"$boldAttr><a:solidFill><a:srgbClr val="$textHex"/></a:solidFill></a:rPr><a:t>${xmlEscape(valText)}</a:t></a:r></a:p></a:txBody>
  <a:tcPr marL="91440" marR="91440" marT="45720" marB="45720">
    <a:lnL w="6350"><a:solidFill><a:srgbClr val="${t.cardBorderHex}"/></a:solidFill></a:lnL>
    <a:lnR w="6350"><a:solidFill><a:srgbClr val="${t.cardBorderHex}"/></a:solidFill></a:lnR>
    <a:lnT w="6350"><a:solidFill><a:srgbClr val="${t.cardBorderHex}"/></a:solidFill></a:lnT>
    <a:lnB w="6350"><a:solidFill><a:srgbClr val="${t.cardBorderHex}"/></a:solidFill></a:lnB>
    <a:solidFill><a:srgbClr val="$fill"/></a:solidFill>
  </a:tcPr>
</a:tc>"""
            }
            """<a:tr h="$rowH">$cells</a:tr>"""
        }.joinToString("")

        return """<p:graphicFrame>
  <p:nvGraphicFramePr><p:cNvPr id="$id" name="Table"/><p:cNvGraphicFramePr><a:graphicFrameLocks noGrp="1"/></p:cNvGraphicFramePr><p:nvPr/></p:nvGraphicFramePr>
  <p:xfrm><a:off x="$x" y="$y"/><a:ext cx="$cx" cy="$cy"/></p:xfrm>
  <a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/table">
    <a:tbl><a:tblPr firstRow="1" bandRow="1"/><a:tblGrid>$gridCols</a:tblGrid>$trXml</a:tbl>
  </a:graphicData></a:graphic>
</p:graphicFrame>"""
    }

    private fun richParagraphs(
        lines: List<String>,
        sizeHundredths: Int,
        hexColor: String,
        boldDefault: Boolean,
        align: String = "l",
    ): String {
        if (lines.isEmpty()) return "<a:p/>"
        return lines.joinToString("") { line ->
            val runs = parseRichRuns(line, boldDefault).joinToString("") { seg ->
                val bAttr = if (seg.bold) """ b="1"""" else ""
                val iAttr = if (seg.italic) """ i="1"""" else ""
                """<a:r><a:rPr lang="vi-VN" sz="$sizeHundredths"$bAttr$iAttr><a:solidFill><a:srgbClr val="$hexColor"/></a:solidFill></a:rPr><a:t>${xmlEscape(seg.text)}</a:t></a:r>"""
            }
            """<a:p><a:pPr algn="$align"><a:spcAft><a:spcPts val="600"/></a:spcAft></a:pPr>$runs</a:p>"""
        }
    }

    private fun bulletParagraphs(
        bullets: List<String>,
        sizeHundredths: Int,
        hexColor: String,
        accentHex: String,
    ): String {
        if (bullets.isEmpty()) return "<a:p/>"
        return bullets.joinToString("") { item ->
            val runs = parseRichRuns("• $item", defaultBold = false).joinToString("") { seg ->
                val bAttr = if (seg.bold) """ b="1"""" else ""
                val iAttr = if (seg.italic) """ i="1"""" else ""
                val runClr = if (seg.bold && seg.text.endsWith(":")) accentHex else hexColor
                """<a:r><a:rPr lang="vi-VN" sz="$sizeHundredths"$bAttr$iAttr><a:solidFill><a:srgbClr val="$runClr"/></a:solidFill></a:rPr><a:t>${xmlEscape(seg.text)}</a:t></a:r>"""
            }
            """<a:p><a:pPr><a:spcAft><a:spcPts val="900"/></a:spcAft></a:pPr>$runs</a:p>"""
        }
    }

    private data class PptxTextSeg(val text: String, val bold: Boolean, val italic: Boolean)

    private fun parseRichRuns(text: String, defaultBold: Boolean): List<PptxTextSeg> {
        val out = mutableListOf<PptxTextSeg>()
        val regex = Regex("""(\*\*[^*]+\*\*|\*[^*]+\*)""")
        var idx = 0
        for (m in regex.findAll(text)) {
            if (m.range.first > idx) {
                out.add(PptxTextSeg(text.substring(idx, m.range.first), defaultBold, false))
            }
            val raw = m.value
            if (raw.startsWith("**")) {
                out.add(PptxTextSeg(raw.removeSurrounding("**"), bold = true, italic = false))
            } else {
                out.add(PptxTextSeg(raw.removeSurrounding("*"), bold = defaultBold, italic = true))
            }
            idx = m.range.last + 1
        }
        if (idx < text.length) {
            out.add(PptxTextSeg(text.substring(idx), defaultBold, false))
        }
        return if (out.isEmpty()) listOf(PptxTextSeg(text, defaultBold, false)) else out
    }

    /**
     * Parses any .pptx file (Pro or standard external) into structured SlidePreviewCard objects
     * so DocumentPreviewDialog can render 16:9 visual cards inside the Android app.
     */
    fun parsePptxForPreview(file: File): List<SlidePreviewCard> {
        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(file.inputStream().buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) entries[entry.name] = zis.readBytes()
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        val slidePaths = entries.keys
            .filter { it.matches(Regex("""ppt/slides/slide\d+\.xml""")) }
            .sortedBy { it.removePrefix("ppt/slides/slide").removeSuffix(".xml").toIntOrNull() ?: 0 }
        if (slidePaths.isEmpty()) return emptyList()

        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        return slidePaths.mapIndexed { idx, path ->
            val slideNumStr = path.removePrefix("ppt/slides/slide").removeSuffix(".xml")
            val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(entries[path]!!))
            val shapes = doc.getElementsByTagNameNS("*", "sp")
            var title = "Slide ${idx + 1}"
            var subtitle = ""
            val bullets = mutableListOf<String>()
            val rightBullets = mutableListOf<String>()
            val kpis = mutableListOf<Pair<String, String>>()
            val tableRows = mutableListOf<List<String>>()
            val bentoMap = linkedMapOf<Int, Pair<String, List<String>>>()
            var quoteBody = ""
            var quoteAuthor = ""
            var layoutHint = "content"
            var detectedBg = ""

            val bgClrs = doc.getElementsByTagNameNS("*", "bg")
            if (bgClrs.length > 0) {
                val srgb = (bgClrs.item(0) as? Element)?.getElementsByTagNameNS("*", "srgbClr")
                if (srgb != null && srgb.length > 0) {
                    detectedBg = (srgb.item(0) as? Element)?.getAttribute("val").orEmpty()
                }
            }
            val themeId = THEMES.values.firstOrNull {
                it.bgHex.equals(detectedBg, true) || it.coverBgHex.equals(detectedBg, true)
            }?.id ?: "navy"

            for (i in 0 until shapes.length) {
                val sp = shapes.item(i) as? Element ?: continue
                val cNvPr = sp.getElementsByTagNameNS("*", "cNvPr").item(0) as? Element
                val name = cNvPr?.getAttribute("name").orEmpty()
                val paras = sp.getElementsByTagNameNS("*", "p")
                val lines = (0 until paras.length).mapNotNull { pi ->
                    val p = paras.item(pi) as? Element ?: return@mapNotNull null
                    val ts = p.getElementsByTagNameNS("*", "t")
                    (0 until ts.length).joinToString("") { ts.item(it).textContent.orEmpty() }.trim().takeIf { it.isNotEmpty() }
                }
                if (lines.isEmpty()) continue
                when {
                    name.contains("CoverTitle", true) -> {
                        title = lines.first()
                        layoutHint = "cover"
                    }
                    name.contains("CoverSubtitle", true) -> subtitle = lines.joinToString("\n")
                    name.contains("SectionNum", true) -> {
                        layoutHint = "section"
                        subtitle = lines.first()
                    }
                    name.contains("SectionTitle", true) -> {
                        layoutHint = "section"
                        title = lines.first()
                    }
                    name.contains("SectionSubtitle", true) -> {
                        subtitle = lines.joinToString("\n")
                    }
                    name.contains("QuoteMark", true) -> layoutHint = "quote"
                    name.contains("QuoteBody", true) -> {
                        layoutHint = "quote"
                        quoteBody = lines.joinToString(" ")
                    }
                    name.contains("QuoteAuthor", true) -> quoteAuthor = lines.first()
                    name.contains("SlideTitle", true) || name == "Title" -> {
                        title = lines.first()
                        if (lines.size > 1) subtitle = lines.drop(1).joinToString(" ")
                    }
                    name.contains("Footer", true) -> Unit
                    name.startsWith("BentoTitle", true) -> {
                        layoutHint = "bento"
                        val bIdx = name.removePrefix("BentoTitle").toIntOrNull() ?: 0
                        val existing = bentoMap[bIdx]
                        bentoMap[bIdx] = lines.first() to (existing?.second ?: emptyList())
                    }
                    name.startsWith("BentoBody", true) -> {
                        layoutHint = "bento"
                        val bIdx = name.removePrefix("BentoBody").toIntOrNull() ?: 0
                        val existing = bentoMap[bIdx]
                        bentoMap[bIdx] = (existing?.first ?: "") to lines
                    }
                    name.contains("InsightsTitle", true) -> Unit
                    name.contains("Right", true) || name.contains("InsightsBody", true) -> {
                        if (!name.contains("InsightsBody", true)) layoutHint = "two_col"
                        rightBullets.addAll(lines)
                    }
                    name.startsWith("KpiVal", true) -> {
                        layoutHint = "kpi"
                        kpis.add(lines.first() to "")
                    }
                    name.startsWith("KpiLbl", true) && kpis.isNotEmpty() -> {
                        val last = kpis.removeAt(kpis.lastIndex)
                        kpis.add(last.first to lines.first())
                    }
                    name.startsWith("StepNum", true) -> layoutHint = "kpi"
                    name.startsWith("StepTitle", true) -> {
                        layoutHint = "kpi"
                        kpis.add(lines.first() to "")
                    }
                    name.startsWith("StepDesc", true) && kpis.isNotEmpty() -> {
                        val last = kpis.removeAt(kpis.lastIndex)
                        kpis.add(last.first to lines.first())
                    }
                    else -> bullets.addAll(lines)
                }
            }

            if (layoutHint == "quote" && quoteBody.isNotBlank()) {
                bullets.clear()
                bullets.add(quoteBody)
                if (quoteAuthor.isNotBlank()) bullets.add(quoteAuthor)
            }

            // Parse native table if present
            val tbls = doc.getElementsByTagNameNS("*", "tbl")
            if (tbls.length > 0) {
                layoutHint = "table"
                val tbl = tbls.item(0) as? Element
                val trs = tbl?.getElementsByTagNameNS("*", "tr")
                if (trs != null) {
                    for (r in 0 until trs.length) {
                        val tr = trs.item(r) as? Element ?: continue
                        val tcs = tr.getElementsByTagNameNS("*", "tc")
                        val rowVals = (0 until tcs.length).map { c ->
                            val tc = tcs.item(c) as? Element
                            val ts = tc?.getElementsByTagNameNS("*", "t")
                            if (ts != null) (0 until ts.length).joinToString("") { ts.item(it).textContent.orEmpty() }.trim() else ""
                        }
                        if (rowVals.isNotEmpty()) tableRows.add(rowVals)
                    }
                }
            }

            // Parse embedded chart or notes via slide rels
            var parsedChart: XlsxChartPreviewData? = null
            var speakerNotes = ""
            val relBytes = entries["ppt/slides/_rels/slide$slideNumStr.xml.rels"]
            if (relBytes != null) {
                val relDoc = factory.newDocumentBuilder().parse(ByteArrayInputStream(relBytes))
                val relNodes = relDoc.getElementsByTagNameNS("*", "Relationship")
                for (r in 0 until relNodes.length) {
                    val relEl = relNodes.item(r) as? Element ?: continue
                    val target = relEl.getAttribute("Target")
                    val resolved = target.replace("../", "ppt/")
                    if (target.contains("charts/chart") && entries.containsKey(resolved)) {
                        parsedChart = parseSlideChartXml(entries[resolved]!!, title)
                        if (parsedChart != null) layoutHint = "chart"
                    } else if (target.contains("notesSlides/notesSlide") && entries.containsKey(resolved)) {
                        val nDoc = factory.newDocumentBuilder().parse(ByteArrayInputStream(entries[resolved]!!))
                        val ps = nDoc.getElementsByTagNameNS("*", "p")
                        speakerNotes = (0 until ps.length).mapNotNull { pi ->
                            val p = ps.item(pi) as? Element ?: return@mapNotNull null
                            val ts = p.getElementsByTagNameNS("*", "t")
                            (0 until ts.length).joinToString("") { ts.item(it).textContent.orEmpty() }.trim().takeIf { it.isNotEmpty() }
                        }.joinToString("\n")
                    }
                }
            }

            val pics = doc.getElementsByTagNameNS("*", "pic")
            if (pics.length > 0 && layoutHint == "content") {
                bullets.add("[Slide chứa ${pics.length} hình ảnh đính kèm]")
            }

            if (layoutHint == "content" && idx == 0 && bullets.isEmpty() && subtitle.isNotBlank()) {
                layoutHint = "cover"
            }

            val bentoCards = bentoMap.entries.sortedBy { it.key }.map { SlideBentoCard(it.value.first, it.value.second) }

            SlidePreviewCard(
                slideNumber = idx + 1,
                title = title,
                subtitle = subtitle,
                layoutHint = layoutHint,
                themeId = themeId,
                bullets = bullets,
                rightBullets = rightBullets,
                kpis = kpis,
                tableRows = tableRows,
                bentoCards = bentoCards,
                chartData = parsedChart,
                speakerNotes = speakerNotes,
            )
        }
    }

    private fun parseSlideChartXml(xmlBytes: ByteArray, slideTitle: String): XlsxChartPreviewData? = runCatching {
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(ByteArrayInputStream(xmlBytes))
        val barDirEl = doc.getElementsByTagNameNS("*", "barDir").item(0) as? Element
        val isHorizontalBar = barDirEl?.getAttribute("val").equals("bar", true)
        val chartType = when {
            doc.getElementsByTagNameNS("*", "doughnutChart").length > 0 -> "doughnut"
            doc.getElementsByTagNameNS("*", "pieChart").length > 0 -> "pie"
            doc.getElementsByTagNameNS("*", "areaChart").length > 0 -> "area"
            doc.getElementsByTagNameNS("*", "lineChart").length > 0 -> "line"
            isHorizontalBar -> "hbar"
            else -> "bar"
        }
        val ser = doc.getElementsByTagNameNS("*", "ser").item(0) as? Element ?: return@runCatching null
        val serName = ser.getElementsByTagNameNS("*", "tx").item(0)?.let { tx ->
            (tx as Element).getElementsByTagNameNS("*", "v").item(0)?.textContent?.trim()
        }.orEmpty().ifBlank { slideTitle }

        val catNode = ser.getElementsByTagNameNS("*", "cat").item(0) as? Element
        val valNode = ser.getElementsByTagNameNS("*", "val").item(0) as? Element
        val cats = catNode?.getElementsByTagNameNS("*", "v")?.let { nl ->
            (0 until nl.length).map { nl.item(it).textContent.orEmpty() }
        }.orEmpty()
        val vals = valNode?.getElementsByTagNameNS("*", "v")?.let { nl ->
            (0 until nl.length).map { nl.item(it).textContent.orEmpty().toDoubleOrNull() ?: 0.0 }
        }.orEmpty()
        if (vals.isEmpty()) return@runCatching null
        XlsxChartPreviewData(
            sheetName = "Slide",
            chartType = chartType,
            title = slideTitle,
            seriesName = serName,
            categories = cats.ifEmpty { vals.indices.map { "#${it + 1}" } },
            values = vals,
        )
    }.getOrNull()

    private sealed class SlideArchiveSlot {
        data class Existing(
            val origSlideNum: Int,
            val slideBytes: ByteArray,
            val relsBytes: ByteArray?,
        ) : SlideArchiveSlot()

        data class Fresh(
            val markdownBlock: String,
        ) : SlideArchiveSlot()
    }

    fun addOrUpdateSlide(
        pptxFile: File,
        slideMarkdown: String,
        insertAt: Int = -1,
        replaceSlideNumber: Int? = null,
        themeId: String? = null,
        footerLabel: String = "NexoAI Presentation",
        workspaceDir: File? = null,
    ): Int {
        val cleanMd = slideMarkdown.trim().removePrefix("---").removeSuffix("---").trim()
        require(cleanMd.isNotEmpty()) { "Nội dung markdown của slide không được rỗng." }
        require(pptxFile.exists() && pptxFile.isFile) { "Không tìm thấy tệp PPTX: ${pptxFile.name}" }

        val entries = readZipEntries(pptxFile)
        val existingNums = sortedSlideNumbers(entries)
        require(existingNums.isNotEmpty()) { "Tệp PPTX không có slide nào để cập nhật." }

        val slots = existingNums.map<Int, SlideArchiveSlot> { num ->
            SlideArchiveSlot.Existing(
                origSlideNum = num,
                slideBytes = entries.getValue("ppt/slides/slide$num.xml"),
                relsBytes = entries["ppt/slides/_rels/slide$num.xml.rels"],
            )
        }.toMutableList()

        if (replaceSlideNumber != null) {
            require(replaceSlideNumber in 1..slots.size) {
                "Số slide cần thay ($replaceSlideNumber) ngoài phạm vi 1..${slots.size}."
            }
            slots[replaceSlideNumber - 1] = SlideArchiveSlot.Fresh(cleanMd)
        } else {
            val idx = if (insertAt <= 0 || insertAt > slots.size) slots.size else insertAt - 1
            slots.add(idx, SlideArchiveSlot.Fresh(cleanMd))
        }

        val resolvedThemeId = themeId?.lowercase()?.takeIf { it in THEMES }
            ?: runCatching { parsePptxForPreview(pptxFile).firstOrNull()?.themeId }.getOrNull()
            ?: "navy"

        return rebuildPptxArchiveWithSlots(
            pptxFile = pptxFile,
            entries = entries,
            slots = slots,
            theme = THEMES.getValue(resolvedThemeId),
            footerLabel = footerLabel,
            workspaceDir = workspaceDir,
        )
    }

    fun deleteSlide(pptxFile: File, slideNumber: Int): Int {
        require(pptxFile.exists() && pptxFile.isFile) { "Không tìm thấy tệp PPTX: ${pptxFile.name}" }
        val entries = readZipEntries(pptxFile)
        val existingNums = sortedSlideNumbers(entries)
        require(slideNumber in 1..existingNums.size) {
            "Số slide cần xóa ($slideNumber) ngoài phạm vi 1..${existingNums.size}."
        }
        require(existingNums.size > 1) { "Không thể xóa slide cuối cùng của bài thuyết trình." }

        val slots = existingNums.mapIndexedNotNull { idx, num ->
            if (idx + 1 == slideNumber) null
            else SlideArchiveSlot.Existing(
                origSlideNum = num,
                slideBytes = entries.getValue("ppt/slides/slide$num.xml"),
                relsBytes = entries["ppt/slides/_rels/slide$num.xml.rels"],
            )
        }
        return rebuildPptxArchiveWithSlots(
            pptxFile = pptxFile,
            entries = entries,
            slots = slots,
            theme = THEMES.getValue("navy"),
            footerLabel = "NexoAI Presentation",
            workspaceDir = pptxFile.parentFile,
        )
    }

    fun renderSlidesToPng(
        pptxFile: File,
        outDir: File,
        prefix: String = "slide",
        widthPx: Int = 1280,
        startSlide: Int = 1,
        endSlide: Int = Int.MAX_VALUE,
    ): List<File> {
        require(pptxFile.exists() && pptxFile.isFile) { "Không tìm thấy tệp PPTX: ${pptxFile.name}" }
        val cards = parsePptxForPreview(pptxFile)
            .filter { it.slideNumber in startSlide..endSlide }
        require(cards.isNotEmpty()) { "Không có slide nào phù hợp để xuất PNG." }
        outDir.mkdirs()

        val w = widthPx.coerceIn(640, 1920)
        val h = (w * 9) / 16
        val safePrefix = prefix.replace(Regex("""[^A-Za-z0-9._-]"""), "_").ifBlank { "slide" }
        val totalSlides = cards.maxOf { it.slideNumber }
        val generated = mutableListOf<File>()

        for (card in cards) {
            val outFile = File(outDir, "${safePrefix}_${card.slideNumber}.png")
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            try {
                drawSlideCardToCanvas(Canvas(bmp), card, totalSlides, w.toFloat(), h.toFloat())
                outFile.outputStream().buffered().use { os ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 95, os)
                }
                generated.add(outFile)
            } finally {
                bmp.recycle()
            }
        }
        return generated
    }

    private fun drawSlideCardToCanvas(
        canvas: Canvas,
        card: SlidePreviewCard,
        totalSlides: Int,
        w: Float,
        h: Float,
    ) {
        val theme = THEMES[card.themeId] ?: THEMES.getValue("navy")
        val scale = w / 1280f
        fun dp(v: Float): Float = v * scale
        fun hex(s: String): Int = Color.parseColor("#${s.removePrefix("#").take(6)}")

        val isDarkCover = card.layoutHint == "cover" || card.layoutHint == "section"
        canvas.drawColor(hex(if (isDarkCover) theme.coverBgHex else theme.bgHex))

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(2f)
        }
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }

        fun drawTextBox(
            text: String,
            x: Float,
            y: Float,
            boxW: Float,
            maxLines: Int,
            tp: TextPaint,
            align: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL,
        ): Float {
            if (text.isBlank()) return y
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, tp, boxW.toInt().coerceAtLeast(16))
                .setAlignment(align)
                .setMaxLines(maxLines)
                .setEllipsize(TextUtils.TruncateAt.END)
                .setLineSpacing(dp(4f), 1.05f)
                .build()
            canvas.save()
            canvas.translate(x, y)
            layout.draw(canvas)
            canvas.restore()
            return y + layout.height
        }

        if (card.layoutHint == "cover") {
            fillPaint.color = hex(theme.accentHex)
            fillPaint.alpha = 46
            canvas.drawCircle(w * 0.88f, h * 0.16f, dp(230f), fillPaint)
            fillPaint.alpha = 255
            canvas.drawRect(0f, 0f, dp(28f), h, fillPaint)

            titlePaint.color = hex(theme.coverTitleHex)
            titlePaint.textSize = dp(52f)
            val titleBottom = drawTextBox(card.title, dp(110f), dp(170f), w - dp(220f), 3, titlePaint)
            fillPaint.color = hex(theme.accentHex)
            canvas.drawRoundRect(RectF(dp(110f), titleBottom + dp(20f), dp(340f), titleBottom + dp(28f)), dp(4f), dp(4f), fillPaint)

            if (card.subtitle.isNotBlank()) {
                bodyPaint.color = hex(theme.accentSoftHex)
                bodyPaint.textSize = dp(26f)
                drawTextBox(card.subtitle, dp(110f), titleBottom + dp(52f), w - dp(220f), 3, bodyPaint)
            }
            bodyPaint.color = hex(theme.mutedHex)
            bodyPaint.textSize = dp(16f)
            drawTextBox("NexoAI  •  ${card.slideNumber} / $totalSlides", dp(110f), h - dp(54f), w - dp(220f), 1, bodyPaint)
            return
        }

        if (card.layoutHint == "section") {
            fillPaint.color = hex(theme.accentHex)
            canvas.drawRoundRect(RectF(dp(110f), dp(165f), dp(225f), dp(230f)), dp(12f), dp(12f), fillPaint)
            titlePaint.color = Color.WHITE
            titlePaint.textSize = dp(30f)
            drawTextBox(card.subtitle.ifBlank { "%02d".format(card.slideNumber) }, dp(110f), dp(178f), dp(115f), 1, titlePaint, Layout.Alignment.ALIGN_CENTER)

            titlePaint.color = hex(theme.coverTitleHex)
            titlePaint.textSize = dp(48f)
            val endY = drawTextBox(card.title, dp(110f), dp(260f), w - dp(220f), 2, titlePaint)
            if (card.bullets.isNotEmpty()) {
                bodyPaint.color = hex(theme.accentSoftHex)
                bodyPaint.textSize = dp(24f)
                drawTextBox(card.bullets.joinToString("\n"), dp(110f), endY + dp(22f), w - dp(220f), 3, bodyPaint)
            }
            return
        }

        // Standard top accent + title
        fillPaint.color = hex(theme.accentHex)
        canvas.drawRect(0f, 0f, w, dp(12f), fillPaint)
        titlePaint.color = hex(theme.titleHex)
        titlePaint.textSize = dp(34f)
        val afterTitle = drawTextBox(card.title, dp(64f), dp(34f), w - dp(128f), 2, titlePaint)
        var bodyTop = afterTitle + dp(10f)
        if (card.subtitle.isNotBlank()) {
            bodyPaint.color = hex(theme.mutedHex)
            bodyPaint.textSize = dp(20f)
            bodyTop = drawTextBox(card.subtitle, dp(64f), bodyTop, w - dp(128f), 1, bodyPaint) + dp(14f)
        } else {
            bodyTop += dp(10f)
        }
        val bodyBottom = h - dp(56f)

        when {
            card.layoutHint == "table" && card.tableRows.isNotEmpty() -> {
                val rows = card.tableRows.take(8)
                val cols = (rows.maxOfOrNull { it.size } ?: 1).coerceAtLeast(1)
                val tableW = w - dp(128f)
                val colW = tableW / cols
                val rowH = ((bodyBottom - bodyTop) / rows.size).coerceIn(dp(38f), dp(68f))
                rows.forEachIndexed { rIdx, rVals ->
                    val ry = bodyTop + rIdx * rowH
                    fillPaint.color = when {
                        rIdx == 0 -> hex(theme.accentHex)
                        rIdx % 2 == 1 -> hex(theme.cardFillHex)
                        else -> hex(theme.accentSoftHex)
                    }
                    canvas.drawRect(dp(64f), ry, dp(64f) + tableW, ry + rowH, fillPaint)
                    strokePaint.color = hex(theme.cardBorderHex)
                    canvas.drawRect(dp(64f), ry, dp(64f) + tableW, ry + rowH, strokePaint)
                    val tp = if (rIdx == 0) titlePaint else bodyPaint
                    tp.color = if (rIdx == 0) Color.WHITE else hex(theme.bodyHex)
                    tp.textSize = dp(18f)
                    for (c in 0 until cols) {
                        val cx = dp(64f) + c * colW
                        drawTextBox(rVals.getOrElse(c) { "" }, cx + dp(10f), ry + dp(8f), colW - dp(20f), 2, tp)
                    }
                }
            }

            card.layoutHint == "kpi" && card.kpis.isNotEmpty() -> {
                val kpis = card.kpis.take(4)
                val gap = dp(22f)
                val cardW = (w - dp(128f) - gap * (kpis.size - 1)) / kpis.size
                val kpiH = dp(220f)
                kpis.forEachIndexed { idx, (kVal, kLbl) ->
                    val kx = dp(64f) + idx * (cardW + gap)
                    val accent = hex(if (idx % 2 == 0) theme.accentHex else theme.secondaryAccentHex)
                    fillPaint.color = hex(theme.cardFillHex)
                    canvas.drawRoundRect(RectF(kx, bodyTop, kx + cardW, bodyTop + kpiH), dp(14f), dp(14f), fillPaint)
                    strokePaint.color = hex(theme.cardBorderHex)
                    canvas.drawRoundRect(RectF(kx, bodyTop, kx + cardW, bodyTop + kpiH), dp(14f), dp(14f), strokePaint)
                    fillPaint.color = accent
                    canvas.drawRect(kx, bodyTop, kx + cardW, bodyTop + dp(10f), fillPaint)

                    titlePaint.color = accent
                    titlePaint.textSize = dp(40f)
                    drawTextBox(kVal, kx + dp(16f), bodyTop + dp(46f), cardW - dp(32f), 2, titlePaint, Layout.Alignment.ALIGN_CENTER)
                    bodyPaint.color = hex(theme.bodyHex)
                    bodyPaint.textSize = dp(19f)
                    drawTextBox(kLbl, kx + dp(16f), bodyTop + dp(138f), cardW - dp(32f), 2, bodyPaint, Layout.Alignment.ALIGN_CENTER)
                }
                if (card.bullets.isNotEmpty()) {
                    bodyPaint.color = hex(theme.bodyHex)
                    bodyPaint.textSize = dp(20f)
                    drawTextBox(card.bullets.joinToString("\n") { "• $it" }, dp(64f), bodyTop + kpiH + dp(28f), w - dp(128f), 5, bodyPaint)
                }
            }

            card.layoutHint == "chart" && card.chartData != null -> {
                val chart = card.chartData
                val hasInsights = card.rightBullets.isNotEmpty()
                val chartRect = RectF(dp(64f), bodyTop, if (hasInsights) w * 0.63f else w - dp(64f), bodyBottom)
                fillPaint.color = hex(theme.cardFillHex)
                canvas.drawRoundRect(chartRect, dp(14f), dp(14f), fillPaint)
                strokePaint.color = hex(theme.cardBorderHex)
                canvas.drawRoundRect(chartRect, dp(14f), dp(14f), strokePaint)

                val maxVal = chart.values.maxOrNull()?.takeIf { it > 0.0 } ?: 1.0
                val n = chart.values.size.coerceAtLeast(1)
                val pad = dp(44f)
                val plotW = (chartRect.width() - pad * 2f).coerceAtLeast(40f)
                val plotH = (chartRect.height() - pad * 2.2f).coerceAtLeast(40f)
                val barSlot = plotW / n
                val barW = (barSlot * 0.58f).coerceAtLeast(dp(12f))
                val palette = listOf(theme.accentHex, theme.secondaryAccentHex, "D97706", "7C3AED", "DC2626")
                chart.values.forEachIndexed { idx, v ->
                    val bh = ((v / maxVal).toFloat().coerceIn(0f, 1f)) * plotH
                    val bx = chartRect.left + pad + idx * barSlot + (barSlot - barW) / 2f
                    val by = chartRect.bottom - pad - bh
                    fillPaint.color = hex(palette[idx % palette.size])
                    canvas.drawRoundRect(RectF(bx, by, bx + barW, chartRect.bottom - pad), dp(6f), dp(6f), fillPaint)
                    bodyPaint.color = hex(theme.mutedHex)
                    bodyPaint.textSize = dp(13f)
                    drawTextBox(chart.categories.getOrElse(idx) { "" }, bx - dp(6f), chartRect.bottom - pad + dp(8f), barW + dp(12f), 1, bodyPaint, Layout.Alignment.ALIGN_CENTER)
                }
                if (hasInsights) {
                    val insRect = RectF(w * 0.65f, bodyTop, w - dp(64f), bodyBottom)
                    fillPaint.color = hex(theme.accentSoftHex)
                    canvas.drawRoundRect(insRect, dp(14f), dp(14f), fillPaint)
                    bodyPaint.color = hex(theme.titleHex)
                    bodyPaint.textSize = dp(19f)
                    drawTextBox(card.rightBullets.joinToString("\n") { "• $it" }, insRect.left + dp(20f), insRect.top + dp(24f), insRect.width() - dp(40f), 12, bodyPaint)
                }
            }

            card.layoutHint == "two_col" -> {
                val gap = dp(24f)
                val colW = (w - dp(128f) - gap) / 2f
                listOf(card.bullets to theme.accentHex, card.rightBullets to theme.secondaryAccentHex).forEachIndexed { idx, (lines, accentHex) ->
                    val cx = dp(64f) + idx * (colW + gap)
                    fillPaint.color = hex(theme.cardFillHex)
                    canvas.drawRoundRect(RectF(cx, bodyTop, cx + colW, bodyBottom), dp(14f), dp(14f), fillPaint)
                    strokePaint.color = hex(theme.cardBorderHex)
                    canvas.drawRoundRect(RectF(cx, bodyTop, cx + colW, bodyBottom), dp(14f), dp(14f), strokePaint)
                    fillPaint.color = hex(accentHex)
                    canvas.drawRect(cx, bodyTop, cx + colW, bodyTop + dp(9f), fillPaint)
                    bodyPaint.color = hex(theme.bodyHex)
                    bodyPaint.textSize = dp(20f)
                    drawTextBox(lines.joinToString("\n") { "• $it" }, cx + dp(24f), bodyTop + dp(28f), colW - dp(48f), 13, bodyPaint)
                }
            }

            card.layoutHint == "bento" && card.bentoCards.isNotEmpty() -> {
                val bCards = card.bentoCards.take(4)
                val cols = if (bCards.size <= 3) bCards.size else 2
                val rows = if (bCards.size <= 3) 1 else 2
                val gap = dp(20f)
                val cw = (w - dp(128f) - gap * (cols - 1)) / cols
                val ch = (bodyBottom - bodyTop - gap * (rows - 1)) / rows
                bCards.forEachIndexed { idx, bc ->
                    val c = idx % cols
                    val r = idx / cols
                    val bx = dp(64f) + c * (cw + gap)
                    val by = bodyTop + r * (ch + gap)
                    val acc = hex(if (idx % 2 == 0) theme.accentHex else theme.secondaryAccentHex)
                    fillPaint.color = hex(theme.cardFillHex)
                    canvas.drawRoundRect(RectF(bx, by, bx + cw, by + ch), dp(12f), dp(12f), fillPaint)
                    strokePaint.color = hex(theme.cardBorderHex)
                    canvas.drawRoundRect(RectF(bx, by, bx + cw, by + ch), dp(12f), dp(12f), strokePaint)
                    titlePaint.color = acc
                    titlePaint.textSize = dp(22f)
                    val bTextY = drawTextBox(bc.title, bx + dp(18f), by + dp(18f), cw - dp(36f), 1, titlePaint)
                    bodyPaint.color = hex(theme.bodyHex)
                    bodyPaint.textSize = dp(17f)
                    drawTextBox(bc.bullets.joinToString("\n") { "• $it" }, bx + dp(18f), bTextY + dp(8f), cw - dp(36f), 6, bodyPaint)
                }
            }

            else -> {
                val cardRect = RectF(dp(64f), bodyTop, w - dp(64f), bodyBottom)
                fillPaint.color = hex(theme.cardFillHex)
                canvas.drawRoundRect(cardRect, dp(14f), dp(14f), fillPaint)
                strokePaint.color = hex(theme.cardBorderHex)
                canvas.drawRoundRect(cardRect, dp(14f), dp(14f), strokePaint)
                fillPaint.color = hex(theme.accentHex)
                canvas.drawRect(cardRect.left, cardRect.top, cardRect.left + dp(10f), cardRect.bottom, fillPaint)
                bodyPaint.color = hex(theme.bodyHex)
                bodyPaint.textSize = dp(23f)
                drawTextBox(card.bullets.joinToString("\n") { "• $it" }, cardRect.left + dp(34f), cardRect.top + dp(28f), cardRect.width() - dp(68f), 12, bodyPaint)
            }
        }

        bodyPaint.color = hex(theme.mutedHex)
        bodyPaint.textSize = dp(15f)
        drawTextBox("NexoAI  •  ${card.slideNumber} / $totalSlides", dp(64f), h - dp(42f), w - dp(128f), 1, bodyPaint, Layout.Alignment.ALIGN_OPPOSITE)
    }

    private fun readZipEntries(file: File): LinkedHashMap<String, ByteArray> {
        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(file.inputStream().buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) entries[entry.name] = zis.readBytes()
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return entries
    }

    private fun sortedSlideNumbers(entries: Map<String, ByteArray>): List<Int> =
        entries.keys
            .filter { it.matches(Regex("""ppt/slides/slide\d+\.xml""")) }
            .mapNotNull { it.removePrefix("ppt/slides/slide").removeSuffix(".xml").toIntOrNull() }
            .sorted()

    private fun rebuildPptxArchiveWithSlots(
        pptxFile: File,
        entries: LinkedHashMap<String, ByteArray>,
        slots: List<SlideArchiveSlot>,
        theme: PptxTheme,
        footerLabel: String,
        workspaceDir: File?,
    ): Int {
        val mediaRoot = workspaceDir ?: pptxFile.parentFile
        var maxChartNum = entries.keys.mapNotNull {
            Regex("""ppt/charts/chart(\d+)\.xml""").matchEntire(it)?.groupValues?.get(1)?.toIntOrNull()
        }.maxOrNull() ?: 0
        var maxNotesNum = entries.keys.mapNotNull {
            Regex("""ppt/notesSlides/notesSlide(\d+)\.xml""").matchEntire(it)?.groupValues?.get(1)?.toIntOrNull()
        }.maxOrNull() ?: 0

        entries.keys.toList().forEach { k ->
            if (k.matches(Regex("""ppt/slides/slide\d+\.xml""")) || k.matches(Regex("""ppt/slides/_rels/slide\d+\.xml\.rels"""))) {
                entries.remove(k)
            }
        }

        val origToNew = HashMap<Int, Int>()
        val newImgExts = HashSet<String>()
        val newOverrides = mutableListOf<Pair<String, String>>()
        val total = slots.size

        slots.forEachIndexed { idx, slot ->
            val newNum = idx + 1
            when (slot) {
                is SlideArchiveSlot.Existing -> {
                    origToNew[slot.origSlideNum] = newNum
                    entries["ppt/slides/slide$newNum.xml"] = slot.slideBytes
                    if (slot.relsBytes != null) {
                        entries["ppt/slides/_rels/slide$newNum.xml.rels"] = slot.relsBytes
                    }
                }
                is SlideArchiveSlot.Fresh -> {
                    val layout = parseSlideBlock(idx, total, slot.markdownBlock, footerLabel)
                    var imgPayload: PptxImagePayload? = null
                    var chartRelId: String? = null
                    val slideRels = StringBuilder()

                    if (layout is SlideLayout.ImageSlide) {
                        val imgFile = resolveWorkspaceImage(mediaRoot, layout.imagePath)
                        if (imgFile != null) {
                            imgPayload = decodePptxImage(imgFile)
                            if (imgPayload != null) {
                                val mediaName = "slide_${newNum}_${System.currentTimeMillis()}.${imgPayload.ext}"
                                entries["ppt/media/$mediaName"] = imgPayload.bytes
                                slideRels.append("""<Relationship Id="rIdImg1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="../media/$mediaName"/>""")
                                newImgExts.add(imgPayload.ext)
                            }
                        }
                    }
                    if (layout is SlideLayout.ChartSlide) {
                        val cNum = ++maxChartNum
                        chartRelId = "rIdChart1"
                        entries["ppt/charts/chart$cNum.xml"] = buildSlideChartXml(layout, theme).toByteArray(Charsets.UTF_8)
                        newOverrides.add("/ppt/charts/chart$cNum.xml" to "application/vnd.openxmlformats-officedocument.drawingml.chart+xml")
                        slideRels.append("""<Relationship Id="$chartRelId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/chart" Target="../charts/chart$cNum.xml"/>""")
                    }
                    if (layout.notes.isNotBlank()) {
                        val nNum = ++maxNotesNum
                        entries["ppt/notesSlides/notesSlide$nNum.xml"] = buildNotesSlideXml(layout.notes).toByteArray(Charsets.UTF_8)
                        entries["ppt/notesSlides/_rels/notesSlide$nNum.xml.rels"] = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="../slides/slide$newNum.xml"/>
</Relationships>""".toByteArray(Charsets.UTF_8)
                        newOverrides.add("/ppt/notesSlides/notesSlide$nNum.xml" to "application/vnd.openxmlformats-officedocument.presentationml.notesSlide+xml")
                        slideRels.append("""<Relationship Id="rIdNotes1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/notesSlide" Target="../notesSlides/notesSlide$nNum.xml"/>""")
                    }
                    if (slideRels.isNotEmpty()) {
                        entries["ppt/slides/_rels/slide$newNum.xml.rels"] = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  $slideRels
</Relationships>""".toByteArray(Charsets.UTF_8)
                    }
                    entries["ppt/slides/slide$newNum.xml"] = renderSlideXml(
                        num = newNum,
                        total = total,
                        layout = layout,
                        t = theme,
                        footerLabel = footerLabel,
                        slideImage = imgPayload,
                        chartRelId = chartRelId,
                    ).toByteArray(Charsets.UTF_8)
                }
            }
        }

        // Remap notesSlide rels that point to renumbered existing slides
        entries.keys.filter { it.matches(Regex("""ppt/notesSlides/_rels/notesSlide\d+\.xml\.rels""")) }.forEach { nrPath ->
            val xml = entries[nrPath]?.toString(Charsets.UTF_8) ?: return@forEach
            val updated = Regex("""Target="\.\./slides/slide(\d+)\.xml"""").replace(xml) { m ->
                val oldN = m.groupValues[1].toIntOrNull() ?: return@replace m.value
                val mapped = origToNew[oldN] ?: oldN
                """Target="../slides/slide$mapped.xml""""
            }
            entries[nrPath] = updated.toByteArray(Charsets.UTF_8)
        }

        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val presRelsBytes = entries["ppt/_rels/presentation.xml.rels"]
            ?: """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"/>""".toByteArray()
        val presRelsDoc = factory.newDocumentBuilder().parse(ByteArrayInputStream(presRelsBytes))
        val presRelsRoot = presRelsDoc.documentElement
        val relList = presRelsDoc.getElementsByTagNameNS("*", "Relationship")
        val nonSlideRelIds = HashSet<String>()
        val toRemoveRels = mutableListOf<Element>()
        for (i in 0 until relList.length) {
            val el = relList.item(i) as? Element ?: continue
            val type = el.getAttribute("Type")
            val target = el.getAttribute("Target")
            if (type.endsWith("/slide") || target.startsWith("slides/slide")) {
                toRemoveRels.add(el)
            } else {
                nonSlideRelIds.add(el.getAttribute("Id"))
            }
        }
        toRemoveRels.forEach { presRelsRoot.removeChild(it) }

        val assignedSlideRelIds = mutableListOf<String>()
        var nextRidNum = 1
        for (num in 1..total) {
            while ("rId$nextRidNum" in nonSlideRelIds) nextRidNum++
            val rid = "rId$nextRidNum"
            nextRidNum++
            assignedSlideRelIds.add(rid)
            val relEl = presRelsDoc.createElementNS(presRelsRoot.namespaceURI, "Relationship")
            relEl.setAttribute("Id", rid)
            relEl.setAttribute("Type", "http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide")
            relEl.setAttribute("Target", "slides/slide$num.xml")
            presRelsRoot.appendChild(relEl)
        }
        entries["ppt/_rels/presentation.xml.rels"] = serializeXmlDoc(presRelsDoc)

        val presBytes = entries["ppt/presentation.xml"]
            ?: throw IllegalStateException("Tệp PPTX thiếu ppt/presentation.xml")
        val presDoc = factory.newDocumentBuilder().parse(ByteArrayInputStream(presBytes))
        val pNs = presDoc.documentElement.namespaceURI ?: "http://schemas.openxmlformats.org/presentationml/2006/main"
        val rNs = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        var sldIdLstEl = presDoc.getElementsByTagNameNS("*", "sldIdLst").item(0) as? Element
        if (sldIdLstEl == null) {
            sldIdLstEl = presDoc.createElementNS(pNs, "p:sldIdLst")
            presDoc.documentElement.appendChild(sldIdLstEl)
        } else {
            while (sldIdLstEl.firstChild != null) sldIdLstEl.removeChild(sldIdLstEl.firstChild)
        }
        assignedSlideRelIds.forEachIndexed { idx, rid ->
            val sldId = presDoc.createElementNS(pNs, "p:sldId")
            sldId.setAttribute("id", (256 + idx).toString())
            sldId.setAttributeNS(rNs, "r:id", rid)
            sldIdLstEl.appendChild(sldId)
        }
        entries["ppt/presentation.xml"] = serializeXmlDoc(presDoc)

        entries["[Content_Types].xml"]?.let { ctBytes ->
            val ctDoc = factory.newDocumentBuilder().parse(ByteArrayInputStream(ctBytes))
            val ctRoot = ctDoc.documentElement
            val ctNs = ctRoot.namespaceURI
            val existingExts = HashSet<String>()
            val defaults = ctDoc.getElementsByTagNameNS("*", "Default")
            for (i in 0 until defaults.length) {
                (defaults.item(i) as? Element)?.getAttribute("Extension")?.lowercase()?.let { existingExts.add(it) }
            }
            newImgExts.filter { it.lowercase() !in existingExts }.forEach { ext ->
                val d = ctDoc.createElementNS(ctNs, "Default")
                d.setAttribute("Extension", ext)
                d.setAttribute("ContentType", if (ext == "png") "image/png" else "image/jpeg")
                ctRoot.appendChild(d)
            }
            val ovs = ctDoc.getElementsByTagNameNS("*", "Override")
            val rmOvs = mutableListOf<Element>()
            val existingParts = HashSet<String>()
            for (i in 0 until ovs.length) {
                val el = ovs.item(i) as? Element ?: continue
                val pn = el.getAttribute("PartName")
                if (pn.matches(Regex("""/ppt/slides/slide\d+\.xml"""))) {
                    rmOvs.add(el)
                } else {
                    existingParts.add(pn)
                }
            }
            rmOvs.forEach { ctRoot.removeChild(it) }
            for (num in 1..total) {
                val ov = ctDoc.createElementNS(ctNs, "Override")
                ov.setAttribute("PartName", "/ppt/slides/slide$num.xml")
                ov.setAttribute("ContentType", "application/vnd.openxmlformats-officedocument.presentationml.slide+xml")
                ctRoot.appendChild(ov)
            }
            newOverrides.forEach { (partName, contentType) ->
                if (partName !in existingParts) {
                    val ov = ctDoc.createElementNS(ctNs, "Override")
                    ov.setAttribute("PartName", partName)
                    ov.setAttribute("ContentType", contentType)
                    ctRoot.appendChild(ov)
                    existingParts.add(partName)
                }
            }
            entries["[Content_Types].xml"] = serializeXmlDoc(ctDoc)
        }

        writeZip(pptxFile, entries)
        return total
    }

    private fun serializeXmlDoc(doc: Document): ByteArray {
        val out = ByteArrayOutputStream()
        TransformerFactory.newInstance().newTransformer().apply {
            setOutputProperty(OutputKeys.ENCODING, "UTF-8")
            setOutputProperty(OutputKeys.STANDALONE, "yes")
        }.transform(DOMSource(doc), StreamResult(out))
        return out.toByteArray()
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
