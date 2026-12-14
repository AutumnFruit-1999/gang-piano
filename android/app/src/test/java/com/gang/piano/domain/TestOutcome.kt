package com.gang.piano.domain

/**
 * 测试里把 [Outcome] 拆开。
 *
 * 失败时抛 [AssertionError] 而不是返回 null：测试期望成功，结果解析失败，
 * 这时候最不该发生的事就是悄悄拿一个空值继续往下断言。
 */
fun <T> Outcome<T>.getOrFail(): T =
    when (this) {
        is Outcome.Success -> value
        is Outcome.Failure -> throw AssertionError("期望解析成功，实际失败：$error")
    }

/** 断言解析失败，并返回具体的 [AppError] 供进一步检查。 */
fun <T> Outcome<T>.failureOrFail(): AppError =
    when (this) {
        is Outcome.Success -> throw AssertionError("期望解析失败，实际成功：$value")
        is Outcome.Failure -> error
    }
