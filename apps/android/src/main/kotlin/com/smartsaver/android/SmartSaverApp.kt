package com.smartsaver.android

import android.app.Application
import com.smartsaver.android.data.AppContainer
import com.smartsaver.android.storage.CachePruner
import io.sentry.android.core.SentryAndroid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SmartSaverApp : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.SENTRY_DSN.isNotBlank()) {
            SentryAndroid.init(this) { options ->
                options.dsn = BuildConfig.SENTRY_DSN
                options.isEnableAutoSessionTracking = true
            }
        }
        container = AppContainer(this)
        val cacheDir = cacheDir
        appScope.launch {
            CachePruner().prune(cacheDir)
        }
    }
}
