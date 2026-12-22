package com.gang.piano.domain.audio

import com.gang.piano.domain.MeasureInfo
import com.gang.piano.domain.NoteEvent

/**
 * 采样点精确调度器。
 *
 * 给定 (当前帧位置, 要渲染的帧数, 变速系数) → 落在本 buffer 内的事件列表。
 * **纯 Kotlin，零 Android 依赖**，可在 JVM 上完整单测。
 *
 * 变速用定点数（milli-speed）累加，保留余数避免长时间漂移。
 * [advance] 返回的事件带 [AudioEvent.frameOffset]，表示在 buffer 内的精确位置。
 *
 * 时间关系：乐谱时间 = 采样帧 × speed / sampleRate × 1000。
 * 用整数运算（微秒精度）避免浮点累积误差。
 */
@Suppress("TooManyFunctions") // 调度器核心：advance/seek/loop/reset + 内部收集器
class SampleAccurateScheduler(
    private val sampleRate: Int,
    private val notes: List<NoteEvent>,
    private val measures: List<MeasureInfo>,
    bpm: Double,
    private val metronomeEnabled: Boolean = false,
    private val defaultVelocity: Int = DEFAULT_VELOCITY,
) {
    private var noteCursor = 0
    private var noteOffCursor = 0
    private var beatCursor = 0

    /**
     * 乐谱位置，用微秒（μs）表示，避免毫秒精度不够。
     * 这是变速后的"逻辑时间"，不是真实时间。
     */
    private var scorePositionUs: Long = 0L

    /**
     * 定点余数。防止长时间播放累积误差。
     */
    private var remainderNumerator: Long = 0L

    /** 节拍间隔（微秒）。 */
    private val beatIntervalUs: Long = (US_PER_MINUTE.toDouble() / bpm).toLong()

    /** 预计算的节拍点（微秒）。从小节信息推导，不依赖 TempoMap。 */
    private val beatMarksUs: LongArray = buildBeatMarks()

    /** 有序的 noteOff 时间点，按 endUs 排序。 */
    private val noteOffs: List<NoteOffEntry> = buildNoteOffs()

    /** 当前正在发声的 midi 音高 → 对应的 NoteEvent startMs */
    private val sounding = mutableMapOf<Int, Long>()
    private var resumedNotes: List<NoteEvent> = emptyList()

    /**
     * 推进 [frames] 个采样帧，返回这段时间内应该触发的事件。
     *
     * [speed] 范围 [MIN_SPEED]..[MAX_SPEED]，越界直接抛异常。
     * 返回的事件按 [AudioEvent.frameOffset] 升序排列。
     */
    fun advance(
        frames: Int,
        speed: Float,
    ): List<AudioEvent> {
        require(speed in MIN_SPEED..MAX_SPEED) { "变速范围 $MIN_SPEED–$MAX_SPEED，收到 $speed" }
        require(frames > 0) { "帧数必须为正：$frames" }

        val speedMilli = (speed * MS_PER_S).toLong()
        val startUs = scorePositionUs

        val totalNumerator = frames.toLong() * speedMilli * MS_PER_S + remainderNumerator
        val deltaUs = totalNumerator / sampleRate
        remainderNumerator = totalNumerator % sampleRate
        val endUs = startUs + deltaUs

        val events = mutableListOf<AudioEvent>()
        for (note in resumedNotes) {
            sounding[note.midi] = note.startMs
            events += AudioEvent.NoteOn(0, note.midi, defaultVelocity)
        }
        resumedNotes = emptyList()
        collectNotes(events, startUs, endUs, deltaUs, frames)
        if (metronomeEnabled) collectClicks(events, startUs, endUs, deltaUs, frames)

        scorePositionUs = endUs
        events.sortBy { it.frameOffset }
        return events
    }

    /** 当前乐谱位置（毫秒）。 */
    val positionMs: Long get() = scorePositionUs / MS_PER_S

    /** seek 到指定毫秒位置。重置所有游标。 */
    fun seekTo(ms: Long) {
        scorePositionUs = ms * MS_PER_S
        remainderNumerator = 0L
        sounding.clear()
        resumedNotes =
            notes.filter { it.startMs < ms && it.endMs > ms }.groupBy { it.midi }.values.map {
                it.maxBy { note ->
                    note.startMs
                }
            }
        noteCursor = notes.binarySearchInsertionPoint { it.startMs * MS_PER_S < scorePositionUs }
        noteOffCursor = noteOffs.binarySearchInsertionPoint { it.endUs < scorePositionUs }
        beatCursor = beatMarksUs.binarySearchInsertionPoint { it < scorePositionUs }
    }

    /** AB 循环跳回时调用。先关掉所有发声音符再 seek。 */
    fun loopBack(targetMs: Long): List<AudioEvent> {
        val offs = sounding.keys.map { midi -> AudioEvent.NoteOff(0, midi) }
        sounding.clear()
        resumedNotes = emptyList()
        seekTo(targetMs)
        return offs
    }

    /** 重置到起始位置。 */
    fun reset() {
        scorePositionUs = 0L
        remainderNumerator = 0L
        noteCursor = 0
        noteOffCursor = 0
        beatCursor = 0
        sounding.clear()
        resumedNotes = emptyList()
    }

    // --- 事件收集（从 advance 拆出以降低圈复杂度） ---

    private fun collectNotes(
        events: MutableList<AudioEvent>,
        startUs: Long,
        endUs: Long,
        deltaUs: Long,
        frames: Int,
    ) {
        // Merge note-on/off streams chronologically. A superseded note-off must
        // never stop a later retrigger of the same MIDI pitch.
        while (true) {
            val note = notes.getOrNull(noteCursor)
            val off = noteOffs.getOrNull(noteOffCursor)
            val onUs = note?.startMs?.times(MS_PER_S) ?: Long.MAX_VALUE
            val offUs = off?.endUs ?: Long.MAX_VALUE
            val nextUs = minOf(onUs, offUs)
            if (nextUs >= endUs) break
            val offset = usToFrameOffset((nextUs - startUs).coerceAtLeast(0), deltaUs, frames)
            if (offUs <= onUs && off != null) {
                if (sounding[off.midi] == off.sourceStartMs) {
                    events += AudioEvent.NoteOff(offset, off.midi)
                    sounding.remove(off.midi)
                }
                noteOffCursor++
            } else if (note != null) {
                if (onUs >= startUs) {
                    if (sounding.containsKey(note.midi)) events += AudioEvent.NoteOff(offset, note.midi)
                    sounding[note.midi] = note.startMs
                    events += AudioEvent.NoteOn(offset, note.midi, defaultVelocity)
                }
                noteCursor++
            }
        }
    }

    private fun collectClicks(
        events: MutableList<AudioEvent>,
        startUs: Long,
        endUs: Long,
        deltaUs: Long,
        frames: Int,
    ) {
        while (beatCursor < beatMarksUs.size) {
            val beatUs = beatMarksUs[beatCursor]
            if (beatUs >= endUs) break
            if (beatUs >= startUs) {
                val offset = usToFrameOffset(beatUs - startUs, deltaUs, frames)
                events += AudioEvent.Click(offset, isDownbeat(beatCursor))
            }
            beatCursor++
        }
    }

    // --- 内部辅助 ---

    private fun usToFrameOffset(
        offsetUs: Long,
        totalDeltaUs: Long,
        totalFrames: Int,
    ): Int {
        if (totalDeltaUs == 0L) return 0
        val frame = (offsetUs * totalFrames / totalDeltaUs).toInt()
        return frame.coerceIn(0, totalFrames - 1)
    }

    private inline fun <T> List<T>.binarySearchInsertionPoint(predicate: (T) -> Boolean): Int {
        var lo = 0
        var hi = size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (predicate(this[mid])) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun LongArray.binarySearchInsertionPoint(predicate: (Long) -> Boolean): Int {
        var lo = 0
        var hi = size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (predicate(this[mid])) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun buildBeatMarks(): LongArray =
        measures
            .flatMap { measure ->
                if (measure.beatPositionsMs.isNotEmpty()) {
                    measure.beatPositionsMs.map { it * MS_PER_S }
                } else {
                    (0 until measure.beats).map { beat ->
                        val interval =
                            if (measure.durationMs > 0 && measure.beats > 0) {
                                measure.durationMs * MS_PER_S / measure.beats
                            } else {
                                beatIntervalUs
                            }
                        measure.startMs * MS_PER_S + beat * interval
                    }
                }
            }.distinct()
            .sorted()
            .toLongArray()

    private fun isDownbeat(globalBeatIndex: Int): Boolean =
        measures.any { it.startMs * MS_PER_S == beatMarksUs[globalBeatIndex] }

    private data class NoteOffEntry(
        val endUs: Long,
        val midi: Int,
        val sourceStartMs: Long,
    )

    private fun buildNoteOffs(): List<NoteOffEntry> =
        notes
            .map { NoteOffEntry(it.endMs * MS_PER_S, it.midi, it.startMs) }
            .sortedBy { it.endUs }

    companion object {
        const val DEFAULT_VELOCITY = 80
        const val MIN_SPEED = 0.25f
        const val MAX_SPEED = 1.5f

        /** 微秒/毫秒 换算因子。 */
        private const val MS_PER_S = 1000L

        /** 60秒的微秒数，用于 BPM 到微秒间隔的换算。 */
        private const val US_PER_MINUTE = 60_000_000L
    }
}
