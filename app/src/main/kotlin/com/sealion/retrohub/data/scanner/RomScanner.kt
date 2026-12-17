package com.sealion.retrohub.data.scanner

import android.content.Context
import com.sealion.retrohub.data.model.ConsoleType
import com.sealion.retrohub.data.model.RomGame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class RomScanner(
    private val context: Context,
) {
    suspend fun scanAllRoms(): List<RomGame> = withContext(Dispatchers.IO) {
        val roots = listOf(
            RomStoragePaths.internalRomsRoot(context),
            File(RomStoragePaths.LEGACY_EXTERNAL_ROMS_ROOT),
        )

        val discoveredByKey = linkedMapOf<String, RomGame>()

        roots.forEach { rootDir ->
            if (!rootDir.exists() || !rootDir.isDirectory || !rootDir.canRead()) {
                return@forEach
            }

            ConsoleType.entries.forEach { console ->
                val consoleDir = File(rootDir, console.folderName)
                if (!consoleDir.exists() || !consoleDir.isDirectory || !consoleDir.canRead()) {
                    return@forEach
                }

                val mediaDir = File(consoleDir, MEDIA_DIR_NAME)
                val mediaIndex = buildMediaIndex(mediaDir)

                val files = runCatching { consoleDir.listFiles().orEmpty() }.getOrDefault(emptyArray())
                files.forEach { file ->
                    if (!file.isFile || !file.canRead()) return@forEach
                    val ext = file.extension.lowercase()
                    if (ext !in console.extensions) return@forEach
                    if (console == ConsoleType.ARCADE && file.name.lowercase() in IGNORED_ARCADE_BIOS) {
                        return@forEach
                    }

                    val dedupKey = "${console.name}:${file.name.lowercase()}"
                    if (dedupKey in discoveredByKey) return@forEach

                    val baseName = file.nameWithoutExtension
                    val matchedArtwork = mediaIndex[baseName.lowercase()]

                    discoveredByKey[dedupKey] = RomGame(
                        id = file.absolutePath,
                        title = formatDisplayTitle(baseName),
                        fileName = file.name,
                        romPath = file.absolutePath,
                        consoleType = console,
                        boxArtPath = matchedArtwork?.absolutePath,
                        fileSizeBytes = file.length(),
                    )
                }
            }
        }

        discoveredByKey.values.sortedWith(
            compareBy<RomGame> { it.consoleType.ordinal }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
        )
    }

    private fun buildMediaIndex(mediaDir: File): Map<String, File> {
        if (!mediaDir.exists() || !mediaDir.isDirectory || !mediaDir.canRead()) return emptyMap()
        val result = mutableMapOf<String, File>()
        runCatching { mediaDir.listFiles().orEmpty() }.getOrDefault(emptyArray()).forEach { file ->
            if (!file.isFile || !file.canRead()) return@forEach
            val ext = file.extension.lowercase()
            if (ext in SUPPORTED_IMAGE_EXTENSIONS) {
                val key = file.nameWithoutExtension.lowercase()
                val existing = result[key]
                if (existing == null || ext == "png") {
                    result[key] = file
                }
            }
        }
        return result
    }

    private fun formatDisplayTitle(baseName: String): String {
        val knownTitle = KNOWN_ARCADE_TITLES[baseName.lowercase()]
        if (knownTitle != null) return knownTitle
        return baseName.replace('_', ' ').trim()
    }

    companion object {
        const val DEFAULT_ROMS_ROOT = "앱 내부 저장소 (Wi-Fi 업로드)"
        const val MEDIA_DIR_NAME = RomStoragePaths.MEDIA_DIR_NAME

        private val SUPPORTED_IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg")

        private val IGNORED_ARCADE_BIOS = setOf(
            "neogeo.zip",
            "pgm.zip",
            "qsound.zip",
            "qsound_hle.zip",
            "skns.zip",
            "isgsm.zip",
            "decocass.zip",
            "midssio.zip",
        )

        private val KNOWN_ARCADE_TITLES = mapOf(
            "mslug" to "Metal Slug",
            "mslug2" to "Metal Slug 2",
            "mslug3" to "Metal Slug 3",
            "mslug4" to "Metal Slug 4",
            "mslug5" to "Metal Slug 5",
            "mslugx" to "Metal Slug X",
            "kof97" to "The King of Fighters '97",
            "kof98" to "The King of Fighters '98",
            "sf2" to "Street Fighter II",
            "dino" to "Cadillacs and Dinosaurs",
            "punisher" to "The Punisher",
            "s1945" to "Strikers 1945",
            "s1945ii" to "Strikers 1945 II",
            "savagere" to "Savage Reign",
        )
    }
}
