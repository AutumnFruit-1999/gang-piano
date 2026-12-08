package com.gang.piano.data

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/** 局域网静态文件服务的最小客户端。失败一律抛异常，由 ViewModel 按"无更新"降级。 */
object UpdateHttpClient {

    fun manifestUrl(base: String): String = base.trimEnd('/') + "/library/manifest.json"

    fun packageUrl(base: String, packageName: String): String {
        if (packageName.isBlank() || packageName.contains("/") || packageName.contains("\\") ||
            packageName.contains("..")
        ) {
            throw IllegalArgumentException("非法的更新包名：$packageName")
        }
        return base.trimEnd('/') + "/library/packages/$packageName"
    }

    fun getText(url: String): String = String(get(url), Charsets.UTF_8)

    fun getBytes(url: String, onProgress: ((Int) -> Unit)? = null): ByteArray = get(url, onProgress)

    private fun get(url: String, onProgress: ((Int) -> Unit)? = null): ByteArray {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 5000
        conn.readTimeout = 15_000
        conn.requestMethod = "GET"
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("服务器返回 $code")
            val total = conn.contentLength
            val bos = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var read: Int
            var count = 0
            val input = conn.inputStream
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
        } finally {
            conn.disconnect()
        }
    }
}
