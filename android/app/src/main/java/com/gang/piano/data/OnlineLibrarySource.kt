package com.gang.piano.data

import android.util.Log
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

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
    private val cacheDir: File
) : LibrarySource {

    companion object {
        private const val TAG = "OnlineLibrary"
        private const val CONNECT_TIMEOUT = 5000
        private const val READ_TIMEOUT = 15000
    }

    /** 本地已缓存的谱面 */
    private val xmlCacheDir = File(cacheDir, "scores").also { it.mkdirs() }

    /** 本地已缓存的音频 */
    private val audioCacheDir = File(cacheDir, "audio").also { it.mkdirs() }

    /** 记录每首曲的更新时间，用于判断是否需要重新下载 */
    private val metaFile = File(cacheDir, "meta.json")

    override val label: String get() = "在线曲库"

    /** 最近一次加载的错误信息（网络连接失败等），UI 可读取展示。 */
    var lastError: String? = null
        private set

    override fun load(): LibraryLoadResult {
        val begin = System.currentTimeMillis()
        lastError = null

        // 从服务器获取在线目录
        val catalogJson = try {
            httpGet("$serverUrl/app/catalog")
        } catch (e: Exception) {
            Log.w(TAG, "无法获取在线目录: ${e.message}")
            // 检查是否有离线缓存
            val cached = File(cacheDir, "catalog-cache.json")
            if (cached.isFile) {
                Log.i(TAG, "使用离线缓存")
                lastError = "⚠️ 无法连接服务器（${e.message}），使用离线缓存"
                cached.readText()
            } else {
                // 没有缓存 → 抛出异常让 UI 显示错误
                lastError = "无法连接服务器: ${e.message}"
                throw IllegalStateException(
                    "无法连接服务器 ($serverUrl): ${e.message}\n\n请检查：\n1. 服务器是否已启动\n2. 平板和电脑是否在同一网络\n3. 服务器地址是否正确（需要包含 http:// 和端口号）"
                )
            }
        }

        // 缓存目录到本地（离线回退用）
        try {
            File(cacheDir, "catalog-cache.json").writeText(catalogJson)
        } catch (_: Exception) {}

        val catalog = Catalog.fromJson(catalogJson)

        // 标记哪些已缓存
        val cachedIds = xmlCacheDir.listFiles()
            ?.filter { it.extension == "musicxml" }
            ?.map { it.nameWithoutExtension }
            ?.toSet() ?: emptySet()

        Log.i(TAG, "在线曲库：${catalog.scores.size} 首，已缓存 ${cachedIds.size} 首")

        // 创建虚拟 manifest（在线模式不需要包校验）
        val manifest = PackManifest(
            schemaVersion = 1,
            libraryId = "online",
            type = "online",
            versionCode = 0,
            versionName = "在线",
            totalSize = 0,
            fileCount = catalog.scores.size,
            catalogPath = "",
            files = emptyList()
        )

        return LibraryLoadResult(
            manifest = manifest,
            catalog = catalog,
            verifiedFiles = cachedIds.size,
            failures = emptyList(),
            elapsedMs = System.currentTimeMillis() - begin
        )
    }

    override fun scoreXml(score: ScoreMeta): String {
        // 1. 检查本地缓存
        val cached = File(xmlCacheDir, "${score.id}.musicxml")
        if (cached.isFile) {
            Log.d(TAG, "scoreXml(${score.id}) → 本地缓存")
            return cached.readText()
        }

        // 2. 从服务器下载
        Log.i(TAG, "scoreXml(${score.id}) → 从服务器下载...")
        val xml = httpGet("$serverUrl/app/scores/${score.id}/xml")
        // 缓存到本地
        cached.writeText(xml)
        Log.i(TAG, "scoreXml(${score.id}) → 已缓存 (${xml.length} 字符)")
        return xml
    }

    override fun audioUri(score: ScoreMeta, kind: String): String? {
        val path = score.audioPath(kind) ?: return null
        if (path.isEmpty()) return null

        // 1. 检查本地缓存
        val cached = File(audioCacheDir, "${score.id}-$kind.m4a")
        if (cached.isFile) {
            Log.d(TAG, "audioUri(${score.id}, $kind) → 本地缓存")
            return cached.toURI().toString()
        }

        // 2. 返回在线 URL（让 ExoPlayer 直接流式播放）
        val url = "$serverUrl/app/scores/${score.id}/audio/$kind"
        Log.d(TAG, "audioUri(${score.id}, $kind) → 在线: $url")
        return url
    }

    override fun coverUri(score: ScoreMeta): String? = null

    override fun fileBytes(relativePath: String): ByteArray {
        val cached = File(cacheDir, relativePath)
        if (cached.isFile) return cached.readBytes()
        throw IllegalStateException("在线模式不支持 fileBytes: $relativePath")
    }

    // ------------------------------------------------- 下载管理

    /** 检查谱面是否已缓存到本地 */
    fun isScoreCached(scoreId: String): Boolean =
        File(xmlCacheDir, "$scoreId.musicxml").isFile

    /** 检查音频是否已缓存到本地 */
    fun isAudioCached(scoreId: String, kind: String): Boolean =
        File(audioCacheDir, "$scoreId-$kind.m4a").isFile

    /** 预下载谱面到本地（后台调用）*/
    fun downloadScore(scoreId: String): Boolean {
        return try {
            val xml = httpGet("$serverUrl/app/scores/$scoreId/xml")
            File(xmlCacheDir, "$scoreId.musicxml").writeText(xml)
            true
        } catch (e: Exception) {
            Log.e(TAG, "下载谱面失败: $scoreId", e)
            false
        }
    }

    /** 预下载音频到本地 */
    fun downloadAudio(scoreId: String, kind: String): Boolean {
        return try {
            val bytes = httpGetBytes("$serverUrl/app/scores/$scoreId/audio/$kind")
            File(audioCacheDir, "$scoreId-$kind.m4a").writeBytes(bytes)
            true
        } catch (e: Exception) {
            Log.e(TAG, "下载音频失败: $scoreId/$kind", e)
            false
        }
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
        Log.d(TAG, "httpGet: $url")
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = CONNECT_TIMEOUT
        conn.readTimeout = READ_TIMEOUT
        conn.requestMethod = "GET"
        try {
            Log.d(TAG, "正在连接...")
            val code = conn.responseCode
            Log.d(TAG, "HTTP $code")
            if (code !in 200..299) {
                val body = try { conn.errorStream?.bufferedReader()?.readText() } catch (_: Exception) { null }
                throw IllegalStateException("HTTP $code: $body")
            }
            val result = conn.inputStream.use { it.bufferedReader().readText() }
            Log.d(TAG, "httpGet 成功: ${result.length} 字符")
            return result
        } catch (e: Exception) {
            Log.e(TAG, "httpGet 失败: ${e.javaClass.simpleName}: ${e.message}")
            throw e
        } finally {
            conn.disconnect()
        }
    }

    private fun httpGetBytes(url: String): ByteArray {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = CONNECT_TIMEOUT
        conn.readTimeout = READ_TIMEOUT
        conn.requestMethod = "GET"
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            return conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }
}
