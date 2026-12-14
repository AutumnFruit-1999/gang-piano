package com.gang.piano.domain

/**
 * domain 层统一的返回类型。
 *
 * 不用 `kotlin.Result`：它的失败类型必须是 `Throwable`，而 [AppError] 是纯数据结构。
 * 把它塞进异常再 cast 出来，等于让类型信息绕一圈，还会出现「这个 Throwable 到底
 * 是不是 AppError」的猜测。这里用 sealed interface，调用方 `when` 穷举，
 * 编译器强制每种失败都有明确出口。
 */
sealed interface Outcome<out T> {
    data class Success<out T>(
        val value: T,
    ) : Outcome<T>

    data class Failure(
        val error: AppError,
    ) : Outcome<Nothing>
}

inline fun <T, R> Outcome<T>.map(transform: (T) -> R): Outcome<R> =
    when (this) {
        is Outcome.Success -> Outcome.Success(transform(value))
        is Outcome.Failure -> this
    }

inline fun <T, R> Outcome<T>.flatMap(transform: (T) -> Outcome<R>): Outcome<R> =
    when (this) {
        is Outcome.Success -> transform(value)
        is Outcome.Failure -> this
    }

/**
 * 可空值转 [Outcome]：为 `null` 即失败。
 *
 * 解析器里大量「取不到这个子节点就算失败」的判断，用它可以把一串提前 return
 * 写成一条链，读起来是「先拿到 X，再拿到 Y，最后组装」。
 */
inline fun <T> T?.orFail(reason: () -> AppError): Outcome<T> =
    this?.let { Outcome.Success(it) } ?: Outcome.Failure(reason())

inline fun <T> Outcome<T>.onSuccess(action: (T) -> Unit): Outcome<T> {
    if (this is Outcome.Success) action(value)
    return this
}

inline fun <T> Outcome<T>.onFailure(action: (AppError) -> Unit): Outcome<T> {
    if (this is Outcome.Failure) action(error)
    return this
}
