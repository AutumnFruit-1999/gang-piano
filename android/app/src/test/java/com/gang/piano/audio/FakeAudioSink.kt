package com.gang.piano.audio

/**
 * 记录调度器发射的事件及其采样帧位置，不产生真实音频。
 *
 * 渲染时返回静音 buffer；配合 [SchedulerAssertions] 断言事件的采样点精度。
 */
class FakeAudioSink(
    val sampleRate: Int = 48000,
) {
    data class ScheduledEvent(
        val frame: Long,
        val type: EventType,
        val midi: Int = 0,
        val velocity: Int = 0,
        val strong: Boolean = false,
    )

    enum class EventType { NOTE_ON, NOTE_OFF, CLICK }

    val events = mutableListOf<ScheduledEvent>()
    var totalFramesRendered: Long = 0L
        private set

    fun recordNoteOn(
        frame: Long,
        midi: Int,
        velocity: Int,
    ) {
        events += ScheduledEvent(frame, EventType.NOTE_ON, midi = midi, velocity = velocity)
    }

    fun recordNoteOff(
        frame: Long,
        midi: Int,
    ) {
        events += ScheduledEvent(frame, EventType.NOTE_OFF, midi = midi)
    }

    fun recordClick(
        frame: Long,
        strong: Boolean,
    ) {
        events += ScheduledEvent(frame, EventType.CLICK, strong = strong)
    }

    /** 模拟渲染 [frames] 帧，返回静音 buffer。 */
    fun render(frames: Int): FloatArray {
        totalFramesRendered += frames
        return FloatArray(frames * 2) // stereo
    }

    fun clear() {
        events.clear()
        totalFramesRendered = 0L
    }
}
