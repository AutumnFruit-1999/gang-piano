package com.gang.piano.domain

import com.gang.piano.domain.midi.MidiSong
import kotlin.math.roundToInt

/**
 * MIDI 时间轴 → 单声部双谱表（piano grand staff）的 MusicXML。
 *
 * 之所以转成 MusicXML 而不是另造模型：五线谱页走 OSMD、跟练页走 MusicXmlParser，
 * 转过去就全部复用，MIDI 只需要在"入口"这层被消化掉。
 *
 * 取舍：量化到十六分音符网格；C 大调记谱（黑键用升号）；力度、音色、踏板不保留。
 */
object MidiToMusicXml {
    /** 每四分音符 4 个单位，即 1 个单位 = 十六分音符。 */
    private const val DIVISIONS = 4

    private val STEPS = arrayOf("C", "C", "D", "D", "E", "F", "F", "G", "G", "A", "A", "B")
    private val ALTERS = intArrayOf(0, 1, 0, 1, 0, 0, 1, 0, 1, 0, 1, 0)

    /** 能用一个音符表示的时值（单位：十六分音符）。 */
    private val ALLOWED = intArrayOf(16, 12, 8, 6, 4, 3, 2, 1)

    private data class Q(
        val start: Int,
        val dur: Int,
        val midi: Int,
        val staff: Int,
        val tieFrom: Boolean = false,
        val tieTo: Boolean = false,
    )

    fun convert(
        song: MidiSong,
        title: String,
    ): String {
        if (song.ppq <= 0) throw MidiException("MIDI 时间分辨率异常")
        val beats = song.beatsPerMeasure.coerceIn(1, 32)
        val beatType = song.beatType.coerceIn(1, 16)
        val measureUnits = (beats * DIVISIONS * 4) / beatType
        if (measureUnits <= 0) throw MidiException("MIDI 拍号异常：$beats/$beatType")

        // 先量化，再按音高分布决定分手，最后按小节线切开（跨小节的音靠连音线接上）
        data class Quantized(
            val start: Int,
            val dur: Int,
            val midi: Int,
        )

        val quantizedNotes =
            song.notes.map { note ->
                Quantized(
                    start =
                        (note.startTick.toDouble() * DIVISIONS / song.ppq)
                            .roundToInt()
                            .coerceAtLeast(0),
                    dur =
                        (note.durationTick.toDouble() * DIVISIONS / song.ppq)
                            .roundToInt()
                            .coerceAtLeast(1),
                    midi = note.midi,
                )
            }
        val hand =
            HandSplitter.decide(
                quantizedNotes.map { SplitNote(it.start, it.dur, it.midi) },
            )

        fun staffOf(midi: Int): Int =
            when (hand) {
                is HandSplit.Split -> if (midi < hand.threshold) 2 else 1
                is HandSplit.Single -> hand.staff
            }

        val quantized = mutableListOf<Q>()
        for (note in quantizedNotes) {
            val staff = staffOf(note.midi)
            var start = note.start
            var remaining = note.dur
            var first = true
            while (remaining > 0) {
                val measureStart = (start / measureUnits) * measureUnits
                val measureEnd = measureStart + measureUnits
                val piece = minOf(remaining, measureEnd - start)
                quantized.add(
                    Q(
                        start = start,
                        dur = piece,
                        midi = note.midi,
                        staff = staff,
                        tieFrom = !first,
                        tieTo = remaining > piece,
                    ),
                )
                start += piece
                remaining -= piece
                first = false
            }
        }

        val maxEnd = quantized.maxOfOrNull { it.start + it.dur } ?: measureUnits
        val measureCount = maxOf(1, (maxEnd + measureUnits - 1) / measureUnits)

        val xml = StringBuilder(4096)
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        xml.append("<score-partwise version=\"3.1\">\n")
        xml.append("  <work><work-title>").append(escape(title)).append("</work-title></work>\n")
        xml
            .append("  <identification><encoding><software>gang-piano MIDI import</software>")
            .append("</encoding></identification>\n")
        xml
            .append("  <part-list><score-part id=\"P1\"><part-name>Piano</part-name>")
            .append("</score-part></part-list>\n")
        xml.append("  <part id=\"P1\">\n")

        val bpmText =
            song.bpm
                .roundToInt()
                .coerceIn(20, 300)
                .toString()
        for (measure in 0 until measureCount) {
            xml.append("    <measure number=\"").append(measure + 1).append("\">\n")
            if (measure == 0) {
                xml.append("      <attributes>\n")
                xml.append("        <divisions>").append(DIVISIONS).append("</divisions>\n")
                xml.append("        <key><fifths>0</fifths></key>\n")
                xml
                    .append("        <time><beats>")
                    .append(beats)
                    .append("</beats><beat-type>")
                    .append(beatType)
                    .append("</beat-type></time>\n")
                xml.append("        <staves>2</staves>\n")
                xml.append("        <clef number=\"1\"><sign>G</sign><line>2</line></clef>\n")
                xml.append("        <clef number=\"2\"><sign>F</sign><line>4</line></clef>\n")
                xml.append("      </attributes>\n")
                xml
                    .append("      <direction placement=\"above\"><direction-type><metronome>")
                    .append("<beat-unit>quarter</beat-unit><per-minute>")
                    .append(bpmText)
                    .append("</per-minute></metronome></direction-type><sound tempo=\"")
                    .append(bpmText)
                    .append("\"/></direction>\n")
            }

            writeStaff(xml, quantized, measure, measureUnits, staff = 1, voice = 1)
            xml.append("      <backup><duration>").append(measureUnits).append("</duration></backup>\n")
            writeStaff(xml, quantized, measure, measureUnits, staff = 2, voice = 2)
            xml.append("    </measure>\n")
        }

        xml.append("  </part>\n")
        xml.append("</score-partwise>\n")
        return xml.toString()
    }

    private fun writeStaff(
        xml: StringBuilder,
        notes: List<Q>,
        measure: Int,
        measureUnits: Int,
        staff: Int,
        voice: Int,
    ) {
        val measureStart = measure * measureUnits
        val measureEnd = measureStart + measureUnits
        val inMeasure =
            notes
                .filter { it.staff == staff && it.start >= measureStart && it.start < measureEnd }
                .sortedWith(compareBy({ it.start }, { it.midi }))

        if (inMeasure.isEmpty()) {
            xml
                .append("      <note><rest/><duration>")
                .append(measureUnits)
                .append("</duration><voice>")
                .append(voice)
                .append("</voice>\n")
            xml.append(typeXml(measureUnits))
            xml.append("        <staff>").append(staff).append("</staff>\n")
            xml.append("      </note>\n")
            return
        }

        var cursor = measureStart
        var index = 0
        while (index < inMeasure.size) {
            val note = inMeasure[index]
            if (note.start < cursor) {
                index++ // 单声部，重叠的音只能丢掉
                continue
            }
            if (note.start > cursor) {
                xml
                    .append("      <forward><duration>")
                    .append(note.start - cursor)
                    .append("</duration></forward>\n")
                cursor = note.start
            }

            val group = mutableListOf<Q>()
            var next = index
            while (next < inMeasure.size && inMeasure[next].start == note.start) {
                group.add(inMeasure[next])
                next++
            }
            index = next

            val pieces = split(group.first().dur)
            for ((pieceIndex, piece) in pieces.withIndex()) {
                for ((order, item) in group.withIndex()) {
                    emitNote(
                        xml = xml,
                        midi = item.midi,
                        dur = piece,
                        staff = staff,
                        voice = voice,
                        chord = order > 0,
                        tieStart = pieceIndex < pieces.size - 1 || item.tieTo,
                        tieStop = pieceIndex > 0 || item.tieFrom,
                    )
                }
                cursor += piece
            }
        }

        if (cursor < measureEnd) {
            xml
                .append("      <forward><duration>")
                .append(measureEnd - cursor)
                .append("</duration></forward>\n")
        }
    }

    private fun emitNote(
        xml: StringBuilder,
        midi: Int,
        dur: Int,
        staff: Int,
        voice: Int,
        chord: Boolean,
        tieStart: Boolean,
        tieStop: Boolean,
    ) {
        val pitch = midi.coerceIn(12, 120)
        val octave = pitch / 12 - 1
        val pc = pitch % 12
        xml.append("      <note>\n")
        if (chord) xml.append("        <chord/>\n")
        xml.append("        <pitch><step>").append(STEPS[pc]).append("</step>")
        if (ALTERS[pc] != 0) xml.append("<alter>").append(ALTERS[pc]).append("</alter>")
        xml.append("<octave>").append(octave).append("</octave></pitch>\n")
        xml.append("        <duration>").append(dur).append("</duration>\n")
        if (tieStop) xml.append("        <tie type=\"stop\"/>\n")
        if (tieStart) xml.append("        <tie type=\"start\"/>\n")
        xml.append("        <voice>").append(voice).append("</voice>\n")
        xml.append(typeXml(dur))
        xml.append("        <staff>").append(staff).append("</staff>\n")
        if (tieStart || tieStop) {
            xml.append("        <notations>")
            if (tieStop) xml.append("<tied type=\"stop\"/>")
            if (tieStart) xml.append("<tied type=\"start\"/>")
            xml.append("</notations>\n")
        }
        xml.append("      </note>\n")
    }

    /** 把一个时值拆成若干个「能用单个音符表示」的段，段之间用连音线连接。 */
    private fun split(units: Int): List<Int> {
        if (units <= 0) return listOf(1)
        val out = mutableListOf<Int>()
        var left = units
        while (left > 0) {
            val piece = ALLOWED.firstOrNull { it <= left } ?: 1
            out.add(piece)
            left -= piece
        }
        return out
    }

    private fun typeXml(units: Int): String =
        when (units) {
            32 -> "        <type>breve</type>\n"
            24 -> "        <type>whole</type>\n        <dot/>\n"
            16 -> "        <type>whole</type>\n"
            12 -> "        <type>half</type>\n        <dot/>\n"
            8 -> "        <type>half</type>\n"
            6 -> "        <type>quarter</type>\n        <dot/>\n"
            4 -> "        <type>quarter</type>\n"
            3 -> "        <type>eighth</type>\n        <dot/>\n"
            2 -> "        <type>eighth</type>\n"
            else -> "        <type>16th</type>\n"
        }

    private fun escape(text: String): String =
        text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
}
