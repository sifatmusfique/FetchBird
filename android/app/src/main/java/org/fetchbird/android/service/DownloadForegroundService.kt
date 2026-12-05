package org.fetchbird.android.service

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.fetchbird.android.FetchBirdApp
import org.fetchbird.android.domain.model.DownloadStatus
import org.fetchbird.android.widget.FetchBirdWidgetProvider

class DownloadForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observationJob: Job? = null
    private lateinit var notificationManager: DownloadNotificationManager
    private var lastNotificationPostMs = 0L
    private var lastActiveCount = -1
    private var lastPrimaryId: String? = null
    private var lastPrimaryStatus: DownloadStatus? = null

    companion object {
        const val ACTION_START = "org.fetchbird.android.action.START"
        const val ACTION_PAUSE = DownloadNotificationManager.ACTION_PAUSE
        const val ACTION_RESUME = DownloadNotificationManager.ACTION_RESUME
        const val ACTION_CANCEL = DownloadNotificationManager.ACTION_CANCEL
        const val EXTRA_DOWNLOAD_ID = DownloadNotificationManager.EXTRA_DOWNLOAD_ID

        fun ensureRunning(context: Context, downloadId: String? = null) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_START
                if (downloadId != null) putExtra(EXTRA_DOWNLOAD_ID, downloadId)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        notificationManager = DownloadNotificationManager(applicationContext)
        val initialActive = (applicationContext as? FetchBirdApp)
            ?.transferEngine
            ?.downloadsState
            ?.value
            ?.filter {
                it.status == DownloadStatus.RUNNING ||
                    it.status == DownloadStatus.PROBING ||
                    it.status == DownloadStatus.VERIFYING ||
                    it.status == DownloadStatus.COMMITTING
            }
            .orEmpty()
        val initialPrimary = initialActive.firstOrNull()
        lastActiveCount = initialActive.size
        lastPrimaryId = initialPrimary?.id
        lastPrimaryStatus = initialPrimary?.status
        startForegroundWithNotification(
            notificationManager.buildProgressNotification(
                activeItem = initialPrimary,
                activeCount = initialActive.size,
                totalBytesWritten = initialActive.sumOf { it.downloadedBytes },
                totalExpectedBytes = initialActive.sumOf { it.totalBytes ?: 0L },
                aggregateSpeedBps = initialActive.sumOf { it.speedBytesPerSec }
            )
        )
        observeTransfers()
    }

    private fun startForegroundWithNotification(notification: android.app.Notification) {
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else 0
        ServiceCompat.startForeground(
            this,
            DownloadNotificationManager.NOTIFICATION_ID_FOREGROUND,
            notification,
            serviceType
        )
    }

    private fun observeTransfers() {
        val app = applicationContext as? FetchBirdApp ?: return
        observationJob?.cancel()
        observationJob = serviceScope.launch {
            app.transferEngine.downloadsFlow.collectLatest { items ->
                val active = items.filter {
                    it.status == DownloadStatus.RUNNING ||
                        it.status == DownloadStatus.PROBING ||
                        it.status == DownloadStatus.VERIFYING ||
                        it.status == DownloadStatus.COMMITTING
                }
                if (active.isEmpty()) {
                    FetchBirdWidgetProvider.requestUpdate(applicationContext, force = true)
                    FetchBirdTileService.requestListeningState(applicationContext)
                    ServiceCompat.stopForeground(this@DownloadForegroundService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    val now = android.os.SystemClock.elapsedRealtime()
                    val primary = active.firstOrNull()
                    val countChanged = active.size != lastActiveCount
                    val primaryChanged = primary?.id != lastPrimaryId || primary?.status != lastPrimaryStatus
                    if (!countChanged && !primaryChanged && now - lastNotificationPostMs < 1000L) {
                        return@collectLatest
                    }
                    lastNotificationPostMs = now
                    lastActiveCount = active.size
                    lastPrimaryId = primary?.id
                    lastPrimaryStatus = primary?.status
                    val totalDown = active.sumOf { it.downloadedBytes }
                    val totalExp = active.sumOf { it.totalBytes ?: 0L }
                    val aggSpeed = active.sumOf { it.speedBytesPerSec }
                    val sysMgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    sysMgr.notify(
                        DownloadNotificationManager.NOTIFICATION_ID_FOREGROUND,
                        notificationManager.buildProgressNotification(
                            activeItem = primary,
                            activeCount = active.size,
                            totalBytesWritten = totalDown,
                            totalExpectedBytes = totalExp,
                            aggregateSpeedBps = aggSpeed
                        )
                    )
                    FetchBirdWidgetProvider.requestUpdate(applicationContext, force = countChanged)
                    if (countChanged) {
                        FetchBirdTileService.requestListeningState(applicationContext)
                    }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = applicationContext as? FetchBirdApp
        val id = intent?.getStringExtra(EXTRA_DOWNLOAD_ID)
        if (app != null && id != null) {
            when (intent.action) {
                ACTION_PAUSE -> app.transferEngine.pauseDownload(id)
                ACTION_RESUME -> app.transferEngine.resumeDownload(id)
                ACTION_CANCEL -> app.transferEngine.cancelDownload(id, deletePartial = false)
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        observationJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }
}
