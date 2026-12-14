package com.gang.piano.domain

/** MIDI 解析失败。message 直接展示给用户，必须说清是哪一类问题。 */
class MidiException(
    message: String,
) : Exception(message)

/** 一个原始 MIDI 音符，时间用 tick 表示，还没量化。 */
data class MidiNote(
    val midi: Int,
    val startTick: Long,
    val durationTick: Long,
    val channel: Int,
    val track: Int,
)

data class MidiSong(
    val ppq: Int,
    val notes: List<MidiNote>,
    val bpm: Double,
    val beatsPerMeasure: Int,
    val beatType: Int,
    val trackName: String?,
)

/**
 * 标准 MIDI 文件（SMF）解析，只取做练习谱需要的东西：
 * 音符、速度、拍号、曲名。音色、力度、控制器一律丢弃。
 */
object MidiParser {
    private const val MAX_NOTES = 20_000
    private const val PERCUSSION_CHANNEL = 9

    fun parse(bytes: ByteArray): MidiSong {
        val reader = Reader(bytes)
        val magic = reader.ascii(4)
        if (magic != "MThd") throw MidiException("不是 MIDI 文件（缺少 MThd 头）")

        val headerLen = reader.int32()
        if (headerLen < 6) throw MidiException("MIDI 头部长度异常：$headerLen")
        val format = reader.int16()
        if (format == 2) throw MidiException("不支持 MIDI format 2（多序列）")
        val trackCount = reader.int16()
        val division = reader.int16()
        if (division and 0x8000 != 0) {
            throw MidiException("不支持 SMPTE 时间格式的 MIDI，请导出为每拍脉冲数（PPQ）格式")
        }
        if (division <= 0) throw MidiException("MIDI 时间分辨率异常：$division")
        reader.skip(headerLen - 6)

        val notes = mutableListOf<MidiNote>()
        var bpm = 120.0
        var beats = 4
        var beatType = 4
        var name: String? = null
        var trackIndex = 0

        while (reader.remaining >= 8 && trackIndex < maxOf(trackCount, 1)) {
            val id = reader.ascii(4)
            val len = reader.int32()
            if (len < 0 || len > reader.remaining) throw MidiException("MIDI 轨道长度异常，文件可能已损坏")
            if (id != "MTrk") {
                reader.skip(len)
                continue
            }
            val end = reader.position + len
            var tick = 0L
            var running = 0
            val open = mutableMapOf<Int, Long>() // 音高 → 起点 tick（同轨内同音高只认一个）
            var trackName: String? = null

            while (reader.position < end) {
                tick += reader.vlq()
                if (reader.position >= end) break
                var status = reader.peek()
                if (status and 0x80 != 0) {
                    reader.skip(1)
                } else {
                    if (running == 0) throw MidiException("MIDI 事件缺少状态字节，文件可能已损坏")
                    status = running
                }

                when {
                    status == 0xFF -> {
                        val type = reader.u8()
                        val length = reader.vlq()
                        when (type) {
                            0x51 ->
                                if (length >= 3) {
                                    val us = (reader.u8() shl 16) or (reader.u8() shl 8) or reader.u8()
                                    reader.skip(length - 3)
                                    if (us > 0) bpm = 60_000_000.0 / us
                                } else {
                                    reader.skip(length)
                                }

                            0x58 ->
                                if (length >= 2) {
                                    val b = reader.u8()
                                    val e = reader.u8()
                                    reader.skip(length - 2)
                                    if (b in 1..32) beats = b
                                    if (e in 0..6) beatType = 1 shl e
                                } else {
                                    reader.skip(length)
                                }

                            0x03 -> {
                                val data = reader.bytes(length)
                                trackName = String(data, Charsets.UTF_8).trim().ifEmpty { null }
                            }

                            0x2F -> {
                                reader.skip(length)
                                break
                            }

                            else -> reader.skip(length)
                        }
                    }

                    status == 0xF0 || status == 0xF7 -> reader.skip(reader.vlq())

                    status and 0xF0 == 0x80 -> {
                        running = status
                        val pitch = reader.u8()
                        reader.u8()
                        closeNote(open, notes, pitch, tick, trackIndex)
                    }

                    status and 0xF0 == 0x90 -> {
                        running = status
                        val pitch = reader.u8()
                        val velocity = reader.u8()
                        val channel = status and 0x0F
                        if (channel == PERCUSSION_CHANNEL) continue
                        if (velocity == 0) {
                            closeNote(open, notes, pitch, tick, trackIndex)
                        } else {
                            open[pitch] = tick
                        }
                    }

                    status and 0xF0 == 0xA0 || status and 0xF0 == 0xB0 || status and 0xF0 == 0xE0 -> {
                        running = status
                        reader.skip(2)
                    }

                    status and 0xF0 == 0xC0 || status and 0xF0 == 0xD0 -> {
                        running = status
                        reader.skip(1)
                    }

                    else -> throw MidiException("不认识的 MIDI 事件：0x%02X".format(status))
                }

                if (notes.size > MAX_NOTES) {
                    throw MidiException("MIDI 音符太多（超过 $MAX_NOTES 个），暂不支持")
                }
            }

            // 没有 note off 的音：按轨道末尾收掉，别丢
            for ((pitch, start) in open) {
                notes.add(
                    MidiNote(
                        midi = pitch,
                        startTick = start,
                        durationTick = maxOf(1L, tick - start),
                        channel = 0,
                        track = trackIndex,
                    ),
                )
            }
            if (name == null) name = trackName
            reader.position = end
            trackIndex++
        }

        if (notes.isEmpty()) {
            return MidiSong(division, emptyList(), bpm, beats, beatType, name)
        }
        return MidiSong(
            ppq = division,
            notes = notes.sortedWith(compareBy({ it.startTick }, { it.midi })),
            bpm = bpm,
            beatsPerMeasure = beats,
            beatType = beatType,
            trackName = name,
        )
    }

    private fun closeNote(
        open: MutableMap<Int, Long>,
        notes: MutableList<MidiNote>,
        pitch: Int,
        tick: Long,
        track: Int,
    ) {
        val start = open.remove(pitch) ?: return
        notes.add(
            MidiNote(
                midi = pitch,
                startTick = start,
                durationTick = maxOf(1L, tick - start),
                channel = 0,
                track = track,
            ),
        )
    }

    /** 顺序读取字节的小工具，越界统一抛 MidiException。 */
    private class Reader(
        private val data: ByteArray,
    ) {
        var position = 0
            set(value) {
                field = value.coerceIn(0, data.size)
            }

        val remaining: Int get() = data.size - position

        fun peek(): Int {
            if (remaining < 1) throw MidiException("MIDI 文件提前结束")
            return data[position].toInt() and 0xFF
        }

        fun skip(count: Int) {
            if (count < 0 || count > remaining) throw MidiException("MIDI 文件提前结束")
            position += count
        }

        fun u8(): Int {
            if (remaining < 1) throw MidiException("MIDI 文件提前结束")
            return (data[position++].toInt() and 0xFF)
        }

        fun bytes(count: Int): ByteArray {
            if (count < 0 || count > remaining) throw MidiException("MIDI 文件提前结束")
            val out = data.copyOfRange(position, position + count)
            position += count
            return out
        }

        fun ascii(count: Int): String = String(bytes(count), Charsets.US_ASCII)

        fun int16(): Int = (u8() shl 8) or u8()

        fun int32(): Int = (int16() shl 16) or int16()

        fun vlq(): Int {
            var value = 0
            var count = 0
            while (true) {
                val b = u8()
                value = (value shl 7) or (b and 0x7F)
                count++
                if (b and 0x80 == 0) break
                if (count > 4) throw MidiException("MIDI 变长整数异常")
            }
            return value
        }
    }
}
