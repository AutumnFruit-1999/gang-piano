package com.gang.piano.data.remote

import com.gang.piano.di.IoDispatcher
import com.gang.piano.domain.AppError
import com.gang.piano.domain.Outcome
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import javax.inject.Inject

/**
 * 全 App 唯一的 HTTP 出口。
 *
 * 错误一对一映射到 [AppError]，不合并、不吞掉响应体：
 * - IOException → Network
 * - 非 2xx → Server(code, body)
 * - 未配置地址 → ConfigMissing
 */
class HttpClient
    @Inject
    constructor(
        private val baseUrlProvider: () -> String?,
        private val client: OkHttpClient,
        @param:IoDispatcher private val io: CoroutineDispatcher,
    ) {
        suspend fun getText(path: String): Outcome<String> =
            call(urlFor(path) ?: return Outcome.Failure(AppError.ConfigMissing)) {
                Outcome.Success(bodyString(it))
            }

        suspend fun getBytes(path: String): Outcome<ByteArray> =
            call(urlFor(path) ?: return Outcome.Failure(AppError.ConfigMissing)) { response ->
                Outcome.Success(response.body.bytes())
            }

        suspend fun getRange(
            path: String,
            start: Long,
            end: Long,
        ): Outcome<ByteArray> =
            call(
                urlFor(path) ?: return Outcome.Failure(AppError.ConfigMissing),
                extraHeaders = mapOf("Range" to "bytes=$start-$end"),
                expectRange = true,
            ) { response ->
                Outcome.Success(response.body.bytes())
            }

        suspend fun probeContentLength(path: String): Outcome<Long?> =
            call(
                urlFor(path) ?: return Outcome.Failure(AppError.ConfigMissing),
                method = "HEAD",
            ) { response -> Outcome.Success(response.header("Content-Length")?.toLongOrNull()) }

        private fun urlFor(path: String): String? =
            baseUrlProvider()
                ?.trimEnd('/')
                ?.plus(if (path.startsWith("/")) path else "/$path")

        private suspend fun <T> call(
            url: String,
            method: String = "GET",
            extraHeaders: Map<String, String> = emptyMap(),
            expectRange: Boolean = false,
            read: (Response) -> Outcome<T>,
        ): Outcome<T> =
            withContext(io) {
                val builder = Request.Builder().url(url)
                extraHeaders.forEach { (name, value) -> builder.header(name, value) }
                val request = if (method == "HEAD") builder.head().build() else builder.get().build()
                try {
                    client.newCall(request).execute().use { response ->
                        val success = response.code in HTTP_OK..HTTP_LAST_SUCCESS
                        if (!success || (expectRange && response.code != HTTP_PARTIAL_CONTENT)) {
                            val body = bodyString(response).take(ERROR_BODY_CHAR_LIMIT)
                            Outcome.Failure(AppError.Server(response.code, body))
                        } else {
                            read(response)
                        }
                    }
                } catch (e: IOException) {
                    Outcome.Failure(AppError.Network(e))
                }
            }

        private fun bodyString(response: Response): String =
            try {
                response.body.string()
            } catch (e: IOException) {
                "<响应体读取失败：${e.message}>"
            }

        private companion object {
            const val HTTP_OK = 200
            const val HTTP_LAST_SUCCESS = 299
            const val HTTP_PARTIAL_CONTENT = 206
            const val ERROR_BODY_CHAR_LIMIT = 2000
        }
    }
