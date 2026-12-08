package com.example.web

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetAddress

data class WebFetchResult(
    val url: String,
    val finalUrl: String,
    val title: String,
    val content: String,
    val truncated: Boolean,
    val warning: String? = null,
)

class WebFetcher(private val okHttpClient: OkHttpClient) {

    suspend fun fetchUrl(rawUrl: String, maxChars: Int = 20_000): Result<WebFetchResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val trimmed = rawUrl.trim()
                val normalized = if (
                    trimmed.startsWith("http://", ignoreCase = true) ||
                    trimmed.startsWith("https://", ignoreCase = true)
                ) {
                    trimmed
                } else {
                    "https://$trimmed"
                }

                val parsed = normalized.toHttpUrlOrNull()
                    ?: throw IllegalArgumentException("URL không hợp lệ: $rawUrl")

                validatePublicHost(parsed.host)

                val request = Request.Builder()
                    .url(parsed)
                    .get()
                    .header(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36",
                    )
                    .header("Accept", "text/html,application/xhtml+xml,text/plain,application/json,text/markdown;q=0.9,*/*;q=0.5")
                    .header("Accept-Language", "vi-VN,vi;q=0.9,en-US;q=0.8,en;q=0.7")
                    .build()

                okHttpClient.newCall(request).execute().use { response ->
                    val finalUrl = response.request.url.toString()
                    validatePublicHost(response.request.url.host)

                    if (!response.isSuccessful) {
                        throw IllegalStateException("HTTP ${response.code} ${response.message} khi truy cập $finalUrl")
                    }

                    val contentType = response.header("Content-Type").orEmpty().lowercase()
                    if (
                        contentType.isNotBlank() &&
                        !contentType.contains("text/") &&
                        !contentType.contains("html") &&
                        !contentType.contains("xml") &&
                        !contentType.contains("json") &&
                        !contentType.contains("javascript")
                    ) {
                        throw IllegalStateException("Liên kết trả về định dạng không phải trang web văn bản ($contentType).")
                    }

                    val body = response.body ?: throw IllegalStateException("Trang web không có nội dung phản hồi.")
                    val rawBytes = readLimitedBytes(body.byteStream(), maxBytes = 2 * 1024 * 1024)
                    val rawText = rawBytes.toString(Charsets.UTF_8)

                    val clippedMax = maxChars.coerceIn(2_000, 35_000)
                    val isHtml = contentType.contains("html") ||
                        rawText.trimStart().startsWith("<", ignoreCase = true)

                    val title = if (isHtml) extractTitle(rawText) else parsed.host
                    val cleanBody = if (isHtml) htmlToReadableMarkdown(rawText) else rawText.trim()

                    val warning = detectProtectionOrEmptyShell(rawText, cleanBody)
                    val truncated = cleanBody.length > clippedMax
                    val finalContent = if (truncated) {
                        cleanBody.take(clippedMax) + "\n\n... [Đã cắt bớt tại $clippedMax / ${cleanBody.length} ký tự]"
                    } else {
                        cleanBody
                    }

                    WebFetchResult(
                        url = normalized,
                        finalUrl = finalUrl,
                        title = title.ifBlank { parsed.host },
                        content = finalContent.ifBlank { "(Không trích xuất được văn bản hiển thị từ trang web này)" },
                        truncated = truncated,
                        warning = warning,
                    )
                }
            }
        }

    private fun validatePublicHost(host: String) {
        val lower = host.lowercase()
        if (lower == "localhost" || lower.endsWith(".local") || lower.endsWith(".internal")) {
            throw SecurityException("Từ chối truy cập địa chỉ nội bộ: $host")
        }
        val addrs = runCatching { InetAddress.getAllByName(host) }.getOrNull() ?: return
        for (addr in addrs) {
            if (addr.isAnyLocalAddress || addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress || addr.isMulticastAddress) {
                throw SecurityException("Từ chối truy cập IP nội bộ/loopback: $host")
            }
        }
    }

    private fun readLimitedBytes(stream: java.io.InputStream, maxBytes: Int): ByteArray {
        val buf = ByteArray(8192)
        val out = java.io.ByteArrayOutputStream()
        var total = 0
        stream.use { s ->
            while (total < maxBytes) {
                val read = s.read(buf, 0, minOf(buf.size, maxBytes - total))
                if (read <= 0) break
                out.write(buf, 0, read)
                total += read
            }
        }
        return out.toByteArray()
    }

    private fun extractTitle(html: String): String {
        val match = TITLE_REGEX.find(html) ?: return ""
        return decodeHtmlEntities(match.groupValues[1])
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun htmlToReadableMarkdown(html: String): String {
        var text = html
            .replace(COMMENT_REGEX, " ")
            .replace(SCRIPT_STYLE_REGEX, "\n")
            .replace(NAV_FOOTER_REGEX, "\n")

        // Preserve structure before stripping tags
        text = text.replace(Regex("""(?is)<br\s*/?>"""), "\n")
        text = text.replace(Regex("""(?is)</h([1-6])>"""), "\n\n")
        text = text.replace(Regex("""(?is)<h1[^>]*>"""), "\n# ")
        text = text.replace(Regex("""(?is)<h2[^>]*>"""), "\n## ")
        text = text.replace(Regex("""(?is)<h3[^>]*>"""), "\n### ")
        text = text.replace(Regex("""(?is)<h[4-6][^>]*>"""), "\n#### ")
        text = text.replace(Regex("""(?is)<li[^>]*>"""), "\n- ")
        text = text.replace(Regex("""(?is)</(p|div|section|article|tr|blockquote|li)>"""), "\n")
        text = text.replace(Regex("""(?is)<t[dh][^>]*>"""), " | ")

        // Strip all remaining tags
        text = text.replace(TAG_REGEX, " ")
        text = decodeHtmlEntities(text)

        return text.lines()
            .map { line -> line.replace(Regex("""[ \t\u00A0]+"""), " ").trim() }
            .fold(mutableListOf<String>()) { acc, line ->
                if (line.isBlank()) {
                    if (acc.isNotEmpty() && acc.last().isNotEmpty()) acc.add("")
                } else {
                    acc.add(line)
                }
                acc
            }
            .joinToString("\n")
            .trim()
    }

    private fun detectProtectionOrEmptyShell(rawHtml: String, cleanBody: String): String? {
        val lower = rawHtml.lowercase()
        return when {
            (lower.contains("cf-browser-verification") || lower.contains("just a moment...") || lower.contains("attention required! | cloudflare")) &&
                cleanBody.length < 600 ->
                "Trang web đang bật bảo vệ Cloudflare/anti-bot nên nội dung có thể bị chặn một phần."
            cleanBody.length < 180 && (lower.contains("__next_data__") || lower.contains("enable javascript") || lower.contains("id=\"root\"") || lower.contains("id=\"app\"")) ->
                "Trang web này render hoàn toàn bằng JavaScript phía trình duyệt hoặc yêu cầu bật JS/đăng nhập."
            else -> null
        }
    }

    private fun decodeHtmlEntities(input: String): String {
        var out = input
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&mdash;", "—")
            .replace("&ndash;", "–")
            .replace("&hellip;", "...")
            .replace("&laquo;", "«")
            .replace("&raquo;", "»")

        out = Regex("""&#(\d+);""").replace(out) { m ->
            val code = m.groupValues[1].toIntOrNull()
            if (code != null && code in 32..0x10FFFF) String(Character.toChars(code)) else m.value
        }
        out = Regex("""&#x([0-9a-fA-F]+);""").replace(out) { m ->
            val code = m.groupValues[1].toIntOrNull(16)
            if (code != null && code in 32..0x10FFFF) String(Character.toChars(code)) else m.value
        }
        return out
    }

    companion object {
        private val TITLE_REGEX = Regex("""(?is)<title[^>]*>(.*?)</title>""")
        private val COMMENT_REGEX = Regex("""(?is)<!--.*?-->""")
        private val SCRIPT_STYLE_REGEX = Regex("""(?is)<(script|style|noscript|svg|template|iframe)[^>]*>.*?</\1>""")
        private val NAV_FOOTER_REGEX = Regex("""(?is)<(nav|footer|aside)[^>]*>.*?</\1>""")
        private val TAG_REGEX = Regex("""(?is)<[^>]+>""")
    }
}
