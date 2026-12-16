package com.sealion.retrohub.data.scanner

import android.content.Context
import com.sealion.retrohub.data.model.ConsoleType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Ensures /storage/emulated/0/Roms/<CONSOLE>/media, BIOS, and SAVES folders exist
 * and extracts any ROM/BIOS files bundled in APK assets/Roms/ on first run.
 */
class BundledRomExtractor(
    private val context: Context,
    private val romsRootDir: File = File(RomScanner.DEFAULT_ROMS_ROOT),
) {
    suspend fun ensureDirectoriesAndExtractBundledRoms(): Int = withContext(Dispatchers.IO) {
        var extractedCount = 0

        if (!romsRootDir.exists()) {
            romsRootDir.mkdirs()
        }

        // Ensure BIOS & SAVES directories
        val biosDir = File(romsRootDir, BIOS_DIR_NAME).apply { mkdirs() }
        File(romsRootDir, SAVES_DIR_NAME).mkdirs()
        extractedCount += extractAssetFolder("Roms/$BIOS_DIR_NAME", biosDir)

        // Ensure Console & media directories + extract bundled ROMs
        ConsoleType.entries.forEach { console ->
            val consoleDir = File(romsRootDir, console.folderName).apply { mkdirs() }
            File(consoleDir, RomScanner.MEDIA_DIR_NAME).mkdirs()
            extractedCount += extractAssetFolder("Roms/${console.folderName}", consoleDir)
        }

        extractedCount
    }

    private fun extractAssetFolder(assetPath: String, targetDir: File): Int {
        var count = 0
        val assetFiles = runCatching {
            context.assets.list(assetPath).orEmpty()
        }.getOrDefault(emptyArray())

        assetFiles.forEach { fileName ->
            val targetFile = File(targetDir, fileName)
            if (!targetFile.exists()) {
                runCatching {
                    context.assets.open("$assetPath/$fileName").use { input ->
                        targetFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                    count++
                }
            }
        }
        return count
    }

    companion object {
        const val BIOS_DIR_NAME = "BIOS"
        const val SAVES_DIR_NAME = "SAVES"
    }
}
