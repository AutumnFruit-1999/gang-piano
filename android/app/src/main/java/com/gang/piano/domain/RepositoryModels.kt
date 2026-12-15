package com.gang.piano.domain

/** 连接测试的诊断结果。文案留给 ui，这里只放结构化数据。 */
data class ConnectionReport(
    val url: String,
    val scoreCount: Int,
    val elapsedMs: Long,
    val httpCode: Int,
)

/** SF2 音色的加载状态。下载进度用字节数，不用百分比，ui 自己算。 */
sealed interface SoundFontState {
    data object Unloaded : SoundFontState

    data class Downloading(
        val filename: String,
        val bytesRead: Long,
        val totalBytes: Long,
    ) : SoundFontState

    data class Verifying(
        val filename: String,
    ) : SoundFontState

    data class Ready(
        val filename: String,
        val file: String = "",
        val sha256: String = "",
    ) : SoundFontState

    data class Failed(
        val filename: String,
        val error: AppError,
    ) : SoundFontState
}

/**
 * 用户导入的来源抽象。SAF 的 Uri/ContentResolver 留在 ui/data，
 * domain 只拿到「名字 + 一个能读字节的挂起函数」，不碰 Android 类型。
 */
data class ImportSource(
    val displayName: String,
    val openStream: suspend () -> Outcome<ByteArray>,
)

/** 曲谱导入结果。droppedNotes 是 MIDI 转谱时舍弃的重叠音符数。 */
data class ImportReport(
    val title: String,
    val droppedNotes: Int = 0,
)

/** 曲库包导入结果。 */
data class LibraryImportReport(
    val version: Int,
    val scoreCount: Int,
)
