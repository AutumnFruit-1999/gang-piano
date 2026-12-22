@file:Suppress("InjectDispatcher", "UnnecessaryBracesAroundTrailingLambda") // Deterministic screenshot fixture.

package com.gang.piano.screenshot

import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.core.app.ActivityOptionsCompat
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.gang.piano.audio.FakeNativeAudioEngine
import com.gang.piano.data.Catalog
import com.gang.piano.data.LibraryLoadResult
import com.gang.piano.data.PackManifest
import com.gang.piano.data.ScoreMeta
import com.gang.piano.data.audio.PlaybackController
import com.gang.piano.data.audio.TrackInfo
import com.gang.piano.domain.Outcome
import com.gang.piano.domain.PracticeState
import com.gang.piano.domain.Settings
import com.gang.piano.domain.audio.AudioResolver
import com.gang.piano.domain.musicxml.MusicXmlParser
import com.gang.piano.ui.PracticePreset
import com.gang.piano.ui.UserImportState
import com.gang.piano.ui.component.QuietRoomShell
import com.gang.piano.ui.detail.ScoreDetailScreen
import com.gang.piano.ui.library.LibraryScreen
import com.gang.piano.ui.library.LibraryViewModel
import com.gang.piano.ui.player.FullScreenPlayer
import com.gang.piano.ui.practice.PracticeScreen
import com.gang.piano.ui.practice.PracticeViewModel
import com.gang.piano.ui.settings.SettingsScreen
import com.gang.piano.ui.settings.SettingsViewModel
import com.gang.piano.ui.theme.GangPianoTheme
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test

/** Actual Compose screens, with local deterministic data and no network/native audio. */
class QuietRoomScreenshotTest {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5)

    private fun fixtureStream() = javaClass.classLoader!!.getResourceAsStream("ode-to-joy.musicxml")!!

    private val timeline =
        (
            MusicXmlParser().parse(
                fixtureStream(),
            ) as Outcome.Success
        ).value
    private val scores =
        listOf("欢乐颂", "月光奏鸣曲", "雨滴前奏曲", "小星星变奏曲").mapIndexed { index, title ->
            ScoreMeta(
                "score-$index",
                title,
                "Ludwig van Beethoven",
                scorePath = "scores/$index.musicxml",
                bpm = 100,
                durationSec = 40,
                keySignature = "C Major",
                timeSignature = "4/4",
            )
        }
    private val library =
        LibraryLoadResult(PackManifest(versionCode = 101), Catalog(scores = scores), 4, emptyList(), 1)
    private val controller =
        PlaybackController(FakeNativeAudioEngine(), Dispatchers.Unconfined).apply {
            load(
                timeline,
                object : AudioResolver {
                    override suspend fun uriFor(kind: com.gang.piano.domain.AudioTrackKind) =
                        Outcome.Success("file:///demo.m4a")
                },
                TrackInfo(scores[0].id, scores[0].title, scores[0].composer, timeline.durationMs, 100),
            )
        }
    private val vm =
        mockk<LibraryViewModel>(relaxed = true).also { vm ->
            every { vm.initialLibraryPrefs } returns Settings()
            every { vm.recentScoreIds() } returns listOf(scores[0].id)
            every { vm.practiceStateOf(any()) } returns
                PracticeState(lastMeasure = 3, practicedMs = 65000, updatedAt = 1)
            every { vm.isFavorite(any()) } answers { firstArg<String>() == scores[0].id }
            every { vm.isScoreCached(any()) } returns true
            every { vm.isOnlineMode } returns false
            every { vm.onlineSource } returns null
            every { vm.userImportState } returns UserImportState.Idle
            every { vm.coverUriOf(any()) } returns null
            every { vm.timelineOf(any()) } returns timeline
            every { vm.settings } returns Settings()
        }
    private val practice =
        mockk<PracticeViewModel>(relaxed = true).also { vm ->
            every { vm.controller } returns controller
            every { vm.practiceStateOf(any()) } returns PracticeState()
            every { vm.practicedBaseOf(any()) } returns 0L
            every { vm.presetOf(any()) } returns PracticePreset()
            every { vm.observeLifecycle(any()) } returns {}
        }
    private val settings =
        mockk<SettingsViewModel>(relaxed = true).also { vm ->
            every { vm.settings } returns Settings()
        }

    private val activityOwner =
        object : ActivityResultRegistryOwner {
            override val activityResultRegistry =
                object : ActivityResultRegistry() {
                    override fun <I, O> onLaunch(
                        requestCode: Int,
                        contract: ActivityResultContract<I, O>,
                        input: I,
                        options: ActivityOptionsCompat?,
                    ) = Unit
                }
        }

    private fun capture(
        route: String,
        content: @Composable () -> Unit,
    ) {
        listOf("phone" to DeviceConfig.PIXEL_5, "tablet" to DeviceConfig.NEXUS_10).forEach { (name, device) ->
            paparazzi.unsafeUpdateConfig(device)
            paparazzi.snapshot("${route.replace('/', '-') }-$name") {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides activityOwner) {
                    GangPianoTheme(darkTheme = false) { Surface { QuietRoomShell(route, {}) { content() } } }
                }
            }
        }
    }

    @Test fun library() = capture("library") { LibraryScreen(vm, library, {}, {}) }

    @Test fun favorites() = capture("favorites") { LibraryScreen(vm, library, {}, {}, "favorites") }

    @Test fun downloads() = capture("downloads") { LibraryScreen(vm, library, {}, {}, "downloads") }

    @Test fun detail() = capture("detail/score-0") { ScoreDetailScreen(vm, practice, scores[0], {}, {}, {}) }

    @Test fun practice() = capture("practice/score-0") { PracticeScreen(vm, practice, settings, scores[0], {}, {}) }

    @Test fun player() = capture("player") { FullScreenPlayer(controller, {}) }

    @Test fun settings() = capture("settings") { SettingsScreen(settings, vm, {}) }
}
