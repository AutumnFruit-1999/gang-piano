package com.gang.piano.domain

/** 左右手。MusicXML 里 staff 1 为右手，staff 2 为左手。 */
enum class Hand { LEFT, RIGHT }

/**
 * 一个音的完整信息。时间单位统一用毫秒，和 playhead 对齐。
 */
data class NoteEvent(
    val startMs: Long,
    val durationMs: Long,
    val midi: Int,
    val hand: Hand,
    val fingering: Int?,
    val measureIndex: Int,
    val voice: Int,
) {
    val endMs: Long get() = startMs + durationMs

    fun isSoundingAt(ms: Long): Boolean = ms >= startMs && ms < endMs

    companion object {
        private val NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

        fun pitchName(midi: Int): String {
            val octave = midi / 12 - 1
            return NAMES[midi % 12] + octave
        }
    }
}

/** 一段踩下踏板的时间区间，跟练页用它显示 Ped 动画提示。 */
data class PedalSegment(
    val startMs: Long,
    val endMs: Long,
) {
    fun covers(ms: Long): Boolean = ms >= startMs && ms < endMs
}

/** 小节信息，供进度条、AB 循环、谱面高亮定位。 */
data class MeasureInfo(
    val index: Int,
    val startMs: Long,
    val durationMs: Long,
    val beats: Int,
) {
    val endMs: Long get() = startMs + durationMs
}

/**
 * 整首曲子的时间轴。这是 App 里唯一的"真相源"，
 * 谱面高亮、下落音符、键盘高亮都从它算。
 */
data class ScoreTimeline(
    val notes: List<NoteEvent>,
    val measures: List<MeasureInfo>,
    val bpm: Double,
    val durationMs: Long,
    val hasFingering: Boolean,
    val hasPedal: Boolean,
    val pedalSegments: List<PedalSegment> = emptyList(),
) {
    val lowestMidi: Int = notes.minOfOrNull { it.midi } ?: 21
    val highestMidi: Int = notes.maxOfOrNull { it.midi } ?: 108

    /** 给定时间落在第几小节（0 基）。超出末尾返回最后一小节。 */
    fun measureIndexAt(ms: Long): Int {
        if (measures.isEmpty()) return 0
        var lo = 0
        var hi = measures.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (measures[mid].startMs <= ms) lo = mid else hi = mid - 1
        }
        return lo
    }

    fun notesInMeasure(index: Int): List<NoteEvent> = notes.filter { it.measureIndex == index }

    /** 左右手在同一时间点的音，跟练页用来做淡出。 */
    fun notesSoundingAt(ms: Long): List<NoteEvent> = notes.filter { it.isSoundingAt(ms) }

    /** 给定时刻踏板是否踩下。没有踏板标记时始终为 false。 */
    fun isPedalDown(ms: Long): Boolean = pedalSegments.any { it.covers(ms) }

    /** 当前时刻所在的踏板区间，动画提示用。 */
    fun pedalSegmentAt(ms: Long): PedalSegment? = pedalSegments.firstOrNull { it.covers(ms) }

    companion object {
        val EMPTY =
            ScoreTimeline(
                notes = emptyList(),
                measures = emptyList(),
                bpm = 120.0,
                durationMs = 0,
                hasFingering = false,
                hasPedal = false,
            )
    }
}

/** 解析失败时抛出，message 直接给用户看，必须说清是哪一类问题。 */
class MusicXmlException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)
