package com.gang.piano.domain

/**
 * 应用设置。纯 Kotlin，零 Android 依赖——DataStore 的读写在 data 层。
 *
 * 字段按用途分组，为 B5（曲库偏好）/ B7（缓存管理、音色选择）扩展留余量。
 * 字符串状态一律用枚举，避免 UI 拿魔法字符串比较、避免持久化时静默兜底。
 */
data class Settings(
    // ---- 播放 ----
    val defaultAudio: AudioSource = AudioSource.SYNTH,
    val fingeringDefault: Boolean = true,
    val pedalDefault: Boolean = true,
    val audioOffsetMs: Int = 0,
    val audioOnDemand: Boolean = false,
    // ---- 显示 ----
    val handColorScheme: HandColorScheme = HandColorScheme.BLUE_ORANGE,
    // ---- 服务器 ----
    val updateUrl: String = "",
    val importedVersion: Int = 0,
    // ---- 音色 ----
    val sf2Filename: String = "",
    // ---- 曲库偏好 ----
    val libraryEntry: String = "all",
    val libraryDifficulties: Set<String> = emptySet(),
    val libraryTags: Set<String> = emptySet(),
    val librarySort: String = "default",
    val libraryListMode: Boolean = false,
)
