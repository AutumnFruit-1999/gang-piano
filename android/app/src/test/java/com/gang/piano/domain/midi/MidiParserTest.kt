package com.gang.piano.domain.midi

import com.gang.piano.domain.AppError
import com.gang.piano.domain.ParseReason
import com.gang.piano.domain.failureOrFail
import com.gang.piano.domain.getOrFail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

/**
 * [MidiParser] 的文件头校验、轨道遍历与单个事件解释。
 *
 * MIDI 是用户从网上随手下的文件，格式错误是常态而不是例外。每一条错误分支
 * 都要有测试盯着：解析器一旦改成「遇到不认识的东西就跳过」，坏文件会被
 * 静默读成一份缺音的谱，用户只会觉得谱子本身不对。
 */
class MidiParserTest {
    // ---------------------------------------------------------------- 文件头

    @Test
    fun `头部长度小于 6 时拒绝`() {
        val bytes = header(length = 4)

        assertEquals(
            AppError.Parse(ParseReason.Midi.BadHeaderLength(4)),
            MidiParser.parse(bytes).failureOrFail(),
        )
    }

    @Test
    fun `头部长度大于 6 时多余的字节被跳过`() {
        // 有些写文件工具会在头部塞额外字段，长度声明了就要按声明跳过
        val bytes =
            header(length = 10) +
                track {
                    noteOn(0, 0, 60)
                    noteOff(480, 0, 60)
                    endOfTrack(0)
                }

        assertEquals(
            1,
            MidiParser
                .parse(bytes)
                .getOrFail()
                .notes.size,
        )
    }

    @Test
    fun `format 2 不支持`() {
        val bytes =
            header(format = 2) +
                track {
                    noteOn(0, 0, 60)
                    noteOff(480, 0, 60)
                    endOfTrack(0)
                }

        assertEquals(
            AppError.Parse(ParseReason.Midi.Format2Unsupported),
            MidiParser.parse(bytes).failureOrFail(),
        )
    }

    @Test
    fun `SMPTE 时间格式不支持`() {
        // 最高位为 1 表示 SMPTE；这里声明每帧 40 tick、每秒 25 帧
        val bytes =
            header(division = 0xE728) +
                track {
                    noteOn(0, 0, 60)
                    noteOff(480, 0, 60)
                    endOfTrack(0)
                }

        assertEquals(
            AppError.Parse(ParseReason.Midi.SmpteUnsupported),
            MidiParser.parse(bytes).failureOrFail(),
        )
    }

    @Test
    fun `时间分辨率为 0 时拒绝`() {
        val bytes =
            header(division = 0) +
                track {
                    noteOn(0, 0, 60)
                    noteOff(480, 0, 60)
                    endOfTrack(0)
                }

        assertEquals(
            AppError.Parse(ParseReason.Midi.BadDivision(0)),
            MidiParser.parse(bytes).failureOrFail(),
        )
    }

    @Test
    fun `头部之后没有轨道数据时按没有音符处理`() {
        assertEquals(
            AppError.Parse(ParseReason.Midi.NoNote),
            MidiParser.parse(header()).failureOrFail(),
        )
    }

    // ---------------------------------------------------------------- 轨道

    @Test
    fun `轨道长度超过剩余数据时拒绝`() {
        val out = ByteArrayOutputStream()
        out.write("MTrk".toByteArray(Charsets.US_ASCII))
        out.int32(9999)
        out.write(byteArrayOf(0, 0, 0))

        assertEquals(
            AppError.Parse(ParseReason.Midi.BadTrackLength),
            MidiParser.parse(header() + out.toByteArray()).failureOrFail(),
        )
    }

    @Test
    fun `轨道长度为负时拒绝`() {
        val out = ByteArrayOutputStream()
        out.write("MTrk".toByteArray(Charsets.US_ASCII))
        out.int32(-1)
        out.write(byteArrayOf(0, 0, 0))

        assertEquals(
            AppError.Parse(ParseReason.Midi.BadTrackLength),
            MidiParser.parse(header() + out.toByteArray()).failureOrFail(),
        )
    }

    @Test
    fun `不是 MTrk 的块被整块跳过`() {
        val foreign = chunk("Xyzw", byteArrayOf(1, 2, 3, 4))
        val real =
            track {
                noteOn(0, 0, 60)
                noteOff(480, 0, 60)
                endOfTrack(0)
            }

        val song = MidiParser.parse(header(trackCount = 2) + foreign + real).getOrFail()

        assertEquals(1, song.notes.size)
    }

    @Test
    fun `音符数量超过上限时拒绝`() {
        val out = ByteArrayOutputStream()
        // 上限 20000，写 20001 个音才会越线
        repeat(MAX_NOTES + 1) {
            out.delta(0)
            out.write(0x90)
            out.write(60)
            out.write(64)
            out.delta(0)
            out.write(0x80)
            out.write(60)
            out.write(64)
        }

        assertEquals(
            AppError.Parse(ParseReason.Midi.TooManyNotes(MAX_NOTES)),
            MidiParser.parse(header() + chunk("MTrk", out.toByteArray())).failureOrFail(),
        )
    }

    @Test
    fun `多条轨道合并速度拍号与曲名`() {
        val first =
            track {
                tempo(0, 90)
                timeSig(0, 3, 4)
                trackName(0, "第一轨")
                noteOn(0, 0, 60)
                noteOff(480, 0, 60)
                endOfTrack(0)
            }
        // 第二条轨道故意不带速度、拍号和曲名：后写的轨道不能把前面的覆盖成默认值
        val second =
            track {
                noteOn(0, 0, 64)
                noteOff(480, 0, 64)
                endOfTrack(0)
            }

        val song = MidiParser.parse(header(trackCount = 2) + first + second).getOrFail()

        assertEquals(90.0, song.bpm, 0.01)
        assertEquals(3, song.beatsPerMeasure)
        assertEquals(4, song.beatType)
        assertEquals("第一轨", song.trackName)
        assertEquals(listOf(60, 64), song.notes.map { it.midi })
        // 轨道号记下来，后面按轨做调试时用得上
        assertEquals(listOf(0, 1), song.notes.map { it.track })
        assertEquals(listOf(0, 0), song.notes.map { it.channel })
    }

    @Test
    fun `后一条轨道有曲名时不会覆盖先到的曲名`() {
        val first =
            track {
                trackName(0, "先")
                noteOn(0, 0, 60)
                noteOff(480, 0, 60)
                endOfTrack(0)
            }
        val second =
            track {
                trackName(0, "后")
                noteOn(0, 0, 64)
                noteOff(480, 0, 64)
                endOfTrack(0)
            }

        assertEquals("先", MidiParser.parse(header(trackCount = 2) + first + second).getOrFail().trackName)
    }

    @Test
    fun `曲名只有空白时按没有曲名处理`() {
        val bytes =
            track {
                trackName(0, "   ")
                noteOn(0, 0, 60)
                noteOff(480, 0, 60)
                endOfTrack(0)
            }

        assertNull(MidiParser.parse(header() + bytes).getOrFail().trackName)
    }

    @Test
    fun `轨道最后一个事件只有时间差没有内容时正常收尾`() {
        val out = ByteArrayOutputStream()
        out.noteOn(0, 0, 60)
        out.noteOff(480, 0, 60)
        out.delta(120) // 之后没有事件了

        val song = MidiParser.parse(header() + chunk("MTrk", out.toByteArray())).getOrFail()

        assertEquals(1, song.notes.size)
        assertEquals(480L, song.notes[0].durationTick)
    }

    @Test
    fun `End of Track 之后的残留字节不影响下一条轨道`() {
        val first =
            track {
                noteOn(0, 0, 60)
                noteOff(480, 0, 60)
                endOfTrack(0)
                // 轨道长度覆盖到这里，但 End of Track 已经让解析提前收尾
                write(byteArrayOf(0x7F, 0x7F, 0x7F, 0x7F))
            }
        val second =
            track {
                noteOn(0, 0, 64)
                noteOff(480, 0, 64)
                endOfTrack(0)
            }

        val song = MidiParser.parse(header(trackCount = 2) + first + second).getOrFail()

        assertEquals(listOf(60, 64), song.notes.map { it.midi })
    }

    // ---------------------------------------------------------------- 音符

    @Test
    fun `没有 note off 的音按轨道末尾收掉`() {
        val out = ByteArrayOutputStream()
        out.noteOn(0, 0, 60)
        out.delta(960)

        val song = MidiParser.parse(header() + chunk("MTrk", out.toByteArray())).getOrFail()

        assertEquals(1, song.notes.size)
        assertEquals(960L, song.notes[0].durationTick)
    }

    @Test
    fun `没有 note off 且轨道立刻结束时时长至少一个 tick`() {
        val out = ByteArrayOutputStream()
        out.noteOn(0, 0, 60)

        val song = MidiParser.parse(header() + chunk("MTrk", out.toByteArray())).getOrFail()

        assertEquals(1L, song.notes[0].durationTick)
    }

    @Test
    fun `note off 对应的音高没有打开时被忽略`() {
        val out = ByteArrayOutputStream()
        out.noteOff(0, 0, 72) // 从没按下过
        out.noteOn(0, 0, 60)
        out.noteOff(480, 0, 60)
        out.endOfTrack(0)

        val song = MidiParser.parse(header() + chunk("MTrk", out.toByteArray())).getOrFail()

        assertEquals(listOf(60), song.notes.map { it.midi })
    }

    // ---------------------------------------------------------------- 事件

    @Test
    fun `事件缺少状态字节且没有 running status 时拒绝`() {
        val out = ByteArrayOutputStream()
        out.delta(0)
        out.write(60) // 数据字节，但不是状态字节

        assertEquals(
            AppError.Parse(ParseReason.Midi.MissingStatus),
            MidiParser.parse(header() + chunk("MTrk", out.toByteArray())).failureOrFail(),
        )
    }

    @Test
    fun `sysex 起止事件按声明长度跳过`() {
        val out = ByteArrayOutputStream()
        out.delta(0)
        out.write(0xF0)
        out.write(3)
        out.write(byteArrayOf(0x7E, 0x7F, 0x09))
        out.delta(0)
        out.write(0xF7)
        out.write(2)
        out.write(byteArrayOf(0x01, 0x02))
        out.noteOn(0, 0, 60)
        out.noteOff(480, 0, 60)
        out.endOfTrack(0)

        val song = MidiParser.parse(header() + chunk("MTrk", out.toByteArray())).getOrFail()

        assertEquals(listOf(60), song.notes.map { it.midi })
    }

    @Test
    fun `速度元事件长度不足时整段跳过并保持默认速度`() {
        val out = ByteArrayOutputStream()
        out.delta(0)
        out.write(0xFF)
        out.write(0x51)
        out.write(1) // 少于 3 字节，读不出微秒数
        out.write(0x7F)
        out.noteOn(0, 0, 60)
        out.noteOff(480, 0, 60)
        out.endOfTrack(0)

        val song = MidiParser.parse(header() + chunk("MTrk", out.toByteArray())).getOrFail()

        assertEquals(120.0, song.bpm, 0.01)
    }

    @Test
    fun `速度为 0 时保持默认速度`() {
        val out = ByteArrayOutputStream()
        out.delta(0)
        out.write(0xFF)
        out.write(0x51)
        out.write(3)
        out.write(0)
        out.write(0)
        out.write(0)
        out.noteOn(0, 0, 60)
        out.noteOff(480, 0, 60)
        out.endOfTrack(0)

        assertEquals(120.0, MidiParser.parse(header() + chunk("MTrk", out.toByteArray())).getOrFail().bpm, 0.01)
    }

    @Test
    fun `拍号元事件长度不足时整段跳过并保持默认拍号`() {
        val out = ByteArrayOutputStream()
        out.delta(0)
        out.write(0xFF)
        out.write(0x58)
        out.write(1) // 少于 2 字节，读不出分子分母
        out.write(0x03)
        out.noteOn(0, 0, 60)
        out.noteOff(480, 0, 60)
        out.endOfTrack(0)

        val song = MidiParser.parse(header() + chunk("MTrk", out.toByteArray())).getOrFail()

        assertEquals(4, song.beatsPerMeasure)
        assertEquals(4, song.beatType)
    }

    @Test
    fun `拍号分母以 2 的幂记录`() {
        val bytes =
            track {
                timeSig(0, 6, 8)
                noteOn(0, 0, 60)
                noteOff(480, 0, 60)
                endOfTrack(0)
            }

        val song = MidiParser.parse(header() + bytes).getOrFail()

        assertEquals(6, song.beatsPerMeasure)
        assertEquals(8, song.beatType)
    }

    @Test
    fun `不认识的元事件按声明长度跳过`() {
        val out = ByteArrayOutputStream()
        out.delta(0)
        out.write(0xFF)
        out.write(0x01) // 文本事件，练习谱用不上
        out.write(2)
        out.write("hi".toByteArray(Charsets.US_ASCII))
        out.noteOn(0, 0, 60)
        out.noteOff(480, 0, 60)
        out.endOfTrack(0)

        assertEquals(
            1,
            MidiParser
                .parse(header() + chunk("MTrk", out.toByteArray()))
                .getOrFail()
                .notes.size,
        )
    }

    @Test
    fun `复音触后控制变化与弯音事件被跳过`() {
        val out = ByteArrayOutputStream()
        // 每个事件带两个数据字节
        listOf(0xA0, 0xB0, 0xE0).forEach { status ->
            out.delta(0)
            out.write(status)
            out.write(0x01)
            out.write(0x02)
        }
        out.noteOn(0, 0, 60)
        out.noteOff(480, 0, 60)
        out.endOfTrack(0)

        assertEquals(
            1,
            MidiParser
                .parse(header() + chunk("MTrk", out.toByteArray()))
                .getOrFail()
                .notes.size,
        )
    }

    @Test
    fun `音色变化与通道触后事件只读一个数据字节`() {
        val out = ByteArrayOutputStream()
        listOf(0xC0, 0xD0).forEach { status ->
            out.delta(0)
            out.write(status)
            out.write(0x05)
        }
        out.noteOn(0, 0, 60)
        out.noteOff(480, 0, 60)
        out.endOfTrack(0)

        assertEquals(
            1,
            MidiParser
                .parse(header() + chunk("MTrk", out.toByteArray()))
                .getOrFail()
                .notes.size,
        )
    }

    @Test
    fun `不认识的状态字节报错而不是跳过`() {
        val out = ByteArrayOutputStream()
        out.delta(0)
        out.write(0xF1) // MIDI 时间码，练习谱用不上，但也不该被悄悄吞掉

        assertEquals(
            AppError.Parse(ParseReason.Midi.UnknownEvent(0xF1)),
            MidiParser.parse(header() + chunk("MTrk", out.toByteArray())).failureOrFail(),
        )
    }

    @Test
    fun `音符按起点与音高排序输出`() {
        val out = ByteArrayOutputStream()
        out.noteOn(0, 0, 64)
        out.noteOn(0, 0, 60)
        out.noteOff(480, 0, 64)
        out.noteOff(0, 0, 60)
        out.noteOn(0, 0, 65)
        out.noteOff(480, 0, 65)
        out.endOfTrack(0)

        val notes = MidiParser.parse(header() + chunk("MTrk", out.toByteArray())).getOrFail().notes

        // 同一时刻的音按音高排，顺序稳定，下游按位置画谱时不会来回抖
        assertEquals(listOf(0L to 60, 0L to 64, 480L to 65), notes.map { it.startTick to it.midi })
    }

    @Test
    fun `轨道数声明为 0 时仍然读第一条轨道`() {
        // 有的写文件工具会把轨道数写成 0，但轨道数据其实在
        val bytes =
            header(trackCount = 0) +
                track {
                    noteOn(0, 0, 60)
                    noteOff(480, 0, 60)
                    endOfTrack(0)
                }

        assertEquals(
            1,
            MidiParser
                .parse(bytes)
                .getOrFail()
                .notes.size,
        )
    }

    @Test
    fun `轨道数据提前结束时拒绝`() {
        val out = ByteArrayOutputStream()
        out.noteOn(0, 0, 60)
        // 轨道长度声明到这里为止，但末尾只剩一个带续位标志的变长整数首字节
        out.write(0x80)

        assertEquals(
            AppError.Parse(ParseReason.Midi.Truncated),
            MidiParser.parse(header() + chunk("MTrk", out.toByteArray())).failureOrFail(),
        )
    }

    @Test
    fun `结果里的每个字段都读得到`() {
        val bytes =
            track {
                tempo(0, 120)
                timeSig(0, 4, 4)
                trackName(0, "字段")
                noteOn(0, 0, 60)
                noteOff(480, 0, 60)
                endOfTrack(0)
            }
        val song = MidiParser.parse(header() + bytes).getOrFail()

        assertEquals(480, song.ppq)
        assertEquals(120.0, song.bpm, 0.01)
        assertEquals(4, song.beatsPerMeasure)
        assertEquals(4, song.beatType)
        assertEquals("字段", song.trackName)
        assertTrue(song.notes.isNotEmpty())
    }

    private companion object {
        /** 与 [MidiParser] 内部上限一致；写测试时不想把它暴露成 public。 */
        private const val MAX_NOTES = 20_000
    }
}

// ---------------------------------------------------------------- 字节写入工具

private fun header(
    format: Int = 1,
    trackCount: Int = 1,
    division: Int = 480,
    length: Int = 6,
): ByteArray {
    val out = ByteArrayOutputStream()
    out.write("MThd".toByteArray(Charsets.US_ASCII))
    out.int32(length)
    out.int16(format)
    out.int16(trackCount)
    out.int16(division)
    // 声明的长度大于 6 时，解析器会按声明跳过；这里补够字节让跳过成立
    repeat(length - 6) { out.write(0) }
    return out.toByteArray()
}

private fun chunk(
    id: String,
    body: ByteArray,
): ByteArray {
    val out = ByteArrayOutputStream()
    out.write(id.toByteArray(Charsets.US_ASCII))
    out.int32(body.size)
    out.write(body)
    return out.toByteArray()
}

private fun track(block: ByteArrayOutputStream.() -> Unit): ByteArray {
    val out = ByteArrayOutputStream()
    out.block()
    return chunk("MTrk", out.toByteArray())
}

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
    write(exponent) // MIDI 里存的是分母以 2 为底的指数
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
