package com.gang.piano.domain.midi

import com.gang.piano.domain.ParseReason

/**
 * 读取 MIDI 字节流时遇到的格式错误。
 *
 * 这是 [SmfReader] 的内部信号，不对外暴露：[MidiParser] 在最外层把它转成
 * `Outcome.Failure`。让读取器逐字节返回 `Outcome` 会把每一步都裹成两层，
 * 反而看不清格式校验本身。
 */
internal class MidiReadException(
    val reason: ParseReason.Midi,
) : Exception(reason.toString())

/**
 * 顺序读取标准 MIDI 文件字节的小工具。
 *
 * 只管「下一个字节是什么」，不做任何格式解释。越界一律抛 [MidiReadException]。
 */
internal class SmfReader(
    private val data: ByteArray,
) {
    var position: Int = 0
        private set

    val remaining: Int get() = data.size - position

    fun peek(): Int {
        if (remaining < 1) throw MidiReadException(ParseReason.Midi.Truncated)
        return data[position].toInt() and BYTE_MASK
    }

    fun skip(count: Int) {
        if (count < 0 || count > remaining) throw MidiReadException(ParseReason.Midi.Truncated)
        position += count
    }

    fun u8(): Int {
        if (remaining < 1) throw MidiReadException(ParseReason.Midi.Truncated)
        return data[position++].toInt() and BYTE_MASK
    }

    fun bytes(count: Int): ByteArray {
        if (count < 0 || count > remaining) throw MidiReadException(ParseReason.Midi.Truncated)
        val out = data.copyOfRange(position, position + count)
        position += count
        return out
    }

    fun ascii(count: Int): String = String(bytes(count), Charsets.US_ASCII)

    fun int16(): Int = (u8() shl BYTE_BITS) or u8()

    fun int32(): Int = (int16() shl SHORT_BITS) or int16()

    /** 变长整数：每字节低 7 位是数据，最高位表示后面还有字节，最多 4 字节。 */
    fun vlq(): Int {
        var value = 0
        var count = 0
        while (true) {
            val b = u8()
            value = (value shl VLQ_SHIFT) or (b and VLQ_DATA_MASK)
            count++
            if (b and VLQ_CONTINUE_FLAG == 0) break
            if (count > VLQ_MAX_BYTES) throw MidiReadException(ParseReason.Midi.BadVariableLength)
        }
        return value
    }

    /** 跳到指定位置（轨道解析收尾时用）。 */
    fun seekTo(target: Int) {
        position = target.coerceIn(0, data.size)
    }

    private companion object {
        private const val BYTE_MASK = 0xFF
        private const val BYTE_BITS = 8
        private const val SHORT_BITS = 16
        private const val VLQ_DATA_MASK = 0x7F
        private const val VLQ_CONTINUE_FLAG = 0x80
        private const val VLQ_SHIFT = 7
        private const val VLQ_MAX_BYTES = 4
    }
}
