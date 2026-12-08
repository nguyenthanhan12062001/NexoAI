package com.example.office

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

object NativeOxideBridge {
    private val json = Json { ignoreUnknownKeys = true }

    val isLoaded: Boolean by lazy {
        try {
            System.loadLibrary("office_oxide_jni")
            nativeIsAvailable()
        } catch (_: UnsatisfiedLinkError) {
            false
        } catch (_: Throwable) {
            false
        }
    }

    @JvmStatic
    private external fun nativeIsAvailable(): Boolean

    @JvmStatic
    private external fun nativeExtractText(path: String): String

    @JvmStatic
    private external fun nativeToMarkdown(path: String): String

    @JvmStatic
    private external fun nativeToHtml(path: String): String

    @JvmStatic
    private external fun nativeToIrJson(path: String): String

    @JvmStatic
    private external fun nativeReplaceText(path: String, find: String, replace: String): String

    @JvmStatic
    private external fun nativeSetXlsxCell(
        path: String,
        sheetIndex: Int,
        cellRef: String,
        value: String,
        kind: String,
    ): String

    @JvmStatic
    private external fun nativeCreateFromMarkdown(
        markdown: String,
        format: String,
        outPath: String,
    ): String

    fun extractText(path: String): Result<String> = parseField(
        raw = if (isLoaded) nativeExtractText(path) else return Result.failure(IllegalStateException("JNI not loaded")),
        field = "text",
    )

    fun toMarkdown(path: String): Result<String> = parseField(
        raw = if (isLoaded) nativeToMarkdown(path) else return Result.failure(IllegalStateException("JNI not loaded")),
        field = "markdown",
    )

    fun toHtml(path: String): Result<String> = parseField(
        raw = if (isLoaded) nativeToHtml(path) else return Result.failure(IllegalStateException("JNI not loaded")),
        field = "html",
    )

    fun toIrJson(path: String): Result<String> = parseField(
        raw = if (isLoaded) nativeToIrJson(path) else return Result.failure(IllegalStateException("JNI not loaded")),
        field = "ir",
    )

    fun replaceText(path: String, find: String, replace: String): Result<Int> {
        if (!isLoaded) return Result.failure(IllegalStateException("JNI not loaded"))
        val obj = parseDataObject(nativeReplaceText(path, find, replace))
            .getOrElse { return Result.failure(it) }
        return Result.success(obj["replacements"]?.jsonPrimitive?.intOrNull ?: 0)
    }

    fun setXlsxCell(
        path: String,
        sheetIndex: Int,
        cellRef: String,
        value: String,
        kind: String,
    ): Result<Unit> {
        if (!isLoaded) return Result.failure(IllegalStateException("JNI not loaded"))
        parseDataObject(nativeSetXlsxCell(path, sheetIndex, cellRef, value, kind))
            .getOrElse { return Result.failure(it) }
        return Result.success(Unit)
    }

    fun createFromMarkdown(markdown: String, format: String, outPath: String): Result<Unit> {
        if (!isLoaded) return Result.failure(IllegalStateException("JNI not loaded"))
        parseDataObject(nativeCreateFromMarkdown(markdown, format, outPath))
            .getOrElse { return Result.failure(it) }
        return Result.success(Unit)
    }

    private fun parseField(raw: String, field: String): Result<String> {
        val obj = parseDataObject(raw).getOrElse { return Result.failure(it) }
        val value = obj[field]?.jsonPrimitive?.content
            ?: return Result.failure(IllegalStateException("Missing '$field' in JNI output"))
        return Result.success(value)
    }

    private fun parseDataObject(raw: String): Result<JsonObject> {
        return try {
            val root = json.parseToJsonElement(raw).jsonObject
            val ok = root["ok"]?.jsonPrimitive?.booleanOrNull == true
            if (!ok) {
                val err = root["error"]?.jsonPrimitive?.content ?: "Unknown office_oxide JNI error"
                Result.failure(IllegalStateException(err))
            } else {
                Result.success(root["data"]?.jsonObject ?: JsonObject(emptyMap()))
            }
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }
}
