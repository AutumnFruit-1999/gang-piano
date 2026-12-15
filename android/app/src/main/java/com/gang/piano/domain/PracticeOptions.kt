package com.gang.piano.domain

/**
 * 跟练相关的三个可选项。
 *
 * 放在 domain 而不是 ui：[PracticeState] 用它们做字段类型，持久化层按 [key] 存取，
 * 放进 ui 包会让 domain 反向依赖 ui。
 *
 * 显示文案不在这层——那是 ui 的事，见 `ui/playback/PracticeLabels.kt`。
 *
 * [key] 是写进数据库和设置里的字符串，单独声明而不是用 `name.lowercase()`：
 * 枚举常量改名时，存量的值不能跟着变。
 */
enum class AudioSource(
    val key: String,
) {
    DEMO("demo"),
    ACCOMPANIMENT("accompaniment"),
    SYNTH("synth"),
    SF2("sf2"),
    OFF("off"),
    ;

    companion object {
        /** 按持久化用的 key 取枚举。认不出来就失败，不退回默认值。 */
        fun ofKey(key: String): AudioSource =
            entries.firstOrNull { it.key == key }
                ?: throw IllegalArgumentException("未知的音源 key：$key")
    }
}

enum class HandMode(
    val key: String,
) {
    BOTH("both"),
    LEFT("left"),
    RIGHT("right"),
    ;

    companion object {
        fun ofKey(key: String): HandMode =
            entries.firstOrNull { it.key == key }
                ?: throw IllegalArgumentException("未知的分手方式 key：$key")
    }
}

enum class KeyboardRange(
    val key: String,
) {
    FULL("full"),
    AUTO("auto"),
    CUSTOM("custom"),
    ;

    companion object {
        fun ofKey(key: String): KeyboardRange =
            entries.firstOrNull { it.key == key }
                ?: throw IllegalArgumentException("未知的键盘范围 key：$key")
    }
}
