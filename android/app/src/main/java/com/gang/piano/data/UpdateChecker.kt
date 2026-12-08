package com.gang.piano.data

import org.json.JSONObject

data class UpdateInfo(
    val schemaVersion: Int,
    val libraryId: String,
    val latestVersionCode: Int,
    val latestVersionName: String,
    val packageName: String,
    val sha256: String,
    val size: Long,
    val notes: String
) {
    companion object {
        fun fromJson(text: String): UpdateInfo {
            val o = JSONObject(text)
            return UpdateInfo(
                schemaVersion = o.optInt("schemaVersion", 1),
                libraryId = o.optString("libraryId", ""),
                latestVersionCode = o.getInt("latestVersionCode"),
                latestVersionName = o.optString("latestVersionName", ""),
                packageName = o.getString("package"),
                sha256 = o.getString("sha256"),
                size = o.optLong("size", 0),
                notes = o.optString("notes", "")
            )
        }
    }
}

data class UpdateCheckResult(
    val hasUpdate: Boolean,
    val info: UpdateInfo?,
    val reason: String? = null
)

data class DownloadResult(val ok: Boolean, val reason: String? = null)

/** 版本判断与下载校验的纯逻辑，网络请求留在 UpdateHttpClient。 */
object UpdateChecker {

    fun check(
        manifestText: String,
        currentVersion: Int,
        currentLibraryId: String = ""
    ): UpdateCheckResult {
        val info = try {
            UpdateInfo.fromJson(manifestText)
        } catch (e: Exception) {
            return UpdateCheckResult(false, null, "更新清单格式错误：${e.message ?: "无法解析"}")
        }
        if (info.schemaVersion != 1) {
            return UpdateCheckResult(false, null, "不支持的更新清单版本：${info.schemaVersion}")
        }
        if (currentLibraryId.isNotEmpty() && info.libraryId.isNotEmpty() &&
            info.libraryId != currentLibraryId
        ) {
            return UpdateCheckResult(false, null, "更新清单的曲库 ID 不一致：${info.libraryId} != $currentLibraryId")
        }
        if (info.latestVersionCode <= currentVersion) {
            return UpdateCheckResult(false, null)
        }
        return UpdateCheckResult(true, info)
    }

    fun verifyDownload(bytes: ByteArray, info: UpdateInfo): DownloadResult {
        if (bytes.size.toLong() != info.size) {
            return DownloadResult(false, "下载大小不符：${bytes.size} != ${info.size}")
        }
        if (!PackVerifier.sha256(bytes).equals(info.sha256, ignoreCase = true)) {
            return DownloadResult(false, "下载包哈希校验失败")
        }
        return DownloadResult(true)
    }
}
