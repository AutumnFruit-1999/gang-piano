package com.gang.piano.domain

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * domain 层新增 Repository 模型类的覆盖测试。
 * 确保 data class 的构造、属性访问、equals/hashCode/toString 均被覆盖。
 */
class RepositoryModelsTest {
    @Test
    fun `ConnectionReport holds diagnostic data`() {
        val report =
            ConnectionReport(
                url = "https://example.com",
                scoreCount = 42,
                elapsedMs = 123,
                httpCode = 200,
            )
        assertEquals("https://example.com", report.url)
        assertEquals(42, report.scoreCount)
        assertEquals(123L, report.elapsedMs)
        assertEquals(200, report.httpCode)
        assertNotNull(report.toString())
        assertEquals(report, report.copy())
    }

    @Test
    fun `ImportReport holds import result`() {
        val report = ImportReport(title = "Test Song", droppedNotes = 3)
        assertEquals("Test Song", report.title)
        assertEquals(3, report.droppedNotes)

        val defaultDrop = ImportReport(title = "No drops")
        assertEquals(0, defaultDrop.droppedNotes)
    }

    @Test
    fun `LibraryImportReport holds pack import result`() {
        val report = LibraryImportReport(version = 5, scoreCount = 100)
        assertEquals(5, report.version)
        assertEquals(100, report.scoreCount)
    }

    @Test
    fun `ImportSource holds name and stream factory`() =
        runTest {
            val source =
                ImportSource(
                    displayName = "test.musicxml",
                    openStream = { Outcome.Success("hello".toByteArray()) },
                )
            assertEquals("test.musicxml", source.displayName)
            val result = source.openStream()
            assertTrue(result is Outcome.Success)
        }

    @Test
    fun `SoundFontInfo holds metadata`() {
        val info =
            SoundFontInfo(
                filename = "piano.sf2",
                label = "Grand Piano",
                description = "A grand piano",
                size = 1024L,
            )
        assertEquals("piano.sf2", info.filename)
        assertEquals("Grand Piano", info.label)
        assertEquals("A grand piano", info.description)
        assertEquals(1024L, info.size)
    }

    @Test
    fun `SoundFontState sealed hierarchy`() {
        val unloaded: SoundFontState = SoundFontState.Unloaded
        assertNotNull(unloaded)

        val downloading = SoundFontState.Downloading("test.sf2", 500L, 1000L)
        assertEquals("test.sf2", downloading.filename)
        assertEquals(500L, downloading.bytesRead)
        assertEquals(1000L, downloading.totalBytes)

        val ready = SoundFontState.Ready("test.sf2")
        assertEquals("test.sf2", ready.filename)

        val failed = SoundFontState.Failed("test.sf2", AppError.CacheMiss)
        assertEquals("test.sf2", failed.filename)
        assertEquals(AppError.CacheMiss, failed.error)
    }

    @Test
    fun `AudioTrackKind ofKey returns correct variant`() {
        assertEquals(AudioTrackKind.DEMO, AudioTrackKind.ofKey("demo"))
        assertEquals(AudioTrackKind.ACCOMPANIMENT, AudioTrackKind.ofKey("accompaniment"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `AudioTrackKind ofKey rejects unknown key`() {
        AudioTrackKind.ofKey("invalid")
    }
}
