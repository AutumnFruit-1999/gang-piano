package com.gang.piano

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import timber.log.Timber

@HiltAndroidApp
class PianoApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // 只在 debug 构建里种 DebugTree：release 构建不打日志，避免把用户数据写进 logcat。
        // B7 接入 Sentry 后会在 release 里补一棵上报 error 的 tree。
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }
    }
}
