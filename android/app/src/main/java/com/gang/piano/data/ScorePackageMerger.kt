package com.gang.piano.data

/**
 * 把多个单曲包的 pack.json 合成一个累积 patch，供 PackMerger 一次性合并。
 * 单曲包各自只带自己那首的文件，但 catalog 都是完整快照。
 */
object ScorePackageMerger {
    fun merge(
        packJsonTexts: List<String>,
        libraryId: String,
        versionCode: Int,
        versionName: String,
        baseVersionCode: Int,
        notes: String,
    ): String {
        val files = linkedMapOf<String, PackFile>()
        var catalogPath = "catalog.json"
        var minAppVersionCode = 1

        for (text in packJsonTexts) {
            val pack = PackManifest.fromJson(text)
            catalogPath = pack.catalogPath.ifEmpty { catalogPath }
            minAppVersionCode = pack.minAppVersionCode
            for (file in pack.files) {
                files[file.path] = file
            }
        }

        val merged =
            PackManifest(
                schemaVersion = 1,
                libraryId = libraryId,
                type = "patch",
                versionCode = versionCode,
                versionName = versionName,
                baseVersionCode = baseVersionCode,
                minAppVersionCode = minAppVersionCode,
                totalSize = files.values.sumOf { it.size },
                fileCount = files.size,
                catalogPath = catalogPath,
                notes = notes,
                files = files.values.toList(),
            )
        return PackJson.encodeToString(merged)
    }
}
