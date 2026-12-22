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
    val beatPositionsMs: List<Long> = emptyList(),
) {
    val endMs: Long get() = startMs + durationMs
}

/**
 * 整首曲子的时间轴。这是 App 里唯一的"真相源"，
 * 谱面高亮、下落音符、键盘高亮都从它算。
 *
 * 构造时一次性建好查询索引，之后只读不写：跟练页 60fps 下每帧都要问
 * 「此刻哪些音在响」「现在是第几小节」，不能每次都扫一遍全表。
 *
 * 不变量在 `init` 里强制：三个列表都必须按 `startMs` 升序，索引和二分查找都依赖这点。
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
    init {
        // 没有音符的"时间轴"没有意义：解析器应当以 ParseReason.NoNote 拒绝，
        // 而不是让下游拿到一个空壳再各自判断。
        require(notes.isNotEmpty()) {
            "ScoreTimeline 不接受空音符列表；没有可用音符的谱面应由解析器拒绝"
        }
        require(measures.isNotEmpty()) {
            "ScoreTimeline 不接受空小节列表；有音符就必然有小节"
        }
        require(notes.zipWithNext().all { (a, b) -> a.startMs <= b.startMs }) {
            "notes 必须按 startMs 升序，notesSoundingAt 的二分查找依赖这一点"
        }
        require(measures.zipWithNext().all { (a, b) -> a.startMs <= b.startMs }) {
            "measures 必须按 startMs 升序，measureIndexAt 的二分查找依赖这一点"
        }
        require(pedalSegments.zipWithNext().all { (a, b) -> a.startMs <= b.startMs }) {
            "pedalSegments 必须按 startMs 升序"
        }
    }

    val lowestMidi: Int = notes.minOf { it.midi }

    val highestMidi: Int = notes.maxOf { it.midi }

    private val notesByMeasure: Map<Int, List<NoteEvent>> = notes.groupBy { it.measureIndex }

    /**
     * 最长的一个音持续多久。
     *
     * [notesSoundingAt] 往回扫时，只要起音早于 `ms - longestNoteMs` 就一定已经结束，
     * 可以立刻停，不必一路扫到列表头。
     */
    private val longestNoteMs: Long = notes.maxOf { it.durationMs }

    /** 给定时间落在第几小节（0 基）。超出末尾返回最后一小节。 */
    fun measureIndexAt(ms: Long): Int {
        var lo = 0
        var hi = measures.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (measures[mid].startMs <= ms) lo = mid else hi = mid - 1
        }
        return lo
    }

    fun notesInMeasure(index: Int): List<NoteEvent> = notesByMeasure[index].orEmpty()

    /**
     * 给定时刻正在发声的音，保持谱面顺序。
     *
     * 二分定位到最后一个 `startMs <= ms` 的音，再往回扫到不可能还在响的位置为止。
     * 长曲子上这是每帧调用，线性 filter 会随音符数线性变慢。
     */
    fun notesSoundingAt(ms: Long): List<NoteEvent> {
        // 第一个 startMs > ms 的下标
        var lo = 0
        var hi = notes.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (notes[mid].startMs <= ms) lo = mid + 1 else hi = mid
        }

        val out = mutableListOf<NoteEvent>()
        val earliestPossible = ms - longestNoteMs
        var i = lo - 1
        while (i >= 0 && notes[i].startMs > earliestPossible) {
            if (notes[i].endMs > ms) out.add(notes[i])
            i--
        }
        return out.asReversed()
    }

    /**
     * 落在 [fromMs, toMs) 区间内会发声的音符（含提前起音、尾部还在响的）。
     *
     * 二分定位起点 + 向后扫到 dur 允许的最远处。用于 FallingNotes 每帧只绘制可见窗口，
     * 替代对全表 `for (note in notes)` 的线性扫描。
     *
     * "会发声" = startMs < toMs && endMs > fromMs（即区间有交集）。
     * 回扫边界用 [longestNoteMs]：起音早于 fromMs - longestNoteMs 的音一定已结束。
     */
    fun notesInWindow(
        fromMs: Long,
        toMs: Long,
    ): List<NoteEvent> {
        if (fromMs >= toMs) return emptyList()

        // 1. 二分找第一个 startMs >= fromMs - longestNoteMs 的位置
        val scanStart = fromMs - longestNoteMs
        var lo = 0
        var hi = notes.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (notes[mid].startMs < scanStart) lo = mid + 1 else hi = mid
        }

        // 2. 从 lo 开始向后扫，收集与 [fromMs, toMs) 有交集的音
        val out = mutableListOf<NoteEvent>()
        var i = lo
        while (i < notes.size && notes[i].startMs < toMs) {
            val note = notes[i]
            if (note.endMs > fromMs) {
                out.add(note)
            }
            i++
        }
        return out
    }

    /**
     * 给定时刻踏板是否踩下。没有踏板标记时始终为 false。
     *
     * 踏板区间一首曲子通常只有几十段，且调用方是跟着 UI 刷新走而非逐帧渲染，
     * 这里保持线性扫描，不值得为它单独建索引。
     */
    fun isPedalDown(ms: Long): Boolean = pedalSegments.any { it.covers(ms) }

    /** 当前时刻所在的踏板区间，动画提示用。 */
    fun pedalSegmentAt(ms: Long): PedalSegment? = pedalSegments.firstOrNull { it.covers(ms) }
}
