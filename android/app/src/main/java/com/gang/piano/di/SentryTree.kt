package com.gang.piano.di

import android.util.Log
import io.sentry.Sentry
import io.sentry.SentryEvent
import io.sentry.SentryLevel
import io.sentry.protocol.Message
import timber.log.Timber

/**
 * Timber Tree：在 Release 构建中，将 WARN 以上日志上报 Sentry。
 *
 * Error 级别 → Sentry.captureException（如有 Throwable）或 Sentry.captureEvent。
 * Warn 级别 → breadcrumb（上下文面包屑）。
 */
class SentryTree : Timber.Tree() {
    override fun isLoggable(
        tag: String?,
        priority: Int,
    ): Boolean = priority >= Log.WARN

    override fun log(
        priority: Int,
        tag: String?,
        message: String,
        t: Throwable?,
    ) {
        if (priority >= Log.ERROR) {
            if (t != null) {
                Sentry.captureException(t)
            } else {
                val event =
                    SentryEvent().apply {
                        level = SentryLevel.ERROR
                        this.message = Message().apply { this.message = message }
                        this.logger = tag
                    }
                Sentry.captureEvent(event)
            }
        } else {
            Sentry.addBreadcrumb(message)
        }
    }
}
