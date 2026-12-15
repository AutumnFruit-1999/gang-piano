package com.gang.piano.domain.repository

import com.gang.piano.domain.Outcome
import com.gang.piano.domain.PracticeState
import kotlinx.coroutines.flow.Flow

/** 收藏与练习进度的持久化入口。Flow 让多个 ViewModel 共享同一份状态。 */
interface PracticeRepository {
    fun favorites(): Flow<Set<String>>

    suspend fun toggleFavorite(scoreId: String): Outcome<Unit>

    fun practiceState(scoreId: String): Flow<PracticeState>

    suspend fun savePracticeState(
        scoreId: String,
        state: PracticeState,
    ): Outcome<Unit>

    fun recentScoreIds(): Flow<List<String>>

    suspend fun removeAllFor(scoreId: String): Outcome<Unit>
}
