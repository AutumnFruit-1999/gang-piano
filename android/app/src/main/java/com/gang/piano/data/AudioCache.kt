package com.gang.piano.data

import java.io.File

/**
 * 按需下载的音轨缓存。key 用包内相对路径（audio/<scoreId>/<track>.m4a），
 * 这样不同曲库版本的同名音轨不会串。
 */
class AudioCache(
    private val root: File,
) {
    /** 非法路径是内部不变量被破坏，抛异常而不是静默返回 null（缓存写失败曾导致下载永远转圈）。 */
    private fun safeFile(relativePath: String): File {
        require(
            relativePath.isNotBlank() &&
                !relativePath.contains("..") &&
                !relativePath.startsWith("/") &&
                !relativePath.contains("\\"),
        ) { "非法缓存相对路径：$relativePath" }
        return File(root, relativePath)
    }

    fun has(relativePath: String): Boolean {
        val file = safeFile(relativePath)
        return file.isFile && file.length() > 0
    }

    fun read(relativePath: String): ByteArray? {
        val file = safeFile(relativePath)
        return if (file.isFile) file.readBytes() else null
    }

    fun save(
        relativePath: String,
        bytes: ByteArray,
    ): Boolean {
        val file = safeFile(relativePath)
        if (bytes.isEmpty()) return false
        file.parentFile?.mkdirs()
        val temp = File(file.absolutePath + ".tmp")
        temp.writeBytes(bytes)
        return if (temp.renameTo(file)) {
            true
        } else {
            temp.delete()
            false
        }
    }

    fun cachedFile(relativePath: String): File? {
        val file = safeFile(relativePath)
        return if (file.isFile && file.length() > 0) file else null
    }

    /** 删除某首曲目的全部缓存音轨。 */
    fun removeScore(scoreId: String): Boolean {
        if (scoreId.isBlank() || scoreId.contains("..") || scoreId.contains("/")) return false
        val directory = File(root, "audio/$scoreId")
        if (!directory.exists()) return true
        directory.deleteRecursively()
        return !directory.exists()
    }

    fun clear() {
        root.deleteRecursively()
    }
}
