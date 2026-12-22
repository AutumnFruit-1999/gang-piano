package com.gang.piano.data.audio

import com.gang.piano.domain.audio.AudioEvent
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Oboe 音频引擎的 Kotlin 封装。
 *
 * 架构（方案 B）：
 * - Kotlin 侧用 [SampleAccurateScheduler] 预计算当前 buffer 的事件
 * - 经 [submitEvents] 以 DirectByteBuffer 批量传给 C++
 * - C++ onAudioReady 回调消费事件、推进帧计数
 * - Kotlin 读 [framesRendered] 作为时钟源
 *
 * 渲染回调内零分配、零加锁、零 JNI 数组拷贝、零日志。
 */
@Suppress("TooManyFunctions") // JNI 包装类需要覆盖所有 native 方法
@Singleton
class NativeAudioEngine
    @Inject
    constructor() : AudioEnginePort {
        companion object {
            init {
                System.loadLibrary("piano_synth")
            }

            private const val EVENT_SIZE_BYTES = 8
            private const val EVENT_TYPE_NOTE_ON = 0
            private const val EVENT_TYPE_NOTE_OFF = 1
            private const val EVENT_TYPE_CLICK = 2
            private const val EVENT_TYPE_ALL_NOTES_OFF = 3
        }

        /** 预分配的 DirectByteBuffer，避免每次提交事件时分配。 */
        private val eventBuffer: ByteBuffer =
            ByteBuffer
                .allocateDirect(1024 * EVENT_SIZE_BYTES)
                .order(ByteOrder.LITTLE_ENDIAN)

        override fun start(): Boolean = nativeStart()

        override fun stop() = nativeStop()

        override fun destroy() = nativeDestroy()

        /** 已渲染帧数。原子读，线程安全。 */
        override fun framesRendered(): Long = nativeFramesRendered()

        /** 音频流实际采样率（开流后才有效）。审查 B3-5：不预设，运行时读取。 */
        override fun sampleRate(): Int = nativeGetSampleRate()

        /** 音频流实际 framesPerCallback。 */
        override fun framesPerCallback(): Int = nativeGetFramesPerCallback()

        override fun isRunning(): Boolean = nativeIsRunning()

        /**
         * 批量提交事件。将 [AudioEvent] 列表编码到 DirectByteBuffer 一次传入 C++。
         * 返回成功提交的事件数。
         */
        override fun submitEvents(events: List<AudioEvent>): Int = encodeAndSubmit(events, null)

        override fun submitEventsAt(
            events: List<AudioEvent>,
            startFrame: Long,
        ): Int = encodeAndSubmit(events, startFrame)

        @Synchronized
        private fun encodeAndSubmit(
            events: List<AudioEvent>,
            startFrame: Long?,
        ): Int {
            if (events.isEmpty()) return 0

            eventBuffer.clear()
            var count = 0
            for (event in events) {
                if (eventBuffer.remaining() < EVENT_SIZE_BYTES) break
                when (event) {
                    is AudioEvent.NoteOn -> {
                        eventBuffer.put(EVENT_TYPE_NOTE_ON.toByte())
                        eventBuffer.put(event.midi.toByte())
                        eventBuffer.put(event.velocity.toByte())
                        eventBuffer.put(0) // reserved
                        eventBuffer.putInt(event.frameOffset)
                    }
                    is AudioEvent.NoteOff -> {
                        eventBuffer.put(EVENT_TYPE_NOTE_OFF.toByte())
                        eventBuffer.put(event.midi.toByte())
                        eventBuffer.put(0) // velocity unused
                        eventBuffer.put(0)
                        eventBuffer.putInt(event.frameOffset)
                    }
                    is AudioEvent.Click -> {
                        eventBuffer.put(EVENT_TYPE_CLICK.toByte())
                        eventBuffer.put(if (event.strong) 1.toByte() else 0.toByte())
                        eventBuffer.put(0)
                        eventBuffer.put(0)
                        eventBuffer.putInt(event.frameOffset)
                    }
                }
                count++
            }
            eventBuffer.flip()
            return if (startFrame == null) {
                nativeSubmitEvents(eventBuffer, count)
            } else {
                nativeSubmitEventsAt(eventBuffer, count, startFrame)
            }
        }

        /** 发送 AllNotesOff 事件。 */
        override fun allNotesOff() {
            nativeSubmitEvent(EVENT_TYPE_ALL_NOTES_OFF, 0, 0, 0)
        }

        /**
         * 加载 SoundFont 文件。必须在 [start] 之前或 [stop] 之后调用。
         * @return font ID (>=0) on success, -1 on failure.
         */
        private var soundFontReady = false

        override fun hasSoundFont(): Boolean = soundFontReady

        override fun loadSoundFont(path: String): Int = nativeLoadSoundFont(path).also { soundFontReady = it >= 0 }

        /** 卸载所有 SoundFont。必须在 [stop] 之后调用。 */
        override fun unloadSoundFonts() {
            nativeUnloadSoundFonts()
            soundFontReady = false
        }

        /** 当前活跃音符数（根据 synthMode 返回对应合成器的值）。 */
        override fun activeVoiceCount(): Int = nativeActiveVoiceCount()

        /**
         * 设置合成器模式。
         * 0 = FluidSynth (SF2 音色)
         * 1 = ModalSynth (物理模型钢琴合成)
         */
        override fun setSynthMode(mode: Int) = nativeSetSynthMode(mode)

        /** 获取当前合成器模式 (0=SF2, 1=SYNTH)。 */
        override fun synthMode(): Int = nativeGetSynthMode()

        // --- native 方法 ---
        private external fun nativeStart(): Boolean

        private external fun nativeStop()

        private external fun nativeFramesRendered(): Long

        private external fun nativeGetSampleRate(): Int

        private external fun nativeGetFramesPerCallback(): Int

        private external fun nativeIsRunning(): Boolean

        private external fun nativeSubmitEvent(
            type: Int,
            midi: Int,
            velocity: Int,
            frameOffset: Int,
        ): Boolean

        private external fun nativeSubmitEvents(
            buffer: ByteBuffer,
            count: Int,
        ): Int

        private external fun nativeSubmitEventsAt(
            buffer: ByteBuffer,
            count: Int,
            startFrame: Long,
        ): Int

        private external fun nativeLoadSoundFont(path: String): Int

        private external fun nativeUnloadSoundFonts()

        private external fun nativeActiveVoiceCount(): Int

        private external fun nativeSetSynthMode(mode: Int)

        private external fun nativeGetSynthMode(): Int

        private external fun nativeDestroy()
    }
