package com.gang.piano.domain.repository

import com.gang.piano.data.Catalog
import com.gang.piano.domain.AudioTrackKind
import com.gang.piano.domain.Outcome
import com.gang.piano.domain.ScoreTimeline
import kotlinx.coroutines.flow.Flow

/** 曲库与谱面的统一入口。UI 只认这个接口，不关心数据来自 assets / 在线 / 用户导入。 */
interface ScoreRepository {
    /** 曲库目录。未配置服务器返回 Failure(ConfigMissing)。 */
    suspend fun catalog(): Outcome<Catalog>

    /** 单曲谱面，三级缓存：内存 → 磁盘 → 网络。 */
    suspend fun timeline(scoreId: String): Outcome<ScoreTimeline>

    fun timelineFlow(scoreId: String): Flow<Outcome<ScoreTimeline>>

    /** 音轨 URI。用户导入曲目无配套音频 → Failure(AudioUnavailable)。 */
    suspend fun audioUri(
        scoreId: String,
        kind: AudioTrackKind,
    ): Outcome<String>

    suspend fun coverUri(scoreId: String): Outcome<String?>

    suspend fun isCached(scoreId: String): Boolean

    suspend fun cacheSizeBytes(): Long

    suspend fun clearCache(scoreId: String?)
}
