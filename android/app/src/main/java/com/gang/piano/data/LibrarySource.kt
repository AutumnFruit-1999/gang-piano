package com.gang.piano.data

/** 曲库来源：内置 assets 包与用户导入包都实现它，ViewModel 不关心是哪一种。 */
interface LibrarySource {
    val label: String

    val online: Boolean get() = false

    fun isCached(scoreId: String): Boolean = true

    fun invalidate(scoreId: String) = Unit

    fun load(): LibraryLoadResult

    fun scoreXml(score: ScoreMeta): String

    fun audioUri(
        score: ScoreMeta,
        kind: String,
    ): String?

    fun coverUri(score: ScoreMeta): String?

    /** 按包内相对路径取原始字节，增量合并时用来把当前库复制到可写目录。 */
    fun fileBytes(relativePath: String): ByteArray
}
