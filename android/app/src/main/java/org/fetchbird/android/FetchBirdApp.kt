package org.fetchbird.android

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.fetchbird.android.core.security.AuthVault
import org.fetchbird.android.core.security.ScopedCookieStore
import org.fetchbird.android.data.local.AppDatabase
import org.fetchbird.android.data.preferences.AppSettings
import org.fetchbird.android.engine.TransferEngine
import org.fetchbird.android.network.NetworkConnectivityMonitor

class FetchBirdApp : Application() {

    lateinit var database: AppDatabase
        private set
    lateinit var settings: AppSettings
        private set
    lateinit var authVault: AuthVault
        private set
    lateinit var cookieStore: ScopedCookieStore
        private set
    lateinit var networkMonitor: NetworkConnectivityMonitor
        private set
    lateinit var transferEngine: TransferEngine
        private set

    override fun onCreate() {
        super.onCreate()
        database = AppDatabase.getInstance(this)
        authVault = AuthVault()
        settings = AppSettings(this, authVault)
        cookieStore = ScopedCookieStore()
        networkMonitor = NetworkConnectivityMonitor(this).apply { startMonitoring() }
        transferEngine = TransferEngine(
            context = this,
            database = database,
            settings = settings,
            authVault = authVault,
            cookieStore = cookieStore,
            networkMonitor = networkMonitor
        )
        transferEngine.reconcileOnStartup()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            delay(1500L)
            transferEngine.prewarmSocialExtractor()
        }
    }
}
