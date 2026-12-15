package com.gang.piano.ui.practice

import androidx.compose.runtime.mutableStateMapOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gang.piano.data.local.AppDatabase
import com.gang.piano.data.local.toEntity
import com.gang.piano.data.local.toModel
import com.gang.piano.domain.PracticeState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * 跟练页与五线谱页共享的练习状态 ViewModel。
 *
 * 实际播放逻辑在 [com.gang.piano.ui.playback.PlaybackEngine]（composable 局部状态），
 * 本 ViewModel 只负责练习记录的读写和视图偏好保存。
 */
@HiltViewModel
class PracticeViewModel
    @Inject
    constructor(
        database: AppDatabase,
    ) : ViewModel() {
        private val practiceDao = database.practiceStates()
        private val practiceStates = mutableStateMapOf<String, PracticeState>()
        private var loaded = false

        fun ensureLoaded() {
            if (loaded) return
            loaded = true
            viewModelScope.launch {
                val states = withContext(Dispatchers.IO) { practiceDao.all() }
                for (entity in states) {
                    practiceStates[entity.scoreId] = entity.toModel()
                }
            }
        }

        fun practiceStateOf(id: String): PracticeState = practiceStates[id] ?: PracticeState()

        private fun persist(
            id: String,
            state: PracticeState,
        ) {
            practiceStates[id] = state
            viewModelScope.launch(Dispatchers.IO) { practiceDao.upsert(state.toEntity(id)) }
        }

        fun savePracticeState(
            id: String,
            state: PracticeState,
        ) {
            persist(id, state.copy(updatedAt = System.currentTimeMillis()))
        }

        fun saveViewPrefs(
            scoreId: String,
            fingering: Boolean,
            pedal: Boolean,
        ) {
            persist(
                scoreId,
                practiceStateOf(scoreId).copy(
                    fingering = fingering,
                    pedal = pedal,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
        }

        fun presetOf(scoreId: String): com.gang.piano.ui.PracticePreset {
            val state = practiceStateOf(scoreId)
            return com.gang.piano.ui.PracticePreset(
                audioSource = state.audioSource,
                handMode = state.handMode,
                speed = state.speed,
            )
        }

        fun savePreset(
            scoreId: String,
            preset: com.gang.piano.ui.PracticePreset,
        ) {
            persist(
                scoreId,
                practiceStateOf(scoreId).copy(
                    audioSource = preset.audioSource,
                    handMode = preset.handMode,
                    speed = preset.speed,
                ),
            )
        }
    }
