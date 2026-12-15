package com.gang.piano.ui.playback

import com.gang.piano.data.ScoreMeta
import com.gang.piano.domain.AppError
import com.gang.piano.domain.AudioTrackKind
import com.gang.piano.domain.Outcome
import com.gang.piano.domain.audio.AudioResolver
import com.gang.piano.ui.library.LibraryViewModel

/**
 * 把 [LibraryViewModel.audioUriOf] 适配为 [AudioResolver]。
 *
 * [PlaybackController.load] 需要 AudioResolver，而 UI 层的音频查询还是走
 * LibraryViewModel（它管缓存、在线/离线切换）。这个适配器桥接二者。
 */
class LibraryAudioResolver(
    private val libraryVm: LibraryViewModel,
    private val score: ScoreMeta,
) : AudioResolver {
    override suspend fun uriFor(kind: AudioTrackKind): Outcome<String> {
        val uri = libraryVm.audioUriOf(score, kind.key)
        return if (uri != null) {
            Outcome.Success(uri)
        } else {
            Outcome.Failure(
                AppError.AudioUnavailable(
                    RuntimeException("没有 ${kind.key} 音轨：${score.title}"),
                ),
            )
        }
    }
}
