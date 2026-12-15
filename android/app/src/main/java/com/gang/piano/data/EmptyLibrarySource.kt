package com.gang.piano.data

/**
 * 空曲库数据源 — 当未配置服务器地址时使用。
 * 返回空的曲目列表，不包含任何谱面或音频。
 */
object EmptyLibrarySource : LibrarySource {
    override val label: String get() = "未配置"

    override fun load(): LibraryLoadResult =
        LibraryLoadResult(
            manifest =
                PackManifest(
                    schemaVersion = 1,
                    libraryId = "",
                    type = "empty",
                    versionCode = 0,
                    versionName = "",
                    totalSize = 0,
                    fileCount = 0,
                    catalogPath = "",
                    files = emptyList(),
                ),
            catalog = Catalog(libraryId = "", versionCode = 0, scores = emptyList()),
            verifiedFiles = 0,
            failures = emptyList(),
            elapsedMs = 0,
        )

    override fun scoreXml(score: ScoreMeta): String = throw IllegalStateException("未配置服务器，无法获取谱面")

    override fun audioUri(
        score: ScoreMeta,
        kind: String,
    ): String? = null

    override fun coverUri(score: ScoreMeta): String? = null

    override fun fileBytes(relativePath: String): ByteArray = throw IllegalStateException("未配置服务器，无法获取文件")
}
