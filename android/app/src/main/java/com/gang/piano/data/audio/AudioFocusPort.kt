package com.gang.piano.data.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

interface AudioFocusPort {
    fun acquire(onInterrupted: () -> Unit): Boolean

    fun release()
}

/** 合成音频也遵守系统焦点和拔出耳机规则；中断后由用户主动恢复。 */
@Singleton
class PianoAudioFocus
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : AudioFocusPort {
        private val manager = context.getSystemService(AudioManager::class.java)
        private var interrupted: (() -> Unit)? = null
        private var listening = false
        private val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context?,
                    intent: Intent?,
                ) {
                    if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) interrupted?.invoke()
                }
            }
        private val request =
            AudioFocusRequest
                .Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes
                        .Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                ).setOnAudioFocusChangeListener({ change ->
                    if (change != AudioManager.AUDIOFOCUS_GAIN) interrupted?.invoke()
                }, Handler(Looper.getMainLooper()))
                .build()

        override fun acquire(onInterrupted: () -> Unit): Boolean {
            interrupted = onInterrupted
            if (manager.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                interrupted = null
                return false
            }
            if (!listening) {
                ContextCompat.registerReceiver(
                    context,
                    receiver,
                    IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
                listening = true
            }
            return true
        }

        override fun release() {
            interrupted = null
            manager.abandonAudioFocusRequest(request)
            if (listening) {
                context.unregisterReceiver(receiver)
                listening = false
            }
        }
    }
