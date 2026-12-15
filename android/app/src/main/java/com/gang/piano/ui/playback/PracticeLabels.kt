package com.gang.piano.ui.playback

import com.gang.piano.domain.AudioSource
import com.gang.piano.domain.HandMode
import com.gang.piano.domain.KeyboardRange

/**
 * 三个可选项的显示文案。
 *
 * 文案是 ui 的事，domain 只管取值和持久化用的 key。
 * `when` 不写 `else`：新增枚举常量时这里会编译失败，不会悄悄漏掉一个。
 */
val AudioSource.label: String
    get() =
        when (this) {
            AudioSource.DEMO -> "示范"
            AudioSource.ACCOMPANIMENT -> "伴奏"
            AudioSource.SYNTH -> "合成"
            AudioSource.SF2 -> "钢琴音色"
            AudioSource.OFF -> "节拍器"
        }

val HandMode.label: String
    get() =
        when (this) {
            HandMode.BOTH -> "双手"
            HandMode.LEFT -> "左手"
            HandMode.RIGHT -> "右手"
        }

val KeyboardRange.label: String
    get() =
        when (this) {
            KeyboardRange.FULL -> "全 88 键"
            KeyboardRange.AUTO -> "曲目音域"
            KeyboardRange.CUSTOM -> "自定义"
        }
