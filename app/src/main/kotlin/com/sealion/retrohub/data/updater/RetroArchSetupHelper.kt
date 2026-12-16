package com.sealion.retrohub.data.updater

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.sealion.retrohub.data.launcher.RetroArchLauncher

object RetroArchSetupHelper {
    const val RETROARCH_AARCH64_APK_URL =
        "https://buildbot.libretro.com/nightly/android/RetroArch_aarch64.apk"
    const val RETROARCH_APK_FILENAME = "RetroArch_aarch64.apk"

    fun isInstalled(context: Context): Boolean {
        return try {
            context.packageManager.getPackageInfo(RetroArchLauncher.RETROARCH_PACKAGE, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    fun openRetroArchApp(context: Context): Boolean {
        val launchIntent = context.packageManager
            .getLaunchIntentForPackage(RetroArchLauncher.RETROARCH_PACKAGE)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ?: return false
        return runCatching {
            context.startActivity(launchIntent)
            true
        }.getOrDefault(false)
    }
}
