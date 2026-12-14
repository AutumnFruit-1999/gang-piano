package com.gang.piano.domain.musicxml

import com.gang.piano.domain.AppError
import com.gang.piano.domain.Hand
import com.gang.piano.domain.MeasureInfo
import com.gang.piano.domain.NoteEvent
import com.gang.piano.domain.Outcome
import com.gang.piano.domain.ParseReason
import com.gang.piano.domain.PedalSegment
import com.gang.piano.domain.ScoreTimeline
import com.gang.piano.domain.flatMap
import com.gang.piano.domain.map
import com.gang.piano.domain.orFail
import org.w3c.dom.Element
import java.io.InputStream

/**
 * MusicXML → [ScoreTimeline]。
 *
 * 时间轴先以「四分音符数」为中间单位累计，最后按 tempo 分段积分成毫秒。
 * 这样 divisions 变化、backup/forward、和弦三件事不会互相干扰。
 *
 * 三步：安全加载 DOM（[XmlDocument]）→ 遍历收集原始数据（[collect]）→
 * 积分成时间轴（[build]）。速度积分交给 [TempoMap]，遍历过程中的可变状态收在 [CollectSink]。
 */
class MusicXmlParser {
    fun parse(input: InputStream): Outcome<ScoreTimeline> {
        val text = input.bufferedReader().use { it.readText() }
        return parseString(text)
    }

    fun parseString(xml: String): Outcome<ScoreTimeline> =
        when (val loaded = XmlDocument.load(xml)) {
            is Outcome.Failure -> loaded
            is Outcome.Success -> parseDocument(loaded.value)
        }

    private fun parseDocument(doc: XmlDocument): Outcome<ScoreTimeline> =
        doc.root
            .takeIf { it.tagName == ROOT_TAG }
            .orFail { AppError.Parse(ParseReason.MusicXml.UnsupportedRoot(doc.rootTag)) }
            .flatMap { root ->
                doc
                    .child(root, "part")
                    .orFail { AppError.Parse(ParseReason.MusicXml.NoPart) }
                    .flatMap { part ->
                        doc
                            .children(part, "measure")
                            .takeIf { it.isNotEmpty() }
                            .orFail { AppError.Parse(ParseReason.MusicXml.NoMeasure) }
                    }
            }.flatMap { measureNodes -> collect(doc, measureNodes) }
            .flatMap { collected -> build(collected) }

    /** 第一遍：按文档顺序把每个小节里的音符、小节边界、速度与踏板标记收齐。 */
    private fun collect(
        doc: XmlDocument,
        measureNodes: List<Element>,
    ): Outcome<Collected> {
        val sink = CollectSink()
        for ((index, measure) in measureNodes.withIndex()) {
            val measureStart = sink.cursor
            for (child in doc.children(measure)) {
                val failure = sink.read(doc, child, index)
                if (failure != null) return failure
            }
            sink.closeMeasure(measureStart)
        }
        return Outcome.Success(sink.toCollected())
    }

    /** 第二遍：把四分音符位置积分成毫秒，组装成时间轴。 */
    private fun build(collected: Collected): Outcome<ScoreTimeline> {
        if (collected.rawNotes.isEmpty()) return parseFailure(ParseReason.MusicXml.NoNote)

        val tempoMap = TempoMap(collected.tempoChanges)

        // 同一时刻的音保持谱面书写顺序，和弦上下位置因此和谱面一致
        val notes =
            collected.rawNotes
                .sortedWith(compareBy({ it.startQuarter }, { it.order }))
                .map { raw ->
                    val startMs = tempoMap.msAt(raw.startQuarter)
                    val endMs = tempoMap.msAt(raw.startQuarter + raw.durationQuarter)
                    NoteEvent(
                        startMs = startMs,
                        durationMs = maxOf(1L, endMs - startMs),
                        midi = raw.midi,
                        hand = raw.hand,
                        fingering = raw.fingering,
                        measureIndex = raw.measureIndex,
                        voice = raw.voice,
                    )
                }

        val measures =
            collected.measureStarts.indices.map { i ->
                val startMs = tempoMap.msAt(collected.measureStarts[i])
                val endMs = tempoMap.msAt(collected.measureEnds[i])
                MeasureInfo(
                    index = i,
                    startMs = startMs,
                    durationMs = maxOf(1L, endMs - startMs),
                    beats = collected.measureBeats[i],
                )
            }

        return Outcome.Success(
            ScoreTimeline(
                notes = notes,
                measures = measures,
                bpm = tempoMap.bpmAt(0.0),
                durationMs = notes.maxOf { it.endMs },
                hasFingering = collected.hasFingering,
                hasPedal = collected.hasPedal,
                pedalSegments = pedalSegmentsOf(collected.pedalMarks, tempoMap, collected.rawNotes),
            ),
        )
    }

    /** 把成对的 start / stop 标记配成区间；只有 start 没有 stop 的，按最后一个音结束。 */
    private fun pedalSegmentsOf(
        marks: List<PedalMark>,
        tempoMap: TempoMap,
        rawNotes: List<RawNote>,
    ): List<PedalSegment> {
        val segments = mutableListOf<PedalSegment>()
        var openAt: Double? = null

        for (mark in marks.sortedBy { it.quarter }) {
            if (mark.start && openAt == null) {
                openAt = mark.quarter
            } else if (!mark.start && openAt != null) {
                val from = tempoMap.msAt(openAt)
                val to = tempoMap.msAt(mark.quarter)
                if (to > from) segments.add(PedalSegment(from, to))
                openAt = null
            }
        }

        if (openAt != null) {
            val from = tempoMap.msAt(openAt)
            // 这里不能用 maxOfOrNull 再兜一个 from：[build] 在 rawNotes 为空时已经
            // 提前失败，走到这里 rawNotes 一定非空，兜底分支永远进不去。
            val end = rawNotes.maxOf { tempoMap.msAt(it.startQuarter + it.durationQuarter) }
            if (end > from) segments.add(PedalSegment(from, end))
        }

        return segments
    }

    /**
     * 遍历过程中的可变状态。
     *
     * `cursor` 以四分音符为单位前后移动：backup / forward 改它，每个非和弦音符也推进它。
     * 把这些状态收在一个对象里，[collect] 才只剩「按顺序走一遍」这件事。
     */
    private class CollectSink {
        var divisions: Double = 1.0
            private set

        var cursor: Double = 0.0
            private set

        private var beatsPerMeasure = 4
        private var hasFingering = false
        private var hasPedal = false

        private val rawNotes = mutableListOf<RawNote>()
        private val measureStarts = mutableListOf<Double>()
        private val measureEnds = mutableListOf<Double>()
        private val measureBeats = mutableListOf<Int>()
        private val tempoChanges = mutableListOf<TempoChange>()
        private val pedalMarks = mutableListOf<PedalMark>()
        private val lastStartByVoice = mutableMapOf<Int, Double>()

        /**
         * 处理小节里的一个子节点。
         *
         * 返回 `null` 表示处理完毕且没有问题；只有 `note` 节点可能解析失败。
         */
        fun read(
            doc: XmlDocument,
            node: Element,
            measureIndex: Int,
        ): Outcome.Failure? =
            when (node.tagName) {
                "attributes" -> {
                    readAttributes(doc, node)
                    null
                }

                "direction" -> {
                    readDirection(doc, node)
                    null
                }

                "backup" -> {
                    shiftCursor(doc, node, backwards = true)
                    null
                }

                "forward" -> {
                    shiftCursor(doc, node, backwards = false)
                    null
                }

                "note" -> {
                    val outcome = readNote(doc, node, measureIndex)
                    outcome as? Outcome.Failure
                }

                else -> null
            }

        private fun readAttributes(
            doc: XmlDocument,
            node: Element,
        ) {
            doc
                .child(node, "divisions")
                ?.textContent
                ?.trim()
                ?.toDoubleOrNull()
                ?.let { if (it > 0) divisions = it }
            doc.child(node, "time")?.let { time ->
                doc
                    .child(time, "beats")
                    ?.textContent
                    ?.trim()
                    ?.toIntOrNull()
                    ?.let { beatsPerMeasure = it }
            }
        }

        private fun readDirection(
            doc: XmlDocument,
            node: Element,
        ) {
            doc
                .child(node, "sound")
                ?.getAttribute("tempo")
                ?.toDoubleOrNull()
                ?.let { if (it > 0) tempoChanges.add(TempoChange(cursor, it)) }
            doc.descendant(node, "pedal")?.let { pedalNode ->
                hasPedal = true
                val type = pedalNode.getAttribute("type")?.trim().orEmpty()
                if (type == "start" || type == "stop") {
                    pedalMarks.add(PedalMark(cursor, type == "start"))
                }
            }
        }

        private fun shiftCursor(
            doc: XmlDocument,
            node: Element,
            backwards: Boolean,
        ) {
            val quarters = durationOf(doc, node) / divisions
            cursor += if (backwards) -quarters else quarters
        }

        /**
         * 读一个 `note` 节点。
         *
         * 装饰音不占时间、休止符不发声：节点本身合法，只是不产生音符。
         * 其余情况要么给出音符，要么给出明确的失败原因——原实现遇到缺 `pitch`、
         * 缺 `step` / `octave`、音高越界的节点一律 `continue`，等于悄悄少读几个音。
         */
        private fun readNote(
            doc: XmlDocument,
            node: Element,
            measureIndex: Int,
        ): Outcome<Unit> {
            val hasChord = doc.child(node, "chord") != null
            val isGrace = doc.child(node, "grace") != null
            val quarters = durationOf(doc, node) / divisions
            val voice =
                doc
                    .child(node, "voice")
                    ?.textContent
                    ?.trim()
                    ?.toIntOrNull() ?: 1

            val start: Double
            if (hasChord) {
                start = lastStartByVoice[voice] ?: cursor
            } else {
                start = cursor
                lastStartByVoice[voice] = start
                cursor += quarters
            }

            val producesNothing = (!hasChord && isGrace) || doc.child(node, "rest") != null
            if (producesNothing) return Outcome.Success(Unit)

            return readMidi(doc, node, measureIndex).map { midi ->
                val staff =
                    doc
                        .child(node, "staff")
                        ?.textContent
                        ?.trim()
                        ?.toIntOrNull() ?: 1
                // 指法嵌在 notations/technical 下面，位置不固定，得往下搜
                val fingering =
                    doc
                        .descendant(node, "fingering")
                        ?.textContent
                        ?.trim()
                        ?.toIntOrNull()
                        ?.takeIf { it in FINGERING_RANGE }
                if (fingering != null) hasFingering = true
                rawNotes.add(
                    RawNote(
                        startQuarter = start,
                        durationQuarter = quarters,
                        midi = midi,
                        hand = if (staff >= 2) Hand.LEFT else Hand.RIGHT,
                        fingering = fingering,
                        measureIndex = measureIndex,
                        voice = voice,
                        order = rawNotes.size,
                    ),
                )
            }
        }

        fun closeMeasure(measureStart: Double) {
            measureStarts.add(measureStart)
            measureEnds.add(cursor)
            measureBeats.add(beatsPerMeasure)
        }

        fun toCollected() =
            Collected(
                rawNotes = rawNotes,
                measureStarts = measureStarts,
                measureEnds = measureEnds,
                measureBeats = measureBeats,
                tempoChanges = tempoChanges,
                pedalMarks = pedalMarks,
                hasFingering = hasFingering,
                hasPedal = hasPedal,
            )
    }

    private data class Collected(
        val rawNotes: List<RawNote>,
        val measureStarts: List<Double>,
        val measureEnds: List<Double>,
        val measureBeats: List<Int>,
        val tempoChanges: List<TempoChange>,
        val pedalMarks: List<PedalMark>,
        val hasFingering: Boolean,
        val hasPedal: Boolean,
    )

    private data class RawNote(
        val startQuarter: Double,
        val durationQuarter: Double,
        val midi: Int,
        val hand: Hand,
        val fingering: Int?,
        val measureIndex: Int,
        val voice: Int,
        val order: Int,
    )

    private class PedalMark(
        val quarter: Double,
        val start: Boolean,
    )

    private companion object {
        private const val ROOT_TAG = "score-partwise"
        private val MIDI_RANGE = 0..127
        private val FINGERING_RANGE = 1..5
        private val STEP_SEMITONES =
            mapOf(
                "C" to 0,
                "D" to 2,
                "E" to 4,
                "F" to 5,
                "G" to 7,
                "A" to 9,
                "B" to 11,
            )

        private fun parseFailure(reason: ParseReason): Outcome.Failure = Outcome.Failure(AppError.Parse(reason))

        private fun durationOf(
            doc: XmlDocument,
            node: Element,
        ): Double = doc.child(node, "duration")?.textContent?.toDoubleOrNull() ?: 0.0

        /** 从 `pitch` 节点算出 MIDI 编号，缺字段或越界都算解析失败。 */
        private fun readMidi(
            doc: XmlDocument,
            node: Element,
            measureIndex: Int,
        ): Outcome<Int> {
            val pitch = doc.child(node, "pitch")
            val step = pitch?.let { doc.child(it, "step")?.textContent?.trim() }
            val octave =
                pitch?.let {
                    doc
                        .child(it, "octave")
                        ?.textContent
                        ?.trim()
                        ?.toIntOrNull()
                }
            val semitone = step?.let { STEP_SEMITONES[it] }
            val alter =
                pitch?.let {
                    doc
                        .child(it, "alter")
                        ?.textContent
                        ?.trim()
                        ?.toIntOrNull()
                } ?: 0

            return when {
                step == null || octave == null || semitone == null ->
                    parseFailure(ParseReason.MusicXml.InvalidNote(measureIndex))

                else -> {
                    val midi = (octave + 1) * 12 + semitone + alter
                    if (midi in MIDI_RANGE) {
                        Outcome.Success(midi)
                    } else {
                        parseFailure(ParseReason.MusicXml.PitchOutOfRange(midi, measureIndex))
                    }
                }
            }
        }
    }
}
