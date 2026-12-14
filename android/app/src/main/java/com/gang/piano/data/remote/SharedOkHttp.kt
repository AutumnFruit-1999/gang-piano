package com.gang.piano.data.remote

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * 全 App 共享的 OkHttpClient 实例。
 *
 * OkHttp 官方要求整个进程复用同一个实例以共享连接池和线程池。
 * 过渡期（B2 提交 1）里，未纳入 Hilt 的同步调用方直接用它执行同步请求；
 * [com.gang.piano.di.AppModule] 提供的注入实例也指向这里，二者是同一个对象。
 * 提交 3/4 完成 Repository + ViewModel 化后，同步调用方会收敛到 suspend 的 HttpClient。
 */
object SharedOkHttp {
    private const val CONNECT_TIMEOUT_SECONDS = 5L
    private const val READ_TIMEOUT_SECONDS = 15L
    private const val WRITE_TIMEOUT_SECONDS = 15L

    // SF2 是 40MB+ 的大文件，普通读超时不够
    private const val CALL_TIMEOUT_SECONDS = 120L

    val client: OkHttpClient by lazy {
        val builder = OkHttpClient.Builder()
        builder.connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        builder.readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        builder.writeTimeout(WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        builder.callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        builder.build()
    }

    const val HTTP_OK = 200
    const val HTTP_LAST_SUCCESS = 299
    const val HTTP_PARTIAL_CONTENT = 206
}
