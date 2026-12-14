package com.gang.piano.domain

/**
 * 左右手配色方案。只带持久化 key，颜色值在 ui/theme（B4）——
 * domain 零 Android/Compose 依赖，不能在这里放 Color。
 */
enum class HandColorScheme(
    val key: String,
) {
    BLUE_ORANGE("blue_orange"),
    GREEN_PURPLE("green_purple"),
    RED_TEAL("red_teal"),
    ;

    companion object {
        /** 认不出来就失败，不静默退回默认配色（B4 会删掉 handColorsOf 的 !! 兜底）。 */
        fun ofKey(key: String): HandColorScheme =
            entries.firstOrNull { it.key == key }
                ?: throw IllegalArgumentException("未知的配色 key：$key")
    }
}
