package com.example.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

data class StableReleaseInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val releaseNotes: String,
    val apkDownloadUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long,
    val publishedAt: String,
    val htmlUrl: String,
)

sealed interface DownloadProgress {
    data class InProgress(val downloadedBytes: Long, val totalBytes: Long, val percent: Int) : DownloadProgress
    data class Completed(val apkFile: File) : DownloadProgress
    data class Failed(val message: String) : DownloadProgress
}

class AppUpdater(
    private val context: Context,
    private val httpClient: OkHttpClient,
) {
    private val json = Json { ignoreUnknownKeys = true }

    private val updatesDir: File
        get() = File(context.cacheDir, "updates").apply { mkdirs() }

    /**
     * Checks GitHub Releases for the latest STABLE release only (never Beta/prerelease).
     */
    suspend fun checkForStableUpdate(): Result<StableReleaseInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val repo = BuildConfig.GITHUB_REPO.ifBlank { "nguyenthanhan12062001/NexoAI" }
            val latestReq = Request.Builder()
                .url("https://api.github.com/repos/$repo/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "NexoAI-Android/${BuildConfig.VERSION_NAME}")
                .build()

            var releaseObj = httpClient.newCall(latestReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                } else {
                    null
                }
            }

            // Fallback to /releases list filtering strictly !prerelease && !draft
            if (releaseObj == null ||
                releaseObj["prerelease"]?.jsonPrimitive?.booleanOrNull == true ||
                releaseObj["draft"]?.jsonPrimitive?.booleanOrNull == true
            ) {
                val listReq = Request.Builder()
                    .url("https://api.github.com/repos/$repo/releases?per_page=15")
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "NexoAI-Android/${BuildConfig.VERSION_NAME}")
                    .build()
                releaseObj = httpClient.newCall(listReq).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        error("GitHub API HTTP ${resp.code}")
                    }
                    val body = resp.body?.string().orEmpty()
                    val arr = json.parseToJsonElement(body).jsonArray
                    arr.mapNotNull { runCatching { it.jsonObject }.getOrNull() }
                        .firstOrNull { obj ->
                            val pre = obj["prerelease"]?.jsonPrimitive?.booleanOrNull == true
                            val draft = obj["draft"]?.jsonPrimitive?.booleanOrNull == true
                            val tag = obj["tag_name"]?.jsonPrimitive?.content.orEmpty()
                            !pre && !draft && !tag.contains("-", ignoreCase = true)
                        }
                }
            }

            val target = releaseObj ?: return@runCatching null
            if (target["prerelease"]?.jsonPrimitive?.booleanOrNull == true) return@runCatching null
            if (target["draft"]?.jsonPrimitive?.booleanOrNull == true) return@runCatching null

            val tagName = target["tag_name"]?.jsonPrimitive?.content.orEmpty()
            val remoteVersion = tagName.removePrefix("v").trim()
            if (remoteVersion.isBlank() || compareSemVer(remoteVersion, BuildConfig.VERSION_NAME) <= 0) {
                return@runCatching null
            }

            val assets = target["assets"]?.jsonArray.orEmpty().mapNotNull {
                runCatching { it.jsonObject }.getOrNull()
            }
            val apkAsset = assets.firstOrNull { asset ->
                val name = asset["name"]?.jsonPrimitive?.content.orEmpty().lowercase()
                name.endsWith(".apk") && !name.contains("debug")
            } ?: assets.firstOrNull { asset ->
                asset["name"]?.jsonPrimitive?.content.orEmpty().lowercase().endsWith(".apk")
            } ?: return@runCatching null

            val downloadUrl = apkAsset["browser_download_url"]?.jsonPrimitive?.content.orEmpty()
            if (downloadUrl.isBlank()) return@runCatching null

            StableReleaseInfo(
                tagName = tagName,
                versionName = remoteVersion,
                title = target["name"]?.jsonPrimitive?.content?.ifBlank { tagName } ?: tagName,
                releaseNotes = target["body"]?.jsonPrimitive?.content.orEmpty(),
                apkDownloadUrl = downloadUrl,
                apkFileName = apkAsset["name"]?.jsonPrimitive?.content ?: "NexoAI-$remoteVersion.apk",
                apkSizeBytes = apkAsset["size"]?.jsonPrimitive?.longOrNull ?: 0L,
                publishedAt = target["published_at"]?.jsonPrimitive?.content.orEmpty().take(10),
                htmlUrl = target["html_url"]?.jsonPrimitive?.content.orEmpty(),
            )
        }
    }

    fun downloadApk(release: StableReleaseInfo): Flow<DownloadProgress> = flow {
        try {
            updatesDir.listFiles()?.forEach { file ->
                if (file.name.endsWith(".apk") || file.name.endsWith(".part")) {
                    file.delete()
                }
            }

            val safeName = release.apkFileName.replace(Regex("""[^A-Za-z0-9._-]"""), "_")
            val partFile = File(updatesDir, "$safeName.part")
            val finalFile = File(updatesDir, safeName)

            val request = Request.Builder()
                .url(release.apkDownloadUrl)
                .header("User-Agent", "NexoAI-Android/${BuildConfig.VERSION_NAME}")
                .build()

            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    emit(DownloadProgress.Failed("HTTP ${resp.code}"))
                    return@flow
                }
                val body = resp.body ?: run {
                    emit(DownloadProgress.Failed("Empty APK body"))
                    return@flow
                }
                val totalBytes = body.contentLength().takeIf { it > 0 } ?: release.apkSizeBytes
                var downloaded = 0L
                var lastPct = -1

                body.byteStream().use { input ->
                    partFile.outputStream().use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val pct = if (totalBytes > 0) {
                                ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                            } else {
                                0
                            }
                            if (pct != lastPct) {
                                lastPct = pct
                                emit(DownloadProgress.InProgress(downloaded, totalBytes, pct))
                            }
                        }
                    }
                }
            }

            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }
            emit(DownloadProgress.Completed(finalFile))
        } catch (t: Throwable) {
            emit(DownloadProgress.Failed(t.message ?: "Download error"))
        }
    }.flowOn(Dispatchers.IO)

    fun canRequestPackageInstalls(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun buildUnknownSourcesSettingsIntent(): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildInstallApkIntent(apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile,
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    companion object {
        fun compareSemVer(remote: String, local: String): Int {
            val rCore = remote.substringBefore("-").split(".").map { it.toIntOrNull() ?: 0 }
            val lCore = local.substringBefore("-").split(".").map { it.toIntOrNull() ?: 0 }
            val maxLen = maxOf(rCore.size, lCore.size, 3)
            for (i in 0 until maxLen) {
                val r = rCore.getOrElse(i) { 0 }
                val l = lCore.getOrElse(i) { 0 }
                if (r != l) return r.compareTo(l)
            }
            return 0
        }
    }
}
