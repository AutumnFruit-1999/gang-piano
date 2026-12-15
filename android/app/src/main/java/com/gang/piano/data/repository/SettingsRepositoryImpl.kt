package com.gang.piano.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.gang.piano.data.remote.SharedOkHttp
import com.gang.piano.domain.AppError
import com.gang.piano.domain.AudioSource
import com.gang.piano.domain.ConnectionReport
import com.gang.piano.domain.HandColorScheme
import com.gang.piano.domain.Outcome
import com.gang.piano.domain.Settings
import com.gang.piano.domain.repository.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.Request
import java.io.IOException
import javax.inject.Inject

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "piano-settings-datastore")

/**
 * 旧 SharedPreferences 的一组值。抽成纯数据是为了让迁移逻辑可在 JVM 单测里验证，
 * 不必起 Android Context / DataStore。
 */
data class LegacySettings(
    val defaultAudio: String,
    val fingeringDefault: Boolean,
    val pedalDefault: Boolean,
    val audioOffsetMs: Int,
    val updateUrl: String,
    val importedVersion: Int,
    val audioOnDemand: Boolean,
    val handColorScheme: String,
    val sf2Filename: String,
)

/** 把旧设置值转成 domain 枚举；key 认不出来就抛，不静默退回默认值。 */
fun LegacySettings.toDomain(): Settings =
    Settings(
        defaultAudio = AudioSource.ofKey(defaultAudio),
        fingeringDefault = fingeringDefault,
        pedalDefault = pedalDefault,
        audioOffsetMs = audioOffsetMs,
        updateUrl = updateUrl,
        importedVersion = importedVersion,
        audioOnDemand = audioOnDemand,
        handColorScheme = HandColorScheme.ofKey(handColorScheme),
        sf2Filename = sf2Filename,
    )

/**
 * DataStore 版设置存储。
 *
 * 迁移：首次读取时把旧 SharedPreferences("piano-settings") 的非默认值搬过来。
 * 旧文件刻意不删——B8 全量回归确认迁移无误后再决定删除，避免一次改坏让用户设置全丢。
 */
class SettingsRepositoryImpl
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : SettingsRepository {
        private val store = context.settingsDataStore
        private val legacy = context.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE)

        /** 兼容旧同步 API；提交 4 ViewModel 拆分后改为直接收集 settingsFlow。 */
        suspend fun load(): Settings = settingsFlow.first()

        override val settings: Flow<Settings> get() = settingsFlow

        val settingsFlow: Flow<Settings> =
            store.data
                .catch { e ->
                    if (e is IOException) emit(emptyPreferences()) else throw e
                }.map { prefs ->
                    // 旧值是基线，DataStore 里显式写过的 key 覆盖它（惰性迁移：不删旧文件）。
                    val base =
                        LegacySettings(
                            defaultAudio = legacy.getString(LEGACY_AUDIO, "demo").orEmpty(),
                            fingeringDefault = legacy.getBoolean(LEGACY_FINGERING, true),
                            pedalDefault = legacy.getBoolean(LEGACY_PEDAL, true),
                            audioOffsetMs = legacy.getInt(LEGACY_OFFSET, 0),
                            updateUrl = legacy.getString(LEGACY_URL, "").orEmpty(),
                            importedVersion = legacy.getInt(LEGACY_IMPORTED, 0),
                            audioOnDemand = legacy.getBoolean(LEGACY_ON_DEMAND, false),
                            handColorScheme = legacy.getString(LEGACY_HAND_COLOR, "blue_orange").orEmpty(),
                            sf2Filename = legacy.getString(LEGACY_SF2, "").orEmpty(),
                        ).toDomain()
                    base.copy(
                        defaultAudio = prefs[K_AUDIO]?.let { AudioSource.ofKey(it) } ?: base.defaultAudio,
                        fingeringDefault = prefs[K_FINGERING] ?: base.fingeringDefault,
                        pedalDefault = prefs[K_PEDAL] ?: base.pedalDefault,
                        audioOffsetMs = prefs[K_OFFSET] ?: base.audioOffsetMs,
                        audioOnDemand = prefs[K_ON_DEMAND] ?: base.audioOnDemand,
                        handColorScheme =
                            prefs[K_HAND_COLOR]?.let { HandColorScheme.ofKey(it) } ?: base.handColorScheme,
                        updateUrl = prefs[K_URL] ?: base.updateUrl,
                        importedVersion = prefs[K_IMPORTED] ?: base.importedVersion,
                        sf2Filename = prefs[K_SF2] ?: base.sf2Filename,
                        libraryEntry = prefs[K_LIB_ENTRY] ?: base.libraryEntry,
                        libraryDifficulties = prefs[K_LIB_DIFFICULTIES] ?: base.libraryDifficulties,
                        libraryTags = prefs[K_LIB_TAGS] ?: base.libraryTags,
                        librarySort = prefs[K_LIB_SORT] ?: base.librarySort,
                        libraryListMode = prefs[K_LIB_LIST_MODE] ?: base.libraryListMode,
                    )
                }

        suspend fun save(settings: Settings) {
            store.edit { prefs ->
                prefs[K_AUDIO] = settings.defaultAudio.key
                prefs[K_FINGERING] = settings.fingeringDefault
                prefs[K_PEDAL] = settings.pedalDefault
                prefs[K_OFFSET] = settings.audioOffsetMs
                prefs[K_ON_DEMAND] = settings.audioOnDemand
                prefs[K_HAND_COLOR] = settings.handColorScheme.key
                prefs[K_URL] = settings.updateUrl
                prefs[K_IMPORTED] = settings.importedVersion
                prefs[K_SF2] = settings.sf2Filename
                prefs[K_LIB_ENTRY] = settings.libraryEntry
                prefs[K_LIB_DIFFICULTIES] = settings.libraryDifficulties
                prefs[K_LIB_TAGS] = settings.libraryTags
                prefs[K_LIB_SORT] = settings.librarySort
                prefs[K_LIB_LIST_MODE] = settings.libraryListMode
            }
        }

        override suspend fun update(transform: (Settings) -> Settings): Outcome<Unit> {
            save(transform(load()))
            return Outcome.Success(Unit)
        }

        /** 探测指定地址，不改持久化设置。网络/HTTP/解析失败一对一映射到 AppError。 */
        override suspend fun testConnection(url: String): Outcome<ConnectionReport> =
            if (url.isBlank()) {
                Outcome.Failure(AppError.ConfigMissing)
            } else {
                val testUrl = "${url.trim().trimEnd('/')}/app/catalog"
                try {
                    val begin = System.currentTimeMillis()
                    val request =
                        Request
                            .Builder()
                            .url(testUrl)
                            .get()
                            .build()
                    SharedOkHttp.client.newCall(request).execute().use { response ->
                        val elapsed = System.currentTimeMillis() - begin
                        if (response.code !in SharedOkHttp.HTTP_OK..SharedOkHttp.HTTP_LAST_SUCCESS) {
                            Outcome.Failure(
                                AppError.Server(response.code, response.body.string().take(ERROR_BODY_LIMIT)),
                            )
                        } else {
                            val body = response.body.string()
                            val scores = Json.parseToJsonElement(body).jsonObject["scores"]
                            val count = (scores as? kotlinx.serialization.json.JsonArray)?.size ?: 0
                            Outcome.Success(ConnectionReport(url, count, elapsed, response.code))
                        }
                    }
                } catch (e: java.io.IOException) {
                    Outcome.Failure(AppError.Network(e))
                }
            }

        private companion object {
            const val ERROR_BODY_LIMIT = 2000
            const val LEGACY_PREFS = "piano-settings"
            const val LEGACY_AUDIO = "default_audio"
            const val LEGACY_FINGERING = "fingering_default"
            const val LEGACY_PEDAL = "pedal_default"
            const val LEGACY_OFFSET = "audio_offset_ms"
            const val LEGACY_ON_DEMAND = "audio_on_demand"
            const val LEGACY_HAND_COLOR = "hand_color_scheme"
            const val LEGACY_URL = "update_url"
            const val LEGACY_IMPORTED = "imported_version"
            const val LEGACY_SF2 = "sf2_filename"

            val K_AUDIO = stringPreferencesKey(LEGACY_AUDIO)
            val K_FINGERING = booleanPreferencesKey(LEGACY_FINGERING)
            val K_PEDAL = booleanPreferencesKey(LEGACY_PEDAL)
            val K_OFFSET = intPreferencesKey(LEGACY_OFFSET)
            val K_ON_DEMAND = booleanPreferencesKey(LEGACY_ON_DEMAND)
            val K_HAND_COLOR = stringPreferencesKey(LEGACY_HAND_COLOR)
            val K_URL = stringPreferencesKey(LEGACY_URL)
            val K_IMPORTED = intPreferencesKey(LEGACY_IMPORTED)
            val K_SF2 = stringPreferencesKey(LEGACY_SF2)

            val K_LIB_ENTRY = stringPreferencesKey("library_entry")
            val K_LIB_DIFFICULTIES = stringSetPreferencesKey("library_difficulties")
            val K_LIB_TAGS = stringSetPreferencesKey("library_tags")
            val K_LIB_SORT = stringPreferencesKey("library_sort")
            val K_LIB_LIST_MODE = booleanPreferencesKey("library_list_mode")
        }
    }
