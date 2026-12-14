package com.gang.piano.domain.repository

import com.gang.piano.data.ScoreMeta
import com.gang.piano.domain.ImportReport
import com.gang.piano.domain.ImportSource
import com.gang.piano.domain.LibraryImportReport
import com.gang.piano.domain.Outcome
import kotlinx.coroutines.flow.Flow

/** 用户导入的曲谱与曲库包。 */
interface UserScoreRepository {
    fun scores(): Flow<List<ScoreMeta>>

    suspend fun importScore(source: ImportSource): Outcome<ImportReport>

    suspend fun importLibrary(source: ImportSource): Outcome<LibraryImportReport>

    suspend fun remove(scoreId: String): Outcome<Unit>
}
