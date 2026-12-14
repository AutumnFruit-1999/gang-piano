package com.gang.piano.testing

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * 验证 [MainDispatcherRule] 真的接管了 `Dispatchers.Main`，并且协程能被测试调度器推进。
 *
 * 没有这条自测的话，Rule 只是一段没人调用的代码，等 B1 的 ViewModel 测试
 * 真的用上它时才炸，排查成本高得多。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRuleTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun coroutineOnMainIsNotRunUntilAdvanced() =
        runTest(mainDispatcherRule.testDispatcher) {
            var ran = false
            launch(Dispatchers.Main) { ran = true }

            // StandardTestDispatcher 不会立刻执行，launch 之后还没跑
            assertEquals(false, ran)

            advanceUntilIdle()
            assertEquals(true, ran)
        }
}
