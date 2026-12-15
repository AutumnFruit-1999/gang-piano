package com.gang.piano.domain.repository

import com.gang.piano.domain.ConnectionReport
import com.gang.piano.domain.Outcome
import com.gang.piano.domain.Settings
import kotlinx.coroutines.flow.Flow

/** 设置的读写与连接诊断。 */
interface SettingsRepository {
    val settings: Flow<Settings>

    suspend fun update(transform: (Settings) -> Settings): Outcome<Unit>

    /** 用当前（可能未保存）的地址做一次探测，不改持久化设置。 */
    suspend fun testConnection(url: String): Outcome<ConnectionReport>
}
