package com.gang.piano.domain.audio

/**
 * 播放模式。
 *
 * [PRACTICE]：跟练（下落区 / 键盘 / 节拍器全开）。
 * [PREVIEW]：详情页试听，只播音频，不启动下落区、不显示键盘、不开节拍器。
 */
enum class PlaybackMode {
    PRACTICE,
    PREVIEW,
}
