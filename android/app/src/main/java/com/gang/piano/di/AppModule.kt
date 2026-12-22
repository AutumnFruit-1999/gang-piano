package com.gang.piano.di

import android.content.Context
import com.gang.piano.data.SettingsStore
import com.gang.piano.data.audio.AudioEnginePort
import com.gang.piano.data.audio.NativeAudioEngine
import com.gang.piano.data.remote.SharedOkHttp
import com.gang.piano.ui.playback.SoundFontSynth
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    fun provideAudioFocus(impl: com.gang.piano.data.audio.PianoAudioFocus): com.gang.piano.data.audio.AudioFocusPort =
        impl

    @Provides
    @Singleton
    fun settingsStore(
        @ApplicationContext context: Context,
    ): SettingsStore = SettingsStore(context)

    @Provides
    @Singleton
    fun appDatabase(
        @ApplicationContext context: Context,
    ): com.gang.piano.data.local.AppDatabase =
        com.gang.piano.data.local.AppDatabase
            .get(context)

    @Provides
    @Singleton
    fun soundFontSynth(
        @ApplicationContext context: Context,
        audioEngine: NativeAudioEngine,
    ): SoundFontSynth = SoundFontSynth(context, audioEngine)

    /** AudioEnginePort 绑定到 NativeAudioEngine 单例。 */
    @Provides
    @Singleton
    fun audioEnginePort(engine: NativeAudioEngine): AudioEnginePort = engine

    @Provides
    @Singleton
    fun recordedAudioPort(
        player: com.gang.piano.data.audio.RecordedAudioPlayer,
    ): com.gang.piano.data.audio.RecordedAudioPort = player

    /** 与未纳入 Hilt 的同步调用方共用同一个实例，避免两套连接池。 */
    @Provides
    @Singleton
    fun okHttpClient(): OkHttpClient = SharedOkHttp.client

    /**
     * 统一 Json 实例。ignoreUnknownKeys 让服务器新增字段不破坏旧客户端；
     * explicitNulls=false 让 JSON 的 null 走字段默认值，兼容 org.json 时代的缺省语义。
     */
    @Provides
    @Singleton
    fun json(): Json =
        Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }

    /**
     * 服务器地址来自设置页的 updateUrl。B2 阶段仍读 SharedPreferences；
     * 提交 2 换成 DataStore 后改从 SettingsRepository 读，调用方签名不变。
     */
    @Provides
    @Singleton
    fun baseUrlProvider(
        @ApplicationContext context: Context,
    ): () -> String? {
        val store = SettingsStore(context)
        return {
            val settings = store.load()
            val url = settings.updateUrl.trim()
            url.ifEmpty { null }
        }
    }
}
