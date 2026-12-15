package com.gang.piano.domain

/** 服务器 /app/soundfonts 返回的一条音色元信息。纯数据，零 Android 依赖。 */
data class SoundFontInfo(
    val filename: String,
    val label: String,
    val description: String,
    val size: Long,
    val downloadUrl: String = "",
    val sha256: String = "",
)
