package com.gang.piano.data.repository

import com.gang.piano.data.ScoreMeta
import com.gang.piano.data.UserScoreImporter
import com.gang.piano.data.UserScoreStore
import com.gang.piano.domain.AppError
import com.gang.piano.domain.ImportReport
import com.gang.piano.domain.ImportSource
import com.gang.piano.domain.LibraryImportReport
import com.gang.piano.domain.Outcome
import com.gang.piano.domain.repository.UserScoreRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import javax.inject.Inject

/**
 * 用户导入曲谱的仓库。SAF 细节留在 ui（通过 [ImportSource] 传入），
 * 这里只做字节读取 + Importer 解析 + Store 落盘。
 */
class UserScoreRepositoryImpl
    @Inject
    constructor(
        @ApplicationContext context: android.content.Context,
    ) : UserScoreRepository {
        private val root = File(context.filesDir, "user-scores-data")
        private val store = UserScoreStore(root)

        private val scoresState = MutableStateFlow<List<ScoreMeta>>(store.load())

        override fun scores(): Flow<List<ScoreMeta>> = scoresState.asStateFlow()

        override suspend fun importScore(source: ImportSource): Outcome<ImportReport> =
            when (val read = source.openStream()) {
                is Outcome.Failure -> Outcome.Failure(read.error)
                is Outcome.Success -> {
                    val result = UserScoreImporter.inspect(source.displayName, read.value)
                    val score = result.score
                    if (!result.ok || score == null) {
                        Outcome.Failure(
                            result.reason ?: AppError.Parse(com.gang.piano.domain.ParseReason.MusicXml.EmptyDocument),
                        )
                    } else {
                        store.add(score.meta, score.xml)
                        scoresState.value = store.load()
                        Outcome.Success(ImportReport(score.meta.title, result.droppedNotes))
                    }
                }
            }

        override suspend fun importLibrary(source: ImportSource): Outcome<LibraryImportReport> =
            Outcome.Failure(AppError.Parse(com.gang.piano.domain.ParseReason.MusicXml.EmptyDocument))

        override suspend fun remove(scoreId: String): Outcome<Unit> {
            store.remove(scoreId)
            scoresState.value = store.load()
            return Outcome.Success(Unit)
        }
    }
