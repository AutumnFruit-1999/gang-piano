package com.gang.piano.screenshot

import androidx.compose.material3.Text
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import org.junit.Rule
import org.junit.Test

/**
 * 截图链路 smoke 测试。
 *
 * 目的不是断言像素，而是证明 layoutlib + Compose 能在这套工具链下完成一次真实渲染：
 * Paparazzi 1.x 的 layoutlib 与 AGP 9 / compileSdk 37 不匹配时，这里会第一时间炸掉。
 * 真正的 UI 截图用例在 B5 设计系统落地后补。
 */
class SmokeScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5)

    @Test
    fun rendersText() {
        paparazzi.snapshot {
            Text("smoke")
        }
    }
}
