package com.gang.piano.ui

/**
 * 在线谱面加载门的状态。
 *
 * B1 已定决策：删掉 ScoreTimeline.EMPTY 之后，加载态必须用类型表达，
 * 不能再靠 "loading" / "ok" / "error" 这种魔法字符串。
 *
 * 三态穷举：新增状态时 when 会编译失败，不会静默漏分支。
 */
sealed interface ScoreState {
    data object Loading : ScoreState

    data object Ready : ScoreState

    data class Failed(
        val message: String,
    ) : ScoreState
}
