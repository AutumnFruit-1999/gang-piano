package com.gang.piano.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 在线曲库封面地址：目录有 coverPath 才拼服务端取图地址，否则返回 null 走占位图。 */
class OnlineLibrarySourceCoverTest {
    private val folder = TemporaryFolder().apply { create() }
    private val source = OnlineLibrarySource("http://10.0.2.2:9999", folder.root)

    private fun score(coverPath: String?): ScoreMeta =
        ScoreMeta(
            id = "ode-to-joy",
            title = "欢乐颂",
            scorePath = "scores/ode-to-joy.musicxml",
            coverPath = coverPath,
        )

    @Test
    fun `有封面时返回服务端取图地址`() {
        assertEquals(
            "http://10.0.2.2:9999/app/scores/ode-to-joy/cover",
            source.coverUri(score("covers/ode-to-joy.jpg")),
        )
    }

    @Test
    fun `无封面时返回 null`() {
        assertNull(source.coverUri(score(null)))
        assertNull(source.coverUri(score("")))
        assertNull(source.coverUri(score("   ")))
    }
}
