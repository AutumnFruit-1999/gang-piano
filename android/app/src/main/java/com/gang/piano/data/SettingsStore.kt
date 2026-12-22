package com.gang.piano.data

import android.content.Context
import com.gang.piano.data.repository.SettingsRepositoryImpl
import com.gang.piano.domain.Settings
import kotlinx.coroutines.runBlocking

/**
 * 设置的同步门面，底层已换 DataStore（见 [SettingsRepositoryImpl]）。
 *
 * [SettingsSnapshot] 是过渡类型；ViewModel 拆分完成后，
 * 会直接收集 SettingsRepositoryImpl.settingsFlow，这个门面即可删除。
 * 同步 load/save 只在构造期与用户操作触发，数据量是 9 个标量，runBlocking 的
 * 阻塞可忽略；提交 4 完成后一并消除。
 */
typealias SettingsSnapshot = Settings

class SettingsStore(
    context: Context,
) {
    private val repo = SettingsRepositoryImpl(context)

    fun load(): Settings = runBlocking { repo.load() }

    fun save(s: Settings) = runBlocking { repo.save(s) }

    /** Only change the requested fields, using the latest persisted settings atomically. */
    suspend fun update(transform: (Settings) -> Settings): Settings = repo.updateAndGet(transform)
}
