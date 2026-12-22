package com.gang.piano.data

/**
 * 在曲库包之上叠加用户导入的曲谱。
 * 用户曲目不参与包校验与增量更新，所以只在这里追加，不碰 pack.json。
 */
class CompositeLibrarySource(
    val base: LibrarySource,
    private val store: UserScoreStore,
) : LibrarySource {
    override val online: Boolean get() = base.online

    override fun isCached(scoreId: String): Boolean = scoreId.startsWith("user-") || base.isCached(scoreId)

    override fun invalidate(scoreId: String) = base.invalidate(scoreId)

    override val label: String get() = base.label

    override fun load(): LibraryLoadResult {
        val result = base.load()
        val users = store.load()
        if (users.isEmpty()) return result
        return result.copy(catalog = result.catalog.copy(scores = result.catalog.scores + users))
    }

    override fun scoreXml(score: ScoreMeta): String =
        if (score.id.startsWith("user-")) store.readXml(score.id) else base.scoreXml(score)

    /** 用户导入的谱面没有配套音频，返回 null 让播放引擎走静音降级。 */
    override fun audioUri(
        score: ScoreMeta,
        kind: String,
    ): String? = if (score.id.startsWith("user-")) null else base.audioUri(score, kind)

    override fun coverUri(score: ScoreMeta): String? = if (score.id.startsWith("user-")) null else base.coverUri(score)

    override fun fileBytes(relativePath: String): ByteArray = base.fileBytes(relativePath)
}
