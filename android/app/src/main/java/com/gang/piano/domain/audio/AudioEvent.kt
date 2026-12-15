package com.gang.piano.domain.audio

/**
 * 调度器发射的音频事件。
 *
 * [frameOffset] 是事件在当前 buffer 内的采样帧偏移（0 ≤ offset < bufferFrames），
 * 用于采样点精确调度。C++ 渲染侧按此偏移在 buffer 内精确插入事件。
 */
sealed interface AudioEvent {
    val frameOffset: Int

    data class NoteOn(
        override val frameOffset: Int,
        val midi: Int,
        val velocity: Int,
    ) : AudioEvent

    data class NoteOff(
        override val frameOffset: Int,
        val midi: Int,
    ) : AudioEvent

    data class Click(
        override val frameOffset: Int,
        val strong: Boolean,
    ) : AudioEvent
}
