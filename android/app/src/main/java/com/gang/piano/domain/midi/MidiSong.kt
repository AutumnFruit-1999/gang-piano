package com.gang.piano.domain.midi

/**
 * 一个原始 MIDI 音符，时间用 tick 表示，还没量化。
 */
data class MidiNote(
    val midi: Int,
    val startTick: Long,
    val durationTick: Long,
    val channel: Int,
    val track: Int,
)

/**
 * 从标准 MIDI 文件里读出来的东西：音符、速度、拍号、曲名。
 * 音色、力度、控制器一律丢弃，练习谱用不上。
 */
data class MidiSong(
    val ppq: Int,
    val notes: List<MidiNote>,
    val bpm: Double,
    val beatsPerMeasure: Int,
    val beatType: Int,
    val trackName: String?,
)
