package com.sealion.retrohub.data.model

enum class ConsoleType(
    val folderName: String,
    val displayName: String,
    val badgeLabel: String,
    val extensions: Set<String>,
    val coreFileName: String,
    val accentHex: Long,
) {
    ARCADE(
        folderName = "ARCADE",
        displayName = "오락실",
        badgeLabel = "ARCADE",
        extensions = setOf("zip"),
        coreFileName = "fbneo_libretro_android.so",
        accentHex = 0xFFFF6B35,
    ),
    FC(
        folderName = "FC",
        displayName = "패미컴",
        badgeLabel = "FC",
        extensions = setOf("nes", "zip"),
        coreFileName = "nestopia_libretro_android.so",
        accentHex = 0xFFE63946,
    ),
    SFC(
        folderName = "SFC",
        displayName = "슈패",
        badgeLabel = "SFC",
        extensions = setOf("sfc", "smc", "zip"),
        coreFileName = "snes9x_libretro_android.so",
        accentHex = 0xFF8B5CF6,
    ),
    GBA(
        folderName = "GBA",
        displayName = "GBA",
        badgeLabel = "GBA",
        extensions = setOf("gba", "zip"),
        coreFileName = "mgba_libretro_android.so",
        accentHex = 0xFF38BDF8,
    ),
    PS1(
        folderName = "PS1",
        displayName = "PS1",
        badgeLabel = "PS1",
        extensions = setOf("chd", "cue", "pbp"),
        coreFileName = "pcsx_rearmed_libretro_android.so",
        accentHex = 0xFF10B981,
    );

    val libretroCorePath: String
        get() = "/data/user/0/com.retroarch.aarch64/cores/$coreFileName"
}

enum class ConsoleTab(val label: String, val consoleType: ConsoleType?) {
    ALL("전체", null),
    ARCADE("오락실", ConsoleType.ARCADE),
    FC("패미컴", ConsoleType.FC),
    SFC("슈패", ConsoleType.SFC),
    GBA("GBA", ConsoleType.GBA),
    PS1("PS1", ConsoleType.PS1),
}
