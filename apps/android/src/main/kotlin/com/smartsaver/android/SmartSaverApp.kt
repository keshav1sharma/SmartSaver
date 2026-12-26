package com.smartsaver.android

import android.app.Application
import com.smartsaver.android.data.AppContainer
import com.smartsaver.android.storage.CachePruner
import io.sentry.android.core.SentryAndroid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

internal object SentryBootstrap {
    fun shouldInitialize(dsn: String?): Boolean = !dsn.isNullOrBlank()

    fun initIfConfigured(dsn: String?, initialize: (String) -> Unit): Boolean {
        if (!shouldInitialize(dsn)) return false
        initialize(dsn!!.trim())
        return true
    }
}

class SmartSaverApp : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        SentryBootstrap.initIfConfigured(BuildConfig.SENTRY_DSN) { configuredDsn ->
            SentryAndroid.init(this) { options ->
                options.dsn = configuredDsn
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
