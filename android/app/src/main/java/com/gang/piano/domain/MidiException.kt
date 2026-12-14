package com.gang.piano.domain

/**
 * MIDI 转换失败。
 *
 * 临时类型：[MidiParser] 已改为返回 `Outcome`，只有 [MidiToMusicXml] 还在抛异常。
 * B1-5 把 `MidiToMusicXml` 也改成 `Outcome` 之后，这个类会被删除。
 */
class MidiException(
    message: String,
) : Exception(message)
