package com.gang.piano.screenshot

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.gang.piano.domain.AppError
import com.gang.piano.ui.component.GangBadge
import com.gang.piano.ui.component.GangButton
import com.gang.piano.ui.component.GangCard
import com.gang.piano.ui.component.GangChip
import com.gang.piano.ui.component.GangCircularProgress
import com.gang.piano.ui.component.GangCover
import com.gang.piano.ui.component.GangEmptyState
import com.gang.piano.ui.component.GangErrorPane
import com.gang.piano.ui.component.GangLinearProgress
import com.gang.piano.ui.component.GangLinearProgressIndeterminate
import com.gang.piano.ui.component.GangMiniPlayerPreview
import com.gang.piano.ui.component.GangOutlinedButton
import com.gang.piano.ui.component.GangSection
import com.gang.piano.ui.component.GangSkeleton
import com.gang.piano.ui.component.GangSlider
import com.gang.piano.ui.component.GangSwitchRow
import com.gang.piano.ui.component.GangTextButton
import com.gang.piano.ui.component.GangTextField
import com.gang.piano.ui.component.GangTopBar
import com.gang.piano.ui.theme.GangPianoTheme
import com.gang.piano.ui.theme.Space
import org.junit.Rule
import org.junit.Test

/**
 * 14 组件 × 2 态 × 3 尺寸 × 2 明暗 ≈ 168 张 Paparazzi 快照。
 *
 * 尺寸：手机竖屏 / 平板竖屏 / 平板横屏。
 * 每个组件至少 1 个默认态 + 1 个边界态（空/加载/错误/禁用）。
 */
class ComponentScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5)

    // ── 设备配置 ─────────────────────────────────────────
    private data class Device(
        val name: String,
        val config: DeviceConfig,
    )

    private val devices =
        listOf(
            Device("Phone", DeviceConfig.PIXEL_5),
            Device("Tablet", DeviceConfig.NEXUS_10.copy(screenWidth = 800, screenHeight = 1280)),
            Device("TabletLand", DeviceConfig.NEXUS_10),
        )

    private fun forAllVariants(
        component: String,
        state: String,
        content: @Composable (Boolean) -> Unit,
    ) {
        listOf(false, true).forEach { dark ->
            val theme = if (dark) "Dark" else "Light"
            devices.forEach { device ->
                paparazzi.unsafeUpdateConfig(device.config)
                paparazzi.snapshot(name = "$component-$state-$theme-${device.name}") {
                    GangPianoTheme(darkTheme = dark) {
                        Box(Modifier.padding(Space.lg)) {
                            content(dark)
                        }
                    }
                }
            }
        }
    }

    // ══════════════════════════════════════════════════════
    // 1. GangCard
    // ══════════════════════════════════════════════════════

    @Test
    fun gangCard_default() =
        forAllVariants("GangCard", "Default") {
            GangCard(modifier = Modifier.fillMaxWidth()) {
                Column {
                    Text("标题", style = MaterialTheme.typography.titleMedium)
                    Text("内容描述", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

    @Test
    fun gangCard_clickable() =
        forAllVariants("GangCard", "Clickable") {
            GangCard(modifier = Modifier.fillMaxWidth(), onClick = {}) {
                Text("可点击的卡片", style = MaterialTheme.typography.bodyLarge)
            }
        }

    // ══════════════════════════════════════════════════════
    // 2. GangButton (3 variants counted as 1 component)
    // ══════════════════════════════════════════════════════

    @Test
    fun gangButton_default() =
        forAllVariants("GangButton", "Default") {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                GangButton("主按钮", onClick = {})
                GangOutlinedButton("描边按钮", onClick = {})
                GangTextButton("文字按钮", onClick = {})
            }
        }

    @Test
    fun gangButton_disabled() =
        forAllVariants("GangButton", "Disabled") {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                GangButton("主按钮", onClick = {}, enabled = false)
                GangOutlinedButton("描边按钮", onClick = {}, enabled = false)
                GangTextButton("文字按钮", onClick = {}, enabled = false)
            }
        }

    // ══════════════════════════════════════════════════════
    // 3. GangChip
    // ══════════════════════════════════════════════════════

    @Test
    fun gangChip_default() =
        forAllVariants("GangChip", "Default") {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                GangChip("全部", selected = true, onClick = {})
                GangChip("古典", selected = false, onClick = {})
                GangChip("流行", selected = false, onClick = {})
            }
        }

    @Test
    fun gangChip_allSelected() =
        forAllVariants("GangChip", "AllSelected") {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                GangChip("入门", selected = true, onClick = {})
                GangChip("初级", selected = true, onClick = {})
            }
        }

    // ══════════════════════════════════════════════════════
    // 4. GangTopBar
    // ══════════════════════════════════════════════════════

    @Test
    fun gangTopBar_withBack() =
        forAllVariants("GangTopBar", "WithBack") {
            GangTopBar(title = "曲库", onBack = {})
        }

    @Test
    fun gangTopBar_noBack() =
        forAllVariants("GangTopBar", "NoBack") {
            GangTopBar(title = "设置")
        }

    // ══════════════════════════════════════════════════════
    // 5. GangCover
    // ══════════════════════════════════════════════════════

    @Test
    fun gangCover_placeholder() =
        forAllVariants("GangCover", "Placeholder") {
            GangCover(
                imageUrl = null,
                contentDescription = "封面",
                modifier = Modifier.width(120.dp),
            )
        }

    @Test
    fun gangCover_withUrl() =
        forAllVariants("GangCover", "WithUrl") {
            GangCover(
                imageUrl = "https://example.com/cover.jpg",
                contentDescription = "封面",
                modifier = Modifier.width(120.dp),
            )
        }

    // ══════════════════════════════════════════════════════
    // 6. GangBadge
    // ══════════════════════════════════════════════════════

    @Test
    fun gangBadge_default() =
        forAllVariants("GangBadge", "Default") {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                GangBadge("入门")
                GangBadge("云端")
                GangBadge("已导入")
            }
        }

    @Test
    fun gangBadge_longText() =
        forAllVariants("GangBadge", "LongText") {
            GangBadge("超长标签名称测试")
        }

    // ══════════════════════════════════════════════════════
    // 7. GangEmptyState
    // ══════════════════════════════════════════════════════

    @Test
    fun gangEmptyState_withAction() =
        forAllVariants("GangEmptyState", "WithAction") {
            GangEmptyState(
                title = "曲库为空",
                body = "安装包里没有找到曲库包",
                actionLabel = "重试",
                onAction = {},
            )
        }

    @Test
    fun gangEmptyState_noAction() =
        forAllVariants("GangEmptyState", "NoAction") {
            GangEmptyState(
                title = "没有搜索结果",
                body = "换个关键词试试？",
            )
        }

    // ══════════════════════════════════════════════════════
    // 8. GangErrorPane (8 AppError subclasses)
    // ══════════════════════════════════════════════════════

    @Test
    fun gangErrorPane_network() =
        forAllVariants("GangErrorPane", "Network") {
            GangErrorPane(
                error = AppError.Network(RuntimeException("timeout")),
                onRetry = {},
            )
        }

    @Test
    fun gangErrorPane_configMissing() =
        forAllVariants("GangErrorPane", "ConfigMissing") {
            GangErrorPane(
                error = AppError.ConfigMissing,
                onRetry = {},
                onSecondary = {},
                secondaryLabel = "去设置",
            )
        }

    // ══════════════════════════════════════════════════════
    // 9. GangSkeleton
    // ══════════════════════════════════════════════════════

    @Test
    fun gangSkeleton_default() =
        forAllVariants("GangSkeleton", "Default") {
            Column {
                GangSkeleton(height = 20.dp)
                Spacer(Modifier.height(Space.sm))
                GangSkeleton(width = 200.dp, height = 14.dp)
                Spacer(Modifier.height(Space.sm))
                GangSkeleton(width = 150.dp, height = 14.dp)
            }
        }

    @Test
    fun gangSkeleton_singleLine() =
        forAllVariants("GangSkeleton", "SingleLine") {
            GangSkeleton(height = 32.dp)
        }

    // ══════════════════════════════════════════════════════
    // 10. GangSlider
    // ══════════════════════════════════════════════════════

    @Test
    fun gangSlider_withLabel() =
        forAllVariants("GangSlider", "WithLabel") {
            GangSlider(
                value = 0.5f,
                onValueChange = {},
                label = "音量",
                modifier = Modifier.fillMaxWidth(),
            )
        }

    @Test
    fun gangSlider_disabled() =
        forAllVariants("GangSlider", "Disabled") {
            GangSlider(
                value = 0.3f,
                onValueChange = {},
                label = "变速",
                enabled = false,
                modifier = Modifier.fillMaxWidth(),
            )
        }

    // ══════════════════════════════════════════════════════
    // 11. GangProgress
    // ══════════════════════════════════════════════════════

    @Test
    fun gangProgress_linear() =
        forAllVariants("GangProgress", "Linear") {
            Column {
                GangLinearProgress(progress = { 0.6f })
                Spacer(Modifier.height(Space.lg))
                GangLinearProgressIndeterminate()
            }
        }

    @Test
    fun gangProgress_circular() =
        forAllVariants("GangProgress", "Circular") {
            GangCircularProgress()
        }

    // ══════════════════════════════════════════════════════
    // 12. GangSection
    // ══════════════════════════════════════════════════════

    @Test
    fun gangSection_default() =
        forAllVariants("GangSection", "Default") {
            GangSection(title = "音频设置") {
                Text(
                    "设置项内容",
                    modifier = Modifier.padding(horizontal = Space.lg),
                )
            }
        }

    @Test
    fun gangSection_multiItem() =
        forAllVariants("GangSection", "MultiItem") {
            GangSection(title = "显示设置") {
                Column(Modifier.padding(horizontal = Space.lg)) {
                    Text("选项一")
                    Text("选项二")
                    Text("选项三")
                }
            }
        }

    // ══════════════════════════════════════════════════════
    // 13. GangSwitchRow
    // ══════════════════════════════════════════════════════

    @Test
    fun gangSwitchRow_on() =
        forAllVariants("GangSwitchRow", "On") {
            GangSwitchRow(
                title = "节拍器",
                description = "跟练时播放节拍器声音",
                checked = true,
                onCheckedChange = {},
            )
        }

    @Test
    fun gangSwitchRow_off() =
        forAllVariants("GangSwitchRow", "Off") {
            GangSwitchRow(
                title = "预备拍",
                checked = false,
                onCheckedChange = {},
            )
        }

    // ══════════════════════════════════════════════════════
    // 14. GangTextField
    // ══════════════════════════════════════════════════════

    @Test
    fun gangTextField_normal() =
        forAllVariants("GangTextField", "Normal") {
            GangTextField(
                value = "http://192.168.1.100",
                onValueChange = {},
                label = "服务器地址",
                placeholder = "http://...",
                modifier = Modifier.fillMaxWidth(),
            )
        }

    @Test
    fun gangTextField_error() =
        forAllVariants("GangTextField", "Error") {
            GangTextField(
                value = "invalid-url",
                onValueChange = {},
                label = "服务器地址",
                isError = true,
                errorMessage = "请输入合法的 HTTP 地址",
                modifier = Modifier.fillMaxWidth(),
            )
        }

    // ══════════════════════════════════════════════════════
    // 15. GangMiniPlayer
    // ══════════════════════════════════════════════════════

    @Test
    fun gangMiniPlayer_paused() =
        forAllVariants("GangMiniPlayer", "Paused") {
            GangMiniPlayerPreview(
                title = "小星星变奏曲",
                composer = "Mozart",
                isPlaying = false,
                progress = 0.3f,
            )
        }

    @Test
    fun gangMiniPlayer_playing() =
        forAllVariants("GangMiniPlayer", "Playing") {
            GangMiniPlayerPreview(
                title = "月光奏鸣曲 第一乐章",
                composer = "Beethoven",
                isPlaying = true,
                progress = 0.7f,
                modifier = Modifier.fillMaxWidth(),
            )
        }
}
