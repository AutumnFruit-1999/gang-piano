package com.gang.piano.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class OutcomeTest {
    // 故意声明成 Outcome<Int> 而不是 Outcome.Failure：onSuccess / onFailure 是 inline 的，
    // 静态类型一旦确定成 Failure，编译器会把另一侧的 lambda 直接判成死代码，
    // 测试就测不到「另一侧不执行」这件事了。
    private val failure: Outcome<Int> = Outcome.Failure(AppError.CacheMiss)

    @Test
    fun `map 只在成功时变换`() {
        val mapped = Outcome.Success(2).map { it * 3 }
        assertEquals(Outcome.Success(6), mapped)
        assertSame(failure, failure.map { "用不上" })
    }

    @Test
    fun `flatMap 只在成功时继续`() {
        val chained = Outcome.Success(2).flatMap { Outcome.Success(it + 1) }
        assertEquals(Outcome.Success(3), chained)
        assertSame(failure, failure.flatMap { Outcome.Success("用不上") })
    }

    @Test
    fun `flatMap 可以把成功变成失败`() {
        val chained = Outcome.Success(2).flatMap { Outcome.Failure(AppError.ConfigMissing) }
        assertEquals(Outcome.Failure(AppError.ConfigMissing), chained)
    }

    @Test
    fun `orFail 把 null 变成失败`() {
        val present: String? = "有值"
        assertEquals(Outcome.Success("有值"), present.orFail { AppError.CacheMiss })

        val absent: String? = null
        assertEquals(Outcome.Failure(AppError.CacheMiss), absent.orFail { AppError.CacheMiss })
    }

    @Test
    fun `onSuccess 只在成功时执行并原样返回`() {
        val seen = mutableListOf<Int>()
        val result = Outcome.Success(7).onSuccess { seen.add(it) }

        assertEquals(listOf(7), seen)
        assertEquals(Outcome.Success(7), result)
    }

    @Test
    fun `onSuccess 在失败时不执行`() {
        val seen = mutableListOf<Int>()
        val result = failure.onSuccess { seen.add(it) }

        assertEquals(emptyList<Int>(), seen)
        assertSame(failure, result)
    }

    @Test
    fun `onFailure 只在失败时执行并原样返回`() {
        val seen = mutableListOf<AppError>()
        val result = failure.onFailure { seen.add(it) }

        assertEquals(listOf<AppError>(AppError.CacheMiss), seen)
        assertSame(failure, result)
    }

    @Test
    fun `onFailure 在成功时不执行`() {
        val seen = mutableListOf<AppError>()
        val result = Outcome.Success(1).onFailure { seen.add(it) }

        assertEquals(emptyList<AppError>(), seen)
        assertEquals(Outcome.Success(1), result)
    }
}
