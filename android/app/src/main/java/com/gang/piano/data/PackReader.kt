package com.gang.piano.data

import android.content.res.AssetManager
import timber.log.Timber

/**
 * 读内置曲库包。切片期只读 assets/library 下的 full 包；
 * 增量更新与手动导入走同一个读取入口，后续接上时不用改这里。
 */
class PackReader(
    private val assets: AssetManager,
    private val root: String = "library",
) : LibrarySource {
    override val label: String get() = "内置曲库"

    override fun load(): LibraryLoadResult {
        val begin = System.currentTimeMillis()

        val packText = readText("$root/pack.json")
        val manifest = PackManifest.fromJson(packText)

        if (manifest.schemaVersion != 1) {
            throw IllegalStateException("曲库包版本不支持：schemaVersion=${manifest.schemaVersion}")
        }

        // 逐文件校验，任何一条对不上都记下来，不中断，最后一起报
        val result =
            PackVerifier.verifyFiles(manifest) { path ->
                try {
                    readBytes("$root/$path")
                } catch (e: Exception) {
                    Timber.w(e, "校验：$root/$path 读取失败")
                    null // PackVerifier 将此记为校验失败
                }
            }
        val failures = result.failures.toMutableList()

        val catalogText = readText("$root/${manifest.catalogPath}")
        val catalog = Catalog.fromJson(catalogText)

        val ids = catalog.scores.map { it.id }
        if (ids.size != ids.toSet().size) {
            failures.add("catalog 中存在重复的曲目 ID")
        }

        Timber.i("曲库加载完成：${catalog.scores.size} 首，校验 ${result.verified} 个文件，失败 ${failures.size}")
        return LibraryLoadResult(
            manifest = manifest,
            catalog = catalog,
            verifiedFiles = result.verified,
            failures = failures,
            elapsedMs = System.currentTimeMillis() - begin,
        )
    }

    fun readText(path: String): String = assets.open(path).bufferedReader().use { it.readText() }

    fun readBytes(path: String): ByteArray = assets.open(path).use { it.readBytes() }

    /** 谱面原始 XML，交给 WebView 里的 OSMD。 */
    override fun scoreXml(score: ScoreMeta): String = readText("$root/${score.scorePath}")

    /** 交给 ExoPlayer 的 asset 地址，不需要把音频拷出来。 */
    override fun audioUri(
        score: ScoreMeta,
        kind: String,
    ): String? = score.audioPath(kind)?.let { "asset:///$root/$it" }

    override fun coverUri(score: ScoreMeta): String? = score.coverPath?.let { "file:///android_asset/$root/$it" }

    override fun fileBytes(relativePath: String): ByteArray = readBytes("$root/$relativePath")
}
