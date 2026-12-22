package com.gang.piano.ui

import com.gang.piano.domain.AudioSource
import com.gang.piano.domain.HandMode

/** 用户曲谱导入状态。 */
sealed interface UserImportState {
    data object Idle : UserImportState

    data object Running : UserImportState

    data class Success(
        val title: String,
        val droppedNotes: Int = 0,
    ) : UserImportState

    data class Failed(
        val reason: String,
    ) : UserImportState
}

/** 手动导入的状态，设置页据此显示进度或错误原因。 */
sealed interface ImportState {
    data object Idle : ImportState

    data object Running : ImportState

    data class Success(
        val version: Int,
        val scoreCount: Int,
    ) : ImportState

    data class Failed(
        val reasons: List<String>,
    ) : ImportState
}

/** 曲目详情页选好的练习参数，进跟练页时作为初始值。 */
data class PracticePreset(
    val audioSource: AudioSource = AudioSource.SYNTH,
    val handMode: HandMode = HandMode.BOTH,
    val speed: Float = 0.9f,
)
