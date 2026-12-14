package com.gang.piano.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 包内 JSON 的解析入口。
 *
 * 这里持有独立 Json 实例而非注入，是因为 fromJson/toJson 是 data 对象的 companion 方法，
 * 当前调用方（PackReader / PackImporter / OnlineLibrarySource 等）尚未纳入 Hilt。
 * 提交 3 Repository 化后会统一收口到注入实例。配置与 AppModule.json() 保持一致。
 */
internal val PackJson =
    Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

/** pack.json 里的一条文件记录 */
@Serializable
data class PackFile(
    val path: String,
    val sha256: String,
    val size: Long,
    val kind: String = "",
)

/** 增量包声明要删除的内容，对应需求文档 7.4 的 deleted */
@Serializable
data class PackDeleted(
    val scoreId: String = "",
    val paths: List<String> = emptyList(),
)

/** 曲库包清单，对应需求文档 7.4 */
@Serializable
data class PackManifest(
    val schemaVersion: Int = 1,
    val libraryId: String = "",
    val type: String = "full",
    val versionCode: Int,
    val versionName: String = "",
    val totalSize: Long = 0,
    val fileCount: Int = -1,
    val catalogPath: String = "catalog.json",
    val files: List<PackFile> = emptyList(),
    val baseVersionCode: Int = 0,
    val minAppVersionCode: Int = 1,
    val deleted: List<PackDeleted> = emptyList(),
    val notes: String = "",
    val createdAt: String = "",
) {
    companion object {
        fun fromJson(text: String): PackManifest = PackJson.decodeFromString(text)
    }
}

@Serializable
data class AudioSet(
    val demo: String? = null,
    val accompaniment: String? = null,
    val metronome: String? = null,
    val defaultTrack: String = "demo",
    val offsetMs: Int = 0,
    val bpm: Int = 0,
) {
    val hasAny: Boolean get() = demo != null || accompaniment != null || metronome != null
}

/** catalog.json 里 pitchRange 的嵌套结构 */
@Serializable
data class PitchRange(
    val low: Int = 21,
    val high: Int = 108,
)

/** catalog.json 里的一首曲目，字段对应需求文档 7.5 */
@Serializable
data class ScoreMeta(
    val id: String,
    val title: String,
    val composer: String = "",
    val arranger: String? = null,
    val difficulty: String = "beginner",
    val keySignature: String = "",
    val timeSignature: String = "",
    val bpm: Int = 120,
    val durationSec: Int = 0,
    val pitchLow: Int = 21,
    val pitchHigh: Int = 108,
    val tags: List<String> = emptyList(),
    val coverPath: String? = null,
    val scorePath: String,
    val midiPath: String? = null,
    val audio: AudioSet = AudioSet(),
    val hasFingering: Boolean = false,
    val hasPedal: Boolean = false,
    val copyright: String = "",
    /** JSON 里音高范围是嵌套对象；解码时展平到 pitchLow/pitchHigh。 */
    @SerialName("pitchRange") val pitchRangeDto: PitchRange? = null,
) {
    val difficultyLabel: String
        get() =
            when (difficulty) {
                "beginner" -> "入门"
                "elementary" -> "初级"
                "intermediate" -> "中级"
                "advanced" -> "高级"
                "custom" -> "我的导入"
                else -> difficulty
            }

    /** 音源在包内的相对路径，assets 与导入目录共用。 */
    fun audioPath(kind: String): String? =
        when (kind) {
            "demo" -> audio.demo
            "accompaniment" -> audio.accompaniment
            "metronome" -> audio.metronome
            else -> null
        }

    /** 用嵌套 pitchRange 的值覆盖展平字段（兼容两种 JSON 形状）。 */
    internal fun withPitchRange(): ScoreMeta =
        pitchRangeDto?.let { copy(pitchLow = it.low, pitchHigh = it.high) } ?: this
}

@Serializable
data class Catalog(
    val libraryId: String = "",
    val versionCode: Int = 0,
    val scores: List<ScoreMeta>,
) {
    companion object {
        fun fromJson(text: String): Catalog =
            PackJson.decodeFromString<Catalog>(text).let { catalog ->
                catalog.copy(scores = catalog.scores.map { it.withPitchRange() })
            }

        fun toJson(catalog: Catalog): String = PackJson.encodeToString(catalog)
    }
}

/** 一次加载的结果，把校验信息一起带出来，设置页要显示。 */
data class LibraryLoadResult(
    val manifest: PackManifest,
    val catalog: Catalog,
    val verifiedFiles: Int,
    val failures: List<String>,
    val elapsedMs: Long,
) {
    val ok: Boolean get() = failures.isEmpty()
}
