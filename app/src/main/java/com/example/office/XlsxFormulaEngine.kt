package com.example.office

import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sqrt

data class XlsxAuditReport(
    val totalFormulas: Int,
    val recalculatedCount: Int,
    val issues: List<String>,
)

object XlsxFormulaEngine {

    private val SUPPORTED_FUNCTIONS = setOf(
        "SUM", "AVERAGE", "AVG", "MIN", "MAX", "COUNT", "COUNTA", "COUNTBLANK",
        "ROUND", "ROUNDUP", "ROUNDDOWN", "INT", "ABS", "MOD", "SQRT",
        "IF", "IFS", "IFERROR", "IFNA", "AND", "OR", "NOT",
        "SUMIF", "SUMIFS", "COUNTIF", "COUNTIFS", "AVERAGEIF",
        "VLOOKUP", "INDEX", "MATCH",
        "LEN", "TRIM", "UPPER", "LOWER", "LEFT", "RIGHT", "MID",
        "CONCAT", "CONCATENATE", "TODAY", "NOW", "TEXT", "VALUE",
    )

    private sealed class EvalVal {
        data class Num(val v: Double) : EvalVal()
        data class Str(val v: String) : EvalVal()
        data class Bool(val v: Boolean) : EvalVal()
        data object Empty : EvalVal()
        data class Err(val code: String) : EvalVal()
    }

    private data class RawCell(
        val formula: String? = null,
        val literal: EvalVal = EvalVal.Empty,
    )

    fun auditWorkbook(file: File, recalculate: Boolean = true): XlsxAuditReport {
        val entries = readZip(file)
        val sheets = KotlinOoxmlEngine.listXlsxSheets(file)
        if (sheets.isEmpty()) return XlsxAuditReport(0, 0, listOf("Workbook has no sheets."))
        val sharedStrings = loadSharedStrings(entries)

        val docsBySheet = LinkedHashMap<String, Document>()
        val sheetDataMap = LinkedHashMap<String, MutableMap<Pair<Int, Int>, RawCell>>()
        val sheetNamesExact = sheets.map { it.name }

        for (sheet in sheets) {
            val bytes = entries[sheet.path] ?: continue
            val doc = parseXml(bytes)
            docsBySheet[sheet.name] = doc
            val cellsMap = LinkedHashMap<Pair<Int, Int>, RawCell>()
            val cNodes = doc.getElementsByTagNameNS("*", "c")
            for (i in 0 until cNodes.length) {
                val c = cNodes.item(i) as? Element ?: continue
                val ref = c.getAttribute("r")
                val rc = parseCellRef(ref) ?: continue
                val fNode = c.getElementsByTagNameNS("*", "f").item(0)
                val fText = fNode?.textContent?.trim()?.takeIf { it.isNotEmpty() }
                val lit = readLiteral(c, sharedStrings)
                cellsMap[rc] = RawCell(formula = fText, literal = lit)
            }
            sheetDataMap[sheet.name] = cellsMap
        }

        val issues = mutableListOf<String>()
        var totalFormulas = 0
        var recalcCount = 0
        val cache = LinkedHashMap<Triple<String, Int, Int>, EvalVal>()
        val visiting = LinkedHashSet<Triple<String, Int, Int>>()

        fun resolveSheetName(raw: String): String? =
            sheetNamesExact.firstOrNull { it.equals(raw.trim().trim('\''), ignoreCase = true) }

        fun evalCell(sheetName: String, row: Int, col: Int): EvalVal {
            val key = Triple(sheetName, row, col)
            cache[key]?.let { return it }
            if (!visiting.add(key)) return EvalVal.Err("#CIRC!")
            val cell = sheetDataMap[sheetName]?.get(row to col)
            val result = if (cell == null) {
                EvalVal.Empty
            } else if (cell.formula != null) {
                evalExpr(cell.formula, sheetName, ::resolveSheetName, ::evalCell, sheetDataMap)
            } else {
                cell.literal
            }
            visiting.remove(key)
            cache[key] = result
            return result
        }

        for (sheet in sheets) {
            val doc = docsBySheet[sheet.name] ?: continue
            val ns = doc.documentElement.namespaceURI ?: "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
            val cNodes = doc.getElementsByTagNameNS("*", "c")
            var sheetModified = false

            for (i in 0 until cNodes.length) {
                val c = cNodes.item(i) as? Element ?: continue
                val ref = c.getAttribute("r")
                val rc = parseCellRef(ref) ?: continue
                val rawCell = sheetDataMap[sheet.name]?.get(rc) ?: continue
                val formula = rawCell.formula ?: continue
                totalFormulas++

                // Static syntax checks
                val parenBalance = checkParens(formula)
                if (parenBalance != 0) {
                    issues.add("${sheet.name}!$ref: Unbalanced parentheses in '=$formula'")
                    continue
                }

                val evaluated = evalCell(sheet.name, rc.first, rc.second)
                if (evaluated is EvalVal.Err) {
                    issues.add("${sheet.name}!$ref ('=$formula') -> ${evaluated.code}")
                }
                if (recalculate && evaluated !is EvalVal.Err && evaluated !is EvalVal.Empty) {
                    writeCachedValue(doc, ns, c, evaluated)
                    sheetModified = true
                    recalcCount++
                }
            }
            if (sheetModified) {
                entries[sheet.path] = serializeXml(doc)
            }
        }
        if (recalculate && recalcCount > 0) {
            writeZip(file, entries)
        }
        return XlsxAuditReport(totalFormulas, recalcCount, issues)
    }

    private fun writeCachedValue(doc: Document, ns: String, c: Element, valObj: EvalVal) {
        val oldV = c.getElementsByTagNameNS("*", "v").item(0)
        if (oldV != null) c.removeChild(oldV)
        val vEl = doc.createElementNS(ns, "v")
        when (valObj) {
            is EvalVal.Num -> {
                c.removeAttribute("t")
                vEl.textContent = if (valObj.v % 1.0 == 0.0 && abs(valObj.v) < 1e14) {
                    valObj.v.toLong().toString()
                } else {
                    valObj.v.toString()
                }
            }
            is EvalVal.Bool -> {
                c.setAttribute("t", "b")
                vEl.textContent = if (valObj.v) "1" else "0"
            }
            is EvalVal.Str -> {
                c.setAttribute("t", "str")
                vEl.textContent = valObj.v
            }
            else -> return
        }
        c.appendChild(vEl)
    }

    private fun checkParens(expr: String): Int {
        var depth = 0
        var inStr = false
        for (ch in expr) {
            if (ch == '"') inStr = !inStr
            else if (!inStr) {
                if (ch == '(') depth++
                else if (ch == ')') depth--
                if (depth < 0) return -1
            }
        }
        return depth
    }

    private class Parser(
        private val expr: String,
        private val currentSheet: String,
        private val resolveSheet: (String) -> String?,
        private val evalCell: (String, Int, Int) -> EvalVal,
        private val sheetDataMap: Map<String, Map<Pair<Int, Int>, RawCell>>,
    ) {
        private var pos = 0

        fun parse(): EvalVal {
            skipWs()
            if (pos >= expr.length) return EvalVal.Empty
            val res = parseComparison()
            skipWs()
            if (pos < expr.length) return EvalVal.Err("#VALUE!")
            return res
        }

        private fun skipWs() {
            while (pos < expr.length && expr[pos].isWhitespace()) pos++
        }

        private fun match(s: String): Boolean {
            skipWs()
            if (expr.startsWith(s, pos)) {
                pos += s.length
                return true
            }
            return false
        }

        private fun parseComparison(): EvalVal {
            var left = parseConcat()
            while (true) {
                skipWs()
                val op = when {
                    match("<>") || match("!=") -> "<>"
                    match("<=") -> "<="
                    match(">=") -> ">="
                    match("=") -> "="
                    match("<") -> "<"
                    match(">") -> ">"
                    else -> break
                }
                val right = parseConcat()
                left = compareVals(left, right, op)
            }
            return left
        }

        private fun parseConcat(): EvalVal {
            var left = parseAddSub()
            while (match("&")) {
                val right = parseAddSub()
                if (left is EvalVal.Err) return left
                if (right is EvalVal.Err) return right
                left = EvalVal.Str(asString(left) + asString(right))
            }
            return left
        }

        private fun parseAddSub(): EvalVal {
            var left = parseMulDiv()
            while (true) {
                skipWs()
                val op = when {
                    match("+") -> '+'
                    match("-") -> '-'
                    else -> break
                }
                val right = parseMulDiv()
                if (left is EvalVal.Err) return left
                if (right is EvalVal.Err) return right
                val l = asNum(left) ?: return EvalVal.Err("#VALUE!")
                val r = asNum(right) ?: return EvalVal.Err("#VALUE!")
                left = EvalVal.Num(if (op == '+') l + r else l - r)
            }
            return left
        }

        private fun parseMulDiv(): EvalVal {
            var left = parsePower()
            while (true) {
                skipWs()
                val op = when {
                    match("*") -> '*'
                    match("/") -> '/'
                    else -> break
                }
                val right = parsePower()
                if (left is EvalVal.Err) return left
                if (right is EvalVal.Err) return right
                val l = asNum(left) ?: return EvalVal.Err("#VALUE!")
                val r = asNum(right) ?: return EvalVal.Err("#VALUE!")
                if (op == '/' && r == 0.0) return EvalVal.Err("#DIV/0!")
                left = EvalVal.Num(if (op == '*') l * r else l / r)
            }
            return left
        }

        private fun parsePower(): EvalVal {
            var left = parseUnary()
            while (match("^")) {
                val right = parseUnary()
                if (left is EvalVal.Err) return left
                if (right is EvalVal.Err) return right
                val l = asNum(left) ?: return EvalVal.Err("#VALUE!")
                val r = asNum(right) ?: return EvalVal.Err("#VALUE!")
                left = EvalVal.Num(l.pow(r))
            }
            return left
        }

        private fun parseUnary(): EvalVal {
            skipWs()
            if (match("-")) {
                val v = parseUnary()
                return if (v is EvalVal.Err) v else EvalVal.Num(-(asNum(v) ?: return EvalVal.Err("#VALUE!")))
            }
            if (match("+")) return parseUnary()
            return parsePrimary()
        }

        private fun parsePrimary(): EvalVal {
            skipWs()
            if (pos >= expr.length) return EvalVal.Err("#VALUE!")
            val ch = expr[pos]
            if (ch == '(') {
                pos++
                val v = parseComparison()
                if (!match(")")) return EvalVal.Err("#VALUE!")
                return v
            }
            if (ch == '"') {
                pos++
                val sb = StringBuilder()
                while (pos < expr.length) {
                    if (expr[pos] == '"') {
                        if (pos + 1 < expr.length && expr[pos + 1] == '"') {
                            sb.append('"')
                            pos += 2
                        } else {
                            pos++
                            break
                        }
                    } else {
                        sb.append(expr[pos++])
                    }
                }
                return EvalVal.Str(sb.toString())
            }
            if (ch.isDigit() || ch == '.') {
                val start = pos
                while (pos < expr.length && (expr[pos].isDigit() || expr[pos] == '.')) pos++
                val num = expr.substring(start, pos).toDoubleOrNull() ?: return EvalVal.Err("#VALUE!")
                return if (match("%")) EvalVal.Num(num / 100.0) else EvalVal.Num(num)
            }
            // Identifier, function call, or sheet!cell
            val token = readRefOrIdent()
            if (token.equals("TRUE", true)) return EvalVal.Bool(true)
            if (token.equals("FALSE", true)) return EvalVal.Bool(false)

            skipWs()
            if (pos < expr.length && expr[pos] == '(') {
                pos++
                return evalFunctionCall(token.uppercase(Locale.US))
            }
            return resolveCellSingle(token)
        }

        private fun readRefOrIdent(): String {
            val start = pos
            if (pos < expr.length && expr[pos] == '\'') {
                pos++
                while (pos < expr.length && expr[pos] != '\'') pos++
                if (pos < expr.length) pos++
            }
            while (pos < expr.length) {
                val c = expr[pos]
                if (c.isLetterOrDigit() || c == '_' || c == '.' || c == '$' || c == '!' || c == ':') {
                    pos++
                } else {
                    break
                }
            }
            return expr.substring(start, pos)
        }

        private fun resolveCellSingle(token: String): EvalVal {
            val (sheet, ref) = splitSheetRef(token)
            val resolvedSheet = if (sheet != null) resolveSheet(sheet) ?: return EvalVal.Err("#REF!") else currentSheet
            val rc = parseCellRef(ref) ?: return EvalVal.Err("#NAME?")
            return evalCell(resolvedSheet, rc.first, rc.second)
        }

        private fun resolveRangeValues(argExpr: String): List<EvalVal> {
            val clean = argExpr.trim()
            if (!clean.contains(':')) {
                val v = Parser(clean, currentSheet, resolveSheet, evalCell, sheetDataMap).parse()
                return listOf(v)
            }
            val (sheetPart, rangePart) = splitSheetRef(clean)
            val targetSheet = if (sheetPart != null) resolveSheet(sheetPart) ?: return listOf(EvalVal.Err("#REF!")) else currentSheet
            val parts = rangePart.split(':', limit = 2)
            val start = parseCellRef(parts[0]) ?: return listOf(EvalVal.Err("#REF!"))
            val end = parseCellRef(parts[1]) ?: return listOf(EvalVal.Err("#REF!"))
            val r1 = minOf(start.first, end.first)
            val r2 = maxOf(start.first, end.first).coerceAtMost(r1 + 500)
            val c1 = minOf(start.second, end.second)
            val c2 = maxOf(start.second, end.second).coerceAtMost(c1 + 60)
            val out = ArrayList<EvalVal>()
            for (r in r1..r2) {
                for (c in c1..c2) {
                    out.add(evalCell(targetSheet, r, c))
                }
            }
            return out
        }

        private fun splitRawArgs(): List<String> {
            val args = mutableListOf<String>()
            var depth = 0
            var inStr = false
            val cur = StringBuilder()
            while (pos < expr.length) {
                val c = expr[pos++]
                if (c == '"') {
                    inStr = !inStr
                    cur.append(c)
                } else if (!inStr && c == '(') {
                    depth++
                    cur.append(c)
                } else if (!inStr && c == ')') {
                    if (depth == 0) {
                        val s = cur.toString().trim()
                        if (s.isNotEmpty() || args.isNotEmpty()) args.add(s)
                        return args
                    }
                    depth--
                    cur.append(c)
                } else if (!inStr && c == ',' && depth == 0) {
                    args.add(cur.toString().trim())
                    cur.setLength(0)
                } else {
                    cur.append(c)
                }
            }
            if (cur.isNotEmpty()) args.add(cur.toString().trim())
            return args
        }

        private fun evalArg(raw: String): EvalVal =
            Parser(raw, currentSheet, resolveSheet, evalCell, sheetDataMap).parse()

        private fun evalFunctionCall(fn: String): EvalVal {
            val rawArgs = splitRawArgs()
            if (fn !in SUPPORTED_FUNCTIONS) return EvalVal.Err("#NAME?")

            return when (fn) {
                "TODAY" -> EvalVal.Str(SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()))
                "NOW" -> EvalVal.Str(SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date()))
                "SUM", "AVERAGE", "AVG", "MIN", "MAX", "COUNT", "COUNTA", "COUNTBLANK" -> {
                    val vals = rawArgs.flatMap { resolveRangeValues(it) }
                    vals.firstOrNull { it is EvalVal.Err }?.let { return it }
                    when (fn) {
                        "SUM" -> EvalVal.Num(vals.sumOf { (it as? EvalVal.Num)?.v ?: 0.0 })
                        "AVERAGE", "AVG" -> {
                            val nums = vals.mapNotNull { (it as? EvalVal.Num)?.v }
                            if (nums.isEmpty()) EvalVal.Err("#DIV/0!") else EvalVal.Num(nums.average())
                        }
                        "MIN" -> EvalVal.Num(vals.mapNotNull { (it as? EvalVal.Num)?.v }.minOrNull() ?: 0.0)
                        "MAX" -> EvalVal.Num(vals.mapNotNull { (it as? EvalVal.Num)?.v }.maxOrNull() ?: 0.0)
                        "COUNT" -> EvalVal.Num(vals.count { it is EvalVal.Num }.toDouble())
                        "COUNTA" -> EvalVal.Num(vals.count { it !is EvalVal.Empty && asString(it).isNotEmpty() }.toDouble())
                        else -> EvalVal.Num(vals.count { it is EvalVal.Empty || asString(it).isEmpty() }.toDouble())
                    }
                }
                "ROUND", "ROUNDUP", "ROUNDDOWN" -> {
                    val v = asNum(evalArg(rawArgs.getOrNull(0) ?: return EvalVal.Err("#VALUE!"))) ?: return EvalVal.Err("#VALUE!")
                    val digits = (asNum(rawArgs.getOrNull(1)?.let(::evalArg) ?: EvalVal.Num(0.0)) ?: 0.0).toInt().coerceIn(-6, 10)
                    val factor = 10.0.pow(digits)
                    val r = when (fn) {
                        "ROUNDUP" -> if (v >= 0) ceil(v * factor) / factor else floor(v * factor) / factor
                        "ROUNDDOWN" -> if (v >= 0) floor(v * factor) / factor else ceil(v * factor) / factor
                        else -> round(v * factor) / factor
                    }
                    EvalVal.Num(r)
                }
                "INT" -> EvalVal.Num(floor(asNum(evalArg(rawArgs.getOrNull(0) ?: "0")) ?: return EvalVal.Err("#VALUE!")))
                "ABS" -> EvalVal.Num(abs(asNum(evalArg(rawArgs.getOrNull(0) ?: "0")) ?: return EvalVal.Err("#VALUE!")))
                "SQRT" -> {
                    val v = asNum(evalArg(rawArgs.getOrNull(0) ?: "0")) ?: return EvalVal.Err("#VALUE!")
                    if (v < 0) EvalVal.Err("#NUM!") else EvalVal.Num(sqrt(v))
                }
                "MOD" -> {
                    val a = asNum(evalArg(rawArgs.getOrNull(0) ?: "0")) ?: return EvalVal.Err("#VALUE!")
                    val b = asNum(evalArg(rawArgs.getOrNull(1) ?: "1")) ?: return EvalVal.Err("#VALUE!")
                    if (b == 0.0) EvalVal.Err("#DIV/0!") else EvalVal.Num(a % b)
                }
                "IF" -> {
                    val cond = evalArg(rawArgs.getOrNull(0) ?: return EvalVal.Err("#VALUE!"))
                    if (cond is EvalVal.Err) return cond
                    val branch = if (asBool(cond)) rawArgs.getOrNull(1) else rawArgs.getOrNull(2)
                    if (branch == null) EvalVal.Bool(false) else evalArg(branch)
                }
                "IFS" -> {
                    var idx = 0
                    while (idx + 1 < rawArgs.size) {
                        val cond = evalArg(rawArgs[idx])
                        if (cond is EvalVal.Err) return cond
                        if (asBool(cond)) return evalArg(rawArgs[idx + 1])
                        idx += 2
                    }
                    EvalVal.Err("#N/A")
                }
                "IFERROR", "IFNA" -> {
                    val primary = evalArg(rawArgs.getOrNull(0) ?: return EvalVal.Err("#VALUE!"))
                    val fallback = rawArgs.getOrNull(1)?.let(::evalArg) ?: EvalVal.Str("")
                    if (primary is EvalVal.Err && (fn == "IFERROR" || primary.code == "#N/A")) fallback else primary
                }
                "AND" -> EvalVal.Bool(rawArgs.all { asBool(evalArg(it)) })
                "OR" -> EvalVal.Bool(rawArgs.any { asBool(evalArg(it)) })
                "NOT" -> EvalVal.Bool(!asBool(evalArg(rawArgs.getOrNull(0) ?: "FALSE")))
                "SUMIF", "COUNTIF", "AVERAGEIF" -> {
                    if (rawArgs.size < 2) return EvalVal.Err("#VALUE!")
                    val critRange = resolveRangeValues(rawArgs[0])
                    val criteria = asString(evalArg(rawArgs[1]))
                    val sumRange = if (rawArgs.size >= 3) resolveRangeValues(rawArgs[2]) else critRange
                    val matched = critRange.indices.filter { idx -> matchesCriteria(critRange[idx], criteria) }
                    when (fn) {
                        "COUNTIF" -> EvalVal.Num(matched.size.toDouble())
                        "SUMIF" -> EvalVal.Num(matched.sumOf { (sumRange.getOrNull(it) as? EvalVal.Num)?.v ?: 0.0 })
                        else -> {
                            val nums = matched.mapNotNull { (sumRange.getOrNull(it) as? EvalVal.Num)?.v }
                            if (nums.isEmpty()) EvalVal.Err("#DIV/0!") else EvalVal.Num(nums.average())
                        }
                    }
                }
                "SUMIFS", "COUNTIFS" -> {
                    if (fn == "SUMIFS" && rawArgs.size < 3) return EvalVal.Err("#VALUE!")
                    if (fn == "COUNTIFS" && rawArgs.size < 2) return EvalVal.Err("#VALUE!")
                    val sumRange = if (fn == "SUMIFS") resolveRangeValues(rawArgs[0]) else emptyList()
                    val pairStart = if (fn == "SUMIFS") 1 else 0
                    val pairs = mutableListOf<Pair<List<EvalVal>, String>>()
                    var i = pairStart
                    while (i + 1 < rawArgs.size) {
                        pairs.add(resolveRangeValues(rawArgs[i]) to asString(evalArg(rawArgs[i + 1])))
                        i += 2
                    }
                    val len = pairs.firstOrNull()?.first?.size ?: 0
                    var total = 0.0
                    var count = 0
                    for (idx in 0 until len) {
                        if (pairs.all { (range, crit) -> idx < range.size && matchesCriteria(range[idx], crit) }) {
                            count++
                            if (fn == "SUMIFS") {
                                total += (sumRange.getOrNull(idx) as? EvalVal.Num)?.v ?: 0.0
                            }
                        }
                    }
                    EvalVal.Num(if (fn == "SUMIFS") total else count.toDouble())
                }
                "VLOOKUP" -> {
                    if (rawArgs.size < 3) return EvalVal.Err("#VALUE!")
                    val lookup = evalArg(rawArgs[0])
                    val colIdx = (asNum(evalArg(rawArgs[2])) ?: 1.0).toInt()
                    val (sheetPart, rangePart) = splitSheetRef(rawArgs[1].trim())
                    val targetSheet = if (sheetPart != null) resolveSheet(sheetPart) ?: return EvalVal.Err("#REF!") else currentSheet
                    val parts = rangePart.split(':', limit = 2)
                    val sRc = parseCellRef(parts.getOrNull(0).orEmpty()) ?: return EvalVal.Err("#REF!")
                    val eRc = parseCellRef(parts.getOrNull(1).orEmpty()) ?: return EvalVal.Err("#REF!")
                    val targetCol = sRc.second + colIdx - 1
                    if (targetCol < sRc.second || targetCol > eRc.second) return EvalVal.Err("#REF!")
                    for (r in sRc.first..eRc.first) {
                        val candidate = evalCell(targetSheet, r, sRc.second)
                        if (asString(candidate).equals(asString(lookup), ignoreCase = true)) {
                            return evalCell(targetSheet, r, targetCol)
                        }
                    }
                    EvalVal.Err("#N/A")
                }
                "MATCH" -> {
                    if (rawArgs.size < 2) return EvalVal.Err("#VALUE!")
                    val needle = asString(evalArg(rawArgs[0]))
                    val range = resolveRangeValues(rawArgs[1])
                    val idx = range.indexOfFirst { asString(it).equals(needle, ignoreCase = true) }
                    if (idx < 0) EvalVal.Err("#N/A") else EvalVal.Num((idx + 1).toDouble())
                }
                "INDEX" -> {
                    if (rawArgs.size < 2) return EvalVal.Err("#VALUE!")
                    val range = resolveRangeValues(rawArgs[0])
                    val rowIdx = (asNum(evalArg(rawArgs[1])) ?: 1.0).toInt()
                    range.getOrNull(rowIdx - 1) ?: EvalVal.Err("#REF!")
                }
                "LEN" -> EvalVal.Num(asString(evalArg(rawArgs.getOrNull(0) ?: "\"\"")).length.toDouble())
                "TRIM" -> EvalVal.Str(asString(evalArg(rawArgs.getOrNull(0) ?: "\"\"")).trim())
                "UPPER" -> EvalVal.Str(asString(evalArg(rawArgs.getOrNull(0) ?: "\"\"")).uppercase())
                "LOWER" -> EvalVal.Str(asString(evalArg(rawArgs.getOrNull(0) ?: "\"\"")).lowercase())
                "LEFT" -> {
                    val s = asString(evalArg(rawArgs.getOrNull(0) ?: "\"\""))
                    val n = (asNum(rawArgs.getOrNull(1)?.let(::evalArg) ?: EvalVal.Num(1.0)) ?: 1.0).toInt().coerceAtLeast(0)
                    EvalVal.Str(s.take(n))
                }
                "RIGHT" -> {
                    val s = asString(evalArg(rawArgs.getOrNull(0) ?: "\"\""))
                    val n = (asNum(rawArgs.getOrNull(1)?.let(::evalArg) ?: EvalVal.Num(1.0)) ?: 1.0).toInt().coerceAtLeast(0)
                    EvalVal.Str(s.takeLast(n))
                }
                "MID" -> {
                    val s = asString(evalArg(rawArgs.getOrNull(0) ?: "\"\""))
                    val start = ((asNum(evalArg(rawArgs.getOrNull(1) ?: "1")) ?: 1.0).toInt() - 1).coerceAtLeast(0)
                    val len = (asNum(evalArg(rawArgs.getOrNull(2) ?: "1")) ?: 1.0).toInt().coerceAtLeast(0)
                    EvalVal.Str(if (start >= s.length) "" else s.substring(start, (start + len).coerceAtMost(s.length)))
                }
                "CONCAT", "CONCATENATE" -> EvalVal.Str(rawArgs.joinToString("") { asString(evalArg(it)) })
                "VALUE" -> asNum(evalArg(rawArgs.getOrNull(0) ?: "0"))?.let { EvalVal.Num(it) } ?: EvalVal.Err("#VALUE!")
                "TEXT" -> EvalVal.Str(asString(evalArg(rawArgs.getOrNull(0) ?: "\"\"")))
                else -> EvalVal.Err("#NAME?")
            }
        }
    }

    private fun matchesCriteria(cellVal: EvalVal, criteria: String): Boolean {
        val c = criteria.trim()
        val ops = listOf(">=", "<=", "<>", "=", ">", "<")
        val op = ops.firstOrNull { c.startsWith(it) }
        if (op != null) {
            val rhsStr = c.removePrefix(op).trim()
            val rhsNum = rhsStr.toDoubleOrNull()
            val lhsNum = asNum(cellVal)
            return if (rhsNum != null && lhsNum != null) {
                when (op) {
                    ">=" -> lhsNum >= rhsNum
                    "<=" -> lhsNum <= rhsNum
                    ">" -> lhsNum > rhsNum
                    "<" -> lhsNum < rhsNum
                    "<>" -> lhsNum != rhsNum
                    else -> lhsNum == rhsNum
                }
            } else {
                val lhsStr = asString(cellVal)
                if (op == "<>") !lhsStr.equals(rhsStr, true) else lhsStr.equals(rhsStr, true)
            }
        }
        val numC = c.toDoubleOrNull()
        val numL = asNum(cellVal)
        if (numC != null && numL != null) return numC == numL
        if (c.contains('*') || c.contains('?')) {
            val regex = Regex("^" + Regex.escape(c).replace("\\*", ".*").replace("\\?", ".") + "$", RegexOption.IGNORE_CASE)
            return regex.matches(asString(cellVal))
        }
        return asString(cellVal).equals(c, ignoreCase = true)
    }

    private fun compareVals(left: EvalVal, right: EvalVal, op: String): EvalVal {
        if (left is EvalVal.Err) return left
        if (right is EvalVal.Err) return right
        val ln = asNum(left)
        val rn = asNum(right)
        val res = if (ln != null && rn != null) {
            when (op) {
                "=" -> ln == rn
                "<>" -> ln != rn
                "<" -> ln < rn
                "<=" -> ln <= rn
                ">" -> ln > rn
                else -> ln >= rn
            }
        } else {
            val cmp = asString(left).compareTo(asString(right), ignoreCase = true)
            when (op) {
                "=" -> cmp == 0
                "<>" -> cmp != 0
                "<" -> cmp < 0
                "<=" -> cmp <= 0
                ">" -> cmp > 0
                else -> cmp >= 0
            }
        }
        return EvalVal.Bool(res)
    }

    private fun asNum(v: EvalVal): Double? = when (v) {
        is EvalVal.Num -> v.v
        is EvalVal.Bool -> if (v.v) 1.0 else 0.0
        is EvalVal.Empty -> 0.0
        is EvalVal.Str -> v.v.trim().toDoubleOrNull()
        is EvalVal.Err -> null
    }

    private fun asBool(v: EvalVal): Boolean = when (v) {
        is EvalVal.Bool -> v.v
        is EvalVal.Num -> v.v != 0.0
        is EvalVal.Str -> v.v.equals("true", true)
        else -> false
    }

    private fun asString(v: EvalVal): String = when (v) {
        is EvalVal.Str -> v.v
        is EvalVal.Num -> if (v.v % 1.0 == 0.0 && abs(v.v) < 1e14) v.v.toLong().toString() else v.v.toString()
        is EvalVal.Bool -> if (v.v) "TRUE" else "FALSE"
        is EvalVal.Empty -> ""
        is EvalVal.Err -> v.code
    }

    private fun evalExpr(
        formula: String,
        currentSheet: String,
        resolveSheet: (String) -> String?,
        evalCell: (String, Int, Int) -> EvalVal,
        sheetDataMap: Map<String, Map<Pair<Int, Int>, RawCell>>,
    ): EvalVal = Parser(formula.removePrefix("="), currentSheet, resolveSheet, evalCell, sheetDataMap).parse()

    private fun splitSheetRef(token: String): Pair<String?, String> {
        val bang = token.indexOf('!')
        if (bang < 0) return null to token
        val rawSheet = token.substring(0, bang).trim().trim('\'')
        val ref = token.substring(bang + 1).trim()
        return rawSheet to ref
    }

    fun parseCellRef(raw: String): Pair<Int, Int>? {
        val clean = raw.replace("$", "").trim().uppercase(Locale.US)
        val letters = clean.takeWhile { it.isLetter() }
        val digits = clean.drop(letters.length)
        if (letters.isEmpty() || digits.isEmpty()) return null
        val row = digits.toIntOrNull() ?: return null
        var col = 0
        for (ch in letters) col = col * 26 + (ch - 'A' + 1)
        return row to (col - 1)
    }

    private fun readLiteral(cellEl: Element, sharedStrings: List<String>): EvalVal {
        val type = cellEl.getAttribute("t")
        val vText = cellEl.getElementsByTagNameNS("*", "v").item(0)?.textContent.orEmpty()
        return when (type) {
            "s" -> {
                val idx = vText.toIntOrNull()
                if (idx != null && idx in sharedStrings.indices) EvalVal.Str(sharedStrings[idx]) else EvalVal.Str(vText)
            }
            "inlineStr" -> {
                val ts = cellEl.getElementsByTagNameNS("*", "t")
                EvalVal.Str((0 until ts.length).joinToString("") { ts.item(it).textContent.orEmpty() })
            }
            "b" -> EvalVal.Bool(vText == "1")
            "str" -> EvalVal.Str(vText)
            else -> vText.toDoubleOrNull()?.let { EvalVal.Num(it) } ?: if (vText.isEmpty()) EvalVal.Empty else EvalVal.Str(vText)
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
}
