package com.example.office

import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory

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
)

data class SlidePreviewCard(
    val slideNumber: Int,
    val title: String,
    val subtitle: String = "",
    val layoutHint: String = "content",
    val themeId: String = "navy",
    val bullets: List<String> = emptyList(),
    val rightBullets: List<String> = emptyList(),
    val kpis: List<Pair<String, String>> = emptyList(),
    val tableRows: List<List<String>> = emptyList(),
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
        ),
    )

    private sealed class SlideLayout {
        data class Cover(val title: String, val subtitle: String, val footer: String) : SlideLayout()
        data class TwoCol(
            val title: String,
            val leftHeading: String,
            val leftBullets: List<String>,
            val rightHeading: String,
            val rightBullets: List<String>,
        ) : SlideLayout()
        data class Kpi(
            val title: String,
            val kpis: List<Pair<String, String>>,
            val notes: List<String>,
        ) : SlideLayout()
        data class TableSlide(
            val title: String,
            val rows: List<List<String>>,
            val notes: List<String>,
        ) : SlideLayout()
        data class Content(
            val title: String,
            val subtitle: String,
            val bullets: List<String>,
        ) : SlideLayout()
    }

    fun createProPptx(
        markdown: String,
        outFile: File,
        themeId: String = "navy",
        footerLabel: String = "NexoAI Presentation",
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

        slides.forEachIndexed { idx, layout ->
            val num = idx + 1
            val xml = renderSlideXml(num, slides.size, layout, theme, footerLabel)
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

    private fun parseSlideBlock(index: Int, total: Int, raw: String, defaultFooter: String): SlideLayout {
        val lines = raw.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val isCoverTag = lines.any { it.equals("[cover]", true) || it.equals("[closing]", true) }
        val filtered = lines.filterNot { it.equals("[cover]", true) || it.equals("[closing]", true) }

        val title = filtered.firstOrNull()?.removePrefix("###")?.removePrefix("##")?.removePrefix("#")?.trim()
            ?: "Slide ${index + 1}"
        val body = filtered.drop(1)

        // 1. Check Table
        val tableLines = body.filter { it.startsWith("|") && it.endsWith("|") }
        if (tableLines.size >= 2) {
            val rows = tableLines
                .filterNot { it.matches(Regex("""^\|[\s\-:|]+\|$""")) }
                .map { line -> line.trim('|').split('|').map { it.trim() } }
            val notes = body.filterNot { it.startsWith("|") }.map { cleanBullet(it) }.filter { it.isNotBlank() }
            if (rows.isNotEmpty()) {
                return SlideLayout.TableSlide(title, rows, notes)
            }
        }

        // 2. Check KPI cards ([KPI: value | label] or **value** - label)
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
            return SlideLayout.Kpi(title, kpis.take(4), nonKpis.map { cleanBullet(it) }.filter { it.isNotBlank() })
        }

        // 3. Check Two-Column (::left / ::right or two ## subheadings)
        val leftIdx = body.indexOfFirst { it.equals("::left", true) }
        val rightIdx = body.indexOfFirst { it.equals("::right", true) }
        if (leftIdx >= 0 && rightIdx > leftIdx) {
            val leftRaw = body.subList(leftIdx + 1, rightIdx)
            val rightRaw = body.subList(rightIdx + 1, body.size)
            val lh = leftRaw.firstOrNull()?.takeIf { it.startsWith("##") }?.removePrefix("##")?.trim() ?: ""
            val rh = rightRaw.firstOrNull()?.takeIf { it.startsWith("##") }?.removePrefix("##")?.trim() ?: ""
            val lb = (if (lh.isNotEmpty()) leftRaw.drop(1) else leftRaw).map { cleanBullet(it) }.filter { it.isNotBlank() }
            val rb = (if (rh.isNotEmpty()) rightRaw.drop(1) else rightRaw).map { cleanBullet(it) }.filter { it.isNotBlank() }
            return SlideLayout.TwoCol(title, lh, lb, rh, rb)
        }
        val subHeadIndices = body.mapIndexedNotNull { i, s -> if (s.startsWith("## ")) i else null }
        if (subHeadIndices.size == 2) {
            val i1 = subHeadIndices[0]
            val i2 = subHeadIndices[1]
            val lh = body[i1].removePrefix("## ").trim()
            val rh = body[i2].removePrefix("## ").trim()
            val lb = body.subList(i1 + 1, i2).map { cleanBullet(it) }.filter { it.isNotBlank() }
            val rb = body.subList(i2 + 1, body.size).map { cleanBullet(it) }.filter { it.isNotBlank() }
            return SlideLayout.TwoCol(title, lh, lb, rh, rb)
        }

        // 4. Cover / Closing
        val hasBullets = body.any { it.startsWith("- ") || it.startsWith("* ") || it.matches(Regex("""^\d+\.\s+.*""")) }
        if (isCoverTag || ((index == 0 || index == total - 1) && !hasBullets && body.size <= 3)) {
            val sub = body.joinToString("\n") { it.removePrefix("## ").removePrefix("> ").trim() }
            return SlideLayout.Cover(title, sub, defaultFooter)
        }

        // 5. Standard content
        val firstSub = body.firstOrNull()?.takeIf { it.startsWith("## ") || it.startsWith("> ") }
            ?.removePrefix("## ")?.removePrefix("> ")?.trim().orEmpty()
        val bulletsSrc = if (firstSub.isNotEmpty()) body.drop(1) else body
        return SlideLayout.Content(
            title = title,
            subtitle = firstSub,
            bullets = bulletsSrc.map { cleanBullet(it) }.filter { it.isNotBlank() },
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
    ): String {
        val shapes = StringBuilder()
        var shapeId = 2

        fun nextId(): Int = shapeId++

        when (layout) {
            is SlideLayout.Cover -> {
                // Accent stripe on left + decorative card line + centered large title & subtitle
                shapes.append(rectShape(nextId(), "AccentStripe", 0, 0, 260000, 6858000, t.accentHex, null))
                shapes.append(rectShape(nextId(), "CenterLine", 1200000, 3950000, 2400000, 60000, t.accentHex, null))
                shapes.append(
                    textShape(
                        id = nextId(),
                        name = "CoverTitle",
                        x = 1200000, y = 1750000, cx = 9800000, cy = 2000000,
                        paragraphsXml = richParagraphs(listOf(layout.title), 4000, t.coverTitleHex, boldDefault = true, align = "l"),
                    ),
                )
                if (layout.subtitle.isNotBlank()) {
                    shapes.append(
                        textShape(
                            id = nextId(),
                            name = "CoverSubtitle",
                            x = 1200000, y = 4200000, cx = 9800000, cy = 1400000,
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

            is SlideLayout.TwoCol -> {
                shapes.append(headerBar(nextId(), nextId(), layout.title, "", t))
                // Left Card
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
                        bulletParagraphs(layout.leftBullets, 1600, t.bodyHex),
                    ),
                )
                // Right Card
                shapes.append(rectShape(nextId(), "RightCard", 6242000, 1450000, 5350000, 4700000, t.cardFillHex, t.cardBorderHex, rounded = true))
                shapes.append(rectShape(nextId(), "RightTopBar", 6242000, 1450000, 5350000, 90000, t.accentHex, null))
                if (layout.rightHeading.isNotBlank()) {
                    shapes.append(
                        textShape(
                            nextId(), "RightTitle", 6462000, 1650000, 4900000, 520000,
                            richParagraphs(listOf(layout.rightHeading), 2000, t.accentHex, boldDefault = true),
                        ),
                    )
                }
                val rStartY = if (layout.rightHeading.isNotBlank()) 2220000L else 1700000L
                shapes.append(
                    textShape(
                        nextId(), "RightBody", 6462000, rStartY, 4900000, 3800000,
                        bulletParagraphs(layout.rightBullets, 1600, t.bodyHex),
                    ),
                )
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
                    shapes.append(rectShape(nextId(), "KpiCard$idx", x, 1600000, cardW, 2400000, t.cardFillHex, t.cardBorderHex, rounded = true))
                    shapes.append(rectShape(nextId(), "KpiAccent$idx", x, 1600000, cardW, 95000, t.accentHex, null))
                    shapes.append(
                        textShape(
                            nextId(), "KpiVal$idx", x + 140000, 1950000, cardW - 280000, 950000,
                            richParagraphs(listOf(value), 3400, t.accentHex, boldDefault = true, align = "ctr"),
                        ),
                    )
                    shapes.append(
                        textShape(
                            nextId(), "KpiLbl$idx", x + 140000, 2980000, cardW - 280000, 820000,
                            richParagraphs(listOf(label), 1500, t.bodyHex, boldDefault = false, align = "ctr"),
                        ),
                    )
                }
                if (layout.notes.isNotEmpty()) {
                    shapes.append(rectShape(nextId(), "NotesCard", 600000, 4250000, 10992000, 1900000, t.accentSoftHex, t.cardBorderHex, rounded = true))
                    shapes.append(
                        textShape(
                            nextId(), "NotesBody", 820000, 4420000, 10552000, 1600000,
                            bulletParagraphs(layout.notes, 1550, t.titleHex),
                        ),
                    )
                }
                shapes.append(footerShape(nextId(), footerLabel, num, total, t))
            }

            is SlideLayout.TableSlide -> {
                shapes.append(headerBar(nextId(), nextId(), layout.title, "", t))
                val tableH = if (layout.notes.isEmpty()) 4700000L else 3600000L
                shapes.append(nativeTableShape(nextId(), 600000, 1480000, 10992000, tableH, layout.rows, t))
                if (layout.notes.isNotEmpty()) {
                    shapes.append(
                        textShape(
                            nextId(), "TableNotes", 600000, 5240000, 10992000, 950000,
                            bulletParagraphs(layout.notes, 1450, t.bodyHex),
                        ),
                    )
                }
                shapes.append(footerShape(nextId(), footerLabel, num, total, t))
            }

            is SlideLayout.Content -> {
                shapes.append(headerBar(nextId(), nextId(), layout.title, layout.subtitle, t))
                val bodyY = if (layout.subtitle.isNotBlank()) 1650000L else 1420000L
                val bodyH = 6200000L - bodyY
                shapes.append(rectShape(nextId(), "ContentCard", 600000, bodyY, 10992000, bodyH, t.cardFillHex, t.cardBorderHex, rounded = true))
                shapes.append(
                    textShape(
                        nextId(), "ContentBody", 860000, bodyY + 220000, 10472000, bodyH - 400000,
                        bulletParagraphs(layout.bullets, 1800, t.bodyHex),
                    ),
                )
                shapes.append(footerShape(nextId(), footerLabel, num, total, t))
            }
        }

        val slideBg = if (layout is SlideLayout.Cover) t.coverBgHex else t.bgHex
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
        val ln = if (borderHex != null) {
            """<a:ln w="12700"><a:solidFill><a:srgbClr val="$borderHex"/></a:solidFill></a:ln>"""
        } else {
            """<a:ln><a:noFill/></a:ln>"""
        }
        return """<p:sp>
  <p:nvSpPr><p:cNvPr id="$id" name="${xmlEscape(name)}"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr>
  <p:spPr>
    <a:xfrm><a:off x="$x" y="$y"/><a:ext cx="$cx" cy="$cy"/></a:xfrm>
    <a:prstGeom prst="$geom"><a:avLst/></a:prstGeom>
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
            val runs = parseBoldRuns(line, boldDefault).joinToString("") { (txt, isBold) ->
                val bAttr = if (isBold) """ b="1"""" else ""
                """<a:r><a:rPr lang="vi-VN" sz="$sizeHundredths"$bAttr><a:solidFill><a:srgbClr val="$hexColor"/></a:solidFill></a:rPr><a:t>${xmlEscape(txt)}</a:t></a:r>"""
            }
            """<a:p><a:pPr algn="$align"><a:spcAft><a:spcPts val="600"/></a:spcAft></a:pPr>$runs</a:p>"""
        }
    }

    private fun bulletParagraphs(bullets: List<String>, sizeHundredths: Int, hexColor: String): String {
        if (bullets.isEmpty()) return "<a:p/>"
        return bullets.joinToString("") { item ->
            val runs = parseBoldRuns("• $item", defaultBold = false).joinToString("") { (txt, isBold) ->
                val bAttr = if (isBold) """ b="1"""" else ""
                """<a:r><a:rPr lang="vi-VN" sz="$sizeHundredths"$bAttr><a:solidFill><a:srgbClr val="$hexColor"/></a:solidFill></a:rPr><a:t>${xmlEscape(txt)}</a:t></a:r>"""
            }
            """<a:p><a:pPr><a:spcAft><a:spcPts val="900"/></a:spcAft></a:pPr>$runs</a:p>"""
        }
    }

    private fun parseBoldRuns(text: String, defaultBold: Boolean): List<Pair<String, Boolean>> {
        val out = mutableListOf<Pair<String, Boolean>>()
        val regex = Regex("""\*\*([^*]+)\*\*""")
        var idx = 0
        for (m in regex.findAll(text)) {
            if (m.range.first > idx) {
                out.add(text.substring(idx, m.range.first) to defaultBold)
            }
            out.add(m.groupValues[1] to true)
            idx = m.range.last + 1
        }
        if (idx < text.length) {
            out.add(text.substring(idx) to defaultBold)
        }
        return if (out.isEmpty()) listOf(text to defaultBold) else out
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
            val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(entries[path]!!))
            val shapes = doc.getElementsByTagNameNS("*", "sp")
            var title = "Slide ${idx + 1}"
            var subtitle = ""
            val bullets = mutableListOf<String>()
            val rightBullets = mutableListOf<String>()
            val kpis = mutableListOf<Pair<String, String>>()
            val tableRows = mutableListOf<List<String>>()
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
                    name.contains("SlideTitle", true) || name == "Title" -> {
                        title = lines.first()
                        if (lines.size > 1) subtitle = lines.drop(1).joinToString(" ")
                    }
                    name.contains("Footer", true) -> Unit
                    name.contains("Right", true) -> {
                        layoutHint = "two_col"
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
                    else -> bullets.addAll(lines)
                }
            }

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

            if (layoutHint == "content" && idx == 0 && bullets.isEmpty() && subtitle.isNotBlank()) {
                layoutHint = "cover"
            }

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
            )
        }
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
