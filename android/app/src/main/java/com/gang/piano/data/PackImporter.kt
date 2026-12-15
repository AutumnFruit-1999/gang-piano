package com.gang.piano.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

data class PackCheckResult(
    val ok: Boolean,
    val reasons: List<String>,
    val manifest: PackManifest?,
    val catalog: Catalog?,
)

/** 手动导入的检查入口：给一份 zip 解出来的内存表，返回可读的失败原因。 */
object PackImporter {
    fun check(
        entries: Map<String, ByteArray>,
        currentVersion: Int = Int.MAX_VALUE,
    ): PackCheckResult {
        val reasons = mutableListOf<String>()

        val manifest = checkStructure(entries, reasons) ?: return PackCheckResult(false, reasons, null, null)
        checkManifest(manifest, entries, currentVersion, reasons)
        val catalog = checkCatalog(manifest, entries, reasons)

        return PackCheckResult(reasons.isEmpty(), reasons, manifest, catalog)
    }

    /** 解析 pack.json，解析失败立即返回 null 以中止后续检查。 */
    private fun checkStructure(
        entries: Map<String, ByteArray>,
        reasons: MutableList<String>,
    ): PackManifest? {
        val packBytes = entries["pack.json"]
        if (packBytes == null) {
            reasons.add("包里缺少 pack.json")
            return null
        }
        return try {
            PackManifest.fromJson(String(packBytes, Charsets.UTF_8))
        } catch (e: Exception) {
            reasons.add("pack.json 格式错误：${e.message ?: "无法解析"}")
            null
        }
    }

    /** 校验清单的版本号、类型、路径安全、文件完整性。 */
    private fun checkManifest(
        manifest: PackManifest,
        entries: Map<String, ByteArray>,
        currentVersion: Int,
        reasons: MutableList<String>,
    ) {
        if (manifest.schemaVersion != 1) {
            reasons.add("不支持的曲库包版本：schemaVersion=${manifest.schemaVersion}")
        }
        if (manifest.type != "full" && manifest.type != "patch") {
            reasons.add("不支持的包类型：${manifest.type}（只支持 full / patch）")
        }
        if (manifest.type == "patch") {
            if (manifest.baseVersionCode <= 0) {
                reasons.add("增量包缺少 baseVersionCode")
            } else if (manifest.baseVersionCode > currentVersion) {
                reasons.add("增量包不适用于当前版本：起始 ${manifest.baseVersionCode} > 当前 $currentVersion")
            }
            if (manifest.versionCode <= manifest.baseVersionCode) {
                reasons.add("增量包目标版本没有高于起始版本")
            }
        }

        val allPaths =
            entries.keys.toList() + manifest.files.map { it.path } +
                manifest.deleted.flatMap { it.paths }
        val unsafe = PackVerifier.unsafePaths(allPaths)
        if (unsafe.isNotEmpty()) {
            reasons.add("路径不合法：${unsafe.take(3).joinToString("、")}")
        }
        if (manifest.deleted.any { it.scoreId.isBlank() }) {
            reasons.add("deleted 中存在空的 scoreId")
        }

        reasons.addAll(PackVerifier.countProblems(manifest))

        val verified = PackVerifier.verifyFiles(manifest) { entries[it] }
        reasons.addAll(verified.failures)
    }

    /** 解析 catalog.json 并校验曲目 ID 唯一性。 */
    private fun checkCatalog(
        manifest: PackManifest,
        entries: Map<String, ByteArray>,
        reasons: MutableList<String>,
    ): Catalog? {
        val catalogBytes = entries[manifest.catalogPath]
        if (catalogBytes == null) {
            reasons.add("清单指定的 ${manifest.catalogPath} 不在包里")
            return null
        }
        return try {
            val c = Catalog.fromJson(String(catalogBytes, Charsets.UTF_8))
            val ids = c.scores.map { it.id }
            if (ids.size != ids.toSet().size) {
                reasons.add("catalog 中存在重复的曲目 ID")
            }
            c
        } catch (e: Exception) {
            reasons.add("catalog.json 格式错误：${e.message ?: "无法解析"}")
            null
        }
    }
}

object ZipReader {
    /** 把 zip 完整读进内存。包体只有几 MB，不值得为它写流式落盘。 */
    fun readAll(bytes: ByteArray): Map<String, ByteArray> {
        val out = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) {
                    zip.closeEntry()
                    continue
                }
                val bos = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = zip.read(buf)
                    if (n < 0) break
                    bos.write(buf, 0, n)
                }
                out[entry.name] = bos.toByteArray()
                zip.closeEntry()
            }
        }
        return out
    }
}
