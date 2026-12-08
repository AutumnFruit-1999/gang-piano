package com.gang.piano.data

/** 曲库来源：内置 assets 包与用户导入包都实现它，ViewModel 不关心是哪一种。 */
interface LibrarySource {
    val label: String
    fun load(): LibraryLoadResult
    fun scoreXml(score: ScoreMeta): String
    fun audioUri(score: ScoreMeta, kind: String): String?
    fun coverUri(score: ScoreMeta): String?
}
