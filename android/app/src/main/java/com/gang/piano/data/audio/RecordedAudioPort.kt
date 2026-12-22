package com.gang.piano.data.audio

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** All methods run on the main dispatcher; the recorder owns audio focus and route changes. */
interface RecordedAudioPort {
    suspend fun prepare(uri: String)

    fun play()

    fun pause()

    fun seekTo(ms: Long)

    fun positionMs(): Long

    fun setSpeed(speed: Float)

    fun stop()

    fun error(): Throwable?

    fun interrupted(): Boolean = false
}

@Singleton
class RecordedAudioPlayer
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : RecordedAudioPort {
        private companion object {
            const val PREPARE_TIMEOUT_MS = 30_000L
        }

        private val playerDelegate =
            lazy {
                ExoPlayer.Builder(context).build().apply {
                    setAudioAttributes(
                        AudioAttributes
                            .Builder()
                            .setUsage(C.USAGE_MEDIA)
                            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                            .build(),
                        true,
                    )
                    setHandleAudioBecomingNoisy(true)
                }
            }

        private val player get() = playerDelegate.value
        private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

        override suspend fun prepare(uri: String) =
            withTimeout(PREPARE_TIMEOUT_MS) {
                suspendCancellableCoroutine { continuation ->
                    val listener =
                        object : Player.Listener {
                            override fun onPlaybackStateChanged(playbackState: Int) {
                                if (playbackState == Player.STATE_READY && continuation.isActive) {
                                    player.removeListener(this)
                                    continuation.resume(Unit)
                                }
                            }

                            override fun onPlayerError(error: PlaybackException) {
                                player.removeListener(this)
                                if (continuation.isActive) continuation.resumeWithException(error)
                            }
                        }
                    player.addListener(listener)
                    continuation.invokeOnCancellation {
                        mainHandler.post {
                            player.removeListener(listener)
                            player.stop()
                        }
                    }
                    player.setMediaItem(MediaItem.fromUri(uri))
                    player.prepare()
                }
            }

        override fun play() {
            player.play()
        }

        override fun pause() {
            if (playerDelegate.isInitialized()) player.pause()
        }

        override fun seekTo(ms: Long) {
            if (playerDelegate.isInitialized()) player.seekTo(ms.coerceAtLeast(0))
        }

        override fun positionMs(): Long = player.currentPosition

        override fun setSpeed(speed: Float) {
            if (playerDelegate.isInitialized()) player.setPlaybackSpeed(speed)
        }

        override fun stop() {
            if (playerDelegate.isInitialized()) {
                player.stop()
                player.clearMediaItems()
            }
        }

        override fun error(): Throwable? = player.playerError

        override fun interrupted(): Boolean =
            !player.playWhenReady || player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE
    }
