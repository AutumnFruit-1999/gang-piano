package com.gang.piano.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import javax.inject.Qualifier

/** detekt 的 InjectDispatcher 规则要求显式注入 dispatcher，不允许直接引用 Dispatchers.IO。 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class IoDispatcher

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class DefaultDispatcher

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class MainDispatcher

@Module
@InstallIn(SingletonComponent::class)
object DispatcherModule {
    // DI Module 是 dispatcher 的唯一注入源，必须在此引用真实 Dispatchers；
    // InjectDispatcher 规则针对业务代码，此处是它的合法例外。
    @Provides
    @IoDispatcher
    @Suppress("InjectDispatcher")
    fun io(): CoroutineDispatcher = Dispatchers.IO

    @Provides
    @DefaultDispatcher
    @Suppress("InjectDispatcher")
    fun defaultDispatcher(): CoroutineDispatcher = Dispatchers.Default

    @Provides
    @MainDispatcher
    fun main(): CoroutineDispatcher = Dispatchers.Main
}
