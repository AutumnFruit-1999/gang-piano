package com.gang.piano.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject

/**
 * 根据设置构造当前曲库来源。优先级：用户导入包 > 在线服务器。
 * 未配置任何来源时抛 ConfigMissing——不再返回空曲库（零兜底）。
 */
class LibrarySourceFactory
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        fun create(settings: com.gang.piano.domain.Settings): LibrarySource {
            val importedVersion = settings.importedVersion
            if (importedVersion > 0) {
                val dir = File(context.filesDir, "imported")
                if (dir.isDirectory) return ImportedLibrarySource(dir)
            }
            val url = settings.updateUrl.trim()
            if (url.isNotEmpty()) {
                return OnlineLibrarySource(url, File(context.filesDir, "online-library"))
            }
            throw MissingServerConfig()
        }
    }

/** 未配置曲库来源。Repository 会映射成 AppError.ConfigMissing。 */
class MissingServerConfig : IllegalStateException("尚未配置服务器地址或导入曲库")
