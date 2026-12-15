package com.gang.piano.domain

/**
 * 曲目配套的音轨类型——决定去服务器/本地取哪个文件。
 *
 * 不要和 [AudioSource] 混用：后者决定「用哪种发声方式」（含 SYNTH/OFF，B3 还会加 SF2），
 * 其中 SYNTH/SF2 根本没有对应音轨文件，`audioUri(scoreId, SF2)` 语义不存在。
 * 映射关系（AudioSource → AudioTrackKind 或本地合成）在 PlaybackController 里。
 */
enum class AudioTrackKind(
    val key: String,
) {
    DEMO("demo"),
    ACCOMPANIMENT("accompaniment"),
    ;

    companion object {
        /** 认不出来就失败，不静默退回 demo。 */
        fun ofKey(key: String): AudioTrackKind =
            entries.firstOrNull { it.key == key }
                ?: throw IllegalArgumentException("未知音轨类型：$key")
    }
}
