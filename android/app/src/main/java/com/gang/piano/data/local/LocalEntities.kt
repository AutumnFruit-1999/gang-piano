package com.gang.piano.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/** 收藏。切片期只需要"收藏了什么、什么时候收藏的"。 */
@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey val scoreId: String,
    val addedAt: Long,
)

/**
 * 一首曲子的练习记录与设置，需求 6.4.6。
 *
 * 进度（lastMeasure / playheadMs / practicedMs）用来在详情页显示"上次练到哪、累计多久"；
 * 其余是下次进 Ready 时要恢复的开关。AB 循环用 -1 表示没设，免得再存一份 null 语义。
 */
@Entity(tableName = "practice_state")
data class PracticeStateEntity(
    @PrimaryKey val scoreId: String,
    val lastMeasure: Int,
    val playheadMs: Long,
    val practicedMs: Long,
    val speed: Float,
    val handKey: String,
    val audioSourceKey: String,
    val metronome: Boolean,
    val keyboardRangeKey: String,
    val fingering: Boolean,
    val pedal: Boolean,
    val loopStart: Int,
    val loopEnd: Int,
    val updatedAt: Long,
)
