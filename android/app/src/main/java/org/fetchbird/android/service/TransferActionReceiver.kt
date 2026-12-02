package org.fetchbird.android.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.fetchbird.android.FetchBirdApp

class TransferActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_PAUSE = DownloadNotificationManager.ACTION_PAUSE
        const val ACTION_RESUME = DownloadNotificationManager.ACTION_RESUME
        const val ACTION_CANCEL = DownloadNotificationManager.ACTION_CANCEL
        const val ACTION_PAUSE_ALL = "org.fetchbird.android.action.PAUSE_ALL"
        const val ACTION_RESUME_ALL = "org.fetchbird.android.action.RESUME_ALL"
        const val EXTRA_DOWNLOAD_ID = DownloadNotificationManager.EXTRA_DOWNLOAD_ID
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext as? FetchBirdApp ?: return
        val downloadId = intent?.getStringExtra(EXTRA_DOWNLOAD_ID)
        when (intent?.action) {
            ACTION_PAUSE -> if (!downloadId.isNullOrBlank()) app.transferEngine.pauseDownload(downloadId)
            ACTION_RESUME -> if (!downloadId.isNullOrBlank()) app.transferEngine.resumeDownload(downloadId)
            ACTION_CANCEL -> if (!downloadId.isNullOrBlank()) app.transferEngine.cancelDownload(downloadId, deletePartial = false)
            ACTION_PAUSE_ALL -> app.transferEngine.pauseAllActive()
            ACTION_RESUME_ALL -> app.transferEngine.resumeAllPaused()
        }
    }
}
