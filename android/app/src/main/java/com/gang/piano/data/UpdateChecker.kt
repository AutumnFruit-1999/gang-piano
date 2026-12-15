package com.gang.piano.data

import org.json.JSONObject

/** 单曲包的下载信息。 */
data class ScorePackageInfo(
    val versionCode: Int,
    val baseVersionCode: Int,
    val packageName: String,
    val sha256: String,
    val size: Long,
)

data class UpdateInfo(
    val schemaVersion: Int,
    val libraryId: String,
    val latestVersionCode: Int,
    val latestVersionName: String,
    val packageName: String,
    val sha256: String,
    val size: Long,
    val notes: String,
    /** 最新包类型：full / patch。旧版清单没有该字段，按空串处理。 */
    val type: String = "",
    val scoreVersions: Map<String, Int> = emptyMap(),
    val changedScores: List<String> = emptyList(),
    val deletedScores: List<String> = emptyList(),
    val scorePackages: Map<String, ScorePackageInfo> = emptyMap(),
) {
    companion object {
        fun fromJson(text: String): UpdateInfo {
            val o = JSONObject(text)
            val versions = mutableMapOf<String, Int>()
            val versionObj = o.optJSONObject("scoreVersions")
            if (versionObj != null) {
                val keys = versionObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    versions[key] = versionObj.optInt(key, 0)
                }
            }
            val changed = mutableListOf<String>()
            val changedArr = o.optJSONArray("changedScores")
            if (changedArr != null) {
                for (i in 0 until changedArr.length()) changed.add(changedArr.getString(i))
            }
            val deleted = mutableListOf<String>()
            val deletedArr = o.optJSONArray("deletedScores")
            if (deletedArr != null) {
                for (i in 0 until deletedArr.length()) deleted.add(deletedArr.getString(i))
            }
            val packages = mutableMapOf<String, ScorePackageInfo>()
            val packageObj = o.optJSONObject("scorePackages")
            if (packageObj != null) {
                val keys = packageObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val item = packageObj.optJSONObject(key) ?: continue
                    val name = item.optString("package", "")
                    if (name.isEmpty()) continue
                    packages[key] =
                        ScorePackageInfo(
                            versionCode = item.optInt("versionCode", 0),
                            baseVersionCode = item.optInt("baseVersionCode", 0),
                            packageName = name,
                            sha256 = item.optString("sha256", ""),
                            size = item.optLong("size", 0),
                        )
                }
            }
            return UpdateInfo(
                schemaVersion = o.optInt("schemaVersion", 1),
                libraryId = o.optString("libraryId", ""),
                latestVersionCode = o.getInt("latestVersionCode"),
                latestVersionName = o.optString("latestVersionName", ""),
                packageName = o.getString("package"),
                sha256 = o.getString("sha256"),
                size = o.optLong("size", 0),
                notes = o.optString("notes", ""),
                type = o.optString("type", ""),
                scoreVersions = versions,
                changedScores = changed,
                deletedScores = deleted,
                scorePackages = packages,
            )
        }
    }
}

data class UpdateCheckResult(
    val hasUpdate: Boolean,
    val info: UpdateInfo?,
    val reason: String? = null,
)

data class DownloadResult(
    val ok: Boolean,
    val reason: String? = null,
)

/** 版本判断与下载校验的纯逻辑，网络请求留在 UpdateHttpClient。 */
object UpdateChecker {
    fun check(
        manifestText: String,
        currentVersion: Int,
        currentLibraryId: String = "",
    ): UpdateCheckResult {
        val info =
            try {
                UpdateInfo.fromJson(manifestText)
            } catch (e: Exception) {
                return UpdateCheckResult(false, null, "更新清单格式错误：${e.message ?: "无法解析"}")
            }
        if (info.schemaVersion != 1) {
            return UpdateCheckResult(false, null, "不支持的更新清单版本：${info.schemaVersion}")
        }
        if (currentLibraryId.isNotEmpty() &&
            info.libraryId.isNotEmpty() &&
            info.libraryId != currentLibraryId
        ) {
            return UpdateCheckResult(false, null, "更新清单的曲库 ID 不一致：${info.libraryId} != $currentLibraryId")
        }
        if (info.latestVersionCode <= currentVersion) {
            return UpdateCheckResult(false, null)
        }
        return UpdateCheckResult(true, info)
    }

    fun verifyDownload(
        bytes: ByteArray,
        info: UpdateInfo,
    ): DownloadResult = verifyBytes(bytes, info.sha256, info.size)

    /**
     * 是否走「逐曲下载再合并」。
     * 全量包必须整库替换，否则历史不一致会被逐曲合并原样带过来。
     */
    fun preferSingleScore(info: UpdateInfo): Boolean =
        info.type != "full" &&
            info.deletedScores.isEmpty() &&
            info.changedScores.any { info.scorePackages.containsKey(it) }

    fun verifyBytes(
        bytes: ByteArray,
        sha256: String,
        size: Long,
    ): DownloadResult {
        if (bytes.size.toLong() != size) {
            return DownloadResult(false, "下载大小不符：${bytes.size} != $size")
        }
        if (!PackVerifier.sha256(bytes).equals(sha256, ignoreCase = true)) {
            return DownloadResult(false, "下载包哈希校验失败")
        }
        return DownloadResult(true)
    }
}
