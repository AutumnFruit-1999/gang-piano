package com.gang.piano.data

import org.json.JSONArray
import org.json.JSONObject

data class MergePlan(
    /** 要写入的文件；包含按完整库重新生成的 pack.json */
    val filesToWrite: Map<String, ByteArray>,
    val pathsToDelete: List<String>,
    val versionCode: Int,
    val scoreCount: Int,
)

data class MergeResult(
    val ok: Boolean,
    val reasons: List<String>,
    val plan: MergePlan?,
)

/**
 * 增量合并的纯逻辑：只产出"写哪些、删哪些"的计划，不碰文件系统。
 * 按需求 7.7 的累积增量约定，增量包里的 catalog 是完整快照。
 */
object PackMerger {
    fun plan(
        currentManifest: PackManifest,
        currentCatalog: Catalog,
        patchManifest: PackManifest,
        patchEntries: Map<String, ByteArray>,
        currentVersion: Int,
    ): MergeResult {
        val reasons = mutableListOf<String>()
        if (patchManifest.type != "patch") {
            reasons.add("不是增量包：type=${patchManifest.type}")
        }
        if (currentCatalog.libraryId.isNotEmpty() &&
            patchManifest.libraryId.isNotEmpty() &&
            currentCatalog.libraryId != patchManifest.libraryId
        ) {
            reasons.add("曲库 ID 不一致：${currentCatalog.libraryId} != ${patchManifest.libraryId}")
        }
        if (patchManifest.baseVersionCode > currentVersion) {
            reasons.add("增量包起始版本 ${patchManifest.baseVersionCode} 高于当前版本 $currentVersion")
        }
        if (patchManifest.versionCode <= currentVersion) {
            reasons.add("增量包目标版本 ${patchManifest.versionCode} 没有高于当前版本 $currentVersion")
        }

        val catalogBytes = patchEntries[patchManifest.catalogPath]
        var newCatalog: Catalog? = null
        if (catalogBytes == null) {
            reasons.add("增量包缺少 ${patchManifest.catalogPath}")
        } else {
            newCatalog =
                try {
                    Catalog.fromJson(String(catalogBytes, Charsets.UTF_8))
                } catch (e: Exception) {
                    reasons.add("catalog.json 格式错误：${e.message ?: "无法解析"}")
                    null
                }
            if (newCatalog != null) {
                val ids = newCatalog.scores.map { it.id }
                if (ids.size != ids.toSet().size) {
                    reasons.add("catalog 中存在重复的曲目 ID")
                }
            }
        }
        if (reasons.isNotEmpty()) return MergeResult(false, reasons, null)

        val deletedPaths = patchManifest.deleted.flatMap { it.paths }.toSet()
        val merged = linkedMapOf<String, PackFile>()
        for (f in currentManifest.files) {
            if (f.path !in deletedPaths) merged[f.path] = f
        }
        for (f in patchManifest.files) merged[f.path] = f

        val rewritten =
            JSONObject().apply {
                put("schemaVersion", 1)
                put("libraryId", currentManifest.libraryId)
                put("type", "full")
                put("versionCode", patchManifest.versionCode)
                put("versionName", patchManifest.versionName)
                put("minAppVersionCode", patchManifest.minAppVersionCode)
                put("createdAt", patchManifest.createdAt.ifEmpty { currentManifest.createdAt })
                put("totalSize", merged.values.sumOf { it.size })
                put("fileCount", merged.size)
                put("catalogPath", "catalog.json")
                put("notes", patchManifest.notes)
                val arr = JSONArray()
                for (f in merged.values) {
                    arr.put(
                        JSONObject().apply {
                            put("path", f.path)
                            put("sha256", f.sha256)
                            put("size", f.size)
                            put("kind", f.kind)
                        },
                    )
                }
                put("files", arr)
            }

        val writes = patchEntries.toMutableMap()
        writes["pack.json"] = rewritten.toString().toByteArray(Charsets.UTF_8)
        return MergeResult(
            ok = true,
            reasons = emptyList(),
            plan = MergePlan(writes, deletedPaths.toList(), patchManifest.versionCode, newCatalog!!.scores.size),
        )
    }
}
