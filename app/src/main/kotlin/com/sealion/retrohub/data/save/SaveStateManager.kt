package com.sealion.retrohub.data.save

import android.content.Context
import com.sealion.retrohub.data.scanner.RomStoragePaths
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SaveSlotInfo(
    val slotId: Int, // 0 = Auto-save, 1..3 = Manual slots
    val label: String,
    val exists: Boolean,
    val timestampLabel: String?,
    val sizeBytes: Long,
)

/**
 * Persistent disk-backed save-state manager stored inside app-internal SAVES/ directory.
 * Survives app restarts and BYD vehicle power cycles with zero storage permissions required.
 */
class SaveStateManager(
    context: Context,
    romPath: String,
) {
    private val savesDir: File = RomStoragePaths.savesDir(context)
    private val gameKey: String = File(romPath).nameWithoutExtension
        .replace(Regex("[^a-zA-Z0-9._-]"), "_")
        .ifBlank { "game" }

    private fun slotFile(slotId: Int): File {
        val suffix = if (slotId == AUTO_SLOT_ID) "autosave" else "slot$slotId"
        return File(savesDir, "${gameKey}_$suffix.state")
    }

    fun listSlots(): List<SaveSlotInfo> {
        val formatter = SimpleDateFormat("MM/dd HH:mm", Locale.KOREA)
        return listOf(
            AUTO_SLOT_ID to "자동 저장 (최근 종료 시점)",
            1 to "슬롯 1 (빠른 저장)",
            2 to "슬롯 2",
            3 to "슬롯 3",
        ).map { (id, label) ->
            val file = slotFile(id)
            val exists = file.exists() && file.length() > 0L
            SaveSlotInfo(
                slotId = id,
                label = label,
                exists = exists,
                timestampLabel = if (exists) formatter.format(Date(file.lastModified())) else null,
                sizeBytes = if (exists) file.length() else 0L,
            )
        }
    }

    fun saveSlot(slotId: Int, data: ByteArray): Boolean {
        if (data.isEmpty()) return false
        return runCatching {
            val target = slotFile(slotId)
            val tmp = File(savesDir, "${target.name}.tmp")
            tmp.writeBytes(data)
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            true
        }.getOrDefault(false)
    }

    fun loadSlot(slotId: Int): ByteArray? {
        val file = slotFile(slotId)
        if (!file.exists() || file.length() <= 0L) return null
        return runCatching { file.readBytes() }.getOrNull()
    }

    fun deleteSlot(slotId: Int): Boolean {
        val file = slotFile(slotId)
        return file.exists() && file.delete()
    }

    companion object {
        const val AUTO_SLOT_ID = 0
        const val QUICK_SAVE_SLOT_ID = 1
    }
}
