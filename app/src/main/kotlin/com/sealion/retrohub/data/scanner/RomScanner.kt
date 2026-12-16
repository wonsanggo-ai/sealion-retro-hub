package com.sealion.retrohub.data.scanner

import com.sealion.retrohub.data.model.ConsoleType
import com.sealion.retrohub.data.model.RomGame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class RomScanner(
    private val romsRootDir: File = File(DEFAULT_ROMS_ROOT),
) {
    suspend fun scanAllRoms(): List<RomGame> = withContext(Dispatchers.IO) {
        if (!romsRootDir.exists() || !romsRootDir.isDirectory) {
            return@withContext emptyList()
        }

        val discovered = mutableListOf<RomGame>()

        ConsoleType.entries.forEach { console ->
            val consoleDir = File(romsRootDir, console.folderName)
            if (!consoleDir.exists() || !consoleDir.isDirectory) return@forEach

            val mediaDir = File(consoleDir, MEDIA_DIR_NAME)
            val mediaIndex = buildMediaIndex(mediaDir)

            val files = consoleDir.listFiles().orEmpty()
            files.forEach { file ->
                if (!file.isFile) return@forEach
                val ext = file.extension.lowercase()
                if (ext !in console.extensions) return@forEach
                if (console == ConsoleType.ARCADE && file.name.lowercase() in IGNORED_ARCADE_BIOS) {
                    return@forEach
                }

                val baseName = file.nameWithoutExtension
                val matchedArtwork = mediaIndex[baseName.lowercase()]

                discovered += RomGame(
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

        discovered.sortedWith(
            compareBy<RomGame> { it.consoleType.ordinal }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
        )
    }

    private fun buildMediaIndex(mediaDir: File): Map<String, File> {
        if (!mediaDir.exists() || !mediaDir.isDirectory) return emptyMap()
        val result = mutableMapOf<String, File>()
        mediaDir.listFiles().orEmpty().forEach { file ->
            if (!file.isFile) return@forEach
            val ext = file.extension.lowercase()
            if (ext in SUPPORTED_IMAGE_EXTENSIONS) {
                val key = file.nameWithoutExtension.lowercase()
                // Prefer PNG over JPG if both exist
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
        const val DEFAULT_ROMS_ROOT = "/storage/emulated/0/Roms"
        const val MEDIA_DIR_NAME = "media"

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
