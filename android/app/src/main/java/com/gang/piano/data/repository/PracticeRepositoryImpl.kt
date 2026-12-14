package com.gang.piano.data.repository

import com.gang.piano.data.local.AppDatabase
import com.gang.piano.data.local.FavoriteEntity
import com.gang.piano.data.local.toEntity
import com.gang.piano.data.local.toModel
import com.gang.piano.domain.Outcome
import com.gang.piano.domain.PracticeState
import com.gang.piano.domain.repository.PracticeRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/** 直接包 Room DAO。收藏与练习状态用 Flow 共享给所有 ViewModel。 */
class PracticeRepositoryImpl
    @Inject
    constructor(
        database: AppDatabase,
    ) : PracticeRepository {
        private val favoriteDao = database.favorites()
        private val practiceDao = database.practiceStates()

        override fun favorites(): Flow<Set<String>> = favoriteDao.flowAll().map { it.toSet() }

        override suspend fun toggleFavorite(scoreId: String): Outcome<Unit> {
            val isFavorite = favoriteDao.all().contains(scoreId)
            if (isFavorite) {
                favoriteDao.remove(scoreId)
            } else {
                favoriteDao.add(FavoriteEntity(scoreId, System.currentTimeMillis()))
            }
            return Outcome.Success(Unit)
        }

        override fun practiceState(scoreId: String): Flow<PracticeState> =
            practiceDao.flowFind(scoreId).map { entity -> entity?.toModel() ?: PracticeState() }

        override suspend fun savePracticeState(
            scoreId: String,
            state: PracticeState,
        ): Outcome<Unit> {
            practiceDao.upsert(state.toEntity(scoreId))
            return Outcome.Success(Unit)
        }

        override fun recentScoreIds(): Flow<List<String>> =
            practiceDao.flowAll().map { rows ->
                rows
                    .filter { it.hasPracticed }
                    .sortedByDescending { it.updatedAt }
                    .map { it.scoreId }
            }

        override suspend fun removeAllFor(scoreId: String): Outcome<Unit> {
            favoriteDao.remove(scoreId)
            practiceDao.remove(scoreId)
            return Outcome.Success(Unit)
        }
    }

private val com.gang.piano.data.local.PracticeStateEntity.hasPracticed: Boolean
    get() = practicedMs > 0L || lastMeasure > 0
