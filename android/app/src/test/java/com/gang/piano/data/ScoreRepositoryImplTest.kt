package com.gang.piano.data

import com.gang.piano.data.repository.ScoreRepositoryImpl
import com.gang.piano.domain.AppError
import com.gang.piano.domain.AudioTrackKind
import com.gang.piano.domain.Outcome
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

/**
 * ScoreRepositoryImpl 三级缓存决策表测试。
 *
 * | 内存 | 磁盘 | 网络 | 结果           |
 * |------|------|------|---------------|
 * |  有  |  —   |  —   | 命中内存       |
 * |  无  |  有  |  —   | 命中磁盘，写内存 |
 * |  无  |  无  |  有  | 命中网络，写磁盘+内存 |
 * |  无  |  无  |  无  | CacheMiss      |
 * |  无  |  无  | 网络错 | Network 错误  |
 * |  无  |  有  | 解析错 | Parse 错误    |
 */
class ScoreRepositoryImplTest {
    @get:Rule
    val tmpDir = TemporaryFolder()

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var source: LibrarySource
    private lateinit var factory: LibrarySourceFactory
    private lateinit var settingsStore: SettingsStore
    private lateinit var context: android.content.Context
    private lateinit var repo: ScoreRepositoryImpl

    private val minimalXml =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE score-partwise PUBLIC "-//Recordare//DTD MusicXML 4.0 Partwise//EN" "http://www.musicxml.org/dtds/partwise.dtd">
        <score-partwise version="4.0">
          <part-list><score-part id="P1"><part-name>Piano</part-name></score-part></part-list>
          <part id="P1">
            <measure number="1">
              <attributes><divisions>1</divisions><time><beats>4</beats><beat-type>4</beat-type></time>
              <clef><sign>G</sign><line>2</line></clef></attributes>
              <note><pitch><step>C</step><octave>4</octave></pitch><duration>4</duration><type>whole</type></note>
            </measure>
          </part>
        </score-partwise>
        """.trimIndent()

    private val testScore =
        ScoreMeta(
            id = "test-1",
            title = "Test",
            composer = "Tester",
            scorePath = "scores/test-1.musicxml",
        )

    private val catalog = Catalog(scores = listOf(testScore))
    private val loadResult =
        LibraryLoadResult(
            catalog = catalog,
            manifest = PackManifest(versionCode = 1, versionName = "1.0", fileCount = 1),
            verifiedFiles = 1,
            failures = emptyList(),
            elapsedMs = 0,
        )

    @Before
    fun setUp() {
        source = mockk()
        factory = mockk()
        settingsStore = mockk()

        val settings =
            com.gang.piano.domain
                .Settings()
        every { settingsStore.load() } returns settings
        every { factory.create(any()) } returns source
        every { source.load() } returns loadResult

        context = mockk(relaxed = true)
        val filesDir = tmpDir.newFolder("files")
        every { context.filesDir } returns filesDir

        repo =
            ScoreRepositoryImpl(
                context = context,
                settingsStore = settingsStore,
                sourceFactory = factory,
                io = testDispatcher,
            )
    }

    @Test
    fun `timeline - memory hit returns cached`() =
        runTest(testDispatcher) {
            every { source.scoreXml(testScore) } returns minimalXml
            // 第一次：从网络+解析
            val first = repo.timeline("test-1")
            assertTrue("首次应成功", first is Outcome.Success)
            // 第二次：应命中内存（不再调 scoreXml）
            val second = repo.timeline("test-1")
            assertTrue("二次应成功", second is Outcome.Success)
            verify(exactly = 1) { source.scoreXml(testScore) }
        }

    @Test
    fun `timeline - disk hit parses and caches to memory`() =
        runTest(testDispatcher) {
            // 预写磁盘缓存
            val cacheDir = java.io.File(context.filesDir, "score-cache")
            cacheDir.mkdirs()
            java.io.File(cacheDir, "test-1.musicxml").writeText(minimalXml)

            val result = repo.timeline("test-1")
            assertTrue("磁盘命中应成功", result is Outcome.Success)
            val tl = (result as Outcome.Success).value
            assertTrue("应有至少 1 个小节", tl.measures.isNotEmpty())
            // 不应调用网络源
            verify(exactly = 0) { source.scoreXml(any()) }
        }

    @Test
    fun `timeline - network fetch writes disk and memory`() =
        runTest(testDispatcher) {
            every { source.scoreXml(testScore) } returns minimalXml
            val result = repo.timeline("test-1")
            assertTrue("网络获取应成功", result is Outcome.Success)
            // 验证磁盘已缓存
            val cached = java.io.File(context.filesDir, "score-cache/test-1.musicxml")
            assertTrue("磁盘应已缓存", cached.isFile)
            assertEquals(minimalXml, cached.readText())
        }

    @Test
    fun `timeline - score not in catalog returns CacheMiss`() =
        runTest(testDispatcher) {
            val result = repo.timeline("not-exist")
            assertTrue("不存在的曲目应返回 CacheMiss", result is Outcome.Failure)
            assertEquals(AppError.CacheMiss, (result as Outcome.Failure).error)
        }

    @Test
    fun `timeline - IOException maps to Network error`() =
        runTest(testDispatcher) {
            every { source.scoreXml(testScore) } throws IOException("模拟网络错误")
            val result = repo.timeline("test-1")
            assertTrue("IO异常应映射为 Failure", result is Outcome.Failure)
            assertTrue(
                "应为 Network 错误",
                (result as Outcome.Failure).error is AppError.Network,
            )
        }

    @Test
    fun `timeline - malformed xml maps to Parse error`() =
        runTest(testDispatcher) {
            every { source.scoreXml(testScore) } returns "<invalid>not-musicxml</invalid>"
            val result = repo.timeline("test-1")
            assertTrue("非法XML应映射为 Failure", result is Outcome.Failure)
            assertTrue(
                "应为 Parse 错误",
                (result as Outcome.Failure).error is AppError.Parse,
            )
        }

    @Test
    fun `audioUri - returns uri from source`() =
        runTest(testDispatcher) {
            every { source.audioUri(testScore, "demo") } returns "file:///audio/demo.mp3"
            val result = repo.audioUri("test-1", AudioTrackKind.DEMO)
            assertTrue(result is Outcome.Success)
            assertEquals("file:///audio/demo.mp3", (result as Outcome.Success).value)
        }

    @Test
    fun `audioUri - missing audio returns AudioUnavailable`() =
        runTest(testDispatcher) {
            every { source.audioUri(testScore, "demo") } returns null
            val result = repo.audioUri("test-1", AudioTrackKind.DEMO)
            assertTrue(result is Outcome.Failure)
            assertTrue((result as Outcome.Failure).error is AppError.AudioUnavailable)
        }

    @Test
    fun `clearCache - removes disk and memory`() =
        runTest(testDispatcher) {
            every { source.scoreXml(testScore) } returns minimalXml
            repo.timeline("test-1")
            // 确认缓存已存在
            val cached = java.io.File(context.filesDir, "score-cache/test-1.musicxml")
            assertTrue(cached.isFile)
            // 清除
            repo.clearCache("test-1")
            assertTrue("磁盘应已清除", !cached.isFile)
            // 重新获取应再次调用网络
            repo.timeline("test-1")
            verify(exactly = 2) { source.scoreXml(testScore) }
        }
}
