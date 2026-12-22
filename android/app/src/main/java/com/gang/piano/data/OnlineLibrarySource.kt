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
    serverUrl: String,
    cacheDir: File,
) : LibrarySource {
    private companion object {
        const val MAX_RESOURCE_BYTES = 134217728L
    }

    private val serverUrl = serverUrl.trim().trimEnd('/')
    private val cacheDir =
        File(
            cacheDir,
            PackVerifier.sha256(this.serverUrl.toByteArray()).take(20),
        ).also { it.mkdirs() }
    private var catalog: Catalog? = null

    private fun versionQuery(): String =
        catalog
            ?.versionCode
            ?.takeIf { it > 0 }
            ?.let { "?version=$it" }
            .orEmpty()

    override val online: Boolean get() = true

    override fun isCached(scoreId: String): Boolean = isScoreCached(scoreId)

    override fun invalidate(scoreId: String) = clearScoreCache(scoreId)

    /** 本地已缓存的谱面 */
    private val xmlCacheDir = File(this.cacheDir, "scores").also { it.mkdirs() }

    /** 本地已缓存的音频 */
    private val audioCacheDir = File(this.cacheDir, "audio").also { it.mkdirs() }

    override val label: String get() = "在线曲库"

    /** 最近一次加载的错误信息（网络连接失败等），UI 可读取展示。 */
    var lastError: String? = null
        private set

    @Synchronized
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
                if (cached.isFile && cached.length() > 0) {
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

        val parsed = Catalog.fromJson(catalogJson)
        val catalogFile = File(cacheDir, "catalog-cache.json")
        val previous =
            runCatching {
                Catalog.fromJson(catalogFile.readText()).scores.associateBy { it.id }
            }.getOrDefault(emptyMap())
        for (score in parsed.scores) {
            val old = previous[score.id]
            if (old != null && old != score) clearScoreCache(score.id)
        }
        previous.keys.filter { id -> parsed.scores.none { it.id == id } }.forEach(::clearScoreCache)
        catalog = parsed
        atomicWrite(catalogFile, catalogJson.toByteArray())
        val catalog = parsed

        val cachedIds = cachedScoreIds()
        val manifest = onlineManifest(catalog)
        return LibraryLoadResult(
            manifest = manifest,
            catalog = catalog,
            verifiedFiles = cachedIds.size,
            failures = emptyList(),
            elapsedMs = System.currentTimeMillis() - begin,
        )
    }

    private fun cachedScoreIds(): Set<String> =
        xmlCacheDir
            .listFiles()
            .orEmpty()
            .filter { it.extension == "musicxml" && it.length() > 0 }
            .map { it.nameWithoutExtension }
            .toSet()

    private fun onlineManifest(catalog: Catalog) =
        PackManifest(
            schemaVersion = 1,
            libraryId = "online",
            type = "online",
            versionCode = catalog.versionCode,
            versionName = "在线",
            totalSize = 0,
            fileCount = catalog.scores.size,
            catalogPath = "",
            files = emptyList(),
        )

    @Synchronized
    override fun scoreXml(score: ScoreMeta): String {
        // 1. 检查本地缓存
        val cached = File(xmlCacheDir, "${score.id}.musicxml")
        if (cached.isFile && cached.length() > 0) {
            Timber.d("scoreXml(${score.id}) → 本地缓存")
            return cached.readText()
        }

        // 2. 从服务器下载
        Timber.i("scoreXml(${score.id}) → 从服务器下载...")
        val xml = httpGet("$serverUrl/app/scores/${score.id}/xml${versionQuery()}")
        // 缓存到本地
        atomicWrite(cached, xml.toByteArray())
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
            if (cached.isFile && cached.length() > 0) {
                Timber.d("audioUri(${score.id}, $kind) → 本地缓存")
                return cached.toURI().toString()
            }
            val url = "$serverUrl/app/scores/${score.id}/audio/$kind${versionQuery()}"
            Timber.d("audioUri(${score.id}, $kind) → 在线: $url")
            return url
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
            ?.let { "$serverUrl/app/scores/${score.id}/cover${versionQuery()}" }

    @Synchronized
    override fun fileBytes(relativePath: String): ByteArray {
        require(PackVerifier.unsafePaths(listOf(relativePath)).isEmpty()) { "非法资源路径" }
        val scores = (catalog ?: load().catalog).scores
        val match =
            scores.firstNotNullOfOrNull { score ->
                listOf("demo", "accompaniment", "metronome")
                    .firstOrNull { score.audioPath(it) == relativePath }
                    ?.let { score to it }
            } ?: error("目录没有这个音频资源")
        val cached = File(audioCacheDir, "${match.first.id}-${match.second}.m4a")
        if (cached.isFile && cached.length() > 0) return cached.readBytes()
        val bytes = httpGetBytes("$serverUrl/app/scores/${match.first.id}/audio/${match.second}${versionQuery()}")
        atomicWrite(cached, bytes)
        return bytes
    }

    private fun atomicWrite(
        file: File,
        bytes: ByteArray,
    ) {
        require(bytes.isNotEmpty()) { "下载资源为空" }
        val temporary = File.createTempFile(file.name, ".tmp", file.parentFile)
        try {
            temporary.writeBytes(bytes)
            java.nio.file.Files.move(
                temporary.toPath(),
                file.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
            )
        } finally {
            temporary.delete()
        }
    }

    // ------------------------------------------------- 下载管理

    /** 检查谱面是否已缓存到本地 */
    fun isScoreCached(scoreId: String): Boolean =
        File(xmlCacheDir, "$scoreId.musicxml").let {
            it.isFile &&
                it.length() > 0
        }

    /** 检查音频是否已缓存到本地 */
    fun isAudioCached(
        scoreId: String,
        kind: String,
    ): Boolean = File(audioCacheDir, "$scoreId-$kind.m4a").isFile

    /** 预下载谱面到本地（后台调用）*/
    fun downloadScore(scoreId: String): com.gang.piano.domain.Outcome<Unit> =
        try {
            val xml = httpGet("$serverUrl/app/scores/$scoreId/xml${versionQuery()}")
            atomicWrite(File(xmlCacheDir, "$scoreId.musicxml"), xml.toByteArray())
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
            val bytes = httpGetBytes("$serverUrl/app/scores/$scoreId/audio/$kind${versionQuery()}")
            atomicWrite(File(audioCacheDir, "$scoreId-$kind.m4a"), bytes)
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
    @Synchronized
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
            require(response.body.contentLength() <= MAX_RESOURCE_BYTES) { "音频资源超过 128MB" }
            val bytes =
                response.body.byteStream().use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        require(output.size().toLong() + count <= MAX_RESOURCE_BYTES) { "音频资源过大" }
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
            require(bytes.size <= MAX_RESOURCE_BYTES) { "音频资源超过 128MB" }
            return bytes
        }
    }
}
