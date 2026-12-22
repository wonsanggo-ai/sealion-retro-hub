package com.sealion.retrohub.data.scanner

import android.content.Context
import com.sealion.retrohub.data.model.ConsoleType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Ensures app-internal Roms/<CONSOLE>/media, BIOS, and SAVES folders exist,
 * cleans up legacy broken ROM files, and extracts bundled ROM/BIOS/boxart assets.
 */
class BundledRomExtractor(
    private val context: Context,
) {
    suspend fun ensureDirectoriesAndExtractBundledRoms(): Int = withContext(Dispatchers.IO) {
        var extractedCount = 0

        val biosDir = RomStoragePaths.biosDir(context)
        RomStoragePaths.savesDir(context)
        extractedCount += extractAssetFolder("Roms/${RomStoragePaths.BIOS_DIR_NAME}", biosDir)

        // Clean up legacy non-bootable scrambled ROM zips from earlier builds
        val arcadeDir = RomStoragePaths.consoleDir(context, ConsoleType.ARCADE)
        LEGACY_BROKEN_ROMS.forEach { brokenName ->
            val oldFile = File(arcadeDir, brokenName)
            if (oldFile.exists()) {
                runCatching { oldFile.delete() }
            }
        }

        ConsoleType.entries.forEach { console ->
            val consoleDir = RomStoragePaths.consoleDir(context, console)
            val mediaDir = RomStoragePaths.mediaDir(context, console)
            extractedCount += extractAssetFolder("Roms/${console.folderName}", consoleDir)
            extractedCount += extractAssetFolder("Roms/${console.folderName}/${RomStoragePaths.MEDIA_DIR_NAME}", mediaDir)
        }

        extractedCount
    }

    private fun extractAssetFolder(assetPath: String, targetDir: File): Int {
        var count = 0
        val assetFiles = runCatching {
            context.assets.list(assetPath).orEmpty()
        }.getOrDefault(emptyArray())

        assetFiles.forEach { fileName ->
            // Skip subdirectories (e.g. "media") when scanning parent asset folder
            val childEntries = runCatching { context.assets.list("$assetPath/$fileName") }.getOrNull()
            if (childEntries != null && childEntries.isNotEmpty()) {
                return@forEach
            }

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

        private val LEGACY_BROKEN_ROMS = listOf(
            "991290385D21EE9E2D.zip",
            "996B77465D220CFD19.zip",
            "tengaik.zip",
            "tengai.zip",
        )
    }
}
