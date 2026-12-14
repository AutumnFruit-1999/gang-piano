package com.gang.piano.ui.playback

/** 钢琴合成器的统一接口，PlaybackEngine 通过它发音。 */
interface SynthEngine {
    fun start()

    fun stop()

    fun noteOn(
        midi: Int,
        velocity: Int = 90,
    )

    fun noteOff(midi: Int)

    fun allNotesOff()
}
