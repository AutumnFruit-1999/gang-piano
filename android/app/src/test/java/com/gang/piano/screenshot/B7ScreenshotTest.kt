package com.gang.piano.screenshot

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.gang.piano.domain.AppError
import com.gang.piano.domain.ParseReason
import com.gang.piano.ui.component.GangErrorPane
import com.gang.piano.ui.component.GangMiniPlayerPreview
import com.gang.piano.ui.error.OfflineBanner
import com.gang.piano.ui.error.ServerSetupGuide
import com.gang.piano.ui.theme.GangPianoTheme
import org.junit.Rule
import org.junit.Test

/**
 * B7 新增组件截图测试。
 *
 * GangErrorPane (compact + full) × 4 种错误
 * OfflineBanner × 2 明暗
 * ServerSetupGuide × 2 明暗
 * GangMiniPlayer (playing + paused) × 2 明暗
 */
class B7ScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5)

    private fun forBothThemes(
        name: String,
        content: @Composable (Boolean) -> Unit,
    ) {
        listOf(false, true).forEach { dark ->
            val theme = if (dark) "Dark" else "Light"
            paparazzi.snapshot(name = "${name}_$theme") {
                GangPianoTheme(darkTheme = dark) { content(dark) }
            }
        }
    }

    // ── GangErrorPane Full ──

    @Test
    fun errorPane_network_full() =
        forBothThemes("ErrorPane_Network_Full") {
            GangErrorPane(
                error = AppError.Network(RuntimeException("timeout")),
                onRetry = {},
            )
        }

    @Test
    fun errorPane_parse_full() =
        forBothThemes("ErrorPane_Parse_Full") {
            GangErrorPane(
                error = AppError.Parse(ParseReason.Midi.NoNote),
                onRetry = {},
            )
        }

    @Test
    fun errorPane_audio_full() =
        forBothThemes("ErrorPane_Audio_Full") {
            GangErrorPane(
                error = AppError.AudioUnavailable(RuntimeException("Oboe")),
                onRetry = {},
            )
        }

    @Test
    fun errorPane_config_full() =
        forBothThemes("ErrorPane_Config_Full") {
            GangErrorPane(
                error = AppError.ConfigMissing,
                onSecondary = {},
                secondaryLabel = "去设置",
            )
        }

    // ── GangErrorPane Compact ──

    @Test
    fun errorPane_network_compact() =
        forBothThemes("ErrorPane_Network_Compact") {
            GangErrorPane(
                error = AppError.Network(RuntimeException("timeout")),
                onRetry = {},
                compact = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

    @Test
    fun errorPane_storage_compact() =
        forBothThemes("ErrorPane_Storage_Compact") {
            GangErrorPane(
                error = AppError.StorageInsufficient,
                compact = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

    // ── OfflineBanner ──

    @Test
    fun offlineBanner() =
        forBothThemes("OfflineBanner") {
            OfflineBanner(visible = true, onRetry = {})
        }

    // ── ServerSetupGuide ──

    @Test
    fun serverSetupGuide() =
        forBothThemes("ServerSetupGuide") {
            ServerSetupGuide(onGoSettings = {})
        }

    // ── MiniPlayer ──

    @Test
    fun miniPlayer_paused() =
        forBothThemes("MiniPlayer_Paused") {
            GangMiniPlayerPreview(
                title = "小星星变奏曲",
                composer = "Mozart",
                isPlaying = false,
                progress = 0.3f,
                modifier = Modifier.fillMaxWidth(),
            )
        }

    @Test
    fun miniPlayer_playing() =
        forBothThemes("MiniPlayer_Playing") {
            GangMiniPlayerPreview(
                title = "月光奏鸣曲 第一乐章",
                composer = "Beethoven",
                isPlaying = true,
                progress = 0.75f,
                modifier = Modifier.fillMaxWidth(),
            )
        }
}
