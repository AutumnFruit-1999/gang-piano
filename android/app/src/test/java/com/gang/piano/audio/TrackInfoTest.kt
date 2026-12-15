package com.gang.piano.audio

import com.gang.piano.data.audio.TrackInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class TrackInfoTest {
    @Test
    fun `data class fields round-trip`() {
        val info =
            TrackInfo(
                scoreId = "score-001",
                title = "小星星变奏曲",
                composer = "Mozart",
                durationMs = 180_000L,
            )
        assertEquals("score-001", info.scoreId)
        assertEquals("小星星变奏曲", info.title)
        assertEquals("Mozart", info.composer)
        assertEquals(180_000L, info.durationMs)
    }

    @Test
    fun `copy changes only specified field`() {
        val original = TrackInfo("a", "Title", "Composer", 1000L)
        val modified = original.copy(title = "New Title")
        assertEquals("New Title", modified.title)
        assertEquals("Composer", modified.composer)
    }

    @Test
    fun `equality based on all fields`() {
        val a = TrackInfo("1", "T", "C", 100)
        val b = TrackInfo("1", "T", "C", 100)
        val c = TrackInfo("1", "T", "C", 200)
        assertEquals(a, b)
        assertNotEquals(a, c)
    }
}
