package com.gang.piano.domain.audio

import com.gang.piano.domain.AppError

/**
 * 播放状态机。
 *
 * [Idle]：未加载或已释放。
 * [Playing]：正在播放。
 * [Paused]：暂停中。
 * [CountingIn]：预备拍倒数中。
 * [Finished]：播放到末尾。
 * [Failed]：出错，携带结构化错误。
 */
sealed interface PlaybackState {
    data object Idle : PlaybackState

    data object Playing : PlaybackState

    data object Paused : PlaybackState

    data class CountingIn(
        val beat: Int,
        val totalBeats: Int,
    ) : PlaybackState

    data object Finished : PlaybackState

    data class Failed(
        val error: AppError,
    ) : PlaybackState
}
