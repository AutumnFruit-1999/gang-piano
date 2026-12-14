package com.gang.piano.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 用户导入曲谱的落盘存储。不参与曲库版本与增量更新。 */
class UserScoreStore(
    private val root: File,
) {
    private val scoreDir = File(root, "user-scores")
    private val indexFile = File(root, "user-scores-index.json")

    fun load(): List<ScoreMeta> {
        if (!indexFile.exists()) return emptyList()
        return try {
            val arr = JSONArray(indexFile.readText())
            val result = mutableListOf<ScoreMeta>()
            for (i in 0 until arr.length()) {
                val text = arr.getString(i)
                val score = Catalog.fromJson("""{"scores":[$text]}""").scores.firstOrNull()
                if (score != null && File(scoreDir, "${score.id}.musicxml").exists()) result.add(score)
            }
            result
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun add(
        score: ScoreMeta,
        xml: String,
    ) {
        scoreDir.mkdirs()
        File(scoreDir, "${score.id}.musicxml").writeText(xml)
        val all = load().filter { it.id != score.id } + score
        saveIndex(all)
    }

    fun remove(id: String) {
        File(scoreDir, "$id.musicxml").delete()
        saveIndex(load().filter { it.id != id })
    }

    fun readXml(id: String): String = File(scoreDir, "$id.musicxml").readText()

    private fun saveIndex(scores: List<ScoreMeta>) {
        val arr = JSONArray()
        for (score in scores) arr.put(score.toJsonObject().toString())
        indexFile.writeText(arr.toString())
    }

    private fun ScoreMeta.toJsonObject(): JSONObject {
        val o = JSONObject()
        o.put("id", id)
        o.put("title", title)
        o.put("composer", composer)
        o.put("difficulty", difficulty)
        o.put("bpm", bpm)
        o.put("durationSec", durationSec)
        o.put("pitchRange", JSONObject().put("low", pitchLow).put("high", pitchHigh))
        o.put("tags", JSONArray(tags))
        o.put("scorePath", scorePath)
        o.put("audio", JSONObject().put("defaultTrack", "off"))
        o.put("hasFingering", hasFingering)
        o.put("hasPedal", hasPedal)
        o.put("copyright", copyright)
        return o
    }
}
