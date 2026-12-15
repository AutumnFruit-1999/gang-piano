package com.gang.piano.domain.midi

import com.gang.piano.domain.AppError
import com.gang.piano.domain.HandSplit
import com.gang.piano.domain.HandSplitter
import com.gang.piano.domain.Outcome
import com.gang.piano.domain.ParseReason
import com.gang.piano.domain.SplitNote
import kotlin.math.roundToInt

/**
 * MIDI 转换结果。
 *
 * [droppedNotes] 大于 0 表示有音符没能进谱面：同一谱表内与前一个音重叠的音符
 * 在单声部记谱里放不下。导入照样成功，但调用方必须把数量告诉用户——
 * 静默少几个音，用户只会觉得谱子本身不对。
 */
data class MusicXmlConversion(
    val xml: String,
    val droppedNotes: Int,
)

/**
 * MIDI 时间轴 → 单声部双谱表（piano grand staff）的 MusicXML。
 *
 * 之所以转成 MusicXML 而不是另造模型：五线谱页走 OSMD、跟练页走 MusicXmlParser，
 * 转过去就全部复用，MIDI 只需要在"入口"这层被消化掉。
 *
 * 取舍：量化到十六分音符网格；C 大调记谱（黑键用升号）；力度、音色、踏板不保留。
 *
 * 四步：[validate] 拦下不合法的输入 → [prepare] 量化、分手、按小节切分 →
 * [ScoreWriter] 生成 XML。越界一律拒绝，不钳制——被改过的谱面比导不进来更糟。
 */
object MidiToMusicXml {
    /** 每四分音符 4 个单位，即 1 个单位 = 十六分音符。 */
    private const val DIVISIONS = 4

    /** 拍号分母以四分音符为基准换算成单位时用。 */
    private const val QUARTERS_PER_WHOLE = 4

    private const val MIN_MIDI = 12
    private const val MAX_MIDI = 120
    private const val MIN_BPM = 20
    private const val MAX_BPM = 300
    private val BEATS_RANGE = 1..32
    private val BEAT_TYPE_RANGE = 1..16

    private val STEPS = arrayOf("C", "C", "D", "D", "E", "F", "F", "G", "G", "A", "A", "B")
    private val ALTERS = intArrayOf(0, 1, 0, 1, 0, 0, 1, 0, 1, 0, 1, 0)

    // 能用一个音符表示的时值（单位：十六分音符）。
    private const val UNITS_WHOLE = 16
    private const val UNITS_DOTTED_HALF = 12
    private const val UNITS_HALF = 8
    private const val UNITS_DOTTED_QUARTER = 6
    private const val UNITS_QUARTER = 4
    private const val UNITS_DOTTED_EIGHTH = 3
    private const val UNITS_EIGHTH = 2
    private const val UNITS_SIXTEENTH = 1

    /** 从大到小排，[NoteTypes.split] 靠它贪心拆分。 */
    private val ALLOWED =
        intArrayOf(
            UNITS_WHOLE,
            UNITS_DOTTED_HALF,
            UNITS_HALF,
            UNITS_DOTTED_QUARTER,
            UNITS_QUARTER,
            UNITS_DOTTED_EIGHTH,
            UNITS_EIGHTH,
            UNITS_SIXTEENTH,
        )

    fun convert(
        song: MidiSong,
        title: String,
    ): Outcome<MusicXmlConversion> =
        when (val validated = validate(song)) {
            // 不用 Outcome.map：[Layout] 是本 object 的私有类型，拿去做 public inline
            // 扩展的类型实参会推断失败。显式 when 反而更直白。
            is Outcome.Failure -> validated
            is Outcome.Success -> {
                val layout = validated.value
                val writer = ScoreWriter(layout, prepare(song, layout.measureUnits))
                Outcome.Success(
                    MusicXmlConversion(
                        xml = writer.write(title),
                        droppedNotes = writer.droppedNotes,
                    ),
                )
            }
        }

    /** 找出第一处谱面无法表示的输入；全部合法时返回 null。 */
    @Suppress("ReturnCount")
    private fun firstViolation(song: MidiSong): Violation? {
        if (song.ppq <= 0) return Violation("MIDI 时间分辨率", song.ppq.toString(), "大于 0")
        if (song.beatsPerMeasure !in BEATS_RANGE) {
            return Violation("拍号分子", song.beatsPerMeasure.toString(), "1 到 32")
        }
        if (song.beatType !in BEAT_TYPE_RANGE) {
            return Violation("拍号分母", song.beatType.toString(), "1 到 16")
        }
        // bpm 是 Double，IntRange 没有 Double 的 contains 重载，只能显式比较。
        if (song.bpm < MIN_BPM || song.bpm > MAX_BPM) {
            return Violation("速度", song.bpm.roundToInt().toString(), "$MIN_BPM 到 $MAX_BPM")
        }
        song.notes
            .firstOrNull { it.startTick < 0 }
            ?.let { return Violation("起始位置", it.startTick.toString(), "≥ 0") }
        song.notes
            .firstOrNull { it.durationTick <= 0 }
            ?.let { return Violation("音符时值", it.durationTick.toString(), "> 0") }
        return song.notes
            .firstOrNull { it.midi !in MIN_MIDI..MAX_MIDI }
            ?.let { Violation("音高", it.midi.toString(), "$MIN_MIDI 到 $MAX_MIDI") }
    }

    /** 拦下谱面无法表示的输入。每一条都是「这个文件不合法」，不是可以迁就的小偏差。 */
    private fun validate(song: MidiSong): Outcome<Layout> =
        when (val violation = firstViolation(song)) {
            null ->
                Outcome.Success(
                    Layout(
                        beats = song.beatsPerMeasure,
                        beatType = song.beatType,
                        measureUnits = song.beatsPerMeasure * DIVISIONS * QUARTERS_PER_WHOLE / song.beatType,
                        bpmText = song.bpm.roundToInt().toString(),
                    ),
                )

            else ->
                Outcome.Failure(
                    AppError.Parse(ParseReason.OutOfRange(violation.field, violation.value, violation.allowed)),
                )
        }

    /**
     * 量化 → 分手 → 按小节线切开。
     *
     * 跨小节的音靠连音线接上，所以一个音可能变成多条 [Placed]。
     */
    private fun prepare(
        song: MidiSong,
        measureUnits: Int,
    ): List<Placed> {
        val quantized =
            song.notes.map { note ->
                Quantized(
                    start =
                        (note.startTick.toDouble() * DIVISIONS / song.ppq)
                            .roundToInt(),
                    // 量化精度保护：durationTick 已校验 > 0，但极短音符四舍五入后可能为 0
                    dur =
                        (note.durationTick.toDouble() * DIVISIONS / song.ppq)
                            .roundToInt()
                            .coerceAtLeast(1),
                    midi = note.midi,
                )
            }

        val hand =
            HandSplitter.decide(quantized.map { SplitNote(it.start, it.dur, it.midi) })

        val placed = mutableListOf<Placed>()
        for (note in quantized) {
            val staff =
                when (hand) {
                    is HandSplit.Split -> if (note.midi < hand.threshold) 2 else 1
                    is HandSplit.Single -> hand.staff
                }
            var start = note.start
            var remaining = note.dur
            var first = true
            while (remaining > 0) {
                val measureStart = (start / measureUnits) * measureUnits
                val measureEnd = measureStart + measureUnits
                val piece = minOf(remaining, measureEnd - start)
                placed.add(
                    Placed(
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
        return placed
    }

    private fun escape(text: String): String =
        text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")

    private class Violation(
        val field: String,
        val value: String,
        val allowed: String,
    )

    private class Layout(
        val beats: Int,
        val beatType: Int,
        /** 一个小节有多少个十六分音符单位。 */
        val measureUnits: Int,
        val bpmText: String,
    )

    private class Quantized(
        val start: Int,
        val dur: Int,
        val midi: Int,
    )

    private class Placed(
        val start: Int,
        val dur: Int,
        val midi: Int,
        val staff: Int,
        val tieFrom: Boolean,
        val tieTo: Boolean,
    )

    /** 写一个 note 节点需要的谱表位置与连音线状态。 */
    private data class NoteContext(
        val staff: Int,
        val voice: Int,
        val chord: Boolean,
        val tieStart: Boolean,
        val tieStop: Boolean,
    )

    /** 时值拆分与音符类型——纯函数，和逐小节的遍历状态无关。 */
    private object NoteTypes {
        /**
         * 把一个时值拆成若干个「能用单个音符表示」的段，段之间用连音线连接。
         *
         * [ALLOWED] 里最小的 1 一定小于等于任何正数余量，所以不会取不到。
         */
        fun split(units: Int): List<Int> {
            val out = mutableListOf<Int>()
            var left = units
            while (left > 0) {
                val piece = ALLOWED.first { it <= left }
                out.add(piece)
                left -= piece
            }
            return out
        }

        /** 写出时值对应的音符类型。[split] 只会产出 [ALLOWED] 里的值。 */
        fun appendType(
            xml: StringBuilder,
            units: Int,
        ) {
            when (units) {
                UNITS_WHOLE -> xml.appendLine("        <type>whole</type>")
                UNITS_DOTTED_HALF -> {
                    xml.appendLine("        <type>half</type>")
                    xml.appendLine("        <dot/>")
                }

                UNITS_HALF -> xml.appendLine("        <type>half</type>")
                UNITS_DOTTED_QUARTER -> {
                    xml.appendLine("        <type>quarter</type>")
                    xml.appendLine("        <dot/>")
                }

                UNITS_QUARTER -> xml.appendLine("        <type>quarter</type>")
                UNITS_DOTTED_EIGHTH -> {
                    xml.appendLine("        <type>eighth</type>")
                    xml.appendLine("        <dot/>")
                }

                UNITS_EIGHTH -> xml.appendLine("        <type>eighth</type>")
                UNITS_SIXTEENTH -> xml.appendLine("        <type>16th</type>")
                else -> error("split() 产出了 ALLOWED 之外的时值：$units")
            }
        }
    }

    /** 逐小节生成 XML，同时统计放不下而被舍弃的音符。 */
    private class ScoreWriter(
        private val layout: Layout,
        private val notes: List<Placed>,
    ) {
        var droppedNotes: Int = 0
            private set

        private val measureCount: Int =
            maxOf(
                1,
                ((notes.maxOfOrNull { it.start + it.dur } ?: layout.measureUnits) + layout.measureUnits - 1) /
                    layout.measureUnits,
            )

        fun write(title: String): String {
            val xml = StringBuilder(4096)
            writeHeader(xml, title)
            for (measure in 0 until measureCount) {
                writeMeasure(xml, measure)
            }
            xml.appendLine("  </part>")
            xml.appendLine("</score-partwise>")
            return xml.toString()
        }

        private fun writeHeader(
            xml: StringBuilder,
            title: String,
        ) {
            xml.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
            xml.appendLine("""<score-partwise version="3.1">""")
            xml.append("  <work><work-title>").append(escape(title)).appendLine("</work-title></work>")
            xml
                .append("  <identification><encoding><software>gang-piano MIDI import</software>")
                .appendLine("</encoding></identification>")
            xml
                .append("""  <part-list><score-part id="P1"><part-name>Piano</part-name>""")
                .appendLine("</score-part></part-list>")
            xml.appendLine("""  <part id="P1">""")
        }

        private fun writeMeasure(
            xml: StringBuilder,
            measure: Int,
        ) {
            xml.append("    <measure number=\"").append(measure + 1).appendLine("\">")
            if (measure == 0) writeFirstMeasureAttributes(xml)
            writeStaff(xml, measure, staff = 1, voice = 1)
            xml
                .append("      <backup><duration>")
                .append(layout.measureUnits)
                .appendLine("</duration></backup>")
            writeStaff(xml, measure, staff = 2, voice = 2)
            xml.appendLine("    </measure>")
        }

        private fun writeFirstMeasureAttributes(xml: StringBuilder) {
            xml.appendLine("      <attributes>")
            xml.append("        <divisions>").append(DIVISIONS).appendLine("</divisions>")
            xml.appendLine("        <key><fifths>0</fifths></key>")
            xml
                .append("        <time><beats>")
                .append(layout.beats)
                .append("</beats><beat-type>")
                .append(layout.beatType)
                .appendLine("</beat-type></time>")
            xml.appendLine("        <staves>2</staves>")
            xml.appendLine("""        <clef number="1"><sign>G</sign><line>2</line></clef>""")
            xml.appendLine("""        <clef number="2"><sign>F</sign><line>4</line></clef>""")
            xml.appendLine("      </attributes>")
            xml
                .append("""      <direction placement="above"><direction-type><metronome>""")
                .append("<beat-unit>quarter</beat-unit><per-minute>")
                .append(layout.bpmText)
                .append("</per-minute></metronome></direction-type><sound tempo=\"")
                .append(layout.bpmText)
                .appendLine("\"/></direction>")
        }

        private fun writeStaff(
            xml: StringBuilder,
            measure: Int,
            staff: Int,
            voice: Int,
        ) {
            val measureStart = measure * layout.measureUnits
            val measureEnd = measureStart + layout.measureUnits
            val inMeasure =
                notes
                    .filter { it.staff == staff && it.start >= measureStart && it.start < measureEnd }
                    .sortedWith(compareBy({ it.start }, { it.midi }))

            if (inMeasure.isEmpty()) {
                writeWholeRest(xml, voice, staff)
                return
            }

            var cursor = measureStart
            var index = 0
            while (index < inMeasure.size) {
                val note = inMeasure[index]
                if (note.start < cursor) {
                    // 单声部谱表放不下重叠的音。计数而不是静默丢弃，
                    // 调用方要拿这个数告诉用户。
                    droppedNotes++
                    index++
                    continue
                }
                if (note.start > cursor) {
                    writeForward(xml, note.start - cursor)
                    cursor = note.start
                }
                val groupEnd = groupEndAt(inMeasure, index)
                cursor = writeGroup(xml, inMeasure.subList(index, groupEnd), staff, voice, cursor)
                index = groupEnd
            }

            if (cursor < measureEnd) writeForward(xml, measureEnd - cursor)
        }

        /** 同一时刻按下的音是一组（和弦）。返回这一组的结束下标。 */
        private fun groupEndAt(
            inMeasure: List<Placed>,
            from: Int,
        ): Int {
            var next = from + 1
            while (next < inMeasure.size && inMeasure[next].start == inMeasure[from].start) {
                next++
            }
            return next
        }

        private fun writeGroup(
            xml: StringBuilder,
            group: List<Placed>,
            staff: Int,
            voice: Int,
            cursor: Int,
        ): Int {
            val pieces = NoteTypes.split(group.first().dur)
            var position = cursor
            for ((pieceIndex, piece) in pieces.withIndex()) {
                for ((order, item) in group.withIndex()) {
                    writeNote(
                        xml = xml,
                        item = item,
                        dur = piece,
                        ctx =
                            NoteContext(
                                staff = staff,
                                voice = voice,
                                chord = order > 0,
                                tieStart = pieceIndex < pieces.size - 1 || item.tieTo,
                                tieStop = pieceIndex > 0 || item.tieFrom,
                            ),
                    )
                }
                position += piece
            }
            return position
        }

        private fun writeNote(
            xml: StringBuilder,
            item: Placed,
            dur: Int,
            ctx: NoteContext,
        ) {
            val octave = item.midi / 12 - 1
            val pitchClass = item.midi % 12
            xml.appendLine("      <note>")
            if (ctx.chord) xml.appendLine("        <chord/>")
            xml.append("        <pitch><step>").append(STEPS[pitchClass]).append("</step>")
            if (ALTERS[pitchClass] != 0) {
                xml.append("<alter>").append(ALTERS[pitchClass]).append("</alter>")
            }
            xml.append("<octave>").append(octave).appendLine("</octave></pitch>")
            xml.append("        <duration>").append(dur).appendLine("</duration>")
            if (ctx.tieStop) xml.appendLine("""        <tie type="stop"/>""")
            if (ctx.tieStart) xml.appendLine("""        <tie type="start"/>""")
            xml.append("        <voice>").append(ctx.voice).appendLine("</voice>")
            NoteTypes.appendType(xml, dur)
            xml.append("        <staff>").append(ctx.staff).appendLine("</staff>")
            if (ctx.tieStart || ctx.tieStop) {
                xml.append("        <notations>")
                if (ctx.tieStop) xml.append("""<tied type="stop"/>""")
                if (ctx.tieStart) xml.append("""<tied type="start"/>""")
                xml.appendLine("</notations>")
            }
            xml.appendLine("      </note>")
        }

        /**
         * 整小节休止。
         *
         * 不写 `type`：小节长度随拍号变化，写死一个 type 在 5/4、7/8 这类拍号下
         * 是错的，而 MusicXML 允许省略 type，OSMD 会按 duration 推断。
         */
        private fun writeWholeRest(
            xml: StringBuilder,
            voice: Int,
            staff: Int,
        ) {
            xml
                .append("      <note><rest/><duration>")
                .append(layout.measureUnits)
                .append("</duration><voice>")
                .append(voice)
                .appendLine("</voice>")
            xml.append("        <staff>").append(staff).appendLine("</staff>")
            xml.appendLine("      </note>")
        }

        private fun writeForward(
            xml: StringBuilder,
            units: Int,
        ) {
            xml.append("      <forward><duration>").append(units).appendLine("</duration></forward>")
        }
    }
}
