package com.gang.piano.audio

import com.gang.piano.data.audio.AudioEnginePort
import com.gang.piano.domain.audio.AudioEvent

/**
 * AudioEnginePort 的 Fake 实现，用于 JVM 单测。
 *
 * 不加载 native 库，直接模拟引擎行为。
 * 可配置 [shouldStartSuccessfully] 控制 start() 成功/失败。
 */
@Suppress("TooManyFunctions")
class FakeNativeAudioEngine : AudioEnginePort {
    var shouldStartSuccessfully = true
    var fakeSampleRate = 48000
    var fakeFramesPerCallback = 192

    private var running = false
    private var frames = 0L
    private var mSynthMode = 0
    val submitted = mutableListOf<Pair<Long, List<AudioEvent>>>()

    override fun submitEventsAt(
        events: List<AudioEvent>,
        startFrame: Long,
    ): Int {
        submitted += startFrame to events
        return events.size
    }

    override fun start(): Boolean {
        if (!shouldStartSuccessfully) return false
        running = true
        return true
    }

    override fun stop() {
        running = false
    }

    override fun destroy() {
        running = false
        frames = 0
    }

    override fun framesRendered(): Long = frames

    override fun sampleRate(): Int = fakeSampleRate

    override fun framesPerCallback(): Int = fakeFramesPerCallback

    override fun isRunning(): Boolean = running

    override fun submitEvents(events: List<AudioEvent>): Int = events.size

    override fun allNotesOff() { /* no-op in fake */ }

    override fun loadSoundFont(path: String): Int = 0

    override fun unloadSoundFonts() { /* no-op */ }

    override fun activeVoiceCount(): Int = 0

    override fun setSynthMode(mode: Int) {
        mSynthMode = mode
    }

    override fun synthMode(): Int = mSynthMode

    /** 模拟推进帧，用于测试 playhead 更新。 */
    fun advanceFrames(count: Int) {
        frames += count
    }
}
