package com.gang.piano.data

import com.gang.piano.domain.Difficulty
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UserLibraryTest {
    private fun makeScore(
        id: String,
        title: String,
    ): ScoreMeta =
        ScoreMeta(
            id = id,
            title = title,
            composer = "测试",
            arranger = null,
            difficulty = Difficulty.CUSTOM,
            keySignature = "",
            timeSignature = "",
            bpm = 100,
            durationSec = 10,
            pitchLow = 60,
            pitchHigh = 72,
            tags = listOf("我的导入"),
            coverPath = null,
            scorePath = "user-scores/$id.musicxml",
            midiPath = null,
            audio = AudioSet(null, null, null, "off", 0, 100),
            hasFingering = false,
            hasPedal = false,
            copyright = "用户导入",
        )

    private val xml = "<score-partwise><part id=\"P1\"/></score-partwise>"

    @Test
    fun `存储落盘并重新读出曲目`() {
        val folder = TemporaryFolder().apply { create() }
        val store = UserScoreStore(folder.root)
        val score = makeScore("user-1", "我的曲")
        store.add(score, xml)

        val loaded = store.load()
        assertEquals(1, loaded.size)
        assertEquals("我的曲", loaded.first().title)
        assertEquals(xml, store.readXml("user-1"))
        assertTrue(folder.root.resolve("user-scores/user-1.musicxml").exists())
    }

    @Test
    fun `删除后不再读出`() {
        val folder = TemporaryFolder().apply { create() }
        val store = UserScoreStore(folder.root)
        store.add(makeScore("user-1", "A"), xml)
        store.add(makeScore("user-2", "B"), xml)

        store.remove("user-1")
        val loaded = store.load()
        assertEquals(1, loaded.size)
        assertEquals("user-2", loaded.first().id)
        assertTrue(!folder.root.resolve("user-scores/user-1.musicxml").exists())
    }

    @Test
    fun `装饰器把用户曲目合并进曲库并路由读取`() {
        val folder = TemporaryFolder().apply { create() }
        val store = UserScoreStore(folder.root)
        store.add(makeScore("user-1", "我的曲"), xml)

        val baseCatalog = Catalog("test", 100, listOf(makeScore("builtin", "内置曲")))
        val base =
            object : LibrarySource {
                override val label = "内置曲库"

                override fun load() =
                    LibraryLoadResult(
                        PackManifest(1, "test", "full", 100, "1.0.0", 0, 0, "catalog.json", emptyList()),
                        baseCatalog,
                        0,
                        emptyList(),
                        0,
                    )

                override fun scoreXml(score: ScoreMeta) = "<base/>"

                override fun audioUri(
                    score: ScoreMeta,
                    kind: String,
                ) = "asset:///audio"

                override fun coverUri(score: ScoreMeta) = "asset:///cover"

                override fun fileBytes(relativePath: String) = "base".toByteArray()
            }
        val composite = CompositeLibrarySource(base, store)

        val loaded = composite.load()
        assertEquals(2, loaded.catalog.scores.size)
        assertEquals(xml, composite.scoreXml(loaded.catalog.scores.first { it.id == "user-1" }))
        assertEquals("<base/>", composite.scoreXml(loaded.catalog.scores.first { it.id == "builtin" }))
        assertNull(composite.audioUri(loaded.catalog.scores.first { it.id == "user-1" }, "demo"))
        assertEquals("asset:///audio", composite.audioUri(loaded.catalog.scores.first { it.id == "builtin" }, "demo"))
    }
}
