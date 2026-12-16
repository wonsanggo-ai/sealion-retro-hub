package com.sealion.retrohub.data.launcher

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.sealion.retrohub.data.model.RomGame
import java.io.File

sealed interface LaunchResult {
    data object Success : LaunchResult
    data class RetroArchNotInstalled(val packageName: String) : LaunchResult
    data class RomMissing(val romPath: String) : LaunchResult
    data class LaunchError(val message: String) : LaunchResult
}

class RetroArchLauncher(private val context: Context) {

    fun launch(game: RomGame): LaunchResult {
        val romFile = File(game.romPath)
        if (!romFile.exists()) {
            return LaunchResult.RomMissing(game.romPath)
        }

        if (!isRetroArchInstalled()) {
            return LaunchResult.RetroArchNotInstalled(RETROARCH_PACKAGE)
        }

        val intent = Intent(Intent.ACTION_MAIN).apply {
            component = ComponentName(RETROARCH_PACKAGE, RETROARCH_ACTIVITY)
            putExtra(EXTRA_ROM, game.romPath)
            putExtra(EXTRA_LIBRETRO, game.consoleType.libretroCorePath)
            putExtra(EXTRA_QUITFOCUS, "1")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        return try {
            context.startActivity(intent)
            LaunchResult.Success
        } catch (_: ActivityNotFoundException) {
            LaunchResult.RetroArchNotInstalled(RETROARCH_PACKAGE)
        } catch (e: SecurityException) {
            LaunchResult.LaunchError(
                e.localizedMessage ?: "RetroArch 실행 권한이 거부되었습니다."
            )
        } catch (e: Exception) {
            LaunchResult.LaunchError(
                e.localizedMessage ?: "알 수 없는 오류로 게임을 실행할 수 없습니다."
            )
        }
    }

    private fun isRetroArchInstalled(): Boolean {
        return try {
            context.packageManager.getPackageInfo(RETROARCH_PACKAGE, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    companion object {
        const val RETROARCH_PACKAGE = "com.retroarch.aarch64"
        const val RETROARCH_ACTIVITY = "com.retroarch.browser.retroactivity.RetroActivityFuture"
        const val EXTRA_ROM = "ROM"
        const val EXTRA_LIBRETRO = "LIBRETRO"
        const val EXTRA_QUITFOCUS = "QUITFOCUS"
    }
}
