package com.gang.piano.data

import com.gang.piano.data.remote.HttpClient
import com.gang.piano.domain.AppError
import com.gang.piano.domain.Outcome
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * HttpClient 单测：用 MockWebServer 验证错误映射。
 */
class HttpClientTest {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var server: MockWebServer
    private lateinit var okClient: OkHttpClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        okClient =
            OkHttpClient
                .Builder()
                .connectTimeout(1, TimeUnit.SECONDS)
                .readTimeout(1, TimeUnit.SECONDS)
                .build()
    }

    @After
    fun tearDown() {
        try {
            server.close()
        } catch (_: Exception) {
            // 有些测试在中间已关闭
        }
    }

    private fun client(baseUrl: String? = server.url("/").toString()): HttpClient =
        HttpClient(
            baseUrlProvider = { baseUrl },
            client = okClient,
            io = testDispatcher,
        )

    @Test
    fun `getText - 200 returns body`() =
        runTest(testDispatcher) {
            server.enqueue(MockResponse.Builder().body("hello").build())
            val result = client().getText("/test")
            assertTrue(result is Outcome.Success)
            assertEquals("hello", (result as Outcome.Success).value)
        }

    @Test
    fun `getText - 404 returns Server error`() =
        runTest(testDispatcher) {
            server.enqueue(
                MockResponse
                    .Builder()
                    .code(404)
                    .body("Not Found")
                    .build(),
            )
            val result = client().getText("/missing")
            assertTrue(result is Outcome.Failure)
            val error = (result as Outcome.Failure).error
            assertTrue("应为 Server 错误", error is AppError.Server)
            assertEquals(404, (error as AppError.Server).code)
        }

    @Test
    fun `getText - 500 returns Server error`() =
        runTest(testDispatcher) {
            server.enqueue(
                MockResponse
                    .Builder()
                    .code(500)
                    .body("Internal Error")
                    .build(),
            )
            val result = client().getText("/fail")
            assertTrue(result is Outcome.Failure)
            val error = (result as Outcome.Failure).error
            assertTrue(error is AppError.Server)
            assertEquals(500, (error as AppError.Server).code)
        }

    @Test
    fun `getText - null baseUrl returns ConfigMissing`() =
        runTest(testDispatcher) {
            val result = client(baseUrl = null).getText("/any")
            assertTrue(result is Outcome.Failure)
            assertEquals(AppError.ConfigMissing, (result as Outcome.Failure).error)
        }

    @Test
    fun `getText - unreachable host returns Network error`() =
        runTest(testDispatcher) {
            // 用一个不可达的地址触发 Network 错误
            val unreachableClient =
                HttpClient(
                    baseUrlProvider = { "http://192.0.2.1:1" },
                    client = okClient,
                    io = testDispatcher,
                )
            val result = unreachableClient.getText("/any")
            assertTrue(result is Outcome.Failure)
            assertTrue(
                "断网应映射为 Network",
                (result as Outcome.Failure).error is AppError.Network,
            )
        }

    @Test
    fun `getBytes - 200 returns bytes`() =
        runTest(testDispatcher) {
            server.enqueue(MockResponse.Builder().body("binary").build())
            val result = client().getBytes("/data")
            assertTrue(result is Outcome.Success)
            assertEquals("binary", String((result as Outcome.Success).value))
        }
}
