package com.gang.piano.audio

import com.gang.piano.data.audio.PlaybackController
import com.gang.piano.domain.AppError
import com.gang.piano.domain.AudioSource
import com.gang.piano.domain.AudioTrackKind
import com.gang.piano.domain.Hand
import com.gang.piano.domain.MeasureInfo
import com.gang.piano.domain.NoteEvent
import com.gang.piano.domain.Outcome
import com.gang.piano.domain.ScoreTimeline
import com.gang.piano.domain.audio.AudioResolver
import com.gang.piano.domain.audio.PlaybackMode
import com.gang.piano.domain.audio.PlaybackState
import com.gang.piano.domain.audio.SampleAccurateScheduler
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * PlaybackController 单元测试。
 *
 * 验证：状态机转换、时钟源语义、变速越界、循环跳回、预备拍。
 * 使用 FakeNativeAudioEngine（无需 native 库）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackControllerTest {
    private lateinit var engine: FakeNativeAudioEngine
    private lateinit var controller: PlaybackController
    private val testDispatcher = StandardTestDispatcher()

    private val dummyTimeline =
        ScoreTimeline(
            durationMs = 5000L,
            notes =
                listOf(
                    NoteEvent(
                        startMs = 0,
                        durationMs = 500,
                        midi = 60,
                        hand = Hand.RIGHT,
                        fingering = null,
                        measureIndex = 0,
                        voice = 1,
                    ),
                    NoteEvent(
                        startMs = 1000,
                        durationMs = 500,
                        midi = 64,
                        hand = Hand.RIGHT,
                        fingering = null,
                        measureIndex = 0,
                        voice = 1,
                    ),
                ),
            measures =
                listOf(
                    MeasureInfo(index = 0, startMs = 0, durationMs = 2000, beats = 4),
                ),
            bpm = 120.0,
            hasFingering = false,
            hasPedal = false,
        )

    private val dummyResolver =
        object : AudioResolver {
            override suspend fun uriFor(kind: AudioTrackKind): Outcome<String> =
                Outcome.Failure(AppError.Network(RuntimeException("test")))
        }

    @Before
    fun setUp() {
        engine = FakeNativeAudioEngine()
        controller = PlaybackController(engine, testDispatcher)
    }

    @Test
    fun `initial state is Idle`() {
        assertEquals(PlaybackState.Idle, controller.state.value)
        assertEquals(0L, controller.playheadMs.value)
    }

    @Test
    fun `load transitions to Paused`() {
        controller.load(dummyTimeline, dummyResolver)
        assertEquals(PlaybackState.Paused, controller.state.value)
    }

    @Test
    fun `release transitions to Idle`() {
        controller.load(dummyTimeline, dummyResolver)
        controller.release()
        assertEquals(PlaybackState.Idle, controller.state.value)
    }

    @Test
    fun `setSpeed rejects below minimum`() {
        try {
            controller.setSpeed(0.1f)
            @Suppress("UnreachableCode")
            assertTrue("应该抛出异常", false)
        } catch (e: IllegalArgumentException) {
            assertTrue(
                e.message!!.contains(SampleAccurateScheduler.MIN_SPEED.toString()),
            )
        }
    }

    @Test
    fun `setSpeed rejects above maximum`() {
        try {
            controller.setSpeed(2.0f)
            @Suppress("UnreachableCode")
            assertTrue("应该抛出异常", false)
        } catch (e: IllegalArgumentException) {
            assertTrue(
                e.message!!.contains(SampleAccurateScheduler.MAX_SPEED.toString()),
            )
        }
    }

    @Test
    fun `setSpeed accepts valid range`() {
        controller.setSpeed(SampleAccurateScheduler.MIN_SPEED)
        assertEquals(SampleAccurateScheduler.MIN_SPEED, controller.speed.value)
        controller.setSpeed(1.0f)
        assertEquals(1.0f, controller.speed.value)
        controller.setSpeed(SampleAccurateScheduler.MAX_SPEED)
        assertEquals(SampleAccurateScheduler.MAX_SPEED, controller.speed.value)
    }

    @Test
    fun `setAudioSource updates state`() {
        controller.setAudioSource(AudioSource.SF2)
        assertEquals(AudioSource.SF2, controller.audioSource.value)
    }

    @Test
    fun `setMode updates state`() {
        controller.setMode(PlaybackMode.PREVIEW)
        assertEquals(PlaybackMode.PREVIEW, controller.mode.value)
    }

    @Test
    fun `play without load does nothing`() {
        controller.play()
        assertEquals(PlaybackState.Idle, controller.state.value)
    }

    @Test
    fun `pause without play does nothing`() {
        controller.load(dummyTimeline, dummyResolver)
        controller.pause()
        assertEquals(PlaybackState.Paused, controller.state.value)
    }

    @Test
    fun `seekTo clamps to timeline bounds`() {
        controller.load(dummyTimeline, dummyResolver)
        controller.seekTo(-100)
        assertEquals(0L, controller.playheadMs.value)
        controller.seekTo(999_999)
        assertEquals(dummyTimeline.durationMs, controller.playheadMs.value)
    }

    @Test
    fun `play with engine failure transitions to Failed`() =
        runTest(testDispatcher) {
            engine.shouldStartSuccessfully = false

            controller.load(dummyTimeline, dummyResolver)
            controller.play()
            advanceUntilIdle()

            assertTrue(
                "应该是 Failed 状态",
                controller.state.value is PlaybackState.Failed,
            )
        }

    @Test
    fun `countIn emits CountingIn state`() =
        runTest(testDispatcher) {
            controller.load(dummyTimeline, dummyResolver)
            controller.setCountIn(true)
            controller.play()

            val firstState = controller.state.value
            assertTrue(
                "play() 后应进入 CountingIn 状态",
                firstState is PlaybackState.CountingIn,
            )

            val counting = firstState as PlaybackState.CountingIn
            assertEquals("预备拍总拍数应等于首小节拍数", 4, counting.totalBeats)
        }

    @Test
    fun `setLoop configures without crash`() {
        controller.load(dummyTimeline, dummyResolver)
        controller.setLoop(1000L, 3000L)
        controller.setLoop(null, null)
    }

    @Test
    fun `metronome toggle updates state`() {
        controller.setMetronome(true)
        assertTrue(controller.metronomeEnabled.value)
        controller.setMetronome(false)
        assertTrue(!controller.metronomeEnabled.value)
    }

    @Test
    fun `countIn toggle updates state`() {
        controller.setCountIn(true)
        assertTrue(controller.countInEnabled.value)
        controller.setCountIn(false)
        assertTrue(!controller.countInEnabled.value)
    }
}
