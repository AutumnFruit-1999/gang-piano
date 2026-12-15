package com.gang.piano.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface FavoriteDao {
    @Query("SELECT scoreId FROM favorites ORDER BY addedAt DESC")
    suspend fun all(): List<String>

    /** Repository 用 Flow 版本，收藏变化自动推给所有收集方。 */
    @Query("SELECT scoreId FROM favorites ORDER BY addedAt DESC")
    fun flowAll(): Flow<List<String>>

    @Query("SELECT COUNT(*) FROM favorites WHERE scoreId = :scoreId")
    fun isFavorite(scoreId: String): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun add(item: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE scoreId = :scoreId")
    suspend fun remove(scoreId: String)
}

@Dao
interface PracticeStateDao {
    @Query("SELECT * FROM practice_state")
    suspend fun all(): List<PracticeStateEntity>

    @Query("SELECT * FROM practice_state")
    fun flowAll(): Flow<List<PracticeStateEntity>>

    @Query("SELECT * FROM practice_state WHERE scoreId = :scoreId")
    suspend fun find(scoreId: String): PracticeStateEntity?

    @Query("SELECT * FROM practice_state WHERE scoreId = :scoreId")
    fun flowFind(scoreId: String): Flow<PracticeStateEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: PracticeStateEntity)

    @Query("DELETE FROM practice_state WHERE scoreId = :scoreId")
    suspend fun remove(scoreId: String)
}
