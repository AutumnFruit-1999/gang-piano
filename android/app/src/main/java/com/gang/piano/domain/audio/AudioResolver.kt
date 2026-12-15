package com.gang.piano.domain.audio

import com.gang.piano.domain.AudioTrackKind
import com.gang.piano.domain.Outcome

/**
 * 音频资源解析器。
 *
 * 把「这首曲子有没有示范/伴奏音轨」这件事收成一个接口。
 * [PlaybackController.load] 时传入，按需延迟获取音频 URI。
 */
interface AudioResolver {
    suspend fun uriFor(kind: AudioTrackKind): Outcome<String>
}
