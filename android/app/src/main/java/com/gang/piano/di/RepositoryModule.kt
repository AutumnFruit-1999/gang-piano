package com.gang.piano.di

import com.gang.piano.data.repository.PracticeRepositoryImpl
import com.gang.piano.data.repository.ScoreRepositoryImpl
import com.gang.piano.data.repository.SettingsRepositoryImpl
import com.gang.piano.data.repository.SoundFontRepositoryImpl
import com.gang.piano.data.repository.UserScoreRepositoryImpl
import com.gang.piano.domain.repository.PracticeRepository
import com.gang.piano.domain.repository.ScoreRepository
import com.gang.piano.domain.repository.SettingsRepository
import com.gang.piano.domain.repository.SoundFontRepository
import com.gang.piano.domain.repository.UserScoreRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** 5 个 Repository 的 Hilt 绑定。实现都是 @Inject 构造，这里只做接口到实现的映射。 */
@Module
@InstallIn(SingletonComponent::class)
@Suppress("AbstractClassCanBeInterface") // Hilt @Binds 要求 abstract class
abstract class RepositoryModule {
    @Binds
    @Singleton
    abstract fun scoreRepository(impl: ScoreRepositoryImpl): ScoreRepository

    @Binds
    @Singleton
    abstract fun practiceRepository(impl: PracticeRepositoryImpl): PracticeRepository

    @Binds
    @Singleton
    abstract fun settingsRepository(impl: SettingsRepositoryImpl): SettingsRepository

    @Binds
    @Singleton
    abstract fun soundFontRepository(impl: SoundFontRepositoryImpl): SoundFontRepository

    @Binds
    @Singleton
    abstract fun userScoreRepository(impl: UserScoreRepositoryImpl): UserScoreRepository
}
