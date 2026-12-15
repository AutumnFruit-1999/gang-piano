package com.gang.piano.data.repository

import android.content.Context
import com.gang.piano.data.Catalog
import com.gang.piano.data.LibrarySourceFactory
import com.gang.piano.data.MissingServerConfig
import com.gang.piano.data.SettingsStore
import com.gang.piano.di.IoDispatcher
import com.gang.piano.domain.AppError
import com.gang.piano.domain.AudioTrackKind
import com.gang.piano.domain.Outcome
import com.gang.piano.domain.ParseReason
import com.gang.piano.domain.ScoreTimeline
import com.gang.piano.domain.flatMap
import com.gang.piano.domain.musicxml.MusicXmlParser
import com.gang.piano.domain.repository.ScoreRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject

/**
 * 曲库与谱面仓库。timeline 三级缓存：内存 → 磁盘（MusicXML 原文）→ 网络。
 * 命中网络后回填前两级；离线且都没缓存时返回 CacheMiss，不返回空谱面。
 */
@Suppress(
    "TooGenericExceptionCaught", // 库调用抛何种异常不确定，统一映射成 AppError 而不是漏掉
    "TooManyFunctions", // Repository 接口方法齐全，职责单一
)
class ScoreRepositoryImpl
    @Inject
    constructor(
        @ApplicationContext context: Context,
        private val settingsStore: SettingsStore,
        private val sourceFactory: LibrarySourceFactory,
        @IoDispatcher private val io: CoroutineDispatcher,
    ) : ScoreRepository {
        private val parser = MusicXmlParser()
        private val memory = MutableStateFlow<Map<String, ScoreTimeline>>(emptyMap())
        private val scoreDir = File(context.filesDir, "score-cache").also { it.mkdirs() }

        private fun source() = sourceFactory.create(settingsStore.load())

        /** 把加载异常一对一映射成 AppError，不吞。 */
        private fun loadError(e: Exception): AppError =
            when (e) {
                is MissingServerConfig -> AppError.ConfigMissing
                is IOException -> AppError.Network(e)
                is IllegalStateException -> AppError.Parse(ParseReason.MusicXml.MalformedXml(e))
                else -> AppError.Network(e)
            }

        override suspend fun catalog(): Outcome<Catalog> =
            withContext(io) {
                try {
                    Outcome.Success(source().load().catalog)
                } catch (e: Exception) {
                    Outcome.Failure(loadError(e))
                }
            }

        /** catalog() 的同步版（调用方已在 io dispatcher 上）。 */
        private fun loadCatalog(): Outcome<Catalog> =
            try {
                Outcome.Success(source().load().catalog)
            } catch (e: Exception) {
                Outcome.Failure(loadError(e))
            }

        override suspend fun timeline(scoreId: String): Outcome<ScoreTimeline> {
            memory.value[scoreId]?.let { return Outcome.Success(it) }
            return withContext(io) {
                val cached = File(scoreDir, "$scoreId.musicxml")
                val xml =
                    if (cached.isFile) {
                        cached.readText()
                    } else {
                        when (val fetched = fetchXml(scoreId)) {
                            is Outcome.Failure -> return@withContext Outcome.Failure(fetched.error)
                            is Outcome.Success -> {
                                cached.writeText(fetched.value)
                                fetched.value
                            }
                        }
                    }
                when (val parsed = parser.parseString(xml)) {
                    is Outcome.Success -> {
                        memory.value = memory.value + (scoreId to parsed.value)
                        parsed
                    }
                    is Outcome.Failure -> parsed
                }
            }
        }

        /** 从目录找曲目并取谱面原文。 */
        private fun fetchXml(scoreId: String): Outcome<String> =
            loadCatalog().flatMap { catalog ->
                val score =
                    catalog.scores.firstOrNull { it.id == scoreId }
                        ?: return Outcome.Failure(AppError.CacheMiss)
                try {
                    Outcome.Success(source().scoreXml(score))
                } catch (e: Exception) {
                    Outcome.Failure(loadError(e))
                }
            }

        override fun timelineFlow(scoreId: String): Flow<Outcome<ScoreTimeline>> =
            memory.map { map ->
                map[scoreId]?.let { Outcome.Success(it) } ?: Outcome.Failure(AppError.CacheMiss)
            }

        override suspend fun audioUri(
            scoreId: String,
            kind: AudioTrackKind,
        ): Outcome<String> =
            withContext(io) {
                val catalog =
                    when (val c = loadCatalog()) {
                        is Outcome.Success -> c.value
                        is Outcome.Failure -> return@withContext Outcome.Failure(c.error)
                    }
                val score =
                    catalog.scores.firstOrNull { it.id == scoreId }
                        ?: return@withContext Outcome.Failure(AppError.CacheMiss)
                try {
                    source().audioUri(score, kind.key)?.let { Outcome.Success(it) }
                        ?: Outcome.Failure(
                            AppError.AudioUnavailable(
                                IllegalStateException("曲目 $scoreId 无 ${kind.key} 音轨"),
                            ),
                        )
                } catch (e: Exception) {
                    Outcome.Failure(loadError(e))
                }
            }

        override suspend fun coverUri(scoreId: String): Outcome<String?> =
            withContext(io) {
                val catalog =
                    when (val c = loadCatalog()) {
                        is Outcome.Success -> c.value
                        is Outcome.Failure -> return@withContext Outcome.Failure(c.error)
                    }
                val score =
                    catalog.scores.firstOrNull { it.id == scoreId }
                        ?: return@withContext Outcome.Failure(AppError.CacheMiss)
                Outcome.Success(source().coverUri(score))
            }

        override suspend fun isCached(scoreId: String): Boolean = File(scoreDir, "$scoreId.musicxml").isFile

        override suspend fun cacheSizeBytes(): Long = scoreDir.listFiles()?.sumOf { it.length() } ?: 0L

        override suspend fun clearCache(scoreId: String?) {
            if (scoreId == null) {
                scoreDir.deleteRecursively()
                scoreDir.mkdirs()
                memory.value = emptyMap()
            } else {
                File(scoreDir, "$scoreId.musicxml").delete()
                memory.value = memory.value - scoreId
            }
        }
    }
