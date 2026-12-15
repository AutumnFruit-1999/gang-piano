package com.gang.piano.domain.repository

import com.gang.piano.domain.Outcome
import com.gang.piano.domain.SoundFontInfo
import com.gang.piano.domain.SoundFontState
import kotlinx.coroutines.flow.Flow

/** SF2 音色的发现、下载、切换。真实校验逻辑在 B3 补齐。 */
interface SoundFontRepository {
    val state: Flow<SoundFontState>

    suspend fun available(): Outcome<List<SoundFontInfo>>

    suspend fun select(filename: String): Outcome<Unit>
}
