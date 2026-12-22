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
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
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
    fun `recording source prepares seeks changes speed and pauses real player`() =
        runTest(testDispatcher) {
            val player = io.mockk.mockk<com.gang.piano.data.audio.RecordedAudioPort>(relaxed = true)
            io.mockk.every { player.error() } returns null
            io.mockk.every { player.interrupted() } returns false
            io.mockk.every { player.positionMs() } returns 1200L
            val resolver =
                object : AudioResolver {
                    override suspend fun uriFor(kind: AudioTrackKind): Outcome<String> =
                        Outcome.Success("file:///demo.m4a")
                }
            val playback = PlaybackController(engine, testDispatcher, player)
            playback.load(dummyTimeline, resolver)
            playback.setAudioSource(com.gang.piano.domain.AudioSource.DEMO)
            playback.setSpeed(.75f)
            playback.seekTo(1000)
            playback.play()
            runCurrent()
            io.mockk.coVerify { player.prepare("file:///demo.m4a") }
            engine.advanceFrames(2400)
            advanceTimeBy(32)
            runCurrent()
            io.mockk.verify {
                player.play()
                player.seekTo(1000)
                player.setSpeed(.75f)
            }
            assertEquals(1200L, playback.playheadMs.value)
            assertTrue(
                engine.submitted.flatMap { it.second }.none { it is com.gang.piano.domain.audio.AudioEvent.NoteOn },
            )
            playback.pause()
            io.mockk.verify { player.pause() }
            assertEquals(PlaybackState.Paused, playback.state.value)
            assertTrue(!engine.isRunning())
            playback.release()
        }

    @Test
    fun `scheduled notes have absolute future native frame origin`() =
        runTest(testDispatcher) {
            controller.load(dummyTimeline, dummyResolver)
            controller.play()
            runCurrent()
            assertTrue(engine.submitted.isNotEmpty())
            assertEquals(1920L, engine.submitted.first().first)
            assertTrue(
                engine.submitted
                    .first()
                    .second
                    .any { it is com.gang.piano.domain.audio.AudioEvent.NoteOn },
            )
            controller.pause()
        }

    @Test
    fun `single measure loop wins over finished at track end`() =
        runTest(testDispatcher) {
            controller.load(dummyTimeline.copy(durationMs = 2000), dummyResolver)
            controller.setLoop(0, 2000)
            controller.play()
            runCurrent()
            engine.advanceFrames(100000)
            advanceTimeBy(32)
            runCurrent()
            assertEquals(PlaybackState.Playing, controller.state.value)
            assertEquals(0L, controller.playheadMs.value)
            controller.pause()
        }

    @Test
    fun `missing soundfont fails instead of silent playback`() =
        runTest(testDispatcher) {
            controller.load(dummyTimeline, dummyResolver)
            controller.setAudioSource(com.gang.piano.domain.AudioSource.SF2)
            controller.play()
            runCurrent()
            assertTrue(controller.state.value is PlaybackState.Failed)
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
            assertEquals("预备拍固定总时长应为 3 秒", 3, counting.totalBeats)
            assertEquals("预备拍首个数字应为 3", 3, counting.beat)
            assertEquals(
                "倒计时期间播放头应预置到负位置，让首个音符悬在落键区中央",
                -1400L,
                controller.playheadMs.value,
            )
            controller.pause()
        }

    @Test
    fun `countIn counts down 3-2-1 then starts playing after 3 seconds`() =
        runTest(testDispatcher) {
            controller.load(dummyTimeline, dummyResolver)
            controller.setCountIn(true)
            controller.play()

            // 1 秒后显示 2
            advanceTimeBy(1000)
            runCurrent()
            var counting = controller.state.value as PlaybackState.CountingIn
            assertEquals("1 秒后应显示 2", 2, counting.beat)

            // 2 秒后显示 1，仍未开始播放
            advanceTimeBy(1000)
            runCurrent()
            counting = controller.state.value as PlaybackState.CountingIn
            assertEquals("2 秒后应显示 1", 1, counting.beat)

            // 满 3 秒后开始正式播放
            advanceTimeBy(1000)
            runCurrent()
            assertTrue(
                "3 秒倒计时结束后应进入 Playing",
                controller.state.value is PlaybackState.Playing,
            )

            // 播放头由渲染帧数驱动：虚拟时间走过但没有新渲染帧时不得前进
            advanceTimeBy(500)
            runCurrent()
            assertEquals(
                "没有新的渲染帧，播放头应停留在预置位",
                -1400L,
                controller.playheadMs.value,
            )

            // 引擎渲染 0.5 秒的帧数（48kHz）后，播放头按 1.0 倍率推进约 500ms
            engine.advanceFrames(24000)
            advanceTimeBy(100)
            runCurrent()
            val head = controller.playheadMs.value
            assertTrue(
                "播放头应从 -1400ms 起按渲染帧推进，实际=$head",
                head > -1400L && head < 0L,
            )
            controller.pause()
        }

    @Test
    fun `pause during countIn cancels countdown`() =
        runTest(testDispatcher) {
            controller.load(dummyTimeline, dummyResolver)
            controller.setCountIn(true)
            controller.play()
            advanceTimeBy(1000)
            runCurrent()

            controller.pause()
            assertTrue(
                "倒计时中暂停应进入 Paused",
                controller.state.value is PlaybackState.Paused,
            )

            advanceUntilIdle()
            assertTrue(
                "暂停后倒计时不得再推进到 Playing",
                controller.state.value is PlaybackState.Paused,
            )
        }

    @Test
    fun `playhead advances by rendered frames, not by polling time`() =
        runTest(testDispatcher) {
            controller.load(dummyTimeline, dummyResolver)
            controller.play()
            runCurrent()
            assertTrue(controller.state.value is PlaybackState.Playing)

            // 只走虚拟时间、不产生渲染帧：播放头不能动（防止轮询间隔漂移速度）
            advanceTimeBy(2000)
            runCurrent()
            assertEquals(0L, controller.playheadMs.value)

            // 渲染 1 秒帧数 → 播放头推进约 1 秒
            engine.advanceFrames(48000)
            advanceTimeBy(50)
            runCurrent()
            assertEquals(960L, controller.playheadMs.value)

            // 半速时渲染 1 秒帧数只推进半秒谱面
            controller.setSpeed(0.5f)
            engine.advanceFrames(48000)
            advanceTimeBy(50)
            runCurrent()
            assertEquals(1440L, controller.playheadMs.value)
            controller.pause()
        }

    @Test
    fun `primeLeadIn parks playhead before start and play still counts in`() =
        runTest(testDispatcher) {
            controller.load(dummyTimeline, dummyResolver)
            controller.setCountIn(true)
            controller.primeLeadIn()

            assertEquals(
                "未播放时播放头应预置在 -1400ms，音符悬在半空",
                -1400L,
                controller.playheadMs.value,
            )

            controller.play()
            assertTrue(
                "从待机位按播放应走倒计时",
                controller.state.value is PlaybackState.CountingIn,
            )
            controller.pause()
        }

    @Test
    fun `resume away from start skips countIn`() =
        runTest(testDispatcher) {
            controller.load(dummyTimeline, dummyResolver)
            controller.setCountIn(true)
            controller.seekTo(1000L)
            controller.play()
            runCurrent()

            assertTrue(
                "进度不在开头时续播应直接 Playing，不走倒计时",
                controller.state.value is PlaybackState.Playing,
            )
            controller.pause()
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
