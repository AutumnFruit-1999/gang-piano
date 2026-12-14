package com.gang.piano.data

import org.json.JSONObject

/** pack.json 里的一条文件记录 */
data class PackFile(
    val path: String,
    val sha256: String,
    val size: Long,
    val kind: String,
)

/** 增量包声明要删除的内容，对应需求文档 7.4 的 deleted */
data class PackDeleted(
    val scoreId: String,
    val paths: List<String>,
)

/** 曲库包清单，对应需求文档 7.4 */
data class PackManifest(
    val schemaVersion: Int,
    val libraryId: String,
    val type: String,
    val versionCode: Int,
    val versionName: String,
    val totalSize: Long,
    val fileCount: Int,
    val catalogPath: String,
    val files: List<PackFile>,
    val baseVersionCode: Int = 0,
    val minAppVersionCode: Int = 1,
    val deleted: List<PackDeleted> = emptyList(),
    val notes: String = "",
    val createdAt: String = "",
) {
    companion object {
        fun fromJson(text: String): PackManifest {
            val o = JSONObject(text)
            val files = mutableListOf<PackFile>()
            val arr = o.optJSONArray("files")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val f = arr.getJSONObject(i)
                    files.add(
                        PackFile(
                            path = f.getString("path"),
                            sha256 = f.getString("sha256"),
                            size = f.getLong("size"),
                            kind = f.optString("kind", ""),
                        ),
                    )
                }
            }
            val deleted = mutableListOf<PackDeleted>()
            val delArr = o.optJSONArray("deleted")
            if (delArr != null) {
                for (i in 0 until delArr.length()) {
                    val d = delArr.getJSONObject(i)
                    val paths = mutableListOf<String>()
                    val pathArr = d.optJSONArray("paths")
                    if (pathArr != null) {
                        for (j in 0 until pathArr.length()) paths.add(pathArr.getString(j))
                    }
                    deleted.add(PackDeleted(d.optString("scoreId", ""), paths))
                }
            }
            return PackManifest(
                schemaVersion = o.optInt("schemaVersion", 1),
                libraryId = o.optString("libraryId", ""),
                type = o.optString("type", "full"),
                versionCode = o.getInt("versionCode"),
                versionName = o.optString("versionName", ""),
                totalSize = o.optLong("totalSize", 0),
                fileCount = o.optInt("fileCount", files.size),
                catalogPath = o.optString("catalogPath", "catalog.json"),
                files = files,
                baseVersionCode = o.optInt("baseVersionCode", 0),
                minAppVersionCode = o.optInt("minAppVersionCode", 1),
                deleted = deleted,
                notes = o.optString("notes", ""),
                createdAt = o.optString("createdAt", ""),
            )
        }
    }
}

data class AudioSet(
    val demo: String?,
    val accompaniment: String?,
    val metronome: String?,
    val defaultTrack: String,
    val offsetMs: Int,
    val bpm: Int,
) {
    val hasAny: Boolean get() = demo != null || accompaniment != null || metronome != null
}

/** catalog.json 里的一首曲目，字段对应需求文档 7.5 */
data class ScoreMeta(
    val id: String,
    val title: String,
    val composer: String,
    val arranger: String?,
    val difficulty: String,
    val keySignature: String,
    val timeSignature: String,
    val bpm: Int,
    val durationSec: Int,
    val pitchLow: Int,
    val pitchHigh: Int,
    val tags: List<String>,
    val coverPath: String?,
    val scorePath: String,
    val midiPath: String?,
    val audio: AudioSet,
    val hasFingering: Boolean,
    val hasPedal: Boolean,
    val copyright: String,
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
}

data class Catalog(
    val libraryId: String,
    val versionCode: Int,
    val scores: List<ScoreMeta>,
) {
    companion object {
        fun fromJson(text: String): Catalog {
            val o = JSONObject(text)
            val list = mutableListOf<ScoreMeta>()
            val arr = o.getJSONArray("scores")
            for (i in 0 until arr.length()) {
                val s = arr.getJSONObject(i)
                val audioObj = s.optJSONObject("audio")
                val audio =
                    AudioSet(
                        demo = audioObj?.optString("demo")?.takeIf { it.isNotEmpty() && it != "null" },
                        accompaniment =
                            audioObj
                                ?.optString(
                                    "accompaniment",
                                )?.takeIf { it.isNotEmpty() && it != "null" },
                        metronome = audioObj?.optString("metronome")?.takeIf { it.isNotEmpty() && it != "null" },
                        defaultTrack = audioObj?.optString("defaultTrack", "demo") ?: "demo",
                        offsetMs = audioObj?.optInt("offsetMs", 0) ?: 0,
                        bpm = audioObj?.optInt("bpm", 0) ?: 0,
                    )
                val range = s.optJSONObject("pitchRange")
                val tags = mutableListOf<String>()
                val tagArr = s.optJSONArray("tags")
                if (tagArr != null) {
                    for (t in 0 until tagArr.length()) tags.add(tagArr.getString(t))
                }
                list.add(
                    ScoreMeta(
                        id = s.getString("id"),
                        title = s.getString("title"),
                        composer = s.optString("composer", ""),
                        arranger = s.optString("arranger", "").takeIf { it.isNotEmpty() },
                        difficulty = s.optString("difficulty", "beginner"),
                        keySignature = s.optString("keySignature", ""),
                        timeSignature = s.optString("timeSignature", ""),
                        bpm = s.optInt("bpm", 120),
                        durationSec = s.optInt("durationSec", 0),
                        pitchLow = range?.optInt("low", 21) ?: 21,
                        pitchHigh = range?.optInt("high", 108) ?: 108,
                        tags = tags,
                        coverPath = s.optString("coverPath", "").takeIf { it.isNotEmpty() },
                        scorePath = s.getString("scorePath"),
                        midiPath = s.optString("midiPath", "").takeIf { it.isNotEmpty() },
                        audio = audio,
                        hasFingering = s.optBoolean("hasFingering", false),
                        hasPedal = s.optBoolean("hasPedal", false),
                        copyright = s.optString("copyright", ""),
                    ),
                )
            }
            return Catalog(
                libraryId = o.optString("libraryId", ""),
                versionCode = o.optInt("versionCode", 0),
                scores = list,
            )
        }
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
