package com.sealion.retrohub.data.scanner

import android.content.Context
import com.sealion.retrohub.data.model.ConsoleType
import java.io.File

/**
 * Zero-permission internal storage paths (guaranteed readable & writable on BYD DiLink
 * and all Android 10+ devices without MANAGE_EXTERNAL_STORAGE).
 */
object RomStoragePaths {
    const val ROMS_DIR_NAME = "Roms"
    const val BIOS_DIR_NAME = "BIOS"
    const val SAVES_DIR_NAME = "SAVES"
    const val MEDIA_DIR_NAME = "media"
    const val LEGACY_EXTERNAL_ROMS_ROOT = "/storage/emulated/0/Roms"

    fun internalRomsRoot(context: Context): File =
        File(context.filesDir, ROMS_DIR_NAME).apply { mkdirs() }

    fun biosDir(context: Context): File =
        File(internalRomsRoot(context), BIOS_DIR_NAME).apply { mkdirs() }

    fun savesDir(context: Context): File =
        File(internalRomsRoot(context), SAVES_DIR_NAME).apply { mkdirs() }

    fun consoleDir(context: Context, console: ConsoleType): File =
        File(internalRomsRoot(context), console.folderName).apply { mkdirs() }

    fun mediaDir(context: Context, console: ConsoleType): File =
        File(consoleDir(context, console), MEDIA_DIR_NAME).apply { mkdirs() }
}
