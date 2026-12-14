package com.gang.piano.domain

import com.gang.piano.domain.midi.MidiParser
import com.gang.piano.domain.midi.MidiToMusicXml
import com.gang.piano.domain.musicxml.MusicXmlParser
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream

/**
 * MIDI 导入：解析 SMF → 转 MusicXML → 再用 MusicXmlParser 读回来。
 * 往返断言比单看转换结果更可靠，能同时覆盖时值、音高、左右手。
 */
class MidiImportTest {
    // ---------------------------------------------------------------- 造 MIDI

    private class MidiBuilder(
        private val ppq: Int = 480,
        private val format: Int = 1,
    ) {
        private val tracks = mutableListOf<ByteArrayOutputStream>()

        fun track(block: ByteArrayOutputStream.() -> Unit): MidiBuilder {
            val out = ByteArrayOutputStream()
            out.block()
            tracks.add(out)
            return this
        }

        fun build(): ByteArray {
            val out = ByteArrayOutputStream()
            out.write("MThd".toByteArray(Charsets.US_ASCII))
            out.int32(6)
            out.int16(format)
            out.int16(tracks.size)
            out.int16(ppq)
            for (t in tracks) {
                out.write("MTrk".toByteArray(Charsets.US_ASCII))
                out.int32(t.size())
                out.write(t.toByteArray())
            }
            return out.toByteArray()
        }
    }

    private fun fourNotes(): ByteArray =
        MidiBuilder()
            .track {
                tempo(0, 120)
                timeSig(0, 4, 4)
                trackName(0, "练习曲")
                noteOn(0, 0, 60)
                noteOff(480, 0, 60)
                noteOn(0, 0, 62)
                noteOff(480, 0, 62)
                noteOn(0, 0, 64)
                noteOff(480, 0, 64)
                noteOn(0, 0, 65)
                noteOff(480, 0, 65)
                endOfTrack(0)
            }.build()

    // ---------------------------------------------------------------- 解析

    @Test
    fun `解析单轨四个音`() {
        val song = MidiParser.parse(fourNotes()).getOrFail()
        assertEquals(480, song.ppq)
        assertEquals(120.0, song.bpm, 0.01)
        assertEquals(4, song.notes.size)
        assertEquals(listOf(60, 62, 64, 65), song.notes.map { it.midi })
        assertEquals(480L, song.notes[0].durationTick)
        assertEquals(0L, song.notes[0].startTick)
        assertEquals(480L, song.notes[1].startTick)
        assertEquals("练习曲", song.trackName)
    }

    @Test
    fun `非法文件给出可读原因`() {
        val error = MidiParser.parse("这不是 MIDI".toByteArray()).failureOrFail()

        assertEquals(
            AppError.Parse(ParseReason.Midi.NotMidiFile),
            error,
        )
    }

    @Test
    fun `跳过打击乐通道`() {
        val bytes =
            MidiBuilder()
                .track {
                    tempo(0, 120)
                    noteOn(0, 0, 60)
                    noteOn(0, 9, 38) // channel 10 是打击乐，不该进谱面
                    noteOff(480, 0, 60)
                    noteOff(0, 9, 38)
                    endOfTrack(0)
                }.build()
        val song = MidiParser.parse(bytes).getOrFail()
        assertEquals(1, song.notes.size)
        assertEquals(60, song.notes[0].midi)
    }

    @Test
    fun `running status 连续音符`() {
        val bytes =
            MidiBuilder()
                .track {
                    tempo(0, 120)
                    delta(0)
                    write(0x90)
                    write(60)
                    write(64)
                    delta(240)
                    write(60)
                    write(0x00) // velocity 0 视为松开
                    delta(0)
                    write(62)
                    write(64)
                    delta(240)
                    write(62)
                    write(0x00)
                    endOfTrack(0)
                }.build()
        val song = MidiParser.parse(bytes).getOrFail()
        assertEquals(2, song.notes.size)
        assertEquals(240L, song.notes[0].durationTick)
        assertEquals(62, song.notes[1].midi)
    }

    // ---------------------------------------------------------------- 转换后往返

    @Test
    fun `转换后能被解析器读回且时间对齐`() {
        val song = MidiParser.parse(fourNotes()).getOrFail()
        val xml = MidiToMusicXml.convert(song, "练习曲").getOrFail().xml
        val timeline = MusicXmlParser().parseString(xml).getOrFail()

        assertEquals(4, timeline.notes.size)
        assertEquals(listOf(60, 62, 64, 65), timeline.notes.map { it.midi })
        assertEquals(120.0, timeline.bpm, 0.01)
        // 120 BPM 四分音符 = 500ms
        assertEquals(0L, timeline.notes[0].startMs)
        assertEquals(500L, timeline.notes[0].durationMs)
        assertEquals(500L, timeline.notes[1].startMs)
        assertEquals(2000L, timeline.durationMs)
    }

    @Test
    fun `按音高分左右手`() {
        val bytes =
            MidiBuilder()
                .track {
                    tempo(0, 120)
                    noteOn(0, 0, 72)
                    noteOn(0, 1, 48)
                    noteOff(480, 0, 72)
                    noteOff(0, 1, 48)
                    endOfTrack(0)
                }.build()
        val timeline =
            MusicXmlParser()
                .parseString(MidiToMusicXml.convert(MidiParser.parse(bytes).getOrFail(), "双手").getOrFail().xml)
                .getOrFail()
        val right = timeline.notes.first { it.midi == 72 }
        val left = timeline.notes.first { it.midi == 48 }
        assertEquals(Hand.RIGHT, right.hand)
        assertEquals(Hand.LEFT, left.hand)
        // 同时发声的两个音应该落在同一时刻
        assertEquals(right.startMs, left.startMs)
    }

    @Test
    fun `非整拍时值用连音线拆开`() {
        // 5/16 拍：480ppq 下是 600 tick，量化成 5 个十六分单位，需拆成 4 + 1
        val bytes =
            MidiBuilder()
                .track {
                    tempo(0, 120)
                    noteOn(0, 0, 60)
                    noteOff(600, 0, 60)
                    endOfTrack(0)
                }.build()
        val timeline =
            MusicXmlParser()
                .parseString(MidiToMusicXml.convert(MidiParser.parse(bytes).getOrFail(), "碎拍").getOrFail().xml)
                .getOrFail()
        assertEquals(2, timeline.notes.size)
        assertEquals(0L, timeline.notes[0].startMs)
        assertEquals(500L, timeline.notes[0].durationMs)
        assertEquals(500L, timeline.notes[1].startMs)
        assertEquals(125L, timeline.notes[1].durationMs)
        assertEquals(625L, timeline.durationMs)
    }

    @Test
    fun `同谱表重叠的音符计入丢弃数`() {
        // 60 从 0 响到 960 tick，62 在 240 进来：同一谱表里放不下，
        // 必须计数上报，而不是静默少一个音。
        val bytes =
            MidiBuilder()
                .track {
                    tempo(0, 120)
                    noteOn(0, 0, 60)
                    noteOn(240, 0, 62)
                    noteOff(240, 0, 62)
                    noteOff(480, 0, 60)
                    endOfTrack(0)
                }.build()

        val converted = MidiToMusicXml.convert(MidiParser.parse(bytes).getOrFail(), "重叠").getOrFail()

        assertEquals(1, converted.droppedNotes)
        assertEquals(
            1,
            MusicXmlParser()
                .parseString(converted.xml)
                .getOrFail()
                .notes.size,
        )
    }

    @Test
    fun `没有重叠时丢弃数为零`() {
        val converted = MidiToMusicXml.convert(MidiParser.parse(fourNotes()).getOrFail(), "练习曲").getOrFail()

        assertEquals(0, converted.droppedNotes)
    }

    @Test
    fun `音高超出可表示范围时拒绝转换`() {
        val bytes =
            MidiBuilder()
                .track {
                    tempo(0, 120)
                    noteOn(0, 0, 6)
                    noteOff(480, 0, 6)
                    endOfTrack(0)
                }.build()

        // 越界一律拒绝，不钳制到最近的合法音高——被改过的谱面比导不进来更糟。
        assertEquals(
            AppError.Parse(ParseReason.OutOfRange("音高", "6", "12 到 120")),
            MidiToMusicXml.convert(MidiParser.parse(bytes).getOrFail(), "越界").failureOrFail(),
        )
    }

    @Test
    fun `速度超出可表示范围时拒绝转换`() {
        val bytes =
            MidiBuilder()
                .track {
                    tempo(0, 400)
                    noteOn(0, 0, 60)
                    noteOff(480, 0, 60)
                    endOfTrack(0)
                }.build()

        assertEquals(
            AppError.Parse(ParseReason.OutOfRange("速度", "400", "20 到 300")),
            MidiToMusicXml.convert(MidiParser.parse(bytes).getOrFail(), "太快").failureOrFail(),
        )
    }

    @Test
    fun `空 MIDI 报没有音符`() {
        val bytes =
            MidiBuilder()
                .track {
                    tempo(0, 120)
                    endOfTrack(0)
                }.build()

        // 与 MusicXML 保持一致：文件合法但没有音符是解析失败，不是「成功的空结果」
        assertEquals(
            AppError.Parse(ParseReason.Midi.NoNote),
            MidiParser.parse(bytes).failureOrFail(),
        )
    }
}

// ---------------------------------------------------------------- 字节写入工具

private fun ByteArrayOutputStream.int16(v: Int) {
    write((v shr 8) and 0xFF)
    write(v and 0xFF)
}

private fun ByteArrayOutputStream.int32(v: Int) {
    int16((v shr 16) and 0xFFFF)
    int16(v and 0xFFFF)
}

private fun ByteArrayOutputStream.delta(v: Int) {
    var value = v
    val stack = ArrayDeque<Byte>()
    stack.addFirst((value and 0x7F).toByte())
    value = value shr 7
    while (value > 0) {
        stack.addFirst(((value and 0x7F) or 0x80).toByte())
        value = value shr 7
    }
    for (b in stack) write(b.toInt())
}

private fun ByteArrayOutputStream.noteOn(
    at: Int,
    ch: Int,
    pitch: Int,
    vel: Int = 64,
) {
    delta(at)
    write(0x90 or ch)
    write(pitch)
    write(vel)
}

private fun ByteArrayOutputStream.noteOff(
    at: Int,
    ch: Int,
    pitch: Int,
) {
    delta(at)
    write(0x80 or ch)
    write(pitch)
    write(64)
}

private fun ByteArrayOutputStream.tempo(
    at: Int,
    bpm: Int,
) {
    delta(at)
    write(0xFF)
    write(0x51)
    write(3)
    val us = 60_000_000 / bpm
    write((us shr 16) and 0xFF)
    write((us shr 8) and 0xFF)
    write(us and 0xFF)
}

private fun ByteArrayOutputStream.timeSig(
    at: Int,
    beats: Int,
    beatType: Int,
) {
    delta(at)
    write(0xFF)
    write(0x58)
    write(4)
    write(beats)
    var exponent = 0
    var value = beatType
    while (value > 1) {
        value /= 2
        exponent++
    }
    write(exponent) // MIDI 里存的是分母的以 2 为底的指数
    write(24)
    write(8)
}

private fun ByteArrayOutputStream.trackName(
    at: Int,
    name: String,
) {
    val data = name.toByteArray(Charsets.UTF_8)
    delta(at)
    write(0xFF)
    write(0x03)
    write(data.size)
    write(data)
}

private fun ByteArrayOutputStream.endOfTrack(at: Int) {
    delta(at)
    write(0xFF)
    write(0x2F)
    write(0)
}
