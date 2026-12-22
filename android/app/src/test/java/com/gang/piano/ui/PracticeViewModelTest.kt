package com.gang.piano.ui

import androidx.lifecycle.ViewModelStore
import com.gang.piano.audio.FakeNativeAudioEngine
import com.gang.piano.data.audio.PlaybackController
import com.gang.piano.data.local.AppDatabase
import com.gang.piano.data.local.PracticeStateDao
import com.gang.piano.data.local.toEntity
import com.gang.piano.domain.AudioTrackKind
import com.gang.piano.domain.Outcome
import com.gang.piano.domain.PracticeState
import com.gang.piano.domain.audio.AudioResolver
import com.gang.piano.domain.musicxml.MusicXmlParser
import com.gang.piano.ui.practice.PracticeViewModel
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PracticeViewModelTest {
    private fun fixtureStream() = javaClass.classLoader!!.getResourceAsStream("ode-to-joy.musicxml")!!

    @Test
    fun `restore progress then reentering same score does not count practice twice`() =
        runTest {
            val dispatcher = UnconfinedTestDispatcher(testScheduler)
            Dispatchers.setMain(dispatcher)
            val dao = mockk<PracticeStateDao>(relaxed = true)
            val database = mockk<AppDatabase>()
            every { database.practiceStates() } returns dao
            val saved = PracticeState(playheadMs = 1200, practicedMs = 8000, speed = .75f, updatedAt = 1)
            coEvery { dao.all() } returns listOf(saved.toEntity("song"))
            val controller = PlaybackController(FakeNativeAudioEngine(), dispatcher)
            val vm = PracticeViewModel(database, controller, dispatcher)
            val store = ViewModelStore()
            store.put("practice", vm)
            try {
                vm.ensureLoaded()
                assertTrue(vm.recordsReady)
                val timeline =
                    (
                        MusicXmlParser().parse(
                            fixtureStream(),
                        ) as Outcome.Success
                    ).value
                val resolver =
                    object : AudioResolver {
                        override suspend fun uriFor(kind: AudioTrackKind) = Outcome.Success("file:///demo.m4a")
                    }
                vm.loadForScore("song", "Song", "Composer", timeline, resolver)
                assertEquals(1200L, controller.playheadMs.value)
                assertEquals(.75f, controller.speed.value)
                controller.seekTo(1800)
                vm.persistLatestSnapshot()
                vm.loadForScore("song", "Song", "Composer", timeline, resolver)
                vm.persistLatestSnapshot()
                assertEquals(8000L, vm.practiceStateOf("song").practicedMs)
                assertEquals(1800L, vm.practiceStateOf("song").playheadMs)
                coVerify {
                    dao.upsert(
                        match { it.scoreId == "song" && it.playheadMs == 1800L && it.practicedMs == 8000L },
                    )
                }
            } finally {
                store.clear()
                Dispatchers.resetMain()
            }
        }
}
