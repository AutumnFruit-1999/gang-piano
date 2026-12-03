package com.gang.piano.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface FavoriteDao {

    @Query("SELECT scoreId FROM favorites ORDER BY addedAt DESC")
    suspend fun all(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun add(item: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE scoreId = :scoreId")
    suspend fun remove(scoreId: String)
}

@Dao
interface PracticeStateDao {

    @Query("SELECT * FROM practice_state")
    suspend fun all(): List<PracticeStateEntity>

    @Query("SELECT * FROM practice_state WHERE scoreId = :scoreId")
    suspend fun find(scoreId: String): PracticeStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: PracticeStateEntity)

    @Query("DELETE FROM practice_state WHERE scoreId = :scoreId")
    suspend fun remove(scoreId: String)
}
