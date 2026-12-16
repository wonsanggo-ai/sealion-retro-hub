package com.sealion.retrohub.data.scanner

import android.content.Context
import com.sealion.retrohub.data.model.ConsoleType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Ensures /storage/emulated/0/Roms/<CONSOLE>/media folders exist and extracts
 * any ROM files bundled in APK assets/Roms/<CONSOLE>/ on first run without
 * overwriting existing files.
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

        ConsoleType.entries.forEach { console ->
            val consoleDir = File(romsRootDir, console.folderName)
            val mediaDir = File(consoleDir, RomScanner.MEDIA_DIR_NAME)
            if (!consoleDir.exists()) consoleDir.mkdirs()
            if (!mediaDir.exists()) mediaDir.mkdirs()

            val assetConsolePath = "Roms/${console.folderName}"
            val assetFiles = runCatching {
                context.assets.list(assetConsolePath).orEmpty()
            }.getOrDefault(emptyArray())

            assetFiles.forEach { fileName ->
                val targetFile = File(consoleDir, fileName)
                if (!targetFile.exists()) {
                    runCatching {
                        context.assets.open("$assetConsolePath/$fileName").use { input ->
                            targetFile.outputStream().use { output ->
                                input.copyTo(output)
                            }
                        }
                        extractedCount++
                    }
                }
            }
        }

        extractedCount
    }
}
