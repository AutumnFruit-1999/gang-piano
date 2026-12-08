package com.gang.piano.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PackImportTest {

    private fun sha(bytes: ByteArray): String {
        val d = MessageDigest.getInstance("SHA-256").digest(bytes)
        return d.joinToString("") { String.format(Locale.ROOT, "%02x", it) }
    }

    private val scoreXml = "<score-partwise><work><work-title>T</work-title></work></score-partwise>".toByteArray()
    private val catalogJson = """
        {"libraryId":"test","versionCode":101,"scores":[
          {"id":"t1","title":"Test","composer":"X","scorePath":"scores/t1.musicxml"}
        ]}
    """.trimIndent().toByteArray()

    /** 构造一份自洽的 full 包内存内容 */
    private fun validEntries(version: Int = 101, type: String = "full"): MutableMap<String, ByteArray> {
        val files = listOf("catalog.json" to catalogJson, "scores/t1.musicxml" to scoreXml)
        val pack = """
            {"schemaVersion":1,"libraryId":"test","type":"$type","versionCode":$version,
             "versionName":"1.0.1","totalSize":${files.sumOf { it.second.size }},
             "fileCount":${files.size},"catalogPath":"catalog.json","files":[
               ${files.joinToString { """{"path":"${it.first}","sha256":"${sha(it.second)}","size":${it.second.size},"kind":"x"}""" }}
             ]}
        """.trimIndent().toByteArray()
        val map = linkedMapOf<String, ByteArray>("pack.json" to pack)
        map.putAll(files)
        return map
    }

    @Test
    fun `自洽的 full 包检查通过`() {
        val result = PackImporter.check(validEntries())
        assertTrue(result.reasons.toString(), result.ok)
        assertEquals(101, result.manifest?.versionCode)
        assertEquals(1, result.catalog?.scores?.size)
    }

    @Test
    fun `哈希被改动的包被拒绝并说明原因`() {
        val entries = validEntries()
        entries["scores/t1.musicxml"] = scoreXml.copyOf().also { it[0] = 'X'.code.toByte() }
        val result = PackImporter.check(entries)
        assertFalse(result.ok)
        assertTrue(result.reasons.toString(), result.reasons.any { it.contains("哈希") })
    }

    @Test
    fun `清单缺文件被拒绝`() {
        val entries = validEntries()
        entries.remove("scores/t1.musicxml")
        val result = PackImporter.check(entries)
        assertFalse(result.ok)
        assertTrue(result.reasons.toString(), result.reasons.any { it.contains("缺失") })
    }

    @Test
    fun `路径穿越被拒绝`() {
        val entries = validEntries()
        val pack = String(entries["pack.json"]!!)
            .replace("scores/t1.musicxml", "../../evil")
        entries["pack.json"] = pack.toByteArray()
        entries["../../evil"] = scoreXml
        val result = PackImporter.check(entries)
        assertFalse(result.ok)
        assertTrue(result.reasons.toString(), result.reasons.any { it.contains("路径") })
    }

    @Test
    fun `增量包在手动导入里被拒绝`() {
        val result = PackImporter.check(validEntries(type = "delta"))
        assertFalse(result.ok)
        assertTrue(result.reasons.toString(), result.reasons.any { it.contains("full") })
    }

    @Test
    fun `fileCount 不符被拒绝`() {
        val entries = validEntries()
        entries["pack.json"] = String(entries["pack.json"]!!)
            .replace("\"fileCount\":2", "\"fileCount\":9").toByteArray()
        val result = PackImporter.check(entries)
        assertFalse(result.ok)
        assertTrue(result.reasons.toString(), result.reasons.any { it.contains("文件数") })
    }

    @Test
    fun `坏 JSON 给出可读原因而不是崩溃`() {
        val result = PackImporter.check(linkedMapOf("pack.json" to "{oops".toByteArray()))
        assertFalse(result.ok)
        assertTrue(result.reasons.isNotEmpty())
    }

    @Test
    fun `catalog 重复 ID 被拒绝`() {
        val entries = validEntries()
        val dup = """
            {"libraryId":"test","versionCode":101,"scores":[
              {"id":"t1","title":"A","scorePath":"a.musicxml"},
              {"id":"t1","title":"B","scorePath":"b.musicxml"}
            ]}
        """.trimIndent().toByteArray()
        entries["catalog.json"] = dup
        // 同步 pack.json 里的哈希/大小，否则先撞到哈希校验
        val pack = String(entries["pack.json"]!!)
            .replace(sha(catalogJson), sha(dup))
            .replace("\"size\":${catalogJson.size}", "\"size\":${dup.size}")
        entries["pack.json"] = pack.toByteArray()
        val result = PackImporter.check(entries)
        assertFalse(result.ok)
        assertTrue(result.reasons.toString(), result.reasons.any { it.contains("重复") })
    }

    @Test
    fun `ZipReader 能读回 zip 里的全部条目`() {
        val bytes = ByteArrayOutputStream().use { bos ->
            ZipOutputStream(bos).use { zip ->
                for ((name, data) in validEntries()) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(data)
                    zip.closeEntry()
                }
            }
            bos.toByteArray()
        }
        val read = ZipReader.readAll(bytes)
        assertEquals(3, read.size)
        assertNotNull(read["pack.json"])
        assertTrue(read["scores/t1.musicxml"]!!.isNotEmpty())
    }

    @Test
    fun `逐文件校验统计正确数量`() {
        val entries = validEntries()
        val manifest = PackManifest.fromJson(String(entries["pack.json"]!!))
        val result = PackVerifier.verifyFiles(manifest) { entries[it] }
        assertTrue(result.failures.toString(), result.ok)
        assertEquals(2, result.verified)
    }
}
