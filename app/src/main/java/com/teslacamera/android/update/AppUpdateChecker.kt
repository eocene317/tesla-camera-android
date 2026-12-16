package com.teslacamera.android.update

import com.teslacamera.android.model.AppReleaseInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

sealed class UpdateCheckResult {
    data class UpdateAvailable(val release: AppReleaseInfo) : UpdateCheckResult()
    data class UpToDate(val currentVersion: String) : UpdateCheckResult()
    data class Failed(val message: String) : UpdateCheckResult()
}

/**
 * Checks GitHub Releases API for newer versions of eocene317/tesla-camera-android.
 */
object AppUpdateChecker {

    const val RELEASES_API_URL =
        "https://api.github.com/repos/eocene317/tesla-camera-android/releases/latest"

    const val RELEASES_PAGE_URL =
        "https://github.com/eocene317/tesla-camera-android/releases"

    suspend fun checkForUpdate(currentVersionName: String): UpdateCheckResult =
        withContext(Dispatchers.IO) {
            runCatching {
                val connection = (URL(RELEASES_API_URL).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8_000
                    readTimeout = 8_000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "TeslaCameraAndroid/$currentVersionName")
                }
                try {
                    val code = connection.responseCode
                    if (code !in 200..299) {
                        return@withContext UpdateCheckResult.Failed("GitHub API HTTP $code")
                    }
                    val body = connection.inputStream.bufferedReader().use { it.readText() }
                    val release = parseLatestReleaseJson(body)
                        ?: return@withContext UpdateCheckResult.Failed("无法解析发布信息")

                    if (isNewerVersion(release.versionName, currentVersionName)) {
                        UpdateCheckResult.UpdateAvailable(release)
                    } else {
                        UpdateCheckResult.UpToDate(currentVersionName)
                    }
                } finally {
                    connection.disconnect()
                }
            }.getOrElse { err ->
                UpdateCheckResult.Failed(err.localizedMessage ?: "网络连接失败")
            }
        }

    fun parseLatestReleaseJson(jsonText: String): AppReleaseInfo? = runCatching {
        val obj = JSONObject(jsonText)
        val tagName = obj.optString("tag_name", "").trim()
        if (tagName.isBlank()) return null

        val versionName = normalizeVersion(tagName)
        val title = obj.optString("name", tagName).ifBlank { tagName }
        val body = obj.optString("body", "").trim()
        val htmlUrl = obj.optString("html_url", RELEASES_PAGE_URL).ifBlank { RELEASES_PAGE_URL }
        val publishedAt = obj.optString("published_at", "")

        var apkUrl: String? = null
        var apkName: String? = null
        var apkSize = 0L

        val assets = obj.optJSONArray("assets")
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name", "")
                if (name.endsWith(".apk", ignoreCase = true)) {
                    apkName = name
                    apkUrl = asset.optString("browser_download_url", "").takeIf { it.isNotBlank() }
                    apkSize = asset.optLong("size", 0L)
                    break
                }
            }
        }

        AppReleaseInfo(
            tagName = tagName,
            versionName = versionName,
            title = title,
            releaseNotes = body,
            htmlUrl = htmlUrl,
            apkDownloadUrl = apkUrl,
            apkFileName = apkName,
            apkSizeBytes = apkSize,
            publishedAt = publishedAt,
        )
    }.getOrNull()

    fun normalizeVersion(raw: String): String =
        raw.trim().removePrefix("v").removePrefix("V").substringBefore('-').substringBefore('+')

    fun isNewerVersion(remoteVersion: String, currentVersion: String): Boolean {
        val remoteParts = normalizeVersion(remoteVersion).split('.').map { it.toIntOrNull() ?: 0 }
        val currentParts = normalizeVersion(currentVersion).split('.').map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        return false
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return ""
        val mb = bytes / (1024.0 * 1024.0)
        return String.format(Locale.US, "%.1f MB", mb)
    }
}
