package com.gang.piano.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import java.util.Locale

class UpdateCheckerTest {
    private fun sha(bytes: ByteArray): String {
        val d = MessageDigest.getInstance("SHA-256").digest(bytes)
        return d.joinToString("") { String.format(Locale.ROOT, "%02x", it) }
    }

    private fun manifest(
        version: Int = 101,
        libraryId: String = "gang-piano-library",
        name: String = "library_patch_100_101.zip",
    ): String =
        """
        {"schemaVersion":1,"libraryId":"$libraryId","latestVersionCode":$version,
         "latestVersionName":"1.0.1","package":"$name","sha256":"abc123",
         "size":1234,"notes":"改了曲名"}
        """.trimIndent()

    @Test
    fun `有新版本时返回更新信息`() {
        val result = UpdateChecker.check(manifest(), currentVersion = 100)
        assertTrue(result.hasUpdate)
        assertEquals(101, result.info?.latestVersionCode)
        assertEquals("library_patch_100_101.zip", result.info?.packageName)
        assertNull(result.reason)
    }

    @Test
    fun `版本不比当前新时不更新`() {
        val result = UpdateChecker.check(manifest(version = 100), currentVersion = 100)
        assertFalse(result.hasUpdate)
        assertNull(result.info)
    }

    @Test
    fun `曲库 ID 不一致时不更新`() {
        val result =
            UpdateChecker.check(
                manifest(libraryId = "other-library"),
                currentVersion = 100,
                currentLibraryId = "gang-piano-library",
            )
        assertFalse(result.hasUpdate)
        assertTrue(result.reason.toString(), result.reason!!.contains("曲库"))
    }

    @Test
    fun `坏 manifest 给出原因而不是崩溃`() {
        val result = UpdateChecker.check("{oops", currentVersion = 100)
        assertFalse(result.hasUpdate)
        assertTrue(result.reason!!.isNotEmpty())
    }

    @Test
    fun `下载内容哈希不符被拒绝`() {
        val bytes = "zip content".toByteArray()
        val info =
            UpdateInfo(
                schemaVersion = 1,
                libraryId = "gang-piano-library",
                latestVersionCode = 101,
                latestVersionName = "1.0.1",
                packageName = "p.zip",
                sha256 = "deadbeef",
                size = bytes.size.toLong(),
                notes = "",
            )
        val result = UpdateChecker.verifyDownload(bytes, info)
        assertFalse(result.ok)
        assertTrue(result.reason!!.contains("哈希"))
    }

    @Test
    fun `下载内容大小不符被拒绝`() {
        val bytes = "zip content".toByteArray()
        val info =
            UpdateInfo(
                schemaVersion = 1,
                libraryId = "gang-piano-library",
                latestVersionCode = 101,
                latestVersionName = "1.0.1",
                packageName = "p.zip",
                sha256 = sha(bytes),
                size = 999,
                notes = "",
            )
        val result = UpdateChecker.verifyDownload(bytes, info)
        assertFalse(result.ok)
        assertTrue(result.reason!!.contains("大小"))
    }

    @Test
    fun `正确下载内容通过校验`() {
        val bytes = "zip content".toByteArray()
        val info =
            UpdateInfo(
                schemaVersion = 1,
                libraryId = "gang-piano-library",
                latestVersionCode = 101,
                latestVersionName = "1.0.1",
                packageName = "p.zip",
                sha256 = sha(bytes),
                size = bytes.size.toLong(),
                notes = "",
            )
        val result = UpdateChecker.verifyDownload(bytes, info)
        assertTrue(result.reason.toString(), result.ok)
    }
}
