package com.gang.piano.data

import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OnlineLibraryProductionTest {
    @get:Rule val folder = TemporaryFolder()

    private fun catalog(
        version: Int,
        title: String = "First",
    ) =
        """{"versionCode":$version,"scores":[{"id":"same-id","title":"$title","scorePath":"scores/a.musicxml","contentVersion":"v$version","audio":{"demo":"audio/a/demo.m4a"}}]}"""

    private fun reply(body: String) = MockResponse.Builder().body(body).build()

    @Test
    fun `load is lazy and new content invalidates cached score and audio`() {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(reply(catalog(101)))
            val source = OnlineLibrarySource(server.url("/").toString(), folder.root)
            val score =
                source
                    .load()
                    .catalog.scores
                    .single()
            assertEquals(1, server.requestCount)
            assertFalse(source.isCached(score.id))
            server.enqueue(reply("<score-partwise/>"))
            source.scoreXml(score)
            server.enqueue(reply("audio-data"))
            assertEquals("audio-data", source.fileBytes("audio/a/demo.m4a").decodeToString())
            assertTrue(source.isCached(score.id))
            assertTrue(source.audioUri(score, "demo")!!.startsWith("file:"))
            server.enqueue(reply(catalog(102)))
            source.load()
            assertFalse(source.isCached(score.id))
            assertTrue(source.audioUri(score, "demo")!!.endsWith("?version=102"))
            val missing = score.copy(audio = AudioSet())
            assertNull(source.audioUri(missing, "demo"))
        }
    }

    @Test
    fun `different servers never share cached scores with identical ids`() {
        MockWebServer().use { first ->
            MockWebServer().use { second ->
                first.start()
                second.start()
                first.enqueue(reply(catalog(101)))
                first.enqueue(reply("first-score"))
                val one = OnlineLibrarySource(first.url("/").toString(), folder.root)
                one.scoreXml(
                    one
                        .load()
                        .catalog.scores
                        .single(),
                )
                second.enqueue(reply(catalog(101)))
                val two = OnlineLibrarySource(second.url("/").toString(), folder.root)
                val score =
                    two
                        .load()
                        .catalog.scores
                        .single()
                assertFalse(two.isCached(score.id))
                second.enqueue(reply("second-score"))
                assertEquals("second-score", two.scoreXml(score))
                assertEquals("first-score", one.scoreXml(score))
            }
        }
    }
}
