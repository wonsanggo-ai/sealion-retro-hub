package com.sealion.retrohub.data.updater

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import com.sealion.retrohub.MainActivity

/**
 * Receives:
 * 1) PackageInstaller.Session commit results (launches system confirmation UI on
 *    STATUS_PENDING_USER_ACTION and reports exact Korean failure reasons).
 * 2) ACTION_MY_PACKAGE_REPLACED after Android finishes replacing this app's APK,
 *    automatically relaunching MainActivity on BYD Sealion 7.
 */
class PackageInstallResultReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                val launchIntent = Intent(context, MainActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    )
                }
                runCatching { context.startActivity(launchIntent) }
            }

            ACTION_INSTALL_RESULT -> {
                val status = intent.getIntExtra(
                    PackageInstaller.EXTRA_STATUS,
                    PackageInstaller.STATUS_FAILURE,
                )
                val statusMsg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()

                when (status) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            intent.getParcelableExtra(Intent.EXTRA_INTENT)
                        }
                        if (confirmIntent != null) {
                            confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            val launched = runCatching {
                                context.startActivity(confirmIntent)
                                true
                            }.getOrDefault(false)
                            if (launched) {
                                ApkDownloadInstaller.postInstallStatus(
                                    "시스템 설치 확인 창을 열었습니다. [업데이트/설치]를 눌러주세요."
                                )
                            } else {
                                ApkDownloadInstaller.postInstallStatus(
                                    "차량 시스템이 설치 확인 창을 차단했습니다. 아래 [브라우저로 직접 받기]를 이용해 주세요."
                                )
                            }
                        } else {
                            ApkDownloadInstaller.postInstallStatus(
                                "설치 확인 인텐트가 비어 있습니다. [브라우저로 직접 받기]를 이용해 주세요."
                            )
                        }
                    }

                    PackageInstaller.STATUS_SUCCESS -> {
                        ApkDownloadInstaller.postInstallStatus("설치가 완료되었습니다! 앱이 곧 자동으로 다시 열립니다.")
                    }

                    PackageInstaller.STATUS_FAILURE_ABORTED -> {
                        ApkDownloadInstaller.postInstallStatus("설치가 취소되었습니다.")
                    }

                    PackageInstaller.STATUS_FAILURE_CONFLICT -> {
                        ApkDownloadInstaller.postInstallStatus(
                            "설치 실패(서명/버전 충돌): 기존에 설치된 구버전 앱을 1회 삭제한 뒤 다시 설치해 주세요. ($statusMsg)"
                        )
                    }

                    PackageInstaller.STATUS_FAILURE_BLOCKED -> {
                        ApkDownloadInstaller.postInstallStatus(
                            "차량 보안 정책으로 인앱 설치가 차단되었습니다. [브라우저로 직접 받기]를 이용해 주세요. ($statusMsg)"
                        )
                    }

                    PackageInstaller.STATUS_FAILURE_STORAGE -> {
                        ApkDownloadInstaller.postInstallStatus(
                            "차량 저장 공간이 부족해 설치할 수 없습니다. ($statusMsg)"
                        )
                    }

                    PackageInstaller.STATUS_FAILURE_INVALID,
                    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> {
                        ApkDownloadInstaller.postInstallStatus(
                            "APK 파일이 손상되었거나 호환되지 않습니다. 다시 시도해 주세요. ($statusMsg)"
                        )
                    }

                    else -> {
                        ApkDownloadInstaller.postInstallStatus(
                            "설치 실패 (코드 $status): ${statusMsg.ifBlank { "브라우저로 직접 받아 설치해 주세요." }}"
                        )
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_INSTALL_RESULT = "com.sealion.retrohub.ACTION_PACKAGE_INSTALL_RESULT"
    }
}
