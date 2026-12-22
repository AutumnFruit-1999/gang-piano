package com.gang.piano.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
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

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "piano-settings-datastore",
)

/**
 * DataStore 版设置存储。
 *
 * B8 已删除旧 SharedPreferences("piano-settings") 的迁移代码，
 * 全部设置现在只从 DataStore 读取。
 */
class SettingsRepositoryImpl
    internal constructor(
        private val store: DataStore<Preferences>,
    ) : SettingsRepository {
        @Inject
        constructor(
            @ApplicationContext context: Context,
        ) : this(context.settingsDataStore)

        /** 兼容旧同步 API；提交 4 ViewModel 拆分后改为直接收集 settingsFlow。 */
        suspend fun load(): Settings = settingsFlow.first()

        override val settings: Flow<Settings> get() = settingsFlow

        val settingsFlow: Flow<Settings> =
            store.data
                .catch { e ->
                    if (e is IOException) emit(emptyPreferences()) else throw e
                }.map { prefs -> prefs.toSettings() }

        @Suppress("CyclomaticComplexMethod") // Each persisted field independently falls back to its default.
        private fun Preferences.toSettings(): Settings {
            val prefs = this
            val base = Settings()
            return base.copy(
                defaultAudio =
                    prefs[K_AUDIO]?.let { AudioSource.ofKey(it) }
                        ?: base.defaultAudio,
                fingeringDefault = prefs[K_FINGERING] ?: base.fingeringDefault,
                pedalDefault = prefs[K_PEDAL] ?: base.pedalDefault,
                audioOffsetMs = prefs[K_OFFSET] ?: base.audioOffsetMs,
                audioOnDemand = prefs[K_ON_DEMAND] ?: base.audioOnDemand,
                handColorScheme =
                    prefs[K_HAND_COLOR]?.let { HandColorScheme.ofKey(it) }
                        ?: base.handColorScheme,
                updateUrl =
                    prefs[K_URL]
                        ?: com.gang.piano.BuildConfig.DEFAULT_SERVER_URL
                            .ifBlank { base.updateUrl },
                importedVersion = prefs[K_IMPORTED] ?: base.importedVersion,
                sf2Filename = prefs[K_SF2] ?: base.sf2Filename,
                libraryEntry = prefs[K_LIB_ENTRY] ?: base.libraryEntry,
                libraryDifficulties =
                    prefs[K_LIB_DIFFICULTIES] ?: base.libraryDifficulties,
                libraryTags = prefs[K_LIB_TAGS] ?: base.libraryTags,
                librarySort = prefs[K_LIB_SORT] ?: base.librarySort,
                libraryListMode = prefs[K_LIB_LIST_MODE] ?: base.libraryListMode,
            )
        }

        suspend fun save(settings: Settings) {
            store.edit { prefs ->
                prefs.writeSettings(settings)
            }
        }

        private fun MutablePreferences.writeSettings(settings: Settings) {
            val prefs = this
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

        /** Read and transform inside the same DataStore transaction to preserve other screens' changes. */
        internal suspend fun updateAndGet(transform: (Settings) -> Settings): Settings =
            store
                .edit { prefs ->
                    prefs.writeSettings(transform(prefs.toSettings()))
                }.toSettings()

        override suspend fun update(transform: (Settings) -> Settings): Outcome<Unit> {
            updateAndGet(transform)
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
                                AppError.Server(
                                    response.code,
                                    response.body.string().take(ERROR_BODY_LIMIT),
                                ),
                            )
                        } else {
                            val body = response.body.string()
                            val scores = Json.parseToJsonElement(body).jsonObject["scores"]
                            val count =
                                (scores as? kotlinx.serialization.json.JsonArray)?.size ?: 0
                            Outcome.Success(
                                ConnectionReport(url, count, elapsed, response.code),
                            )
                        }
                    }
                } catch (e: java.io.IOException) {
                    Outcome.Failure(AppError.Network(e))
                }
            }

        private companion object {
            const val ERROR_BODY_LIMIT = 2000

            val K_AUDIO = stringPreferencesKey("default_audio")
            val K_FINGERING = booleanPreferencesKey("fingering_default")
            val K_PEDAL = booleanPreferencesKey("pedal_default")
            val K_OFFSET = intPreferencesKey("audio_offset_ms")
            val K_ON_DEMAND = booleanPreferencesKey("audio_on_demand")
            val K_HAND_COLOR = stringPreferencesKey("hand_color_scheme")
            val K_URL = stringPreferencesKey("update_url")
            val K_IMPORTED = intPreferencesKey("imported_version")
            val K_SF2 = stringPreferencesKey("sf2_filename")

            val K_LIB_ENTRY = stringPreferencesKey("library_entry")
            val K_LIB_DIFFICULTIES = stringSetPreferencesKey("library_difficulties")
            val K_LIB_TAGS = stringSetPreferencesKey("library_tags")
            val K_LIB_SORT = stringPreferencesKey("library_sort")
            val K_LIB_LIST_MODE = booleanPreferencesKey("library_list_mode")
        }
    }
