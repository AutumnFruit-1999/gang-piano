package com.gang.piano.ui

/** 秒 → "3:38" */
fun formatDuration(sec: Int): String {
    if (sec <= 0) return "—"
    return "%d:%02d".format(sec / 60, sec % 60)
}

/** 毫秒 → "03:12.4" 这种带十分秒的形式，给跟练页顶部用 */
fun formatMs(ms: Long): String {
    val total = (ms / 100).coerceAtLeast(0)
    val tenth = total % 10
    val sec = (total / 10) % 60
    val min = total / 600
    return "%02d:%02d.%d".format(min, sec, tenth)
}

/** MIDI 编号 → 中文音名，如 60 → C4 */
fun midiLabel(midi: Int): String {
    val names = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    return names[((midi % 12) + 12) % 12] + (midi / 12 - 1)
}
