package com.gang.piano.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * 把多个单曲包的 pack.json 合成一个累积 patch，供 PackMerger 一次性合并。
 * 单曲包各自只带自己那首的文件，但 catalog 都是完整快照。
 */
object ScorePackageMerger {
    fun merge(
        packJsonTexts: List<String>,
        libraryId: String,
        versionCode: Int,
        versionName: String,
        baseVersionCode: Int,
        notes: String,
    ): String {
        val files = linkedMapOf<String, JSONObject>()
        var catalogPath = "catalog.json"
        var minAppVersionCode = 1

        for (text in packJsonTexts) {
            val pack = JSONObject(text)
            catalogPath = pack.optString("catalogPath", catalogPath)
            minAppVersionCode = pack.optInt("minAppVersionCode", minAppVersionCode)
            val arr = pack.optJSONArray("files") ?: continue
            for (i in 0 until arr.length()) {
                val file = arr.getJSONObject(i)
                files[file.getString("path")] = file
            }
        }

        val merged =
            JSONObject().apply {
                put("schemaVersion", 1)
                put("libraryId", libraryId)
                put("type", "patch")
                put("versionCode", versionCode)
                put("versionName", versionName)
                put("baseVersionCode", baseVersionCode)
                put("minAppVersionCode", minAppVersionCode)
                put("totalSize", files.values.sumOf { it.optLong("size", 0L) })
                put("fileCount", files.size)
                put("catalogPath", catalogPath)
                put("notes", notes)
                put(
                    "files",
                    JSONArray().apply {
                        for (file in files.values) put(file)
                    },
                )
            }
        return merged.toString()
    }
}
