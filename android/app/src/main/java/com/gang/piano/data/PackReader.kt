package com.gang.piano.data

import android.content.res.AssetManager
import android.util.Log
import java.security.MessageDigest

/**
 * 读内置曲库包。切片期只读 assets/library 下的 full 包；
 * 增量更新与手动导入走同一个读取入口，后续接上时不用改这里。
 */
class PackReader(
    private val assets: AssetManager,
    private val root: String = "library"
) {

    fun load(): LibraryLoadResult {
        val begin = System.currentTimeMillis()

        val packText = readText("$root/pack.json")
        val manifest = PackManifest.fromJson(packText)

        if (manifest.schemaVersion != 1) {
            throw IllegalStateException("曲库包版本不支持：schemaVersion=${manifest.schemaVersion}")
        }

        // 逐文件校验，任何一条对不上都记下来，不中断，最后一起报
        val failures = mutableListOf<String>()
        var verified = 0
        for (f in manifest.files) {
            val bytes = try {
                readBytes("$root/${f.path}")
            } catch (e: Exception) {
                failures.add("${f.path}：读取失败")
                continue
            }
            if (bytes.size.toLong() != f.size) {
                failures.add("${f.path}：大小不符 ${bytes.size} != ${f.size}")
                continue
            }
            val actual = sha256(bytes)
            if (actual != f.sha256) {
                failures.add("${f.path}：哈希校验失败")
                continue
            }
            verified++
        }

        val catalogText = readText("$root/${manifest.catalogPath}")
        val catalog = Catalog.fromJson(catalogText)

        val ids = catalog.scores.map { it.id }
        if (ids.size != ids.toSet().size) {
            failures.add("catalog 中存在重复的曲目 ID")
        }

        Log.i(TAG, "曲库加载完成：${catalog.scores.size} 首，校验 $verified 个文件，失败 ${failures.size}")
        return LibraryLoadResult(
            manifest = manifest,
            catalog = catalog,
            verifiedFiles = verified,
            failures = failures,
            elapsedMs = System.currentTimeMillis() - begin
        )
    }

    fun readText(path: String): String = assets.open(path).bufferedReader().use { it.readText() }

    fun readBytes(path: String): ByteArray = assets.open(path).use { it.readBytes() }

    /** 谱面原始 XML，交给 WebView 里的 OSMD。 */
    fun scoreXml(score: ScoreMeta): String = readText("$root/${score.scorePath}")

    /** 交给 ExoPlayer 的 asset 地址，不需要把音频拷出来。 */
    fun audioUri(score: ScoreMeta, kind: String): String? {
        val path = when (kind) {
            "demo" -> score.audio.demo
            "accompaniment" -> score.audio.accompaniment
            "metronome" -> score.audio.metronome
            else -> null
        } ?: return null
        return "asset:///$root/$path"
    }

    fun coverUri(score: ScoreMeta): String? =
        score.coverPath?.let { "file:///android_asset/$root/$it" }

    private fun sha256(bytes: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-256")
        val digest = md.digest(bytes)
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(String.format("%02x", b))
        }
        return sb.toString()
    }

    companion object {
        private const val TAG = "PackReader"
    }
}
