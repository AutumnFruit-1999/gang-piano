package com.gang.piano.domain.midi

import com.gang.piano.domain.AppError
import com.gang.piano.domain.Outcome
import com.gang.piano.domain.ParseReason

/**
 * 标准 MIDI 文件（SMF）解析，只取做练习谱需要的东西：
 * 音符、速度、拍号、曲名。音色、力度、控制器一律丢弃。
 *
 * 三层：文件头 → 轨道 → 单个事件。字节读取交给 [SmfReader]，
 * 事件解释按类型分成 [readMetaEvent] 与 [readChannelEvent]。
 */
object MidiParser {
    fun parse(bytes: ByteArray): Outcome<MidiSong> =
        try {
            Outcome.Success(read(bytes))
        } catch (e: MidiReadException) {
            Outcome.Failure(AppError.Parse(e.reason))
        }

    private fun read(bytes: ByteArray): MidiSong {
        val reader = SmfReader(bytes)
        val header = readHeader(reader)
        val merged = readTracks(reader, header)

        // 与 MusicXML 保持一致：文件合法但没有音符，同样是解析失败，
        // 而不是返回一个空壳让每个调用方各自判断。
        if (merged.notes.isEmpty()) throw MidiReadException(ParseReason.Midi.NoNote)

        return MidiSong(
            ppq = header.division,
            notes = merged.notes.sortedWith(compareBy({ it.startTick }, { it.midi })),
            bpm = merged.bpm,
            beatsPerMeasure = merged.beats,
            beatType = merged.beatType,
            trackName = merged.name,
        )
    }

    // ------------------------------------------------------------------ 文件头

    private fun readHeader(reader: SmfReader): Header {
        val headerLength = readMagicAndLength(reader)
        val format = reader.int16()
        if (format == FORMAT_2) throw MidiReadException(ParseReason.Midi.Format2Unsupported)

        val trackCount = reader.int16()
        val division = reader.int16()
        val header = headerOf(division, trackCount)
        reader.skip(headerLength - MIN_HEADER_LENGTH)
        return header
    }

    /** 校验 `MThd` 与头部长度，返回头部长度。 */
    private fun readMagicAndLength(reader: SmfReader): Int {
        if (reader.ascii(MAGIC_LENGTH) != HEADER_MAGIC) {
            throw MidiReadException(ParseReason.Midi.NotMidiFile)
        }
        val length = reader.int32()
        if (length < MIN_HEADER_LENGTH) {
            throw MidiReadException(ParseReason.Midi.BadHeaderLength(length))
        }
        return length
    }

    private fun headerOf(
        division: Int,
        trackCount: Int,
    ): Header {
        if (division and SMPTE_FLAG != 0) throw MidiReadException(ParseReason.Midi.SmpteUnsupported)
        if (division <= 0) throw MidiReadException(ParseReason.Midi.BadDivision(division))
        return Header(trackCount, division)
    }

    // ------------------------------------------------------------------ 轨道

    private fun readTracks(
        reader: SmfReader,
        header: Header,
    ): Merged {
        val notes = mutableListOf<MidiNote>()
        var bpm = DEFAULT_BPM
        var beats = 4
        var beatType = 4
        var name: String? = null
        var trackIndex = 0

        while (reader.remaining >= MIN_TRACK_HEADER_BYTES &&
            trackIndex < maxOf(header.trackCount, 1)
        ) {
            val id = reader.ascii(MAGIC_LENGTH)
            val length = reader.int32()
            if (length < 0 || length > reader.remaining) {
                throw MidiReadException(ParseReason.Midi.BadTrackLength)
            }
            if (id != TRACK_MAGIC) {
                reader.skip(length)
                continue
            }

            val track = readTrack(reader, reader.position + length, trackIndex)
            notes.addAll(track.notes)
            track.bpm?.let { bpm = it }
            track.beats?.let { beats = it }
            track.beatType?.let { beatType = it }
            if (name == null) name = track.name

            if (notes.size > MAX_NOTES) {
                throw MidiReadException(ParseReason.Midi.TooManyNotes(MAX_NOTES))
            }
            trackIndex++
        }

        return Merged(notes, bpm, beats, beatType, name)
    }

    /** 读一条轨道，直到 [end] 位置或遇到 End of Track。 */
    private fun readTrack(
        reader: SmfReader,
        end: Int,
        trackIndex: Int,
    ): Track {
        val state = TrackState()
        while (reader.position < end) {
            state.tick += reader.vlq()
            if (reader.position >= end) break
            val status = readStatus(reader, state)
            if (readEvent(reader, status, state, trackIndex)) break
        }
        state.closeDanglingNotes(trackIndex)

        // 遇到 End of Track 会提前结束，轨道剩余的字节必须跳过，
        // 否则下一条轨道的起点就错了。
        reader.seekTo(end)
        return state.toTrack()
    }

    /** 读状态字节；没有就沿用 running status。 */
    private fun readStatus(
        reader: SmfReader,
        state: TrackState,
    ): Int {
        val peeked = reader.peek()
        if (peeked and STATUS_FLAG != 0) {
            reader.skip(1)
            return peeked
        }
        if (state.running == 0) throw MidiReadException(ParseReason.Midi.MissingStatus)
        return state.running
    }

    /** 读一个事件。返回 true 表示遇到了 End of Track。 */
    private fun readEvent(
        reader: SmfReader,
        status: Int,
        state: TrackState,
        trackIndex: Int,
    ): Boolean =
        when {
            status == META_EVENT -> readMetaEvent(reader, state)
            status == SYSEX_START || status == SYSEX_END -> {
                reader.skip(reader.vlq())
                false
            }

            else -> readChannelEvent(reader, status, state, trackIndex)
        }

    private fun readMetaEvent(
        reader: SmfReader,
        state: TrackState,
    ): Boolean {
        val type = reader.u8()
        val length = reader.vlq()
        return when (type) {
            META_TEMPO -> {
                if (length >= TEMPO_BYTES) {
                    val micros = (reader.u8() shl 16) or (reader.u8() shl 8) or reader.u8()
                    reader.skip(length - TEMPO_BYTES)
                    if (micros > 0) state.bpm = MICROS_PER_MINUTE / micros
                } else {
                    reader.skip(length)
                }
                false
            }

            META_TIME_SIGNATURE -> {
                if (length >= TIME_SIGNATURE_BYTES) {
                    val numerator = reader.u8()
                    val denominator = reader.u8()
                    reader.skip(length - TIME_SIGNATURE_BYTES)
                    if (numerator !in MIN_BEATS..MAX_BEATS) {
                        throw MidiReadException(
                            ParseReason.OutOfRange("拍号分子", numerator.toString(), "$MIN_BEATS 到 $MAX_BEATS"),
                        )
                    }
                    if (denominator !in 0..MAX_BEAT_EXPONENT) {
                        throw MidiReadException(
                            ParseReason.OutOfRange("拍号分母指数", denominator.toString(), "0 到 $MAX_BEAT_EXPONENT"),
                        )
                    }
                    state.beats = numerator
                    state.beatType = 1 shl denominator
                } else {
                    reader.skip(length)
                }
                false
            }

            META_TRACK_NAME -> {
                val data = reader.bytes(length)
                state.name = String(data, Charsets.UTF_8).trim().ifEmpty { null }
                false
            }

            META_END_OF_TRACK -> {
                reader.skip(length)
                true
            }

            else -> {
                reader.skip(length)
                false
            }
        }
    }

    private fun readChannelEvent(
        reader: SmfReader,
        status: Int,
        state: TrackState,
        trackIndex: Int,
    ): Boolean {
        val kind = status and HIGH_NIBBLE
        return when (kind) {
            NOTE_OFF -> {
                state.running = status
                val pitch = reader.u8()
                reader.u8()
                state.closeNote(pitch, trackIndex)
                false
            }

            NOTE_ON -> {
                state.running = status
                val pitch = reader.u8()
                val velocity = reader.u8()
                if (status and CHANNEL_MASK != PERCUSSION_CHANNEL) {
                    // velocity 0 视为松开，很多 MIDI 用它代替 note off
                    if (velocity == 0) state.closeNote(pitch, trackIndex) else state.openNote(pitch)
                }
                false
            }

            POLYPHONIC_AFTERTOUCH, CONTROL_CHANGE, PITCH_BEND -> {
                state.running = status
                reader.skip(2)
                false
            }

            PROGRAM_CHANGE, CHANNEL_AFTERTOUCH -> {
                state.running = status
                reader.skip(1)
                false
            }

            else -> throw MidiReadException(ParseReason.Midi.UnknownEvent(status))
        }
    }

    // ------------------------------------------------------------------ 状态与数据

    /** 一条轨道解析过程中的可变状态。 */
    private class TrackState {
        var tick: Long = 0L
        var running: Int = 0
        var bpm: Double? = null
        var beats: Int? = null
        var beatType: Int? = null
        var name: String? = null

        val notes = mutableListOf<MidiNote>()

        /** 音高 → 起点 tick。同轨内同音高只认一个。 */
        private val open = mutableMapOf<Int, Long>()

        fun openNote(pitch: Int) {
            open[pitch] = tick
        }

        fun closeNote(
            pitch: Int,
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

        /** 没有 note off 的音按轨道末尾收掉，别丢。 */
        fun closeDanglingNotes(track: Int) {
            for ((pitch, start) in open) {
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
            open.clear()
        }

        fun toTrack() = Track(notes.toList(), bpm, beats, beatType, name)
    }

    private class Header(
        val trackCount: Int,
        val division: Int,
    )

    private class Track(
        val notes: List<MidiNote>,
        val bpm: Double?,
        val beats: Int?,
        val beatType: Int?,
        val name: String?,
    )

    private class Merged(
        val notes: List<MidiNote>,
        val bpm: Double,
        val beats: Int,
        val beatType: Int,
        val name: String?,
    )

    private const val MAX_NOTES = 20_000
    private const val PERCUSSION_CHANNEL = 9
    private const val DEFAULT_BPM = 120.0
    private const val MICROS_PER_MINUTE = 60_000_000.0

    private const val HEADER_MAGIC = "MThd"
    private const val TRACK_MAGIC = "MTrk"
    private const val MAGIC_LENGTH = 4
    private const val MIN_HEADER_LENGTH = 6
    private const val MIN_TRACK_HEADER_BYTES = 8
    private const val FORMAT_2 = 2
    private const val SMPTE_FLAG = 0x8000

    private const val STATUS_FLAG = 0x80
    private const val HIGH_NIBBLE = 0xF0
    private const val CHANNEL_MASK = 0x0F
    private const val META_EVENT = 0xFF
    private const val SYSEX_START = 0xF0
    private const val SYSEX_END = 0xF7

    private const val NOTE_OFF = 0x80
    private const val NOTE_ON = 0x90
    private const val POLYPHONIC_AFTERTOUCH = 0xA0
    private const val CONTROL_CHANGE = 0xB0
    private const val PROGRAM_CHANGE = 0xC0
    private const val CHANNEL_AFTERTOUCH = 0xD0
    private const val PITCH_BEND = 0xE0

    private const val META_TRACK_NAME = 0x03
    private const val META_END_OF_TRACK = 0x2F
    private const val META_TEMPO = 0x51
    private const val META_TIME_SIGNATURE = 0x58
    private const val TEMPO_BYTES = 3
    private const val TIME_SIGNATURE_BYTES = 2
    private const val MIN_BEATS = 1
    private const val MAX_BEATS = 32
    private const val MAX_BEAT_EXPONENT = 6
}
