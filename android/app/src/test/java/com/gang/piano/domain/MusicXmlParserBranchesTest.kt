package com.gang.piano.domain

import com.gang.piano.domain.musicxml.MusicXmlParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * MusicXmlParser 里「节点缺字段」时的每一条分支。
 *
 * 这些分支决定了导入一个第三方谱面时是悄悄少几个音，还是明确报错，
 * 所以每一条都要有测试盯着。
 */
class MusicXmlParserBranchesTest {
    private fun score(
        body: String,
        attributes: String = "<attributes><divisions>4</divisions></attributes>",
    ) = """
        <?xml version="1.0" encoding="UTF-8"?>
        <score-partwise version="3.1">
          <part id="P1">
            <measure number="1">
              $attributes
              $body
            </measure>
          </part>
        </score-partwise>
        """.trimIndent()

    private fun note(
        step: String = "C",
        octave: String = "4",
        duration: String = "4",
        extra: String = "",
    ) = "<note><pitch><step>$step</step><octave>$octave</octave></pitch>" +
        (if (duration.isEmpty()) "" else "<duration>$duration</duration>") +
        extra +
        "</note>"

    private fun parse(xml: String) = MusicXmlParser().parseString(xml).getOrFail()

    @Test
    fun `从输入流解析与从字符串解析结果一致`() {
        val xml = score(note())

        val fromStream = MusicXmlParser().parse(xml.byteInputStream()).getOrFail()

        assertEquals(parse(xml).notes.map { it.midi }, fromStream.notes.map { it.midi })
        assertEquals(parse(xml).durationMs, fromStream.durationMs)
    }

    // ---------- attributes ----------

    @Test
    fun `没有 attributes 时 divisions 取默认 1`() {
        val timeline = parse(score(note(duration = "2"), attributes = ""))

        // divisions 1 → 2 个四分音符 → 120bpm 下 1000ms
        assertEquals(1000L, timeline.notes[0].durationMs)
    }

    @Test
    fun `divisions 缺失或非法时保持默认值`() {
        val attributesList =
            listOf(
                "<attributes/>",
                "<attributes><divisions>abc</divisions></attributes>",
                "<attributes><divisions>0</divisions></attributes>",
            )

        attributesList.forEach { attributes ->
            val timeline = parse(score(note(duration = "2"), attributes = attributes))
            assertEquals("attributes=$attributes", 1000L, timeline.notes[0].durationMs)
        }
    }

    @Test
    fun `time 里没有 beats 时保持默认 4 拍`() {
        val attributes = "<attributes><divisions>4</divisions><time><beat-type>4</beat-type></time></attributes>"
        assertEquals(4, parse(score(note(), attributes = attributes)).measures[0].beats)
    }

    @Test
    fun `time 里 beats 非数字时保持默认 4 拍`() {
        val attributes = "<attributes><divisions>4</divisions><time><beats>abc</beats></time></attributes>"
        assertEquals(4, parse(score(note(), attributes = attributes)).measures[0].beats)
    }

    @Test
    fun `time 里 beats 合法时按它记`() {
        val attributes = "<attributes><divisions>4</divisions><time><beats>3</beats></time></attributes>"
        assertEquals(3, parse(score(note(), attributes = attributes)).measures[0].beats)
    }

    // ---------- 踏板 ----------

    private fun pedal(type: String) = "<direction><direction-type><pedal type=\"$type\"/></direction-type></direction>"

    @Test
    fun `踏板类型不是 start 或 stop 时只标记有踏板`() {
        val timeline = parse(score(pedal("change") + note()))

        assertTrue(timeline.hasPedal)
        assertTrue(timeline.pedalSegments.isEmpty())
    }

    @Test
    fun `踏板 stop 早于任何 start 时不产生区间`() {
        val timeline = parse(score(pedal("stop") + note()))

        assertTrue(timeline.hasPedal)
        assertTrue(timeline.pedalSegments.isEmpty())
    }

    @Test
    fun `重复的踏板 start 只认第一个`() {
        val timeline = parse(score(pedal("start") + pedal("start") + note() + pedal("stop")))

        assertEquals(1, timeline.pedalSegments.size)
    }

    @Test
    fun `踏板只有 start 没有 stop 时按最后一个音结束`() {
        val timeline = parse(score(pedal("start") + note(duration = "8")))

        val segment = timeline.pedalSegments.single()
        assertEquals(0L, segment.startMs)
        assertEquals(timeline.notes.last().endMs, segment.endMs)
    }

    @Test
    fun `踏板 stop 不晚于 start 时不产生区间`() {
        // start 与 stop 落在同一个游标位置，区间长度为零
        val timeline = parse(score(pedal("start") + pedal("stop") + note()))

        assertTrue(timeline.pedalSegments.isEmpty())
    }

    // ---------- note 节点 ----------

    @Test
    fun `装饰音不产生音符也不占时间`() {
        val timeline =
            parse(
                score(
                    "<note><grace/><pitch><step>C</step><octave>4</octave></pitch></note>" + note(step = "D"),
                ),
            )

        assertEquals(1, timeline.notes.size)
        assertEquals(62, timeline.notes[0].midi)
        assertEquals(0L, timeline.notes[0].startMs)
    }

    @Test
    fun `没有 voice 时按 1 处理`() {
        assertEquals(1, parse(score(note())).notes[0].voice)
    }

    @Test
    fun `没有 staff 时按右手处理`() {
        assertEquals(Hand.RIGHT, parse(score(note())).notes[0].hand)
    }

    @Test
    fun `staff 为 2 时算左手`() {
        assertEquals(Hand.LEFT, parse(score(note(extra = "<staff>2</staff>"))).notes[0].hand)
    }

    @Test
    fun `和弦音所在声部没有前一个音时落在当前游标`() {
        val timeline = parse(score(note(extra = "<chord/><voice>2</voice>")))

        assertEquals(0L, timeline.notes[0].startMs)
    }

    @Test
    fun `没有 duration 时按 0 处理，时长兜到 1 毫秒`() {
        assertEquals(1L, parse(score(note(duration = ""))).notes[0].durationMs)
    }

    @Test
    fun `指法超出 1 到 5 时忽略`() {
        val xml =
            score(
                note(
                    extra = "<notations><technical><fingering>9</fingering></technical></notations>",
                ),
            )

        val timeline = parse(xml)
        assertEquals(null, timeline.notes[0].fingering)
        assertTrue(!timeline.hasFingering)
    }

    @Test
    fun `指法在范围内时记录`() {
        val xml =
            score(
                note(
                    extra = "<notations><technical><fingering>3</fingering></technical></notations>",
                ),
            )

        val timeline = parse(xml)
        assertEquals(3, timeline.notes[0].fingering)
        assertTrue(timeline.hasFingering)
    }

    // ---------- pitch ----------

    @Test
    fun `alter 参与音高换算`() {
        val xml =
            score(
                "<note><pitch><step>C</step><alter>1</alter><octave>4</octave></pitch>" +
                    "<duration>4</duration></note>",
            )

        assertEquals(61, parse(xml).notes[0].midi)
    }

    @Test
    fun `pitch 缺 octave 时报错`() {
        val xml = score("<note><pitch><step>C</step></pitch><duration>4</duration></note>")

        assertEquals(
            AppError.Parse(ParseReason.MusicXml.InvalidNote(0)),
            MusicXmlParser().parseString(xml).failureOrFail(),
        )
    }

    @Test
    fun `pitch 缺 step 时报错`() {
        val xml = score("<note><pitch><octave>4</octave></pitch><duration>4</duration></note>")

        assertEquals(
            AppError.Parse(ParseReason.MusicXml.InvalidNote(0)),
            MusicXmlParser().parseString(xml).failureOrFail(),
        )
    }

    @Test
    fun `step 不是音名时报错`() {
        val xml = score(note(step = "H"))

        assertEquals(
            AppError.Parse(ParseReason.MusicXml.InvalidNote(0)),
            MusicXmlParser().parseString(xml).failureOrFail(),
        )
    }

    @Test
    fun `音高低于 0 时报错`() {
        val xml = score(note(octave = "-2"))

        val error = MusicXmlParser().parseString(xml).failureOrFail()
        assertEquals(
            AppError.Parse(ParseReason.MusicXml.PitchOutOfRange(midi = -12, measureIndex = 0)),
            error,
        )
    }

    @Test
    fun `小节里出现不认识的小节级标签时被忽略`() {
        val body = "<print/><barline/>" + note()

        assertEquals(1, parse(score(body)).notes.size)
    }
}
