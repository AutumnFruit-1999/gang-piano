package com.gang.piano.data

import org.junit.Assert.assertEquals
import org.junit.Test

class RangeDownloadTest {
    @Test
    fun `分段规划覆盖全部字节且不越界`() {
        val chunks = RangePlanner.chunks(1000L, 300L)
        assertEquals(4, chunks.size)
        assertEquals(RangeChunk(0L, 299L), chunks[0])
        assertEquals(RangeChunk(900L, 999L), chunks[3])
    }

    @Test
    fun `小于分段大小时只请求一次`() {
        val chunks = RangePlanner.chunks(120L, 300L)
        assertEquals(1, chunks.size)
        assertEquals(RangeChunk(0L, 119L), chunks[0])
    }

    @Test
    fun `空文件不产生分段`() {
        assertEquals(emptyList<RangeChunk>(), RangePlanner.chunks(0L, 300L))
    }

    @Test
    fun `更新清单带细粒度曲目版本`() {
        val text =
            """
            {
              "schemaVersion": 1,
              "libraryId": "gang-piano-library",
              "latestVersionCode": 104,
              "latestVersionName": "1.0.4",
              "package": "library_patch_103_104.zip",
              "sha256": "abc",
              "size": 123,
              "notes": "",
              "scoreVersions": {"score-a": 103, "score-b": 104},
              "changedScores": ["score-b"]
            }
            """.trimIndent()

        val info = UpdateInfo.fromJson(text)
        assertEquals(2, info.scoreVersions.size)
        assertEquals(104, info.scoreVersions["score-b"])
        assertEquals(listOf("score-b"), info.changedScores)
    }
}
