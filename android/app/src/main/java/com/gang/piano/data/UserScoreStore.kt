package com.gang.piano.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import java.io.File

/** 用户导入曲谱的落盘存储。不参与曲库版本与增量更新。 */
class UserScoreStore(
    private val root: File,
) {
    private val scoreDir = File(root, "user-scores")
    private val indexFile = File(root, "user-scores-index.json")

    /**
     * 索引格式保持兼容：JSON 字符串数组，每个元素是一段 ScoreMeta JSON。
     * 这样旧版本写入的索引仍可读，不会因为换解析库丢用户已导入的曲谱。
     */
    fun load(): List<ScoreMeta> {
        if (!indexFile.exists()) return emptyList()
        return try {
            val arr = PackJson.parseToJsonElement(indexFile.readText()) as JsonArray
            val result = mutableListOf<ScoreMeta>()
            for (element in arr) {
                val text = (element as JsonPrimitive).content
                val score = PackJson.decodeFromString<ScoreMeta>(text).withPitchRange()
                if (File(scoreDir, "${score.id}.musicxml").exists()) result.add(score)
            }
            result
        } catch (e: Exception) {
            // 索引损坏等于用户导入的曲谱全丢了，静默返回空列表会让界面假装"没导入过"。
            throw IllegalStateException("用户曲谱索引损坏：${indexFile.absolutePath}", e)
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
        val elements: List<JsonElement> =
            scores.map { score ->
                JsonPrimitive(PackJson.encodeToString(score))
            }
        indexFile.writeText(PackJson.encodeToString(JsonArray(elements)))
    }
}
