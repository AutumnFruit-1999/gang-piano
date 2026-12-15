package com.gang.piano.data.audio

import com.gang.piano.domain.audio.AudioEvent

/**
 * 音频引擎端口接口。
 *
 * 解耦 [PlaybackController] 与 [NativeAudioEngine] 的具体实现，
 * 使 PlaybackController 在纯 JVM 环境下可测试（无需 native 库）。
 */
@Suppress("TooManyFunctions") // 音频引擎需要完整的控制面
interface AudioEnginePort {
    fun start(): Boolean

    fun stop()

    fun destroy()

    fun framesRendered(): Long

    fun sampleRate(): Int

    fun framesPerCallback(): Int

    fun isRunning(): Boolean

    fun submitEvents(events: List<AudioEvent>): Int

    fun allNotesOff()

    fun loadSoundFont(path: String): Int

    fun unloadSoundFonts()

    fun activeVoiceCount(): Int

    fun setSynthMode(mode: Int)

    fun synthMode(): Int
}
