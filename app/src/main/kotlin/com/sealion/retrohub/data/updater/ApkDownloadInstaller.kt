package com.sealion.retrohub.data.updater

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
        postInstallStatus("최신 APK를 다운로드하는 중입니다...")

        val updatesDir = (context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(context.cacheDir, "updates")).apply { mkdirs() }
        val apkFile = File(updatesDir, fileName)

        try {
            downloadFile(downloadUrl, apkFile, onProgress)
            if (!apkFile.exists() || apkFile.length() < 1024L) {
                throw IllegalStateException("다운로드된 APK 파일이 비어 있습니다.")
            }

            // Primary path: Android PackageInstaller.Session API (works reliably on BYD DiLink
            // without FileProvider URI blocking, and triggers auto-relaunch via MY_PACKAGE_REPLACED).
            postInstallStatus("다운로드 완료! 시스템 설치기에 APK를 전달하는 중...")
            val sessionResult = runCatching {
                installViaPackageInstallerSession(apkFile)
            }

            if (sessionResult.isSuccess) {
                return@withContext ApkInstallResult.InstallerLaunched
            }

            val err = sessionResult.exceptionOrNull()
            if (err is SecurityException && !canRequestPackageInstalls()) {
                return@withContext ApkInstallResult.UnknownSourcesPermissionNeeded
            }

            // Fallback path: ACTION_VIEW with FileProvider if Session API threw an unexpected error
            if (!canRequestPackageInstalls()) {
                return@withContext ApkInstallResult.UnknownSourcesPermissionNeeded
            }

            withContext(Dispatchers.Main) {
                launchLegacyPackageInstaller(apkFile)
            }
            ApkInstallResult.InstallerLaunched
        } catch (e: Exception) {
            apkFile.delete()
            ApkInstallResult.Failed(e.localizedMessage ?: "APK 다운로드 중 오류가 발생했습니다.")
        }
    }

    private fun installViaPackageInstallerSession(apkFile: File) {
        val packageInstaller = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(
            PackageInstaller.SessionParams.MODE_FULL_INSTALL,
        ).apply {
            setSize(apkFile.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }

        val sessionId = packageInstaller.createSession(params)
        val session = packageInstaller.openSession(sessionId)
        try {
            session.openWrite("sealion_update.apk", 0, apkFile.length()).use { out ->
                apkFile.inputStream().use { input ->
                    input.copyTo(out, bufferSize = 32 * 1024)
                }
                session.fsync(out)
            }

            val callbackIntent = Intent(context, PackageInstallResultReceiver::class.java).apply {
                action = PackageInstallResultReceiver.ACTION_INSTALL_RESULT
            }
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                sessionId,
                callbackIntent,
                flags,
            )
            session.commit(pendingIntent.intentSender)
        } catch (e: Exception) {
            runCatching { session.abandon() }
            throw e
        } finally {
            runCatching { session.close() }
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
            while (redirects < 6) {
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
            val buffer = ByteArray(32 * 1024)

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

    private fun launchLegacyPackageInstaller(apkFile: File) {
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

    companion object {
        private val _installStatusFlow = MutableStateFlow<String?>(null)
        val installStatusFlow: StateFlow<String?> = _installStatusFlow.asStateFlow()

        fun postInstallStatus(message: String?) {
            _installStatusFlow.value = message
        }
    }
}
