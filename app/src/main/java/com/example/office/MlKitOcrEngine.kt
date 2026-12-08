package com.example.office

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume

/**
 * Offline On-Device OCR Engine powered by Google ML Kit bundled Text Recognition.
 * Runs locally on-device with zero network dependency for scanned PDFs and photos.
 */
object MlKitOcrEngine {

    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    suspend fun recognizeBitmap(bitmap: Bitmap): Result<String> = suspendCancellableCoroutine { cont ->
        runCatching {
            val image = InputImage.fromBitmap(bitmap, 0)
            recognizer.process(image)
                .addOnSuccessListener { result ->
                    if (cont.isActive) {
                        val lines = result.textBlocks
                            .sortedWith(compareBy<com.google.mlkit.vision.text.Text.TextBlock> {
                                it.boundingBox?.top ?: 0
                            }.thenBy {
                                it.boundingBox?.left ?: 0
                            })
                            .map { it.text.trim() }
                            .filter { it.isNotEmpty() }
                        cont.resume(Result.success(lines.joinToString("\n\n")))
                    }
                }
                .addOnFailureListener { err ->
                    if (cont.isActive) cont.resume(Result.failure(err))
                }
        }.onFailure { err ->
            if (cont.isActive) cont.resume(Result.failure(err))
        }
    }

    fun recognizeBitmapBlocking(bitmap: Bitmap): String {
        return runCatching {
            runBlocking { recognizeBitmap(bitmap).getOrDefault("") }
        }.getOrDefault("")
    }

    fun ocrImageFile(imageFile: File): String {
        if (!imageFile.exists() || !imageFile.isFile) {
            throw IllegalArgumentException("Không tìm thấy tệp ảnh: ${imageFile.name}")
        }
        val bmp = PdfEngine.decodeAndProcessScanBitmap(
            file = imageFile,
            extraRotateDeg = 0,
            filterMode = ScanFilterMode.DOCUMENT_ENHANCE,
            maxDim = 2000,
        ) ?: throw IllegalStateException("Không thể giải mã ảnh: ${imageFile.name}")
        return try {
            recognizeBitmapBlocking(bmp).trim()
        } finally {
            bmp.recycle()
        }
    }

    fun ocrPdfPages(
        pdfFile: File,
        startPage: Int = 1,
        endPage: Int? = null,
        targetWidthPx: Int = 1540,
    ): Map<Int, String> {
        if (!pdfFile.exists() || !pdfFile.isFile) return emptyMap()
        val out = LinkedHashMap<Int, String>()
        runCatching {
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val total = renderer.pageCount
                    if (total == 0) return emptyMap()
                    val from = startPage.coerceIn(1, total)
                    val to = (endPage ?: minOf(from + 11, total)).coerceIn(from, minOf(from + 19, total))
                    for (pageNum in from..to) {
                        renderer.openPage(pageNum - 1).use { page ->
                            val scale = targetWidthPx.toFloat() / page.width.coerceAtLeast(1)
                            val h = (page.height * scale).toInt().coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(targetWidthPx, h, Bitmap.Config.ARGB_8888)
                            try {
                                val canvas = android.graphics.Canvas(bmp)
                                canvas.drawColor(android.graphics.Color.WHITE)
                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                val recognized = recognizeBitmapBlocking(bmp).trim()
                                out[pageNum] = recognized
                            } finally {
                                bmp.recycle()
                            }
                        }
                    }
                }
            }
        }
        return out
    }
}
