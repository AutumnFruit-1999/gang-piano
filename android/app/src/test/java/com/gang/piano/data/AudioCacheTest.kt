package com.gang.piano.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class AudioCacheTest {

    @Test
    fun `保存读取与按曲目清理`() {
        val root = Files.createTempDirectory("piano-audio-cache").toFile()
        val cache = AudioCache(root)
        val path = "audio/score-1/demo.m4a"

        assertFalse(cache.has(path))
        cache.save(path, byteArrayOf(1, 2, 3))
        assertTrue(cache.has(path))
        assertArrayEquals(byteArrayOf(1, 2, 3), cache.read(path))

        cache.removeScore("score-1")
        assertFalse(cache.has(path))
    }

    @Test
    fun `路径穿越被拒绝`() {
        val root = Files.createTempDirectory("piano-audio-cache").toFile()
        val cache = AudioCache(root)

        assertFalse(cache.save("../../evil.m4a", byteArrayOf(9)))
        assertFalse(cache.has("../../evil.m4a"))
    }
}
