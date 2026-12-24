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
            "mslug" to "메탈슬러그 (Metal Slug)",
            "mslug2" to "메탈슬러그 2",
            "mslug3" to "메탈슬러그 3",
            "mslug4" to "메탈슬러그 4",
            "mslug5" to "메탈슬러그 5",
            "mslugx" to "메탈슬러그 X",
            "kof97" to "더 킹 오브 파이터즈 '97",
            "kof98" to "더 킹 오브 파이터즈 '98",
            "sf2" to "스트리트 파이터 II",
            "dino" to "캐딜락 앤 다이노소어",
            "ddsom" to "던전 앤 드래곤: 섀도우 오버 미스타라",
            "ddsoma" to "던전 앤 드래곤: 섀도우 오버 미스타라",
            "ddsomk" to "던전 앤 드래곤: 섀도우 오버 미스타라",
            "ddtod" to "던전 앤 드래곤: 타워 오브 둠",
            "ddtoda" to "던전 앤 드래곤: 타워 오브 둠",
            "ddtodk" to "던전 앤 드래곤: 타워 오브 둠",
            "wof" to "천지를 먹다 2",
            "kov" to "삼국전기",
            "bublbobl" to "보글보글",
            "snowbros" to "스노우 브라더스",
            "tengai" to "텐가이 (전국 블레이드)",
            "tengaij" to "텐가이 (전국 블레이드)",
            "tengaik" to "텐가이 (전국 블레이드)",
            "punisher" to "퍼니셔",
            "s1945" to "스트라이커즈 1945",
            "s1945ii" to "스트라이커즈 1945 II",
            "savagere" to "세비지 레인",
        )
    }
}
