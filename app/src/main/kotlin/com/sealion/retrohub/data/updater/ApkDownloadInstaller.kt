package com.sealion.retrohub.data.updater

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

sealed interface ApkInstallResult {
    data object InstallerLaunched : ApkInstallResult
    data object UnknownSourcesPermissionNeeded : ApkInstallResult
    data class Failed(val message: String) : ApkInstallResult
}

class ApkDownloadInstaller(private val context: Context) {

    fun canRequestPackageInstalls(): Boolean =
        context.packageManager.canRequestPackageInstalls()

    fun buildUnknownSourcesSettingsIntent(): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun openUrlInBrowser(url: String): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    suspend fun downloadAndInstall(
        downloadUrl: String,
        fileName: String,
        onProgress: (Float) -> Unit,
    ): ApkInstallResult = withContext(Dispatchers.IO) {
        if (!canRequestPackageInstalls()) {
            return@withContext ApkInstallResult.UnknownSourcesPermissionNeeded
        }

        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val apkFile = File(updatesDir, fileName)

        try {
            downloadFile(downloadUrl, apkFile, onProgress)
            withContext(Dispatchers.Main) {
                launchPackageInstaller(apkFile)
            }
            ApkInstallResult.InstallerLaunched
        } catch (e: Exception) {
            apkFile.delete()
            ApkInstallResult.Failed(e.localizedMessage ?: "APK 다운로드 중 오류가 발생했습니다.")
        }
    }

    private fun downloadFile(
        urlString: String,
        destination: File,
        onProgress: (Float) -> Unit,
    ) {
        var currentUrl = urlString
        var connection: HttpURLConnection? = null
        var redirects = 0

        try {
            while (redirects < 5) {
                val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "SealionRetroHub-Android")
                }
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")
                        ?: throw IllegalStateException("리다이렉트 URL이 비어 있습니다.")
                    conn.disconnect()
                    currentUrl = location
                    redirects++
                } else if (code == HttpURLConnection.HTTP_OK) {
                    connection = conn
                    break
                } else {
                    conn.disconnect()
                    throw IllegalStateException("다운로드 서버 응답 오류 (HTTP $code)")
                }
            }

            val activeConn = connection
                ?: throw IllegalStateException("리다이렉트 횟수를 초과했습니다.")

            val totalBytes = activeConn.contentLengthLong
            var downloadedBytes = 0L
            val buffer = ByteArray(16 * 1024)

            activeConn.inputStream.use { input ->
                destination.outputStream().use { output ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloadedBytes += read
                        if (totalBytes > 0) {
                            onProgress((downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
            }
            onProgress(1f)
        } finally {
            connection?.disconnect()
        }
    }

    private fun launchPackageInstaller(apkFile: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(installIntent)
    }
}
