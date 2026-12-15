package com.gang.piano

import android.app.Application
import com.gang.piano.di.SentryTree
import dagger.hilt.android.HiltAndroidApp
import io.sentry.android.core.SentryAndroid
import timber.log.Timber

@HiltAndroidApp
class PianoApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }

        val dsn = BuildConfig.SENTRY_DSN
        if (dsn.isNotBlank()) {
            SentryAndroid.init(this) { options ->
                options.dsn = dsn
                options.isEnableAutoSessionTracking = true
                options.tracesSampleRate = 1.0
            }
            if (!BuildConfig.DEBUG) {
                Timber.plant(SentryTree())
            }
        }
    }
}
