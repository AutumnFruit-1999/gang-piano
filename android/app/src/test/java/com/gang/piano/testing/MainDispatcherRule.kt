package com.gang.piano.testing

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description

/**
 * 把 `Dispatchers.Main` 换成测试调度器，让 ViewModel 里的协程可以在单测里被精确推进。
 *
 * 默认用 [StandardTestDispatcher] 而不是 `UnconfinedTestDispatcher`：前者在
 * `runTest` 里不会自动执行，需要显式 `advanceUntilIdle()`，这样才能测出
 * 「该等的地方有没有等」这类时序问题；后者会立刻执行，容易把并发 bug 掩盖掉。
 * 确实需要立即执行的用例可以自己传 `UnconfinedTestDispatcher()` 进来。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(
    val testDispatcher: TestDispatcher = StandardTestDispatcher(),
) : TestWatcher() {
    override fun starting(description: Description) {
        Dispatchers.setMain(testDispatcher)
    }

    override fun finished(description: Description) {
        Dispatchers.resetMain()
    }
}
