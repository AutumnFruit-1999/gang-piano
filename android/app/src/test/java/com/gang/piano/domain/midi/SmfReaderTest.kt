package com.gang.piano.domain.midi

import com.gang.piano.domain.ParseReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SmfReaderTest {
    private fun reasonOf(block: () -> Unit): ParseReason.Midi =
        assertThrows(MidiReadException::class.java) { block() }.reason

    @Test
    fun `顺序读取基本类型`() {
        val reader = SmfReader(byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07))

        assertEquals(0x01, reader.peek())
        assertEquals(0, reader.position)
        assertEquals(7, reader.remaining)

        assertEquals(0x01, reader.u8())
        assertEquals(0x0203, reader.int16())
        assertEquals(0x04050607, reader.int32())
        assertEquals(0, reader.remaining)
    }

    @Test
    fun `负字节按无符号读`() {
        val reader = SmfReader(byteArrayOf(0xFF.toByte()))
        assertEquals(255, reader.u8())
    }

    @Test
    fun `ascii 与 bytes`() {
        val reader = SmfReader("MThd".toByteArray(Charsets.US_ASCII))

        assertEquals("MThd", reader.ascii(4))
        assertEquals(0, reader.remaining)
    }

    @Test
    fun `skip 与 seekTo`() {
        val reader = SmfReader(byteArrayOf(1, 2, 3, 4, 5))

        reader.skip(2)
        assertEquals(2, reader.position)

        reader.seekTo(4)
        assertEquals(4, reader.position)

        // 目标越界时夹到数据范围内，轨道收尾靠它保证不会读到下一条轨道去
        reader.seekTo(99)
        assertEquals(5, reader.position)
        reader.seekTo(-1)
        assertEquals(0, reader.position)
    }

    @Test
    fun `变长整数`() {
        assertEquals(0, SmfReader(byteArrayOf(0x00)).vlq())
        assertEquals(127, SmfReader(byteArrayOf(0x7F)).vlq())
        assertEquals(128, SmfReader(byteArrayOf(0x81.toByte(), 0x00)).vlq())
        assertEquals(16383, SmfReader(byteArrayOf(0xFF.toByte(), 0x7F)).vlq())
    }

    @Test
    fun `变长整数超过四字节报错`() {
        val reader =
            SmfReader(
                byteArrayOf(
                    0x81.toByte(),
                    0x81.toByte(),
                    0x81.toByte(),
                    0x81.toByte(),
                    0x81.toByte(),
                    0x00,
                ),
            )

        assertEquals(ParseReason.Midi.BadVariableLength, reasonOf { reader.vlq() })
    }

    @Test
    fun `数据用完时报截断`() {
        assertEquals(ParseReason.Midi.Truncated, reasonOf { SmfReader(byteArrayOf()).peek() })
        assertEquals(ParseReason.Midi.Truncated, reasonOf { SmfReader(byteArrayOf()).u8() })
        assertEquals(ParseReason.Midi.Truncated, reasonOf { SmfReader(byteArrayOf()).bytes(1) })
    }

    @Test
    fun `skip 与 bytes 的长度不合法时报截断`() {
        val reader = SmfReader(byteArrayOf(1, 2, 3))

        assertEquals(ParseReason.Midi.Truncated, reasonOf { reader.skip(-1) })
        assertEquals(ParseReason.Midi.Truncated, reasonOf { reader.skip(4) })
        assertEquals(ParseReason.Midi.Truncated, reasonOf { reader.bytes(-1) })
        assertEquals(ParseReason.Midi.Truncated, reasonOf { reader.bytes(4) })
    }
}
