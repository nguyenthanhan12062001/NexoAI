package com.example.office

import android.content.Context
import java.io.File

object OfficeCompareEngine {

    fun compare(context: Context, fileA: File, fileB: File): String {
        val extA = fileA.extension.lowercase()
        val extB = fileB.extension.lowercase()

        if ((extA == "xlsx" || extA == "xlsm") && (extB == "xlsx" || extB == "xlsm")) {
            return compareXlsx(fileA, fileB)
        }

        val linesA = extractStructuredLines(context, fileA)
        val linesB = extractStructuredLines(context, fileB)
        return diffLines(fileA.name, linesA, fileB.name, linesB)
    }

    private fun compareXlsx(fileA: File, fileB: File): String {
        val sheetsA = KotlinOoxmlEngine.listXlsxSheets(fileA).associateBy { it.name }
        val sheetsB = KotlinOoxmlEngine.listXlsxSheets(fileB).associateBy { it.name }
        val allNames = (sheetsA.keys + sheetsB.keys).distinct()
        val sb = StringBuilder()
        sb.appendLine("Spreadsheet comparison: ${fileA.name} vs ${fileB.name}")
        var totalDiffs = 0

        for (name in allNames) {
            if (name !in sheetsA) {
                sb.appendLine("+ Added sheet: '$name'")
                totalDiffs++
                continue
            }
            if (name !in sheetsB) {
                sb.appendLine("- Removed sheet: '$name'")
                totalDiffs++
                continue
            }
            val gridA = XlsxProEngine.readSheetAsGrid(fileA, name)
            val gridB = XlsxProEngine.readSheetAsGrid(fileB, name)
            val maxR = maxOf(gridA.size, gridB.size)
            val maxC = maxOf(gridA.maxOfOrNull { it.size } ?: 0, gridB.maxOfOrNull { it.size } ?: 0)
            val sheetDiffs = mutableListOf<String>()

            for (r in 0 until maxR) {
                val rowA = gridA.getOrElse(r) { emptyList() }
                val rowB = gridB.getOrElse(r) { emptyList() }
                for (c in 0 until maxC) {
                    val vA = rowA.getOrElse(c) { "" }.trim()
                    val vB = rowB.getOrElse(c) { "" }.trim()
                    if (vA != vB) {
                        val ref = "${colIndexToLetters(c)}${r + 1}"
                        sheetDiffs.add("  * $ref: '${vA.ifEmpty { "(empty)" }}' -> '${vB.ifEmpty { "(empty)" }}'")
                        totalDiffs++
                    }
                }
            }
            if (sheetDiffs.isNotEmpty()) {
                sb.appendLine("Sheet '$name' (${sheetDiffs.size} cell change(s)):")
                sheetDiffs.take(60).forEach { sb.appendLine(it) }
                if (sheetDiffs.size > 60) sb.appendLine("  ... +${sheetDiffs.size - 60} more cell changes")
            }
        }
        if (totalDiffs == 0) sb.appendLine("No cell or sheet differences found.")
        return sb.toString().trim()
    }

    private fun extractStructuredLines(context: Context, file: File): List<String> {
        val text = when (file.extension.lowercase()) {
            "pdf" -> PdfEngine.readPages(context, file)
            "docx" -> KotlinOoxmlEngine.readDocxMarkdown(file)
            "pptx" -> KotlinOoxmlEngine.readPptxMarkdown(file)
            "xlsx", "xlsm" -> KotlinOoxmlEngine.readXlsxMarkdown(file)
            else -> file.readText()
        }
        return text.lines().map { it.trimEnd() }.filter { it.isNotBlank() }
    }

    private fun diffLines(nameA: String, a: List<String>, nameB: String, b: List<String>): String {
        val setA = a.toSet()
        val setB = b.toSet()
        val removed = a.filterNot { it in setB }
        val added = b.filterNot { it in setA }
        val sb = StringBuilder()
        sb.appendLine("Comparison: $nameA (${a.size} blocks) vs $nameB (${b.size} blocks)")
        if (removed.isEmpty() && added.isEmpty()) {
            sb.appendLine("No textual differences detected.")
            return sb.toString().trim()
        }
        sb.appendLine("--- Only in $nameA (${removed.size}):")
        removed.take(50).forEach { sb.appendLine("- $it") }
        if (removed.size > 50) sb.appendLine("... +${removed.size - 50} more")
        sb.appendLine()
        sb.appendLine("+++ Only in $nameB (${added.size}):")
        added.take(50).forEach { sb.appendLine("+ $it") }
        if (added.size > 50) sb.appendLine("... +${added.size - 50} more")
        return sb.toString().trim()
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
}
