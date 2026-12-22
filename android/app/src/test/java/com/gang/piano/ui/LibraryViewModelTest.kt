package com.gang.piano.ui

import android.content.Context
import com.gang.piano.data.Catalog
import com.gang.piano.data.LibraryLoadResult
import com.gang.piano.data.LibrarySource
import com.gang.piano.data.LibrarySourceFactory
import com.gang.piano.data.MissingServerConfig
import com.gang.piano.data.PackManifest
import com.gang.piano.data.ScoreMeta
import com.gang.piano.data.SettingsStore
import com.gang.piano.domain.Difficulty
import com.gang.piano.domain.Settings
import com.gang.piano.domain.repository.PracticeRepository
import com.gang.piano.domain.repository.UserScoreRepository
import com.gang.piano.ui.library.Entry
import com.gang.piano.ui.library.LibraryViewModel
import com.gang.piano.ui.library.Sort
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

/**
 * LibraryViewModel 三态测试：加载中→就绪 / 失败→Failed / 未配置→NeedsConfig。
 *
 * ViewModel 内部用 Dispatchers.IO，测试用 UnconfinedTestDispatcher
 * 把 Main 和 IO 都替换成立即执行模式。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModelTest {
    @get:Rule
    val tmpDir = TemporaryFolder()

    private val testDispatcher = UnconfinedTestDispatcher()

    private lateinit var context: Context
    private lateinit var sourceFactory: LibrarySourceFactory
    private lateinit var settingsStore: SettingsStore
    private lateinit var practiceRepo: PracticeRepository
    private lateinit var userScoreRepo: UserScoreRepository

    private val testScore = ScoreMeta(id = "s1", title = "Score 1", composer = "Test", scorePath = "scores/s1.musicxml")
    private val catalog = Catalog(scores = listOf(testScore))
    private val loadResult =
        LibraryLoadResult(
            catalog = catalog,
            manifest = PackManifest(versionCode = 1, versionName = "1.0", fileCount = 1),
            verifiedFiles = 1,
            failures = emptyList(),
            elapsedMs = 10,
        )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)

        context = mockk(relaxed = true)
        every { context.filesDir } returns tmpDir.newFolder("files")

        settingsStore = mockk()
        every { settingsStore.load() } returns Settings()

        sourceFactory = mockk()
        practiceRepo = mockk(relaxed = true)
        userScoreRepo = mockk(relaxed = true)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createVm(): LibraryViewModel =
        LibraryViewModel(context, sourceFactory, practiceRepo, userScoreRepo, settingsStore, testDispatcher)

    private fun onlineSource(): LibrarySource =
        mockk<LibrarySource>().also { source ->
            every { sourceFactory.create(any()) } answers {
                if (firstArg<Settings>().updateUrl.isBlank()) throw MissingServerConfig()
                source
            }
            every { source.load() } returns loadResult
            every { source.online } returns true
            every { source.isCached(any()) } returns false
        }

    @Test
    fun `library preferences then repeated refresh preserve server connection`() =
        runTest(testDispatcher) {
            var persisted = Settings(updateUrl = "https://piano.example")
            every { settingsStore.load() } answers { persisted }
            coEvery { settingsStore.update(any()) } answers {
                firstArg<(Settings) -> Settings>()(persisted).also { updated -> persisted = updated }
            }
            onlineSource()
            val vm = createVm()

            repeat(3) {
                vm.saveLibraryPrefs(Entry.ALL, setOf(Difficulty.entries.first()), Sort.entries.first(), true)
                vm.reload()
                assertEquals("https://piano.example", persisted.updateUrl)
                assertNotNull(vm.scoreById("s1"))
                assertTrue(vm.isOnlineMode)
                assertFalse(vm.needsServerConfig)
                assertNull(vm.error)
            }
        }

    @Test
    fun `initial preferences reflect persisted settings`() =
        runTest(testDispatcher) {
            val persisted =
                Settings(
                    updateUrl = "https://piano.example",
                    librarySort = Sort.entries.last().key,
                    libraryDifficulties = setOf(Difficulty.entries.first().key),
                    libraryListMode = true,
                )
            every { settingsStore.load() } returns persisted
            onlineSource()

            val vm = createVm()

            assertEquals(persisted, vm.initialLibraryPrefs)
            assertFalse(vm.needsServerConfig)
        }

    @Test
    fun `library preferences preserve settings changed since last reload`() =
        runTest(testDispatcher) {
            var persisted = Settings(updateUrl = "https://old.example")
            every { settingsStore.load() } answers { persisted }
            coEvery { settingsStore.update(any()) } answers {
                firstArg<(Settings) -> Settings>()(persisted).also { updated -> persisted = updated }
            }
            onlineSource()
            val vm = createVm()
            persisted =
                persisted.copy(
                    updateUrl = "https://new.example",
                    importedVersion = 7,
                    sf2Filename = "grand.sf2",
                    audioOffsetMs = 120,
                )
            val before = persisted

            vm.saveLibraryPrefs(Entry.RECENT, emptySet(), Sort.entries.first(), true)

            assertEquals(
                before.copy(
                    libraryEntry = Entry.RECENT.key,
                    librarySort = Sort.entries.first().key,
                    libraryListMode = true,
                ),
                persisted,
            )
        }

    @Test
    fun `reload - successful load sets library and clears error`() =
        runTest(testDispatcher) {
            val source = mockk<LibrarySource>()
            every { sourceFactory.create(any()) } returns source
            every { source.load() } returns loadResult
            every { source.label } returns "在线"
            every { source.online } returns false
            every { source.isCached(any()) } returns true

            val vm = createVm()

            assertFalse("加载完应不再 loading", vm.loading)
            assertNull("成功时 error 应为 null", vm.error)
            assertNotNull("library 应已赋值", vm.library)
            assertTrue(
                vm.library!!
                    .catalog.scores.size == 1,
            )
        }

    @Test
    fun `reload - IOException sets error state`() =
        runTest(testDispatcher) {
            every { sourceFactory.create(any()) } throws IOException("模拟网络故障")

            val vm = createVm()

            assertFalse("加载完应不再 loading", vm.loading)
            assertNotNull("error 应不为 null", vm.error)
            assertNull("library 应为 null", vm.library)
        }

    @Test
    fun `reload - MissingServerConfig leaves library null`() =
        runTest(testDispatcher) {
            every { sourceFactory.create(any()) } throws MissingServerConfig()

            val vm = createVm()

            assertFalse(vm.loading)
            assertNull("未配置时 library 应为 null", vm.library)
        }

    @Test
    fun `scoreById - returns correct score`() =
        runTest(testDispatcher) {
            val source = mockk<LibrarySource>()
            every { sourceFactory.create(any()) } returns source
            every { source.load() } returns loadResult
            every { source.label } returns "在线"
            every { source.online } returns false
            every { source.isCached(any()) } returns true

            val vm = createVm()

            val found = vm.scoreById("s1")
            assertNotNull(found)
            assertTrue(found!!.title == "Score 1")

            val notFound = vm.scoreById("not-exist")
            assertNull(notFound)
        }

    @Test
    fun `favorites - toggle adds and removes`() =
        runTest(testDispatcher) {
            val source = mockk<LibrarySource>()
            every { sourceFactory.create(any()) } returns source
            every { source.load() } returns loadResult
            every { source.label } returns "在线"
            every { source.online } returns false
            every { source.isCached(any()) } returns true

            val vm = createVm()

            assertFalse(vm.isFavorite("s1"))
            vm.toggleFavorite("s1")
            assertTrue(vm.isFavorite("s1"))
            vm.toggleFavorite("s1")
            assertFalse(vm.isFavorite("s1"))
        }
}
