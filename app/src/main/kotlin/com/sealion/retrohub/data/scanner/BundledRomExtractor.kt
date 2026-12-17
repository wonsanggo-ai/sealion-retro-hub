package com.sealion.retrohub.data.scanner

import android.content.Context
import com.sealion.retrohub.data.model.ConsoleType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Ensures app-internal Roms/<CONSOLE>/media, BIOS, and SAVES folders exist
 * and extracts bundled ROM/BIOS assets with zero storage permissions required.
 */
class BundledRomExtractor(
    private val context: Context,
) {
    suspend fun ensureDirectoriesAndExtractBundledRoms(): Int = withContext(Dispatchers.IO) {
        var extractedCount = 0

        val biosDir = RomStoragePaths.biosDir(context)
        RomStoragePaths.savesDir(context)
        extractedCount += extractAssetFolder("Roms/${RomStoragePaths.BIOS_DIR_NAME}", biosDir)

        ConsoleType.entries.forEach { console ->
            val consoleDir = RomStoragePaths.consoleDir(context, console)
            RomStoragePaths.mediaDir(context, console)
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
        const val BIOS_DIR_NAME = RomStoragePaths.BIOS_DIR_NAME
        const val SAVES_DIR_NAME = RomStoragePaths.SAVES_DIR_NAME
    }
}
