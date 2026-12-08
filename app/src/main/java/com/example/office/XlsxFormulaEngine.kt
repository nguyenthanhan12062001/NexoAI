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
    val unsupportedFunctions: Set<String> = emptySet(),
)

object XlsxFormulaEngine {

    private val SUPPORTED_FUNCTIONS = setOf(
        "SUM", "AVERAGE", "AVG", "MIN", "MAX", "MEDIAN", "LARGE", "SMALL", "RANK",
        "COUNT", "COUNTA", "COUNTBLANK", "SUMPRODUCT",
        "STDEV", "STDEV.S", "VAR", "VAR.S",
        "ROUND", "ROUNDUP", "ROUNDDOWN", "INT", "ABS", "MOD", "SQRT", "POWER", "CEILING", "FLOOR",
        "PMT",
        "IF", "IFS", "IFERROR", "IFNA", "AND", "OR", "NOT",
        "ISBLANK", "ISNUMBER", "ISTEXT", "ISERR", "ISERROR", "ISLOGICAL", "NA",
        "SUMIF", "SUMIFS", "COUNTIF", "COUNTIFS", "AVERAGEIF", "AVERAGEIFS", "MAXIFS", "MINIFS",
        "VLOOKUP", "HLOOKUP", "XLOOKUP", "INDEX", "MATCH",
        "LEN", "TRIM", "UPPER", "LOWER", "PROPER", "LEFT", "RIGHT", "MID",
        "FIND", "SEARCH", "REPLACE", "REPT", "EXACT",
        "SUBSTITUTE", "TEXTJOIN", "CONCAT", "CONCATENATE",
        "TODAY", "NOW", "DATE", "YEAR", "MONTH", "DAY", "EDATE", "EOMONTH", "TEXT", "VALUE",
    )

    fun getSupportedFunctions(): Set<String> = SUPPORTED_FUNCTIONS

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

    fun evaluateCell(file: File, sheetSelector: String, cellRef: String): String {
        val reportContext = evaluateWorkbookInternal(file, recalculate = false)
        val sheets = KotlinOoxmlEngine.listXlsxSheets(file)
        val idx = sheetSelector.toIntOrNull()
        val sheet = sheets.firstOrNull { (idx != null && it.index == idx) || it.name.equals(sheetSelector, true) }
            ?: throw IllegalArgumentException("Sheet not found: $sheetSelector")
        val rc = parseCellRef(cellRef) ?: throw IllegalArgumentException("Invalid cell reference: $cellRef")
        return asString(reportContext.evalCell(sheet.name, rc.first, rc.second))
    }

    fun auditWorkbook(file: File, recalculate: Boolean = true): XlsxAuditReport {
        val entries = readZip(file)
        val sheets = KotlinOoxmlEngine.listXlsxSheets(file)
        if (sheets.isEmpty()) return XlsxAuditReport(0, 0, listOf("Workbook has no sheets."))
        val sharedStrings = loadSharedStrings(entries)
        val definedNames = loadDefinedNames(entries)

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
        val unsupported = linkedSetOf<String>()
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
                evalExpr(cell.formula, sheetName, ::resolveSheetName, ::evalCell, sheetDataMap, definedNames, unsupported)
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

                val localUnsupported = linkedSetOf<String>()
                val evaluated = evalExpr(
                    formula = formula,
                    currentSheet = sheet.name,
                    resolveSheet = ::resolveSheetName,
                    evalCell = ::evalCell,
                    sheetDataMap = sheetDataMap,
                    definedNames = definedNames,
                    unsupportedSink = localUnsupported,
                )
                cache[Triple(sheet.name, rc.first, rc.second)] = evaluated
                unsupported.addAll(localUnsupported)

                if (evaluated is EvalVal.Err) {
                    val extra = if (localUnsupported.isNotEmpty()) {
                        " (Unsupported function: ${localUnsupported.joinToString()})"
                    } else {
                        ""
                    }
                    issues.add("${sheet.name}!$ref ('=$formula') -> ${evaluated.code}$extra")
                }
                if (recalculate && evaluated !is EvalVal.Empty) {
                    writeCachedValue(doc, ns, c, evaluated)
                    sheetModified = true
                    if (evaluated !is EvalVal.Err) recalcCount++
                }
            }
            if (sheetModified) {
                entries[sheet.path] = serializeXml(doc)
            }
        }
        if (recalculate && docsBySheet.isNotEmpty() && totalFormulas > 0) {
            writeZip(file, entries)
        }
        return XlsxAuditReport(totalFormulas, recalcCount, issues, unsupported)
    }

    private class WorkbookEvalHandle(
        val evalCell: (String, Int, Int) -> EvalVal,
    )

    private fun evaluateWorkbookInternal(file: File, recalculate: Boolean): WorkbookEvalHandle {
        val entries = readZip(file)
        val sheets = KotlinOoxmlEngine.listXlsxSheets(file)
        val sharedStrings = loadSharedStrings(entries)
        val definedNames = loadDefinedNames(entries)
        val sheetDataMap = LinkedHashMap<String, MutableMap<Pair<Int, Int>, RawCell>>()
        val sheetNamesExact = sheets.map { it.name }

        for (sheet in sheets) {
            val bytes = entries[sheet.path] ?: continue
            val doc = parseXml(bytes)
            val cellsMap = LinkedHashMap<Pair<Int, Int>, RawCell>()
            val cNodes = doc.getElementsByTagNameNS("*", "c")
            for (i in 0 until cNodes.length) {
                val c = cNodes.item(i) as? Element ?: continue
                val rc = parseCellRef(c.getAttribute("r")) ?: continue
                val fText = c.getElementsByTagNameNS("*", "f").item(0)?.textContent?.trim()?.takeIf { it.isNotEmpty() }
                cellsMap[rc] = RawCell(formula = fText, literal = readLiteral(c, sharedStrings))
            }
            sheetDataMap[sheet.name] = cellsMap
        }
        val cache = LinkedHashMap<Triple<String, Int, Int>, EvalVal>()
        val visiting = LinkedHashSet<Triple<String, Int, Int>>()
        fun resolveSheetName(raw: String): String? =
            sheetNamesExact.firstOrNull { it.equals(raw.trim().trim('\''), ignoreCase = true) }

        fun evalCellFn(sheetName: String, row: Int, col: Int): EvalVal {
            val key = Triple(sheetName, row, col)
            cache[key]?.let { return it }
            if (!visiting.add(key)) return EvalVal.Err("#CIRC!")
            val cell = sheetDataMap[sheetName]?.get(row to col)
            val result = when {
                cell == null -> EvalVal.Empty
                cell.formula != null -> evalExpr(
                    cell.formula, sheetName, ::resolveSheetName, ::evalCellFn, sheetDataMap, definedNames, null,
                )
                else -> cell.literal
            }
            visiting.remove(key)
            cache[key] = result
            return result
        }
        return WorkbookEvalHandle(::evalCellFn)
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
            is EvalVal.Err -> {
                c.setAttribute("t", "e")
                vEl.textContent = valObj.code
            }
            EvalVal.Empty -> return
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
        private val definedNames: Map<String, String> = emptyMap(),
        private val unsupportedSink: MutableSet<String>? = null,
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

        private fun resolveDefinedNameTarget(token: String): String? {
            val clean = token.trim().uppercase(Locale.US)
            return definedNames[clean]
        }

        private fun resolveCellSingle(token: String): EvalVal {
            val named = resolveDefinedNameTarget(token)
            val resolvedToken = named ?: token
            val (sheet, ref) = splitSheetRef(resolvedToken)
            val resolvedSheet = if (sheet != null) resolveSheet(sheet) ?: return EvalVal.Err("#REF!") else currentSheet
            val rc = parseCellRef(ref) ?: return EvalVal.Err("#NAME?")
            return evalCell(resolvedSheet, rc.first, rc.second)
        }

        private data class RangeRect(
            val sheetName: String,
            val r1: Int,
            val c1: Int,
            val r2: Int,
            val c2: Int,
        )

        private fun resolveRangeRect(argExpr: String): RangeRect? {
            val trimmed = argExpr.trim()
            val clean = resolveDefinedNameTarget(trimmed) ?: trimmed
            val (sheetPart, rangePart) = splitSheetRef(clean)
            val targetSheet = if (sheetPart != null) resolveSheet(sheetPart) ?: return null else currentSheet
            val parts = rangePart.split(':', limit = 2)
            val start = parseCellRef(parts[0]) ?: return null
            val end = if (parts.size > 1) (parseCellRef(parts[1]) ?: return null) else start
            return RangeRect(
                sheetName = targetSheet,
                r1 = minOf(start.first, end.first),
                c1 = minOf(start.second, end.second),
                r2 = maxOf(start.first, end.first).coerceAtMost(minOf(start.first, end.first) + 2000),
                c2 = maxOf(start.second, end.second).coerceAtMost(minOf(start.second, end.second) + 100),
            )
        }

        private fun resolveRangeValues(argExpr: String): List<EvalVal> {
            val trimmed = argExpr.trim()
            val clean = resolveDefinedNameTarget(trimmed) ?: trimmed
            if (!clean.contains(':')) {
                val rect = resolveRangeRect(clean)
                if (rect != null) return listOf(evalCell(rect.sheetName, rect.r1, rect.c1))
                val v = Parser(clean, currentSheet, resolveSheet, evalCell, sheetDataMap, definedNames, unsupportedSink).parse()
                return listOf(v)
            }
            val rect = resolveRangeRect(clean) ?: return listOf(EvalVal.Err("#REF!"))
            val out = ArrayList<EvalVal>()
            for (r in rect.r1..rect.r2) {
                for (c in rect.c1..rect.c2) {
                    out.add(evalCell(rect.sheetName, r, c))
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
            Parser(raw, currentSheet, resolveSheet, evalCell, sheetDataMap, definedNames, unsupportedSink).parse()

        private fun valuesEqual(a: EvalVal, b: EvalVal): Boolean {
            if (a is EvalVal.Err || b is EvalVal.Err) return false
            val an = asNum(a)
            val bn = asNum(b)
            if (an != null && bn != null && a !is EvalVal.Empty && b !is EvalVal.Empty) {
                return abs(an - bn) < 1e-9
            }
            return asString(a).equals(asString(b), ignoreCase = true)
        }

        private fun evalFunctionCall(fn: String): EvalVal {
            val rawArgs = splitRawArgs()
            if (fn !in SUPPORTED_FUNCTIONS) {
                unsupportedSink?.add(fn)
                return EvalVal.Err("#NAME?")
            }

            return when (fn) {
                "TODAY" -> EvalVal.Str(SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()))
                "NOW" -> EvalVal.Str(SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date()))
                "NA" -> EvalVal.Err("#N/A")
                "DATE" -> {
                    if (rawArgs.size < 3) return EvalVal.Err("#VALUE!")
                    val y = (asNum(evalArg(rawArgs[0])) ?: return EvalVal.Err("#VALUE!")).toInt()
                    val m = (asNum(evalArg(rawArgs[1])) ?: return EvalVal.Err("#VALUE!")).toInt()
                    val d = (asNum(evalArg(rawArgs[2])) ?: return EvalVal.Err("#VALUE!")).toInt()
                    val cal = java.util.Calendar.getInstance(Locale.US).apply {
                        clear()
                        set(y, m - 1, d)
                    }
                    EvalVal.Str(SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time))
                }
                "SUM", "AVERAGE", "AVG", "MIN", "MAX", "COUNT", "COUNTA", "COUNTBLANK",
                "STDEV", "STDEV.S", "VAR", "VAR.S" -> {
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
                        "COUNTBLANK" -> EvalVal.Num(vals.count { it is EvalVal.Empty || asString(it).isEmpty() }.toDouble())
                        else -> {
                            val nums = vals.mapNotNull { (it as? EvalVal.Num)?.v }
                            if (nums.size < 2) return EvalVal.Err("#DIV/0!")
                            val mean = nums.average()
                            val variance = nums.sumOf { (it - mean) * (it - mean) } / (nums.size - 1)
                            EvalVal.Num(if (fn.startsWith("VAR")) variance else sqrt(variance))
                        }
                    }
                }
                "ROUND", "ROUNDUP", "ROUNDDOWN", "CEILING", "FLOOR" -> {
                    val v = asNum(evalArg(rawArgs.getOrNull(0) ?: return EvalVal.Err("#VALUE!"))) ?: return EvalVal.Err("#VALUE!")
                    if (fn == "CEILING" || fn == "FLOOR") {
                        val sig = asNum(rawArgs.getOrNull(1)?.let(::evalArg) ?: EvalVal.Num(1.0)) ?: return EvalVal.Err("#VALUE!")
                        if (sig == 0.0) return EvalVal.Num(0.0)
                        return EvalVal.Num(if (fn == "CEILING") ceil(v / sig) * sig else floor(v / sig) * sig)
                    }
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
                "POWER" -> {
                    val a = asNum(evalArg(rawArgs.getOrNull(0) ?: return EvalVal.Err("#VALUE!"))) ?: return EvalVal.Err("#VALUE!")
                    val b = asNum(evalArg(rawArgs.getOrNull(1) ?: return EvalVal.Err("#VALUE!"))) ?: return EvalVal.Err("#VALUE!")
                    val p = a.pow(b)
                    if (p.isNaN() || p.isInfinite()) EvalVal.Err("#NUM!") else EvalVal.Num(p)
                }
                "PMT" -> {
                    if (rawArgs.size < 3) return EvalVal.Err("#VALUE!")
                    val rate = asNum(evalArg(rawArgs[0])) ?: return EvalVal.Err("#VALUE!")
                    val nper = asNum(evalArg(rawArgs[1])) ?: return EvalVal.Err("#VALUE!")
                    val pv = asNum(evalArg(rawArgs[2])) ?: return EvalVal.Err("#VALUE!")
                    if (nper == 0.0) return EvalVal.Err("#NUM!")
                    val pmt = if (abs(rate) < 1e-12) {
                        -pv / nper
                    } else {
                        val pvif = (1.0 + rate).pow(nper)
                        -rate * pv * pvif / (pvif - 1.0)
                    }
                    EvalVal.Num(pmt)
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
                "SUMIFS", "COUNTIFS", "AVERAGEIFS", "MAXIFS", "MINIFS" -> {
                    val needsTargetRange = fn != "COUNTIFS"
                    if (needsTargetRange && rawArgs.size < 3) return EvalVal.Err("#VALUE!")
                    if (!needsTargetRange && rawArgs.size < 2) return EvalVal.Err("#VALUE!")
                    val targetRange = if (needsTargetRange) resolveRangeValues(rawArgs[0]) else emptyList()
                    val pairStart = if (needsTargetRange) 1 else 0
                    val pairs = mutableListOf<Pair<List<EvalVal>, String>>()
                    var i = pairStart
                    while (i + 1 < rawArgs.size) {
                        pairs.add(resolveRangeValues(rawArgs[i]) to asString(evalArg(rawArgs[i + 1])))
                        i += 2
                    }
                    val len = pairs.firstOrNull()?.first?.size ?: 0
                    val matchedNums = mutableListOf<Double>()
                    var count = 0
                    for (idx in 0 until len) {
                        if (pairs.all { (range, crit) -> idx < range.size && matchesCriteria(range[idx], crit) }) {
                            count++
                            if (needsTargetRange) {
                                (targetRange.getOrNull(idx) as? EvalVal.Num)?.v?.let { matchedNums.add(it) }
                            }
                        }
                    }
                    when (fn) {
                        "COUNTIFS" -> EvalVal.Num(count.toDouble())
                        "SUMIFS" -> EvalVal.Num(matchedNums.sum())
                        "AVERAGEIFS" -> if (matchedNums.isEmpty()) EvalVal.Err("#DIV/0!") else EvalVal.Num(matchedNums.average())
                        "MAXIFS" -> EvalVal.Num(matchedNums.maxOrNull() ?: 0.0)
                        else -> EvalVal.Num(matchedNums.minOrNull() ?: 0.0)
                    }
                }
                "VLOOKUP" -> {
                    if (rawArgs.size < 3) return EvalVal.Err("#VALUE!")
                    val lookup = evalArg(rawArgs[0])
                    if (lookup is EvalVal.Err) return lookup
                    val colIdx = (asNum(evalArg(rawArgs[2])) ?: 1.0).toInt()
                    // Excel: 4th arg range_lookup defaults to TRUE (approximate); FALSE = exact match
                    val rangeLookup = rawArgs.getOrNull(3)?.let { asBool(evalArg(it)) } ?: true
                    val exactMatch = !rangeLookup
                    val rect = resolveRangeRect(rawArgs[1]) ?: return EvalVal.Err("#REF!")
                    val targetCol = rect.c1 + colIdx - 1
                    if (targetCol < rect.c1 || targetCol > rect.c2) return EvalVal.Err("#REF!")
                    for (r in rect.r1..rect.r2) {
                        val candidate = evalCell(rect.sheetName, r, rect.c1)
                        if (valuesEqual(candidate, lookup)) {
                            return evalCell(rect.sheetName, r, targetCol)
                        }
                    }
                    if (!exactMatch) {
                        val needleNum = asNum(lookup)
                        var bestRow: Int? = null
                        for (r in rect.r1..rect.r2) {
                            val cand = evalCell(rect.sheetName, r, rect.c1)
                            val cNum = asNum(cand)
                            if (needleNum != null && cNum != null && cand !is EvalVal.Empty && cNum <= needleNum) {
                                bestRow = r
                            }
                        }
                        if (bestRow != null) return evalCell(rect.sheetName, bestRow, targetCol)
                    }
                    EvalVal.Err("#N/A")
                }
                "HLOOKUP" -> {
                    if (rawArgs.size < 3) return EvalVal.Err("#VALUE!")
                    val lookup = evalArg(rawArgs[0])
                    if (lookup is EvalVal.Err) return lookup
                    val rowIdx = (asNum(evalArg(rawArgs[2])) ?: 1.0).toInt()
                    val rangeLookup = rawArgs.getOrNull(3)?.let { asBool(evalArg(it)) } ?: true
                    val rect = resolveRangeRect(rawArgs[1]) ?: return EvalVal.Err("#REF!")
                    val targetRow = rect.r1 + rowIdx - 1
                    if (targetRow < rect.r1 || targetRow > rect.r2) return EvalVal.Err("#REF!")
                    for (c in rect.c1..rect.c2) {
                        val candidate = evalCell(rect.sheetName, rect.r1, c)
                        if (valuesEqual(candidate, lookup)) {
                            return evalCell(rect.sheetName, targetRow, c)
                        }
                    }
                    if (rangeLookup) {
                        val needleNum = asNum(lookup)
                        var bestCol: Int? = null
                        for (c in rect.c1..rect.c2) {
                            val cand = evalCell(rect.sheetName, rect.r1, c)
                            val cNum = asNum(cand)
                            if (needleNum != null && cNum != null && cand !is EvalVal.Empty && cNum <= needleNum) {
                                bestCol = c
                            }
                        }
                        if (bestCol != null) return evalCell(rect.sheetName, targetRow, bestCol)
                    }
                    EvalVal.Err("#N/A")
                }
                "XLOOKUP" -> {
                    if (rawArgs.size < 3) return EvalVal.Err("#VALUE!")
                    val needle = evalArg(rawArgs[0])
                    val lookupVals = resolveRangeValues(rawArgs[1])
                    val returnVals = resolveRangeValues(rawArgs[2])
                    val notFoundVal = rawArgs.getOrNull(3)?.let(::evalArg) ?: EvalVal.Err("#N/A")
                    val idx = lookupVals.indexOfFirst { valuesEqual(it, needle) }
                    if (idx >= 0) returnVals.getOrNull(idx) ?: notFoundVal else notFoundVal
                }
                "MATCH" -> {
                    if (rawArgs.size < 2) return EvalVal.Err("#VALUE!")
                    val needle = evalArg(rawArgs[0])
                    val range = resolveRangeValues(rawArgs[1])
                    val idx = range.indexOfFirst { valuesEqual(it, needle) }
                    if (idx < 0) EvalVal.Err("#N/A") else EvalVal.Num((idx + 1).toDouble())
                }
                "INDEX" -> {
                    if (rawArgs.size < 2) return EvalVal.Err("#VALUE!")
                    val rowIdx = (asNum(evalArg(rawArgs[1])) ?: 1.0).toInt()
                    val colIdx = rawArgs.getOrNull(2)?.let { (asNum(evalArg(it)) ?: 1.0).toInt() }
                    val rect = resolveRangeRect(rawArgs[0])
                    if (rect != null && colIdx != null) {
                        val targetR = rect.r1 + rowIdx - 1
                        val targetC = rect.c1 + colIdx - 1
                        if (targetR !in rect.r1..rect.r2 || targetC !in rect.c1..rect.c2) {
                            EvalVal.Err("#REF!")
                        } else {
                            evalCell(rect.sheetName, targetR, targetC)
                        }
                    } else {
                        val range = resolveRangeValues(rawArgs[0])
                        range.getOrNull(rowIdx - 1) ?: EvalVal.Err("#REF!")
                    }
                }
                "MEDIAN" -> {
                    val nums = rawArgs.flatMap { resolveRangeValues(it) }.mapNotNull { (it as? EvalVal.Num)?.v }.sorted()
                    if (nums.isEmpty()) EvalVal.Err("#NUM!")
                    else if (nums.size % 2 == 1) EvalVal.Num(nums[nums.size / 2])
                    else EvalVal.Num((nums[nums.size / 2 - 1] + nums[nums.size / 2]) / 2.0)
                }
                "LARGE", "SMALL" -> {
                    if (rawArgs.size < 2) return EvalVal.Err("#VALUE!")
                    val nums = resolveRangeValues(rawArgs[0]).mapNotNull { (it as? EvalVal.Num)?.v }
                        .let { if (fn == "LARGE") it.sortedDescending() else it.sorted() }
                    val k = (asNum(evalArg(rawArgs[1])) ?: 1.0).toInt()
                    nums.getOrNull(k - 1)?.let { EvalVal.Num(it) } ?: EvalVal.Err("#NUM!")
                }
                "RANK" -> {
                    if (rawArgs.size < 2) return EvalVal.Err("#VALUE!")
                    val x = asNum(evalArg(rawArgs[0])) ?: return EvalVal.Err("#VALUE!")
                    val nums = resolveRangeValues(rawArgs[1]).mapNotNull { (it as? EvalVal.Num)?.v }
                    val ascending = (asNum(rawArgs.getOrNull(2)?.let(::evalArg) ?: EvalVal.Num(0.0)) ?: 0.0) != 0.0
                    val sorted = if (ascending) nums.sorted() else nums.sortedDescending()
                    val idx = sorted.indexOfFirst { abs(it - x) < 1e-9 }
                    if (idx < 0) EvalVal.Err("#N/A") else EvalVal.Num((idx + 1).toDouble())
                }
                "SUMPRODUCT" -> {
                    if (rawArgs.isEmpty()) return EvalVal.Err("#VALUE!")
                    val arrays = rawArgs.map { arg -> resolveRangeValues(arg).map { (it as? EvalVal.Num)?.v ?: asNum(it) ?: 0.0 } }
                    val minLen = arrays.minOfOrNull { it.size } ?: 0
                    var sum = 0.0
                    for (i in 0 until minLen) {
                        var prod = 1.0
                        for (arr in arrays) prod *= arr[i]
                        sum += prod
                    }
                    EvalVal.Num(sum)
                }
                "ISBLANK" -> {
                    val v = rawArgs.getOrNull(0)?.let(::evalArg) ?: EvalVal.Empty
                    EvalVal.Bool(v is EvalVal.Empty || (v is EvalVal.Str && v.v.isEmpty()))
                }
                "ISNUMBER" -> {
                    val v = rawArgs.getOrNull(0)?.let(::evalArg) ?: EvalVal.Empty
                    EvalVal.Bool(v is EvalVal.Num)
                }
                "ISTEXT" -> {
                    val v = rawArgs.getOrNull(0)?.let(::evalArg) ?: EvalVal.Empty
                    EvalVal.Bool(v is EvalVal.Str)
                }
                "ISERROR" -> {
                    val v = rawArgs.getOrNull(0)?.let(::evalArg) ?: EvalVal.Empty
                    EvalVal.Bool(v is EvalVal.Err)
                }
                "ISERR" -> {
                    val v = rawArgs.getOrNull(0)?.let(::evalArg) ?: EvalVal.Empty
                    EvalVal.Bool(v is EvalVal.Err && v.code != "#N/A")
                }
                "ISLOGICAL" -> {
                    val v = rawArgs.getOrNull(0)?.let(::evalArg) ?: EvalVal.Empty
                    EvalVal.Bool(v is EvalVal.Bool)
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
                "FIND", "SEARCH" -> {
                    if (rawArgs.size < 2) return EvalVal.Err("#VALUE!")
                    val needle = asString(evalArg(rawArgs[0]))
                    val haystack = asString(evalArg(rawArgs[1]))
                    val startIdx = ((asNum(rawArgs.getOrNull(2)?.let(::evalArg) ?: EvalVal.Num(1.0)) ?: 1.0).toInt() - 1).coerceAtLeast(0)
                    val hit = haystack.indexOf(needle, startIndex = startIdx, ignoreCase = (fn == "SEARCH"))
                    if (hit < 0) EvalVal.Err("#VALUE!") else EvalVal.Num((hit + 1).toDouble())
                }
                "REPLACE" -> {
                    if (rawArgs.size < 4) return EvalVal.Err("#VALUE!")
                    val oldText = asString(evalArg(rawArgs[0]))
                    val startPos = ((asNum(evalArg(rawArgs[1])) ?: 1.0).toInt() - 1).coerceAtLeast(0).coerceAtMost(oldText.length)
                    val numChars = (asNum(evalArg(rawArgs[2])) ?: 0.0).toInt().coerceAtLeast(0)
                    val newText = asString(evalArg(rawArgs[3]))
                    val endPos = (startPos + numChars).coerceAtMost(oldText.length)
                    EvalVal.Str(oldText.substring(0, startPos) + newText + oldText.substring(endPos))
                }
                "REPT" -> {
                    if (rawArgs.size < 2) return EvalVal.Err("#VALUE!")
                    val txt = asString(evalArg(rawArgs[0]))
                    val times = (asNum(evalArg(rawArgs[1])) ?: 0.0).toInt().coerceIn(0, 500)
                    EvalVal.Str(txt.repeat(times))
                }
                "EXACT" -> {
                    if (rawArgs.size < 2) return EvalVal.Err("#VALUE!")
                    EvalVal.Bool(asString(evalArg(rawArgs[0])) == asString(evalArg(rawArgs[1])))
                }
                "PROPER" -> {
                    val s = asString(evalArg(rawArgs.getOrNull(0) ?: "\"\""))
                    val out = s.split(Regex("\\s+")).joinToString(" ") { w ->
                        w.lowercase().replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
                    }
                    EvalVal.Str(out)
                }
                "SUBSTITUTE" -> {
                    if (rawArgs.size < 3) return EvalVal.Err("#VALUE!")
                    val src = asString(evalArg(rawArgs[0]))
                    val oldStr = asString(evalArg(rawArgs[1]))
                    val newStr = asString(evalArg(rawArgs[2]))
                    EvalVal.Str(if (oldStr.isEmpty()) src else src.replace(oldStr, newStr))
                }
                "TEXTJOIN" -> {
                    if (rawArgs.size < 3) return EvalVal.Err("#VALUE!")
                    val delim = asString(evalArg(rawArgs[0]))
                    val ignoreEmpty = asBool(evalArg(rawArgs[1]))
                    val items = rawArgs.drop(2).flatMap { resolveRangeValues(it) }.map { asString(it) }
                        .filter { !ignoreEmpty || it.isNotEmpty() }
                    EvalVal.Str(items.joinToString(delim))
                }
                "CONCAT", "CONCATENATE" -> EvalVal.Str(rawArgs.joinToString("") { asString(evalArg(it)) })
                "VALUE" -> asNum(evalArg(rawArgs.getOrNull(0) ?: "0"))?.let { EvalVal.Num(it) } ?: EvalVal.Err("#VALUE!")
                "TEXT" -> {
                    val valItem = evalArg(rawArgs.getOrNull(0) ?: "\"\"")
                    val fmt = rawArgs.getOrNull(1)?.let { asString(evalArg(it)) }.orEmpty()
                    val numVal = asNum(valItem)
                    if (numVal != null && fmt.isNotBlank()) {
                        EvalVal.Str(
                            when {
                                fmt.contains('%') -> String.format(Locale.US, "%.1f%%", numVal * 100.0)
                                fmt.contains('.') -> java.text.DecimalFormat(fmt.replace("\"", "")).format(numVal)
                                fmt.contains("#,##0") -> java.text.DecimalFormat("#,##0").format(numVal)
                                else -> asString(valItem)
                            },
                        )
                    } else {
                        EvalVal.Str(asString(valItem))
                    }
                }
                "YEAR", "MONTH", "DAY" -> {
                    val cal = parseFlexibleDate(asString(evalArg(rawArgs.getOrNull(0) ?: return EvalVal.Err("#VALUE!"))))
                        ?: return EvalVal.Err("#VALUE!")
                    val out = when (fn) {
                        "YEAR" -> cal.get(java.util.Calendar.YEAR)
                        "MONTH" -> cal.get(java.util.Calendar.MONTH) + 1
                        else -> cal.get(java.util.Calendar.DAY_OF_MONTH)
                    }
                    EvalVal.Num(out.toDouble())
                }
                "EDATE", "EOMONTH" -> {
                    if (rawArgs.size < 2) return EvalVal.Err("#VALUE!")
                    val cal = parseFlexibleDate(asString(evalArg(rawArgs[0]))) ?: return EvalVal.Err("#VALUE!")
                    val months = (asNum(evalArg(rawArgs[1])) ?: 0.0).toInt()
                    cal.add(java.util.Calendar.MONTH, months)
                    if (fn == "EOMONTH") {
                        cal.set(java.util.Calendar.DAY_OF_MONTH, cal.getActualMaximum(java.util.Calendar.DAY_OF_MONTH))
                    }
                    EvalVal.Str(SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time))
                }
                else -> {
                    unsupportedSink?.add(fn)
                    EvalVal.Err("#NAME?")
                }
            }
        }

        private fun parseFlexibleDate(raw: String): java.util.Calendar? {
            val clean = raw.trim()
            if (clean.isEmpty()) return null
            // Support Excel numeric serial dates (days since 1899-12-30)
            clean.toDoubleOrNull()?.let { serial ->
                if (serial >= 1.0 && serial < 2958466.0) {
                    return java.util.Calendar.getInstance(Locale.US).apply {
                        clear()
                        set(1899, java.util.Calendar.DECEMBER, 30)
                        add(java.util.Calendar.DAY_OF_YEAR, serial.toInt())
                    }
                }
            }
            val patterns = listOf("yyyy-MM-dd", "dd/MM/yyyy", "MM/dd/yyyy", "yyyy/MM/dd")
            for (pat in patterns) {
                runCatching {
                    val sdf = SimpleDateFormat(pat, Locale.US).apply { isLenient = false }
                    val d = sdf.parse(clean) ?: return@runCatching null
                    return java.util.Calendar.getInstance().apply { time = d }
                }
            }
            return null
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
        definedNames: Map<String, String> = emptyMap(),
        unsupportedSink: MutableSet<String>? = null,
    ): EvalVal = Parser(
        expr = formula.removePrefix("="),
        currentSheet = currentSheet,
        resolveSheet = resolveSheet,
        evalCell = evalCell,
        sheetDataMap = sheetDataMap,
        definedNames = definedNames,
        unsupportedSink = unsupportedSink,
    ).parse()

    private fun loadDefinedNames(entries: Map<String, ByteArray>): Map<String, String> {
        val wbBytes = entries["xl/workbook.xml"] ?: return emptyMap()
        val doc = runCatching { parseXml(wbBytes) }.getOrNull() ?: return emptyMap()
        val nodes = doc.getElementsByTagNameNS("*", "definedName")
        val out = LinkedHashMap<String, String>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as? Element ?: continue
            val name = el.getAttribute("name").trim().uppercase(Locale.US)
            val target = el.textContent.orEmpty().trim()
            if (name.isNotEmpty() && target.isNotEmpty()) {
                out[name] = target
            }
        }
        return out
    }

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
            "e" -> EvalVal.Err(vText.ifBlank { "#VALUE!" })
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
