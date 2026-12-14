package com.gang.piano.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import java.util.Locale

class PackMergeTest {
    private fun sha(bytes: ByteArray): String {
        val d = MessageDigest.getInstance("SHA-256").digest(bytes)
        return d.joinToString("") { String.format(Locale.ROOT, "%02x", it) }
    }

    private val oldScoreXml = "<score-partwise><work><work-title>old</work-title></work></score-partwise>".toByteArray()
    private val newScoreXml = "<score-partwise><work><work-title>new</work-title></work></score-partwise>".toByteArray()

    private fun catalog(ids: List<String>): ByteArray =
        """
        {"libraryId":"test","versionCode":101,"scores":[
          ${ids.joinToString { """{"id":"$it","title":"$it","scorePath":"scores/$it.musicxml"}""" }}
        ]}
        """.trimIndent().toByteArray()

    private fun fileEntry(
        path: String,
        bytes: ByteArray,
    ): String = """{"path":"$path","sha256":"${sha(bytes)}","size":${bytes.size},"kind":"x"}"""

    private fun currentManifest(catalogBytes: ByteArray): PackManifest =
        PackManifest.fromJson(
            """
            {"schemaVersion":1,"libraryId":"test","type":"full","versionCode":100,
             "versionName":"1.0.0","minAppVersionCode":1,
             "totalSize":${catalogBytes.size + oldScoreXml.size},
             "fileCount":2,"catalogPath":"catalog.json","files":[
               ${fileEntry("catalog.json", catalogBytes)},
               ${fileEntry("scores/old.musicxml", oldScoreXml)}
             ]}
            """.trimIndent(),
        )

    private fun deletedPart(path: String?): String =
        if (path == null) "" else ",\"deleted\":[{\"scoreId\":\"old\",\"paths\":[\"$path\"]}]"

    private fun patchManifest(
        catalogBytes: ByteArray,
        deletedPath: String?,
    ): PackManifest =
        PackManifest.fromJson(
            """
            {"schemaVersion":1,"libraryId":"test","type":"patch","versionCode":101,
             "baseVersionCode":100,"versionName":"1.0.1","minAppVersionCode":1,
             "totalSize":${catalogBytes.size + newScoreXml.size},
             "fileCount":2,"catalogPath":"catalog.json","files":[
               ${fileEntry("catalog.json", catalogBytes)},
               ${fileEntry("scores/new.musicxml", newScoreXml)}
             ] ${deletedPart(deletedPath)}
            }
            """.trimIndent(),
        )

    @Test
    fun `增量合并产出完整包清单并删除旧文件`() {
        val oldCatalog = catalog(listOf("old"))
        val newCatalog = catalog(listOf("new"))
        val entries =
            mapOf(
                "catalog.json" to newCatalog,
                "scores/new.musicxml" to newScoreXml,
            )
        val result =
            PackMerger.plan(
                currentManifest = currentManifest(oldCatalog),
                currentCatalog = Catalog.fromJson(String(oldCatalog)),
                patchManifest = patchManifest(newCatalog, "scores/old.musicxml"),
                patchEntries = entries,
                currentVersion = 100,
            )
        assertTrue(result.reasons.toString(), result.ok)
        val plan = result.plan!!
        assertEquals(101, plan.versionCode)
        assertEquals(1, plan.scoreCount)
        assertEquals(listOf("scores/old.musicxml"), plan.pathsToDelete)
        assertTrue(plan.filesToWrite.containsKey("scores/new.musicxml"))
        assertTrue(plan.filesToWrite.containsKey("catalog.json"))

        val rewritten = PackManifest.fromJson(String(plan.filesToWrite["pack.json"]!!))
        assertEquals("full", rewritten.type)
        assertEquals(101, rewritten.versionCode)
        assertTrue("新清单应含新文件", rewritten.files.any { it.path == "scores/new.musicxml" })
        assertFalse("新清单不应含已删文件", rewritten.files.any { it.path == "scores/old.musicxml" })
        assertEquals(rewritten.files.size, rewritten.fileCount)
        assertEquals(rewritten.files.sumOf { it.size }, rewritten.totalSize)
    }

    @Test
    fun `版本不匹配时拒绝合并`() {
        val oldCatalog = catalog(listOf("old"))
        val result =
            PackMerger.plan(
                currentManifest = currentManifest(oldCatalog),
                currentCatalog = Catalog.fromJson(String(oldCatalog)),
                patchManifest = patchManifest(catalog(listOf("new")), null),
                patchEntries = mapOf("catalog.json" to catalog(listOf("new"))),
                currentVersion = 99,
            )
        assertFalse(result.ok)
        assertTrue(result.reasons.toString(), result.reasons.any { it.contains("版本") })
    }

    @Test
    fun `增量包缺 catalog 时拒绝合并`() {
        val oldCatalog = catalog(listOf("old"))
        val result =
            PackMerger.plan(
                currentManifest = currentManifest(oldCatalog),
                currentCatalog = Catalog.fromJson(String(oldCatalog)),
                patchManifest = patchManifest(catalog(listOf("new")), null),
                patchEntries = emptyMap(),
                currentVersion = 100,
            )
        assertFalse(result.ok)
        assertTrue(result.reasons.toString(), result.reasons.any { it.contains("catalog") })
    }

    @Test
    fun `合并后的 catalog 有重复 ID 时拒绝`() {
        val oldCatalog = catalog(listOf("old"))
        val dup = catalog(listOf("new", "new"))
        val result =
            PackMerger.plan(
                currentManifest = currentManifest(oldCatalog),
                currentCatalog = Catalog.fromJson(String(oldCatalog)),
                patchManifest = patchManifest(dup, null),
                patchEntries = mapOf("catalog.json" to dup),
                currentVersion = 100,
            )
        assertFalse(result.ok)
        assertTrue(result.reasons.toString(), result.reasons.any { it.contains("重复") })
    }
}
