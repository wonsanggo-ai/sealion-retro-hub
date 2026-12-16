package com.sealion.retrohub.data.updater

import com.sealion.retrohub.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseInfo(
    val versionTag: String,
    val releaseNotes: String,
    val apkDownloadUrl: String,
    val apkFileName: String,
)

sealed interface UpdateCheckResult {
    data class UpdateAvailable(val release: ReleaseInfo) : UpdateCheckResult
    data class UpToDate(val currentVersion: String) : UpdateCheckResult
    data class Error(val message: String) : UpdateCheckResult
}

/**
 * Checks GitHub Releases API directly via HttpURLConnection (Zero GMS).
 */
class GitHubReleaseUpdater(
    private val owner: String = BuildConfig.GITHUB_OWNER,
    private val repo: String = BuildConfig.GITHUB_REPO,
    private val currentVersion: String = BuildConfig.VERSION_NAME,
) {
    suspend fun checkLatestRelease(): UpdateCheckResult = withContext(Dispatchers.IO) {
        val apiUrl = "https://api.github.com/repos/$owner/$repo/releases/latest"
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 10_000
                requestMethod = "GET"
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "SealionRetroHub/$currentVersion")
            }

            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                return@withContext UpdateCheckResult.UpToDate(currentVersion)
            }
            if (code != HttpURLConnection.HTTP_OK) {
                return@withContext UpdateCheckResult.Error("GitHub 응답 오류 (HTTP $code)")
            }

            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val tagName = json.optString("tag_name", "").trim()
            val notes = json.optString("body", "").trim()
            val assets = json.optJSONArray("assets")

            var apkUrl: String? = null
            var apkName = "SealionRetroHub-$tagName.apk"
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val name = asset.optString("name", "")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url", "")
                        apkName = name
                        break
                    }
                }
            }

            if (tagName.isBlank() || apkUrl.isNullOrBlank()) {
                return@withContext UpdateCheckResult.UpToDate(currentVersion)
            }

            if (isNewerVersion(remoteTag = tagName, localVersion = currentVersion)) {
                UpdateCheckResult.UpdateAvailable(
                    ReleaseInfo(
                        versionTag = tagName,
                        releaseNotes = notes.ifBlank { "새로운 기능과 안정성 개선이 포함되어 있습니다." },
                        apkDownloadUrl = apkUrl,
                        apkFileName = apkName,
                    )
                )
            } else {
                UpdateCheckResult.UpToDate(currentVersion)
            }
        } catch (e: Exception) {
            UpdateCheckResult.Error(e.localizedMessage ?: "업데이트 서버에 연결할 수 없습니다.")
        } finally {
            connection?.disconnect()
        }
    }

    private fun isNewerVersion(remoteTag: String, localVersion: String): Boolean {
        val remoteParts = parseSemVer(remoteTag)
        val localParts = parseSemVer(localVersion)
        val maxLen = maxOf(remoteParts.size, localParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val l = localParts.getOrElse(i) { 0 }
            if (r != l) return r > l
        }
        return false
    }

    private fun parseSemVer(raw: String): List<Int> {
        val cleaned = raw.removePrefix("v").removePrefix("V").substringBefore("-")
        return cleaned.split(".").map { it.toIntOrNull() ?: 0 }
    }
}
