package com.gang.piano.data

import java.security.MessageDigest
import java.util.Locale

data class VerifyResult(
    val verified: Int,
    val failures: List<String>,
) {
    val ok: Boolean get() = failures.isEmpty()
}

/** 曲库包的纯校验逻辑，不依赖 Android，便于单元测试。 */
object PackVerifier {
    fun verifyFiles(
        manifest: PackManifest,
        read: (String) -> ByteArray?,
    ): VerifyResult {
        val failures = mutableListOf<String>()
        var verified = 0
        for (f in manifest.files) {
            val bytes = read(f.path)
            if (bytes == null) {
                failures.add("${f.path}：缺失")
                continue
            }
            if (bytes.size.toLong() != f.size) {
                failures.add("${f.path}：大小不符 ${bytes.size} != ${f.size}")
                continue
            }
            if (sha256(bytes) != f.sha256) {
                failures.add("${f.path}：哈希校验失败")
                continue
            }
            verified++
        }
        return VerifyResult(verified, failures)
    }

    /** 防 zip-slip：只允许包内相对路径，不允许 .. 或绝对路径。 */
    fun unsafePaths(paths: List<String>): List<String> =
        paths.filter { path ->
            path.isBlank() ||
                path.startsWith("/") ||
                path.contains("\\") ||
                path.split("/").any { it == ".." }
        }

    fun countProblems(manifest: PackManifest): List<String> {
        val problems = mutableListOf<String>()
        if (manifest.fileCount != manifest.files.size) {
            problems.add("文件数不符：清单 ${manifest.fileCount}，实际 ${manifest.files.size}")
        }
        val sum = manifest.files.sumOf { it.size }
        if (manifest.totalSize != sum) {
            problems.add("总大小不符：清单 ${manifest.totalSize}，实际 $sum")
        }
        return problems
    }

    fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { String.format(Locale.ROOT, "%02x", it) }
    }
}
