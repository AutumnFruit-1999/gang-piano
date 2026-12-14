package com.gang.piano.ui.playback

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.gang.piano.domain.ScoreTimeline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

enum class AudioSource(
    val key: String,
    val label: String,
) {
    DEMO("demo", "示范"),
    ACCOMPANIMENT("accompaniment", "伴奏"),
    SYNTH("synth", "合成"),
    OFF("off", "节拍器"),
}

enum class HandMode(
    val label: String,
) {
    BOTH("双手"),
    LEFT("左手"),
    RIGHT("右手"),
}

enum class KeyboardRange(
    val label: String,
) {
    FULL("全 88 键"),
    AUTO("曲目音域"),
    CUSTOM("自定义"),
}

/**
 * 播放引擎。
 *
 * 设计上 playhead 是唯一真相源：协程按 speed 推进它，
 * 音频与节拍器都是它的从属——音频漂了就 seek 回来，而不是反过来。
 * 这样切音源、改速度、拖进度都只动 playhead 一个变量。
 */
class PlaybackEngine(
    private val context: Context,
    private val timeline: ScoreTimeline,
    private val uriForKind: (String) -> String?,
    private val scope: CoroutineScope,
    private val soundFontSynth: SoundFontSynth? = null,
) {
    private companion object {
        const val TAG = "PlaybackEngine"
    }

    var playheadMs by mutableLongStateOf(0L)
        private set

    var playing by mutableStateOf(false)
        private set

    var finished by mutableStateOf(false)
        private set

    var speed by mutableFloatStateOf(1.0f)
        private set

    var audioSource by mutableStateOf(AudioSource.DEMO)
        private set

    var audioFailed by mutableStateOf(false)
        private set

    /** 音频延迟校准：正数表示画面比声音快，seek 时把播放器往前推。 */
    var audioOffsetMs by mutableIntStateOf(0)
        private set

    var metronomeEnabled by mutableStateOf(false)
        private set

    /** AB 循环，单位毫秒；null 表示未设。 */
    var loopStartMs by mutableStateOf<Long?>(null)
        private set
    var loopEndMs by mutableStateOf<Long?>(null)
        private set

    var countInEnabled by mutableStateOf(false)

    /** 正在预备拍中。 */
    var countingIn by mutableStateOf(false)
        private set

    /** 当前预备拍倒计时数字（如 4→3→2→1），0 表示不在倒计时。 */
    var countInBeat by mutableIntStateOf(0)
        private set

    /** 本次进入页面后真正播放过的时长（真实时钟，不随变速缩放）。 */
    var practicedMs by mutableLongStateOf(0L)
        private set

    private var countInJob: Job? = null
    private var tickJob: Job? = null
    private var lastTickNano = 0L
    private var lastBeatIndex = -1
    private var tone: ToneGenerator? = null

    /** 实时钢琴合成器：SF2 音色优先，加法合成作后备。 */
    private val synth: SynthEngine =
        if (soundFontSynth?.sf2Loaded == true) {
            soundFontSynth
        } else {
            PianoSynth(context)
        }

    /**
     * 当前正在发声的合成音符：MIDI 音高 → 对应的 NoteEvent。
     * 用 NoteEvent 实例比较来检测同音高的音符切换（长音→短音重触发）。
     */
    private val synthSounding = mutableMapOf<Int, com.gang.piano.domain.NoteEvent>()

    private val player: ExoPlayer =
        ExoPlayer.Builder(context).build().apply {
            addListener(
                object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        // 音频中途出错：降级为仅节拍器，视觉继续走
                        audioFailed = true
                        audioSource = AudioSource.OFF
                        metronomeEnabled = true
                    }
                },
            )
        }

    val durationMs: Long get() = timeline.durationMs

    val currentMeasureIndex: Int get() = timeline.measureIndexAt(playheadMs)

    init {
        tone = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 70) }.getOrNull()
        prepareAudio()
    }

    // ---------------------------------------------------------------- 音频

    private fun prepareAudio() {
        if (audioSource == AudioSource.OFF || audioSource == AudioSource.SYNTH) return
        val uri = uriForKind(audioSource.key)
        if (uri == null) {
            audioFailed = true
            // 没有音频文件时降级到合成模式而非静音
            audioSource = AudioSource.SYNTH
            audioFailed = false
            return
        }
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
        player.setPlaybackParameters(PlaybackParameters(speed))
    }

    /** 切换音源保持播放位置，对齐需求 6.4.4。 */
    fun switchAudioSource(source: AudioSource) {
        if (source == audioSource) return
        val wasPlaying = playing
        val oldSource = audioSource
        audioSource = source
        audioFailed = false

        // 离开合成模式时停掉合成器
        if (oldSource == AudioSource.SYNTH) {
            synth.allNotesOff()
            synthSounding.clear()
            synth.stop()
        }

        player.pause()
        if (source == AudioSource.OFF || source == AudioSource.SYNTH) {
            player.clearMediaItems()
            if (source == AudioSource.SYNTH) {
                synth.start()
            }
        } else {
            prepareAudio()
            if (player.mediaItemCount > 0) {
                player.seekTo((playheadMs + audioOffsetMs).coerceAtLeast(0))
                if (wasPlaying) runCatching { player.play() }
            }
        }
    }

    // ---------------------------------------------------------------- 播放控制

    fun play() {
        if (playing || countingIn) return
        if (finished || playheadMs >= durationMs) seekTo(0)
        finished = false
        if (countInEnabled) {
            startCountIn()
        } else {
            startPlaying()
        }
    }

    private fun startCountIn() {
        countingIn = true
        val beats = timeline.measures.firstOrNull()?.beats ?: 4
        val beatMs = (60_000.0 / (timeline.bpm * speed)).toLong()
        countInBeat = beats
        countInJob =
            scope.launch {
                for (i in 0 until beats) {
                    if (!countingIn) break
                    countInBeat = beats - i
                    val isDownbeat = i == 0
                    tone?.startTone(
                        if (isDownbeat) ToneGenerator.TONE_PROP_BEEP2 else ToneGenerator.TONE_PROP_BEEP,
                        40,
                    )
                    delay(beatMs)
                }
                if (countingIn) {
                    countingIn = false
                    countInBeat = 0
                    startPlaying()
                }
            }
    }

    private fun startPlaying() {
        playing = true
        lastTickNano = System.nanoTime()
        Log.i(TAG, "startPlaying audioSource=$audioSource notes=${timeline.notes.size}")
        if (audioSource == AudioSource.SYNTH) {
            synth.start()
            synthSounding.clear()
        } else if (audioSource != AudioSource.OFF && !audioFailed) {
            runCatching {
                player.seekTo((playheadMs + audioOffsetMs).coerceAtLeast(0))
                player.play()
            }.onFailure {
                audioFailed = true
                audioSource = AudioSource.SYNTH
                audioFailed = false
                synth.start()
                synthSounding.clear()
            }
        }
        startTicking()
    }

    fun pause() {
        countingIn = false
        countInBeat = 0
        countInJob?.cancel()
        countInJob = null
        playing = false
        tickJob?.cancel()
        tickJob = null
        if (player.isPlaying) player.pause()
        if (audioSource == AudioSource.SYNTH) {
            synth.allNotesOff()
            synthSounding.clear()
        }
    }

    fun togglePlay() {
        if (playing) pause() else play()
    }

    fun restart() {
        pause()
        seekTo(0)
        finished = false
        play()
    }

    fun seekTo(ms: Long) {
        val target = ms.coerceIn(0, durationMs)
        playheadMs = target
        lastTickNano = System.nanoTime()
        lastBeatIndex = -1
        if (audioSource == AudioSource.SYNTH) {
            synth.allNotesOff()
            synthSounding.clear()
        } else if (audioSource != AudioSource.OFF && !audioFailed && player.mediaItemCount > 0) {
            runCatching { player.seekTo((target + audioOffsetMs).coerceAtLeast(0)) }
        }
    }

    fun updateSpeed(value: Float) {
        speed = value.coerceIn(0.5f, 1.0f)
        runCatching { player.setPlaybackParameters(PlaybackParameters(speed)) }
    }

    fun applyAudioOffset(value: Int) {
        audioOffsetMs = value.coerceIn(-300, 300)
    }

    fun setMetronome(enabled: Boolean) {
        metronomeEnabled = enabled
        if (!enabled) lastBeatIndex = -1
    }

    fun setLoop(
        startMeasure: Int?,
        endMeasure: Int?,
    ) {
        if (startMeasure == null || endMeasure == null) {
            loopStartMs = null
            loopEndMs = null
            return
        }
        val a = startMeasure.coerceIn(0, timeline.measures.lastIndex)
        val b = endMeasure.coerceIn(0, timeline.measures.lastIndex)
        if (a >= b) {
            loopStartMs = null
            loopEndMs = null
            return
        }
        loopStartMs = timeline.measures[a].startMs
        loopEndMs = timeline.measures[b].endMs
    }

    // ---------------------------------------------------------------- 主循环

    private fun startTicking() {
        tickJob?.cancel()
        lastTickNano = System.nanoTime()
        tickJob =
            scope.launch {
                while (isActive && playing) {
                    val now = System.nanoTime()
                    val elapsedMs = (now - lastTickNano) / 1_000_000.0
                    lastTickNano = now
                    practicedMs += elapsedMs.toLong()

                    var next = playheadMs + (elapsedMs * speed).toLong()
                    val loopEnd = loopEndMs
                    val loopStart = loopStartMs

                    if (loopEnd != null && loopStart != null && next >= loopEnd) {
                        // AB 循环优先于结束判断
                        next = loopStart + (next - loopEnd)
                        if (audioSource == AudioSource.SYNTH) {
                            synth.allNotesOff()
                            synthSounding.clear()
                        } else if (audioSource != AudioSource.OFF && !audioFailed) {
                            runCatching { player.seekTo((next + audioOffsetMs).coerceAtLeast(0)) }
                        }
                    }

                    if (next >= durationMs) {
                        playheadMs = durationMs
                        // 延长 1.5 秒，让最后一个音符自然衰减完毕再结束
                        delay(1500)
                        finishPlayback()
                        break
                    }

                    playheadMs = next

                    // 音频跟随 playhead，漂移超过 250ms 才拉回，避免频繁 seek 卡顿
                    if (audioSource != AudioSource.OFF &&
                        audioSource != AudioSource.SYNTH &&
                        !audioFailed &&
                        player.isPlaying
                    ) {
                        val expectedPos = (playheadMs + audioOffsetMs).coerceAtLeast(0)
                        val drift = abs(player.currentPosition - expectedPos)
                        if (drift > 250) runCatching { player.seekTo(expectedPos) }
                    }

                    tickMetronome()
                    tickSynth()

                    delay(16)
                }
            }
    }

    private fun finishPlayback() {
        playing = false
        finished = true
        tickJob?.cancel()
        tickJob = null
        if (player.isPlaying) player.pause()
        if (audioSource == AudioSource.SYNTH) {
            synth.allNotesOff()
            synthSounding.clear()
        }
    }

    /** 合成模式：根据 playhead 增量触发 noteOn/noteOff。 */
    private var synthLogCounter = 0

    private fun tickSynth() {
        if (audioSource != AudioSource.SYNTH) return
        val now = timeline.notesSoundingAt(playheadMs)
        val nowByMidi = mutableMapOf<Int, com.gang.piano.domain.NoteEvent>()
        for (note in now) nowByMidi[note.midi] = note

        // 每 60 帧（约 1 秒）输出一次调试日志
        if (synthLogCounter++ % 60 == 0) {
            Log.d(TAG, "tickSynth playheadMs=$playheadMs soundingNotes=${now.size} synthVoices=${synthSounding.size}")
        }

        // noteOff：之前在响但现在不响了，或同音高换了不同的音符实例
        for ((midi, prevNote) in synthSounding.toMap()) {
            val curNote = nowByMidi[midi]
            if (curNote == null) {
                // 音符结束
                synth.noteOff(midi)
                synthSounding.remove(midi)
            } else if (curNote.startMs != prevNote.startMs) {
                // 同音高但是不同的音符（长音→短音重触发）：先 off 再 on
                synth.noteOff(midi)
                synthSounding.remove(midi)
            }
        }
        // noteOn：现在响但之前没响（包括刚被 off 的重触发）
        for (note in now) {
            if (note.midi !in synthSounding) {
                synth.noteOn(note.midi, 80)
                synthSounding[note.midi] = note
            }
        }
    }

    private fun tickMetronome() {
        if (!metronomeEnabled) return
        val beatMs = 60_000.0 / timeline.bpm
        val beat = (playheadMs / beatMs).toInt()
        if (beat == lastBeatIndex) return
        lastBeatIndex = beat
        val isDownbeat = beat % (timeline.measures.firstOrNull()?.beats ?: 4) == 0
        tone?.startTone(
            if (isDownbeat) ToneGenerator.TONE_PROP_BEEP2 else ToneGenerator.TONE_PROP_BEEP,
            40,
        )
    }

    fun release() {
        countInJob?.cancel()
        tickJob?.cancel()
        runCatching { player.release() }
        runCatching { tone?.release() }
        tone = null
        synth.stop()
    }
}
