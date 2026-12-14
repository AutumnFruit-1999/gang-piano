package com.gang.piano.data

import com.gang.piano.data.remote.SharedOkHttp
import okhttp3.Request
import java.io.ByteArrayOutputStream

/** 一个 HTTP Range 分段，闭区间。 */
data class RangeChunk(
    val start: Long,
    val end: Long,
)

/** 把总长度切成固定大小的分段，用于断点续传。 */
object RangePlanner {
    fun chunks(
        total: Long,
        chunkSize: Long,
    ): List<RangeChunk> {
        if (total <= 0 || chunkSize <= 0) return emptyList()
        val result = mutableListOf<RangeChunk>()
        var start = 0L
        while (start < total) {
            val end = minOf(start + chunkSize - 1, total - 1)
            result.add(RangeChunk(start, end))
            start = end + 1
        }
        return result
    }
}

/** 局域网静态文件服务的最小客户端。失败一律抛异常，由 ViewModel 按"无更新"降级。 */
object UpdateHttpClient {
    fun manifestUrl(base: String): String = base.trimEnd('/') + "/library/manifest.json"

    fun packageUrl(
        base: String,
        packageName: String,
    ): String {
        checkName(packageName)
        return base.trimEnd('/') + "/library/packages/$packageName"
    }

    fun scorePackageUrl(
        base: String,
        packageName: String,
    ): String {
        checkName(packageName)
        return base.trimEnd('/') + "/library/scores/$packageName"
    }

    private fun checkName(packageName: String) {
        if (packageName.isBlank() ||
            packageName.contains("/") ||
            packageName.contains("\\") ||
            packageName.contains("..")
        ) {
            throw IllegalArgumentException("非法的更新包名：$packageName")
        }
    }

    fun getText(url: String): String = String(get(url), Charsets.UTF_8)

    fun getBytes(
        url: String,
        onProgress: ((Int) -> Unit)? = null,
    ): ByteArray = get(url, onProgress)

    /** 服务端支持 Range 时分块下载，中断后可在 ViewModel 层从已完成分段继续。 */
    fun getBytesResumable(
        url: String,
        chunkSize: Long = 256L * 1024L,
        onProgress: ((Int) -> Unit)? = null,
    ): ByteArray {
        val probe =
            Request
                .Builder()
                .url(url)
                .header("Range", "bytes=0-0")
                .get()
                .build()
        SharedOkHttp.client.newCall(probe).execute().use { response ->
            if (response.code != SharedOkHttp.HTTP_PARTIAL_CONTENT) return get(url, onProgress)
            val contentRange = response.header("Content-Range") ?: return get(url, onProgress)
            val total =
                contentRange.substringAfter('/').toLongOrNull()
                    ?: return get(url, onProgress)

            val output = ByteArrayOutputStream()
            val chunks = RangePlanner.chunks(total, chunkSize)
            var done = 0L
            for (chunk in chunks) {
                val bytes = getRange(url, chunk.start, chunk.end)
                output.write(bytes)
                done += bytes.size
                onProgress?.invoke(((done * 100) / total).toInt().coerceIn(0, 100))
            }
            return output.toByteArray()
        }
    }

    private fun getRange(
        url: String,
        start: Long,
        end: Long,
    ): ByteArray {
        val request =
            Request
                .Builder()
                .url(url)
                .header("Range", "bytes=$start-$end")
                .get()
                .build()
        SharedOkHttp.client.newCall(request).execute().use { response ->
            if (response.code !in SharedOkHttp.HTTP_OK..SharedOkHttp.HTTP_LAST_SUCCESS) {
                error("分段下载失败：${response.code}")
            }
            return response.body.bytes()
        }
    }

    private fun get(
        url: String,
        onProgress: ((Int) -> Unit)? = null,
    ): ByteArray {
        val request =
            Request
                .Builder()
                .url(url)
                .get()
                .build()
        SharedOkHttp.client.newCall(request).execute().use { response ->
            if (response.code !in SharedOkHttp.HTTP_OK..SharedOkHttp.HTTP_LAST_SUCCESS) {
                error("服务器返回 ${response.code}")
            }
            val total = response.body.contentLength()
            val bos = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var read: Int
            var count = 0
            val input = response.body.byteStream()
            while (true) {
                read = input.read(buf)
                if (read < 0) break
                bos.write(buf, 0, read)
                count += read
                if (total > 0 && onProgress != null) {
                    onProgress(((count * 100L) / total).toInt().coerceIn(0, 100))
                }
            }
            return bos.toByteArray()
        }
    }
}
