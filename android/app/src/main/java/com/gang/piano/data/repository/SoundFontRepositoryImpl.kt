package com.gang.piano.data.repository

import com.gang.piano.domain.AppError
import com.gang.piano.domain.Outcome
import com.gang.piano.domain.SoundFontInfo
import com.gang.piano.domain.SoundFontState
import com.gang.piano.domain.repository.SoundFontRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

/**
 * SF2 音色仓库骨架。B2 只搭状态机与接口；真实下载 + SHA-256 校验由 B3 音频引擎补齐。
 * 当前 available() 返回空列表、select() 只记录状态——不静默失败，明确用 AppError 占位。
 */
class SoundFontRepositoryImpl
    @Inject
    constructor() : SoundFontRepository {
        private val _state = MutableStateFlow<SoundFontState>(SoundFontState.Unloaded)
        override val state: Flow<SoundFontState> = _state.asStateFlow()

        override suspend fun available(): Outcome<List<SoundFontInfo>> = Outcome.Failure(AppError.SoundFontUnavailable)

        override suspend fun select(filename: String): Outcome<Unit> {
            _state.value = SoundFontState.Failed(filename, AppError.SoundFontUnavailable)
            return Outcome.Failure(AppError.SoundFontUnavailable)
        }
    }
