package com.gang.piano.data

import com.gang.piano.data.remote.SharedOkHttp
import okhttp3.Request
import timber.log.Timber
import java.io.File

/**
 * 在线曲库数据源：从服务器实时获取曲目列表，按需下载谱面和音频。
 *
 * 类似 QQ 音乐模式：
 * - 曲目列表实时从服务器获取
 * - 谱面 XML 在用户打开时按需下载
 * - 下载后缓存到本地
 * - 已缓存的可离线使用
 */
class OnlineLibrarySource(
    private val serverUrl: String,
    private val cacheDir: File,
) : LibrarySource {
    /** 本地已缓存的谱面 */
    private val xmlCacheDir = File(cacheDir, "scores").also { it.mkdirs() }

    /** 本地已缓存的音频 */
    private val audioCacheDir = File(cacheDir, "audio").also { it.mkdirs() }

    override val label: String get() = "在线曲库"

    /** 最近一次加载的错误信息（网络连接失败等），UI 可读取展示。 */
    var lastError: String? = null
        private set

    override fun load(): LibraryLoadResult {
        val begin = System.currentTimeMillis()
        lastError = null

        // 从服务器获取在线目录
        val catalogJson =
            try {
                httpGet("$serverUrl/app/catalog")
            } catch (e: Exception) {
                Timber.w("无法获取在线目录: ${e.message}")
                // 检查是否有离线缓存
                val cached = File(cacheDir, "catalog-cache.json")
                if (cached.isFile) {
                    Timber.i("使用离线缓存")
                    lastError = "⚠️ 无法连接服务器（${e.message}），使用离线缓存"
                    cached.readText()
                } else {
                    // 没有缓存 → 抛出异常让 UI 显示错误
                    lastError = "无法连接服务器: ${e.message}"
                    throw IllegalStateException(
                        "无法连接服务器 ($serverUrl): ${e.message}\n\n请检查：\n1. 服务器是否已启动\n2. 平板和电脑是否在同一网络\n3. 服务器地址是否正确（需要包含 http:// 和端口号）",
                    )
                }
            }

        // 缓存目录到本地（离线回退用）。这一处是唯一允许"继续"的失败：
        // 缓存写不进去不影响本次加载，但必须留日志，不能静默。
        try {
            File(cacheDir, "catalog-cache.json").writeText(catalogJson)
        } catch (e: Exception) {
            Timber.w(e, "在线目录缓存写入失败，本次仍用实时数据")
        }

        val catalog = Catalog.fromJson(catalogJson)

        // 标记哪些已缓存
        val cachedIds =
            xmlCacheDir
                .listFiles()
                ?.filter { it.extension == "musicxml" }
                ?.map { it.nameWithoutExtension }
                ?.toSet() ?: emptySet()

        Timber.i("在线曲库：${catalog.scores.size} 首，已缓存 ${cachedIds.size} 首")

        // 创建虚拟 manifest（在线模式不需要包校验）
        val manifest =
            PackManifest(
                schemaVersion = 1,
                libraryId = "online",
                type = "online",
                versionCode = 0,
                versionName = "在线",
                totalSize = 0,
                fileCount = catalog.scores.size,
                catalogPath = "",
                files = emptyList(),
            )

        return LibraryLoadResult(
            manifest = manifest,
            catalog = catalog,
            verifiedFiles = cachedIds.size,
            failures = emptyList(),
            elapsedMs = System.currentTimeMillis() - begin,
        )
    }

    override fun scoreXml(score: ScoreMeta): String {
        // 1. 检查本地缓存
        val cached = File(xmlCacheDir, "${score.id}.musicxml")
        if (cached.isFile) {
            Timber.d("scoreXml(${score.id}) → 本地缓存")
            return cached.readText()
        }

        // 2. 从服务器下载
        Timber.i("scoreXml(${score.id}) → 从服务器下载...")
        val xml = httpGet("$serverUrl/app/scores/${score.id}/xml")
        // 缓存到本地
        cached.writeText(xml)
        Timber.i("scoreXml(${score.id}) → 已缓存 (${xml.length} 字符)")
        return xml
    }

    override fun audioUri(
        score: ScoreMeta,
        kind: String,
    ): String? {
        val path = score.audioPath(kind)

        // 1. 有上传的音频 → 优先使用
        if (!path.isNullOrEmpty()) {
            val cached = File(audioCacheDir, "${score.id}-$kind.m4a")
            if (cached.isFile) {
                Timber.d("audioUri(${score.id}, $kind) → 本地缓存")
                return cached.toURI().toString()
            }
            val url = "$serverUrl/app/scores/${score.id}/audio/$kind"
            Timber.d("audioUri(${score.id}, $kind) → 在线: $url")
            return url
        }

        // 2. 没有上传音频，demo 模式下使用服务器合成音频
        if (kind == "demo") {
            val synthCached = File(audioCacheDir, "${score.id}-synth.m4a")
            if (synthCached.isFile) {
                Timber.d("audioUri(${score.id}, demo) → 合成缓存")
                return synthCached.toURI().toString()
            }
            val synthUrl = "$serverUrl/app/scores/${score.id}/synth"
            Timber.d("audioUri(${score.id}, demo) → 合成音频: $synthUrl")
            return synthUrl
        }

        return null
    }

    /**
     * 在线封面：目录里带 coverPath 才拼服务端取图地址；没封面返回 null，UI 走占位图。
     * 注意只按目录字段判断，不预请求图片，避免列表页为每首曲都发一次探活请求。
     */
    override fun coverUri(score: ScoreMeta): String? =
        score.coverPath
            ?.takeIf { it.isNotBlank() }
            ?.let { "$serverUrl/app/scores/${score.id}/cover" }

    override fun fileBytes(relativePath: String): ByteArray {
        val cached = File(cacheDir, relativePath)
        if (cached.isFile) return cached.readBytes()
        throw IllegalStateException("在线模式不支持 fileBytes: $relativePath")
    }

    // ------------------------------------------------- 下载管理

    /** 检查谱面是否已缓存到本地 */
    fun isScoreCached(scoreId: String): Boolean = File(xmlCacheDir, "$scoreId.musicxml").isFile

    /** 检查音频是否已缓存到本地 */
    fun isAudioCached(
        scoreId: String,
        kind: String,
    ): Boolean = File(audioCacheDir, "$scoreId-$kind.m4a").isFile

    /** 预下载谱面到本地（后台调用）*/
    fun downloadScore(scoreId: String): com.gang.piano.domain.Outcome<Unit> =
        try {
            val xml = httpGet("$serverUrl/app/scores/$scoreId/xml")
            File(xmlCacheDir, "$scoreId.musicxml").writeText(xml)
            com.gang.piano.domain.Outcome
                .Success(Unit)
        } catch (e: Exception) {
            Timber.e(e, "下载谱面失败: $scoreId")
            com.gang.piano.domain.Outcome
                .Failure(
                    com.gang.piano.domain.AppError
                        .Network(e),
                )
        }

    /** 预下载音频到本地 */
    fun downloadAudio(
        scoreId: String,
        kind: String,
    ): com.gang.piano.domain.Outcome<Unit> =
        try {
            val bytes = httpGetBytes("$serverUrl/app/scores/$scoreId/audio/$kind")
            File(audioCacheDir, "$scoreId-$kind.m4a").writeBytes(bytes)
            com.gang.piano.domain.Outcome
                .Success(Unit)
        } catch (e: Exception) {
            Timber.e(e, "下载音频失败: $scoreId/$kind")
            com.gang.piano.domain.Outcome
                .Failure(
                    com.gang.piano.domain.AppError
                        .Network(e),
                )
        }

    /** 清除某首曲的缓存 */
    fun clearScoreCache(scoreId: String) {
        File(xmlCacheDir, "$scoreId.musicxml").delete()
        audioCacheDir.listFiles()?.filter { it.name.startsWith("$scoreId-") }?.forEach { it.delete() }
    }

    /** 获取本地缓存总大小 */
    fun cacheSizeBytes(): Long {
        var total = 0L
        xmlCacheDir.listFiles()?.forEach { total += it.length() }
        audioCacheDir.listFiles()?.forEach { total += it.length() }
        return total
    }

    /** 清除所有缓存 */
    fun clearAllCache() {
        xmlCacheDir.listFiles()?.forEach { it.delete() }
        audioCacheDir.listFiles()?.forEach { it.delete() }
        File(cacheDir, "catalog-cache.json").delete()
    }

    // ------------------------------------------------- HTTP

    private fun httpGet(url: String): String {
        val request =
            Request
                .Builder()
                .url(url)
                .get()
                .build()
        SharedOkHttp.client.newCall(request).execute().use { response ->
            val code = response.code
            if (code !in SharedOkHttp.HTTP_OK..SharedOkHttp.HTTP_LAST_SUCCESS) {
                val body =
                    try {
                        response.body.string()
                    } catch (e: Exception) {
                        Timber.w(e, "读取错误响应体失败，但保留 HTTP 状态码 $code")
                        "<响应体读取失败>"
                    }
                throw IllegalStateException("HTTP $code: $body")
            }
            return response.body.string()
        }
    }

    private fun httpGetBytes(url: String): ByteArray {
        val request =
            Request
                .Builder()
                .url(url)
                .get()
                .build()
        SharedOkHttp.client.newCall(request).execute().use { response ->
            val code = response.code
            if (code !in SharedOkHttp.HTTP_OK..SharedOkHttp.HTTP_LAST_SUCCESS) {
                throw IllegalStateException("HTTP $code")
            }
            return response.body.bytes()
        }
    }
}
