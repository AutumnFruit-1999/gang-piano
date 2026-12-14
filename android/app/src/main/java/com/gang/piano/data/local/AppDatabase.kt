package com.gang.piano.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * 本地记录库。
 *
 * 只装两件事：收藏、每首曲子的练习记录。曲库本身在 assets 的包里，
 * 不往这里放，避免"包更新了库还留着旧谱"这类不一致。
 */
@Database(
    entities = [FavoriteEntity::class, PracticeStateEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun favorites(): FavoriteDao

    abstract fun practiceStates(): PracticeStateDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room
                    .databaseBuilder(
                        context.applicationContext,
                        AppDatabase::class.java,
                        "piano-local.db",
                    ).build()
                    .also { instance = it }
            }
    }
}
