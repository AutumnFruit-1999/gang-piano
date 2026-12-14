package com.gang.piano.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScorePackageTest {
    private fun manifestJson(): String =
        """
        {
          "schemaVersion": 1,
          "libraryId": "gang-piano-library",
          "latestVersionCode": 105,
          "latestVersionName": "1.0.5",
          "package": "library_patch_104_105.zip",
          "sha256": "root",
          "size": 999,
          "notes": "",
          "changedScores": ["score-a"],
          "deletedScores": [],
          "scorePackages": {
            "score-a": {
              "versionCode": 105,
              "baseVersionCode": 104,
              "package": "library_score_score-a_v105.zip",
              "sha256": "aaa",
              "size": 123
            }
          }
        }
        """.trimIndent()

    @Test
    fun `解析单曲包清单`() {
        val info = UpdateInfo.fromJson(manifestJson())
        assertEquals(1, info.scorePackages.size)
        val pkg = info.scorePackages.getValue("score-a")
        assertEquals("library_score_score-a_v105.zip", pkg.packageName)
        assertEquals(105, pkg.versionCode)
        assertEquals(104, pkg.baseVersionCode)
        assertEquals(123L, pkg.size)
        assertEquals(listOf("score-a"), info.changedScores)
        assertTrue(info.deletedScores.isEmpty())
    }

    @Test
    fun `全量包不走逐曲下载`() {
        val text =
            manifestJson().replace(
                "\"package\": \"library_patch_104_105.zip\"",
                "\"type\": \"full\", \"package\": \"library_full_v105.zip\"",
            )
        val info = UpdateInfo.fromJson(text)
        assertEquals("full", info.type)
        // 即使清单里仍带 scorePackages，也必须整库替换
        assertTrue(info.scorePackages.isNotEmpty())
        assertEquals(false, UpdateChecker.preferSingleScore(info))
    }

    @Test
    fun `增量包走逐曲下载`() {
        val info = UpdateInfo.fromJson(manifestJson())
        assertEquals("", info.type)
        assertEquals(true, UpdateChecker.preferSingleScore(info))
    }

    @Test
    fun `合并多个单曲包的 pack json`() {
        fun pack(
            path: String,
            size: Int,
        ): String =
            """
            {
              "schemaVersion": 1,
              "libraryId": "gang-piano-library",
              "type": "patch",
              "versionCode": 105,
              "versionName": "1.0.5",
              "baseVersionCode": 104,
              "minAppVersionCode": 1,
              "totalSize": $size,
              "fileCount": 1,
              "catalogPath": "catalog.json",
              "files": [{"path": "$path", "sha256": "h", "size": $size, "kind": "scores"}]
            }
            """.trimIndent()

        val merged =
            ScorePackageMerger.merge(
                listOf(pack("scores/a.musicxml", 10), pack("scores/b.musicxml", 20)),
                libraryId = "gang-piano-library",
                versionCode = 105,
                versionName = "1.0.5",
                baseVersionCode = 104,
                notes = "两首",
            )
        val obj = JSONObject(merged)
        assertEquals("patch", obj.getString("type"))
        assertEquals(105, obj.getInt("versionCode"))
        assertEquals(2, obj.getJSONArray("files").length())
        assertEquals(30, obj.getInt("totalSize"))
    }
}
