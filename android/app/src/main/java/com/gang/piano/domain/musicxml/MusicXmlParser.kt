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

    @Suppress("ReturnCount") // Reject unsupported document structures before collecting time data.
    private fun parseDocument(doc: XmlDocument): Outcome<ScoreTimeline> {
        if (doc.rootTag != ROOT_TAG) return parseFailure(ParseReason.MusicXml.UnsupportedRoot(doc.rootTag))
        if (doc.descendant(doc.root, "repeat") != null || doc.descendant(doc.root, "ending") != null) {
            return parseFailure(ParseReason.MusicXml.UnsupportedFeature("反复记号，请先展开反复段落"))
        }
        val sounds = doc.root.getElementsByTagName("sound")
        for (i in 0 until sounds.length) {
            val sound = sounds.item(i) as Element
            if (listOf("dacapo", "dalsegno", "tocoda", "fine").any { sound.hasAttribute(it) }) {
                return parseFailure(ParseReason.MusicXml.UnsupportedFeature("D.C./D.S./Coda，请先展开跳转段落"))
            }
        }
        val parts = doc.children(doc.root, "part")
        if (parts.isEmpty()) return parseFailure(ParseReason.MusicXml.NoPart)
        val measures = parts.map { doc.children(it, "measure") }
        if (measures.any { it.isEmpty() }) return parseFailure(ParseReason.MusicXml.NoMeasure)
        return collect(doc, measures).flatMap { build(it) }
    }

    /** Parts share measure boundaries; each part keeps its own divisions and voices. */
    private fun collect(
        doc: XmlDocument,
        parts: List<List<Element>>,
    ): Outcome<Collected> {
        val sinks = parts.indices.map { CollectSink(if (it == 0) Hand.RIGHT else Hand.LEFT) }
        val starts = mutableListOf<Double>()
        val ends = mutableListOf<Double>()
        val beats = mutableListOf<Int>()
        val units = mutableListOf<Double>()
        var position = 0.0
        for (index in 0 until parts.maxOf { it.size }) {
            starts.add(position)
            for ((partIndex, measures) in parts.withIndex()) {
                val sink = sinks[partIndex]
                sink.beginMeasure(position)
                val measure = measures.getOrNull(index) ?: continue
                for (child in doc.children(measure)) {
                    val failure = sink.read(doc, child, index)
                    if (failure != null) return failure
                }
            }
            position = sinks.maxOf { it.measureEnd }
            ends.add(position)
            beats.add(sinks.first().beatsPerMeasure)
            units.add(sinks.first().beatQuarter)
        }
        val all = sinks.map { it.toCollected() }
        return Outcome.Success(
            Collected(
                rawNotes = all.flatMap { it.rawNotes },
                measureStarts = starts,
                measureEnds = ends,
                measureBeats = beats,
                measureBeatQuarters = units,
                tempoChanges = all.flatMap { it.tempoChanges }.distinct(),
                pedalMarks = all.flatMap { it.pedalMarks },
                hasFingering = all.any { it.hasFingering },
                hasPedal = all.any { it.hasPedal },
            ),
        )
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
                    beatPositionsMs =
                        (0 until collected.measureBeats[i])
                            .map {
                                collected.measureStarts[i] + it * collected.measureBeatQuarters[i]
                            }.filter { it < collected.measureEnds[i] }
                            .map { tempoMap.msAt(it) },
                )
            }

        return Outcome.Success(
            ScoreTimeline(
                notes = notes,
                measures = measures,
                bpm = tempoMap.bpmAt(0.0),
                durationMs = maxOf(notes.maxOf { it.endMs }, measures.last().endMs),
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
    private class CollectSink(
        private val defaultHand: Hand,
    ) {
        var divisions: Double = 1.0
            private set

        var cursor: Double = 0.0
            private set

        var beatsPerMeasure = 4
            private set
        var beatQuarter = 1.0
            private set
        var measureEnd = 0.0
            private set
        private val openTies = mutableMapOf<Triple<Int, Int, Int>, Int>()

        fun beginMeasure(start: Double) {
            cursor = start
            measureEnd = start
            lastStartByVoice.clear()
        }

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
                    ?.let { if (it in MIN_BEATS..MAX_BEATS) beatsPerMeasure = it }
                doc.child(time, "beat-type")?.textContent?.trim()?.toIntOrNull()?.takeIf { it > 0 }?.let {
                    beatQuarter =
                        QUARTERS_PER_WHOLE / it
                }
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
            measureEnd = maxOf(measureEnd, cursor)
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

            measureEnd = maxOf(measureEnd, start + quarters, cursor)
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
                val tieKey = Triple(voice, staff, midi)
                val ties = doc.children(node, "tie").map { it.getAttribute("type") }.toSet()
                val prior = openTies[tieKey]?.takeIf { "stop" in ties }
                if (prior != null) {
                    val original = rawNotes[prior]
                    rawNotes[prior] = original.copy(durationQuarter = start + quarters - original.startQuarter)
                    if ("start" !in ties) openTies.remove(tieKey)
                    return@map
                }
                if ("start" in ties) openTies[tieKey] = rawNotes.size
                rawNotes.add(
                    RawNote(
                        startQuarter = start,
                        durationQuarter = quarters,
                        midi = midi,
                        hand = if (staff >= 2) Hand.LEFT else defaultHand,
                        fingering = fingering,
                        measureIndex = measureIndex,
                        voice = voice,
                        order = rawNotes.size,
                    ),
                )
            }
        }

        fun toCollected() =
            Collected(
                rawNotes = rawNotes,
                measureStarts = measureStarts,
                measureEnds = measureEnds,
                measureBeats = measureBeats,
                measureBeatQuarters = emptyList(),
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
        val measureBeatQuarters: List<Double>,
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
        private const val MIN_BEATS = 1
        private const val MAX_BEATS = 64
        private const val QUARTERS_PER_WHOLE = 4.0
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
