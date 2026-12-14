package com.gang.piano.data

import android.util.Log
import java.io.File

/** 从用户导入的包目录读曲库。目录结构跟 assets 里的 full 包完全一样。 */
class ImportedLibrarySource(
    private val dir: File,
) : LibrarySource {
    override val label: String get() = "导入曲库"

    override fun load(): LibraryLoadResult {
        val begin = System.currentTimeMillis()
        val manifest = PackManifest.fromJson(safeFile("pack.json").readText())
        if (manifest.schemaVersion != 1) {
            throw IllegalStateException("曲库包版本不支持：schemaVersion=${manifest.schemaVersion}")
        }

        val checked =
            PackVerifier.verifyFiles(manifest) { path ->
                try {
                    safeFile(path).takeIf { it.isFile }?.readBytes()
                } catch (e: Exception) {
                    null
                }
            }
        val failures = checked.failures.toMutableList()
        failures.addAll(PackVerifier.countProblems(manifest))

        val catalog = Catalog.fromJson(safeFile(manifest.catalogPath).readText())
        val ids = catalog.scores.map { it.id }
        if (ids.size != ids.toSet().size) {
            failures.add("catalog 中存在重复的曲目 ID")
        }

        Log.i(TAG, "导入曲库加载完成：${catalog.scores.size} 首，校验 ${checked.verified} 个文件，失败 ${failures.size}")
        return LibraryLoadResult(
            manifest = manifest,
            catalog = catalog,
            verifiedFiles = checked.verified,
            failures = failures,
            elapsedMs = System.currentTimeMillis() - begin,
        )
    }

    override fun scoreXml(score: ScoreMeta): String = safeFile(score.scorePath).readText()

    override fun audioUri(
        score: ScoreMeta,
        kind: String,
    ): String? = score.audioPath(kind)?.let { safeFile(it).toURI().toString() }

    override fun coverUri(score: ScoreMeta): String? = score.coverPath?.let { safeFile(it).toURI().toString() }

    override fun fileBytes(relativePath: String): ByteArray = safeFile(relativePath).readBytes()

    /** 导入时已经挡过路径穿越，这里再兜一层，避免读到包目录外面。 */
    private fun safeFile(path: String): File {
        if (path.isBlank() ||
            path.startsWith("/") ||
            path.contains("\\") ||
            path.split("/").any { it == ".." }
        ) {
            throw IllegalArgumentException("非法包内路径：$path")
        }
        val file = File(dir, path)
        if (!file.canonicalPath.startsWith(dir.canonicalPath + File.separator) &&
            file.canonicalPath != dir.canonicalPath
        ) {
            throw IllegalArgumentException("非法包内路径：$path")
        }
        return file
    }

    companion object {
        private const val TAG = "ImportedLibrarySource"
    }
}
