package com.gang.piano.data

import android.content.Context

/** 设置页里的单值偏好。没有查询需求，用 SharedPreferences 就够了。 */
data class SettingsSnapshot(
    val defaultAudio: String = "demo", // demo / accompaniment / off
    val fingeringDefault: Boolean = true,
    val pedalDefault: Boolean = true,
    val audioOffsetMs: Int = 0, // -300..300
    val updateUrl: String = "",
    val importedVersion: Int = 0, // 0 = 用内置曲库
    val audioOnDemand: Boolean = false, // 开启后音轨需手动下载到本地才能播放
    val handColorScheme: String = "blue_orange", // blue_orange / green_purple / red_teal
    val sf2Filename: String = "", // SF2 音色文件名，空表示默认
)

class SettingsStore(
    context: Context,
) {
    private val prefs = context.getSharedPreferences("piano-settings", Context.MODE_PRIVATE)

    fun load(): SettingsSnapshot =
        SettingsSnapshot(
            defaultAudio = prefs.getString(KEY_AUDIO, "demo") ?: "demo",
            fingeringDefault = prefs.getBoolean(KEY_FINGERING, true),
            pedalDefault = prefs.getBoolean(KEY_PEDAL, true),
            audioOffsetMs = prefs.getInt(KEY_OFFSET, 0),
            updateUrl = prefs.getString(KEY_URL, "") ?: "",
            importedVersion = prefs.getInt(KEY_IMPORTED, 0),
            audioOnDemand = prefs.getBoolean(KEY_ON_DEMAND, false),
            handColorScheme = prefs.getString(KEY_HAND_COLOR, "blue_orange") ?: "blue_orange",
            sf2Filename = prefs.getString(KEY_SF2, "") ?: "",
        )

    fun save(s: SettingsSnapshot) {
        prefs
            .edit()
            .putString(KEY_AUDIO, s.defaultAudio)
            .putBoolean(KEY_FINGERING, s.fingeringDefault)
            .putBoolean(KEY_PEDAL, s.pedalDefault)
            .putInt(KEY_OFFSET, s.audioOffsetMs)
            .putString(KEY_URL, s.updateUrl)
            .putInt(KEY_IMPORTED, s.importedVersion)
            .putBoolean(KEY_ON_DEMAND, s.audioOnDemand)
            .putString(KEY_HAND_COLOR, s.handColorScheme)
            .putString(KEY_SF2, s.sf2Filename)
            .apply()
    }

    private companion object {
        const val KEY_AUDIO = "default_audio"
        const val KEY_FINGERING = "fingering_default"
        const val KEY_PEDAL = "pedal_default"
        const val KEY_OFFSET = "audio_offset_ms"
        const val KEY_URL = "update_url"
        const val KEY_IMPORTED = "imported_version"
        const val KEY_ON_DEMAND = "audio_on_demand"
        const val KEY_HAND_COLOR = "hand_color_scheme"
        const val KEY_SF2 = "sf2_filename"
    }
}
