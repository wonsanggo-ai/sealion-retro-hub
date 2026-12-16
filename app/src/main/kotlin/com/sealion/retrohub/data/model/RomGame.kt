package com.sealion.retrohub.data.model

data class RomGame(
    val id: String,
    val title: String,
    val fileName: String,
    val romPath: String,
    val consoleType: ConsoleType,
    val boxArtPath: String?,
    val fileSizeBytes: Long,
)
