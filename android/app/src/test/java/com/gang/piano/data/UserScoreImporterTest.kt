package com.gang.piano.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UserScoreImporterTest {

    private val goodXml = """
        <?xml version="1.0" encoding="UTF-8"?>
        <score-partwise>
          <work><work-title>测试小曲</work-title></work>
          <movement-title>测试小曲</movement-title>
          <identification><creator type="composer">张三</creator></identification>
          <part-list><score-part id="P1"><part-name>Piano</part-name></score-part></part-list>
          <part id="P1">
            <measure number="1">
              <attributes>
                <divisions>1</divisions>
                <time><beats>4</beats><beat-type>4</beat-type></time>
              </attributes>
              <direction>
                <direction-type><metronome><beat-unit>quarter</beat-unit><per-minute>100</per-minute></metronome></direction-type>
                <sound tempo="100"/>
              </direction>
              <note><pitch><step>C</step><octave>4</octave></pitch><duration>4</duration><voice>1</voice><staff>1</staff></note>
            </measure>
          </part>
        </score-partwise>
    """.trimIndent().toByteArray(Charsets.UTF_8)

    @Test
    fun `合法 MusicXML 导入成功并提取元数据`() {
        val result = UserScoreImporter.inspect("我的曲子.musicxml", goodXml)
        assertTrue(result.reason.toString(), result.ok)
        val score = result.score!!
        assertEquals("测试小曲", score.meta.title)
        assertEquals("张三", score.meta.composer)
        assertEquals(100, score.meta.bpm)
        assertEquals(1, score.timeline.notes.size)
        assertTrue(score.meta.id.startsWith("user-"))
        assertTrue(score.meta.tags.contains("我的导入"))
        assertNotNull(score.xml)
    }

    @Test
    fun `MIDI 给出明确的不支持原因`() {
        val result = UserScoreImporter.inspect("曲子.mid", byteArrayOf(0x4d, 0x54, 0x68, 0x64))
        assertFalse(result.ok)
        assertTrue(result.reason.toString(), result.reason!!.contains("MIDI"))
    }

    @Test
    fun `未知格式给出格式不支持原因`() {
        val result = UserScoreImporter.inspect("曲子.pdf", goodXml)
        assertFalse(result.ok)
        assertTrue(result.reason.toString(), result.reason!!.contains("格式不支持"))
    }

    @Test
    fun `损坏的 XML 给出谱面损坏原因`() {
        val result = UserScoreImporter.inspect("坏谱.musicxml", "<score-partwise><part>".toByteArray())
        assertFalse(result.ok)
        assertTrue(result.reason.toString(), result.reason!!.contains("谱面"))
    }

    @Test
    fun `空文件给出可读原因`() {
        val result = UserScoreImporter.inspect("空.musicxml", ByteArray(0))
        assertFalse(result.ok)
        assertTrue(result.reason!!.isNotEmpty())
    }

    @Test
    fun `没有音符的谱面被拒绝`() {
        val xml = """
            <?xml version="1.0"?>
            <score-partwise>
              <part-list><score-part id="P1"><part-name>P</part-name></score-part></part-list>
              <part id="P1"><measure number="1">
                <attributes><divisions>1</divisions></attributes>
                <note><rest/><duration>4</duration><voice>1</voice><staff>1</staff></note>
              </measure></part>
            </score-partwise>
        """.trimIndent().toByteArray(Charsets.UTF_8)
        val result = UserScoreImporter.inspect("只有休止.musicxml", xml)
        assertFalse(result.ok)
        assertTrue(result.reason.toString(), result.reason!!.contains("音符"))
    }
}
