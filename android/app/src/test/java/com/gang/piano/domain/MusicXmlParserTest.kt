package com.gang.piano.domain

import com.gang.piano.domain.musicxml.MusicXmlParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicXmlParserTest {
    private fun fixtureStream() = javaClass.classLoader!!.getResourceAsStream("ode-to-joy.musicxml")!!

    @Test
    fun `解析出 16 个小节`() {
        val timeline = MusicXmlParser().parse(fixtureStream()).getOrFail()
        assertEquals(16, timeline.measures.size)
        assertEquals(100.0, timeline.bpm, 0.01)
    }

    @Test
    fun `踏板标记生成时间区间`() {
        val timeline = MusicXmlParser().parse(fixtureStream()).getOrFail()
        assertTrue(timeline.hasPedal)
        assertTrue(timeline.pedalSegments.isNotEmpty())
        val first = timeline.pedalSegments.first()
        assertTrue(first.endMs > first.startMs)
        assertTrue(timeline.isPedalDown(first.startMs + 1))
        assertTrue(!timeline.isPedalDown(first.endMs + 1))
    }

    @Test
    fun `第一个音是右手 E4，0 毫秒起，600 毫秒长`() {
        val first =
            MusicXmlParser()
                .parse(fixtureStream())
                .getOrFail()
                .notes
                .first()
        assertEquals(64, first.midi)
        assertEquals(0L, first.startMs)
        assertEquals(600L, first.durationMs)
        assertEquals(Hand.RIGHT, first.hand)
        assertEquals(3, first.fingering)
        assertEquals(0, first.measureIndex)
    }

    @Test
    fun `左手第一个音是 C3，全音符的一半，命中 staff 2`() {
        val left =
            MusicXmlParser()
                .parse(fixtureStream())
                .getOrFail()
                .notes
                .first { it.hand == Hand.LEFT }
        assertEquals(48, left.midi)
        assertEquals(0L, left.startMs)
        assertEquals(1200L, left.durationMs)
    }

    @Test
    fun `backup 之后左手音仍然落在同一小节起点`() {
        val notes = MusicXmlParser().parse(fixtureStream()).getOrFail().notes
        // 第 4 小节从 3 * 2400 = 7200ms 开始
        val measure4 = notes.filter { it.measureIndex == 3 }
        val bass = measure4.first { it.hand == Hand.LEFT }
        assertEquals(7200L, bass.startMs)
        assertEquals(2400L, bass.durationMs) // 全音符 4 拍 × 600ms
    }

    @Test
    fun `附点四分音符时长是 900 毫秒，后接八分音符`() {
        val notes = MusicXmlParser().parse(fixtureStream()).getOrFail().notes
        val measure4 = notes.filter { it.measureIndex == 3 && it.hand == Hand.RIGHT }
        assertEquals(3, measure4.size)
        assertEquals(7200L, measure4[0].startMs)
        assertEquals(900L, measure4[0].durationMs)
        assertEquals(8100L, measure4[1].startMs)
        assertEquals(300L, measure4[1].durationMs)
    }

    @Test
    fun `总时长等于 16 小节 4 拍 100bpm`() {
        val timeline = MusicXmlParser().parse(fixtureStream()).getOrFail()
        assertEquals(38400L, timeline.durationMs)
    }

    @Test
    fun `能识别出有指法和踏板`() {
        val timeline = MusicXmlParser().parse(fixtureStream()).getOrFail()
        assertTrue(timeline.hasFingering)
        assertTrue(timeline.hasPedal)
    }

    @Test
    fun `按时间查询小节序号`() {
        val timeline = MusicXmlParser().parse(fixtureStream()).getOrFail()
        assertEquals(0, timeline.measureIndexAt(0))
        assertEquals(0, timeline.measureIndexAt(2399))
        assertEquals(1, timeline.measureIndexAt(2400))
        assertEquals(15, timeline.measureIndexAt(38399))
        assertEquals(15, timeline.measureIndexAt(99999))
    }

    @Test
    fun `休止符不产生音，和弦音与主音同时起`() {
        val xml =
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <score-partwise version="3.1">
              <part-list><score-part id="P1"><part-name>Piano</part-name></score-part></part-list>
              <part id="P1">
                <measure number="1">
                  <attributes>
                    <divisions>4</divisions>
                    <time><beats>4</beats><beat-type>4</beat-type></time>
                  </attributes>
                  <note><rest/><duration>4</duration><voice>1</voice><type>quarter</type></note>
                  <note>
                    <pitch><step>C</step><octave>4</octave></pitch>
                    <duration>4</duration><voice>1</voice><type>quarter</type><staff>1</staff>
                  </note>
                  <note>
                    <chord/>
                    <pitch><step>E</step><octave>4</octave></pitch>
                    <duration>4</duration><voice>1</voice><type>quarter</type><staff>1</staff>
                  </note>
                  <note>
                    <pitch><step>G</step><octave>4</octave></pitch>
                    <duration>4</duration><voice>1</voice><type>quarter</type><staff>1</staff>
                  </note>
                </measure>
              </part>
            </score-partwise>
            """.trimIndent()

        val timeline = MusicXmlParser().parseString(xml).getOrFail()
        assertEquals(3, timeline.notes.size)

        // 默认 120bpm，四分音符 500ms；休止一拍后第一个音从 500ms 起
        assertEquals(500L, timeline.notes[0].startMs)
        assertEquals(60, timeline.notes[0].midi)
        assertEquals(500L, timeline.notes[1].startMs)
        assertEquals(64, timeline.notes[1].midi)
        assertEquals(1000L, timeline.notes[2].startMs)
        assertEquals(67, timeline.notes[2].midi)
    }

    @Test
    fun `坏谱面给出明确原因而不是崩溃`() {
        val error = MusicXmlParser().parseString("<not-a-score/>").failureOrFail()

        assertEquals(
            AppError.Parse(ParseReason.MusicXml.UnsupportedRoot("not-a-score")),
            error,
        )
    }

    @Test
    fun `缺声部与缺小节分别报各自的原因`() {
        val noPart =
            MusicXmlParser()
                .parseString("<score-partwise version=\"3.1\"><part-list/></score-partwise>")
                .failureOrFail()
        assertEquals(AppError.Parse(ParseReason.MusicXml.NoPart), noPart)

        val noMeasure =
            MusicXmlParser()
                .parseString(
                    """
                    <score-partwise version="3.1">
                      <part id="P1"></part>
                    </score-partwise>
                    """.trimIndent(),
                ).failureOrFail()
        assertEquals(AppError.Parse(ParseReason.MusicXml.NoMeasure), noMeasure)
    }

    @Test
    fun `note 节点既无 rest 也无 pitch 时报错而不是跳过`() {
        val xml =
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <score-partwise version="3.1">
              <part id="P1">
                <measure number="1">
                  <attributes><divisions>4</divisions></attributes>
                  <note><duration>4</duration><voice>1</voice></note>
                </measure>
              </part>
            </score-partwise>
            """.trimIndent()

        assertEquals(
            AppError.Parse(ParseReason.MusicXml.InvalidNote(0)),
            MusicXmlParser().parseString(xml).failureOrFail(),
        )
    }

    @Test
    fun `音高超出钢琴音域时报错而不是跳过`() {
        val xml =
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <score-partwise version="3.1">
              <part id="P1">
                <measure number="1">
                  <attributes><divisions>4</divisions></attributes>
                  <note>
                    <pitch><step>C</step><octave>12</octave></pitch>
                    <duration>4</duration><voice>1</voice>
                  </note>
                </measure>
              </part>
            </score-partwise>
            """.trimIndent()

        assertEquals(
            AppError.Parse(ParseReason.MusicXml.PitchOutOfRange(midi = 156, measureIndex = 0)),
            MusicXmlParser().parseString(xml).failureOrFail(),
        )
    }

    @Test
    fun `非法 XML 报 MalformedXml`() {
        val error = MusicXmlParser().parseString("<score-partwise><unclosed>").failureOrFail()

        assertTrue(error is AppError.Parse)
        assertTrue((error as AppError.Parse).reason is ParseReason.MusicXml.MalformedXml)
    }
}
