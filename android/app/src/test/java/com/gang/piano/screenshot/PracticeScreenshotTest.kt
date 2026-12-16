package com.gang.piano.screenshot

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.gang.piano.ui.practice.LoopRangePicker
import com.gang.piano.ui.practice.PracticeControlBar
import com.gang.piano.ui.practice.PracticeProgress
import com.gang.piano.ui.score.ScoreControlBar
import com.gang.piano.ui.score.ScoreTopBar
import com.gang.piano.ui.theme.GangPianoTheme
import com.gang.piano.ui.theme.Space
import org.junit.Rule
import org.junit.Test

/**
 * B6 新增组件 Paparazzi 截图。
 *
 * 覆盖：PracticeControlBar / PracticeProgress / LoopRangePicker / ScoreControlBar / ScoreTopBar
 * 每个组件 × 2 态 × 3 尺寸 × 2 明暗。
 */
class PracticeScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5)

    private data class Device(
        val name: String,
        val config: DeviceConfig,
    )

    private val devices =
        listOf(
            Device("Phone", DeviceConfig.PIXEL_5),
            Device("PhonePortrait", DeviceConfig.PIXEL_5.copy(screenWidth = 360, screenHeight = 800)),
            Device("Tablet", DeviceConfig.NEXUS_10),
        )

    private fun forAllVariants(
        component: String,
        state: String,
        content: @androidx.compose.runtime.Composable (Boolean) -> Unit,
    ) {
        listOf(false, true).forEach { dark ->
            val theme = if (dark) "Dark" else "Light"
            devices.forEach { device ->
                paparazzi.unsafeUpdateConfig(device.config)
                paparazzi.snapshot(name = "$component-$state-$theme-${device.name}") {
                    GangPianoTheme(darkTheme = dark) {
                        Box(Modifier.padding(Space.lg)) { content(dark) }
                    }
                }
            }
        }
    }

    // ── PracticeControlBar ──────────────────────────────

    @Test
    fun practiceControlBar_playing() {
        forAllVariants("PracticeControlBar", "Playing") {
            PracticeControlBar(
                playing = true,
                bpm = 100,
                originalBpm = 100,
                onTogglePlay = {},
                onRestart = {},
                onBpmChange = {},
                onMoreClick = {},
            )
        }
    }

    @Test
    fun practiceControlBar_paused() {
        forAllVariants("PracticeControlBar", "Paused") {
            PracticeControlBar(
                playing = false,
                bpm = 60,
                originalBpm = 120,
                onTogglePlay = {},
                onRestart = {},
                onBpmChange = {},
                onMoreClick = {},
            )
        }
    }

    // ── PracticeProgress ────────────────────────────────

    @Test
    fun practiceProgress_midway() {
        forAllVariants("PracticeProgress", "Midway") {
            PracticeProgress(
                playheadMs = 30000L,
                durationMs = 120000L,
                totalMeasures = 48,
                lastPracticedMeasure = 20,
                onSeek = {},
            )
        }
    }

    @Test
    fun practiceProgress_start() {
        forAllVariants("PracticeProgress", "Start") {
            PracticeProgress(
                playheadMs = 0L,
                durationMs = 60000L,
                totalMeasures = 24,
                lastPracticedMeasure = 0,
                onSeek = {},
            )
        }
    }

    // ── LoopRangePicker ─────────────────────────────────

    @Test
    fun loopRangePicker_set() {
        forAllVariants("LoopRangePicker", "Set") {
            LoopRangePicker(
                loopA = 4,
                loopB = 12,
                measureCount = 48,
                onLoopChange = { _, _ -> },
            )
        }
    }

    @Test
    fun loopRangePicker_unset() {
        forAllVariants("LoopRangePicker", "Unset") {
            LoopRangePicker(
                loopA = null,
                loopB = null,
                measureCount = 48,
                onLoopChange = { _, _ -> },
            )
        }
    }

    // ── ScoreControlBar ─────────────────────────────────

    @Test
    fun scoreControlBar_playing() {
        forAllVariants("ScoreControlBar", "Playing") {
            ScoreControlBar(
                playing = true,
                currentMeasure = 15,
                totalMeasures = 48,
                playheadMs = 45000L,
                onBack = {},
                onTogglePlay = {},
                onRestart = {},
                onMoreClick = {},
            )
        }
    }

    @Test
    fun scoreControlBar_paused() {
        forAllVariants("ScoreControlBar", "Paused") {
            ScoreControlBar(
                playing = false,
                currentMeasure = 0,
                totalMeasures = 48,
                playheadMs = 0L,
                onBack = {},
                onTogglePlay = {},
                onRestart = {},
                onMoreClick = {},
            )
        }
    }

    // ── ScoreTopBar ─────────────────────────────────────

    @Test
    fun scoreTopBar_light() {
        forAllVariants("ScoreTopBar", "Light") {
            ScoreTopBar(
                title = "月光奏鸣曲 第一乐章",
                onZoomOut = {},
                onZoomIn = {},
                dark = false,
                onToggleDark = {},
            )
        }
    }

    @Test
    fun scoreTopBar_dark() {
        forAllVariants("ScoreTopBar", "Dark") {
            ScoreTopBar(
                title = "月光奏鸣曲 第一乐章",
                onZoomOut = {},
                onZoomIn = {},
                dark = true,
                onToggleDark = {},
            )
        }
    }
}
