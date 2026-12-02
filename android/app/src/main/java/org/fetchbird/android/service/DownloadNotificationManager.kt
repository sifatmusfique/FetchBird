package org.fetchbird.android.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import org.fetchbird.android.domain.model.DownloadItem
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.ui.MainActivity
import org.fetchbird.android.ui.util.FileIntentHelper

class DownloadNotificationManager(private val context: Context) {

    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    companion object {
        const val CHANNEL_TRANSFERS = "fetchbird_transfers_channel"
        const val CHANNEL_COMPLETION = "fetchbird_completion_channel"
        const val NOTIFICATION_ID_FOREGROUND = 1001

        const val ACTION_PAUSE = "org.fetchbird.android.action.PAUSE"
        const val ACTION_CANCEL = "org.fetchbird.android.action.CANCEL"
        const val ACTION_RESUME = "org.fetchbird.android.action.RESUME"
        const val EXTRA_DOWNLOAD_ID = "extra_download_id"
    }

    init {
        createNotificationChannels()
    }

    fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val transferChannel = NotificationChannel(
                CHANNEL_TRANSFERS,
                "Active Downloads",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows live progress, speed, and controls for ongoing downloads"
                setShowBadge(false)
            }

            val completionChannel = NotificationChannel(
                CHANNEL_COMPLETION,
                "Download Completions",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Notifies when downloads complete or require attention"
                setShowBadge(true)
            }

            notificationManager.createNotificationChannel(transferChannel)
            notificationManager.createNotificationChannel(completionChannel)
        }
    }

    fun buildProgressNotification(
        activeItem: DownloadItem?,
        activeCount: Int,
        totalBytesWritten: Long,
        totalExpectedBytes: Long,
        aggregateSpeedBps: Long
    ): Notification {
        val title = if (activeCount <= 1 && activeItem != null) {
            activeItem.displayName
        } else if (activeCount > 1) {
            "Fetching $activeCount transfers"
        } else {
            "Fetchbird Engine Active"
        }

        val speedText = if (aggregateSpeedBps > 0) FormatUtils.formatSpeed(aggregateSpeedBps) else ""
        val bytesText = if (totalExpectedBytes > 0) {
            "${FormatUtils.formatBytes(totalBytesWritten)} / ${FormatUtils.formatBytes(totalExpectedBytes)}"
        } else {
            FormatUtils.formatBytes(totalBytesWritten)
        }

        val contentText = if (speedText.isNotEmpty()) "$bytesText • $speedText" else bytesText

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_TRANSFERS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(contentText)
            .setContentIntent(contentPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)

        if (totalExpectedBytes > 0) {
            val progressPercent = ((totalBytesWritten.toDouble() / totalExpectedBytes) * 100).toInt().coerceIn(0, 100)
            builder.setProgress(100, progressPercent, false)
        } else {
            builder.setProgress(0, 0, true)
        }

        if (activeItem != null && activeCount == 1) {
            val pauseIntent = Intent(context, TransferActionReceiver::class.java).apply {
                action = ACTION_PAUSE
                putExtra(EXTRA_DOWNLOAD_ID, activeItem.id)
            }
            val pausePendingIntent = PendingIntent.getBroadcast(
                context, 101, pauseIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(android.R.drawable.ic_media_pause, "Pause", pausePendingIntent)

            val cancelIntent = Intent(context, TransferActionReceiver::class.java).apply {
                action = ACTION_CANCEL
                putExtra(EXTRA_DOWNLOAD_ID, activeItem.id)
            }
            val cancelPendingIntent = PendingIntent.getBroadcast(
                context, 102, cancelIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelPendingIntent)
        } else if (activeCount > 1) {
            val pauseAllIntent = Intent(context, TransferActionReceiver::class.java).apply {
                action = TransferActionReceiver.ACTION_PAUSE_ALL
            }
            val pauseAllPendingIntent = PendingIntent.getBroadcast(
                context, 103, pauseAllIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(android.R.drawable.ic_media_pause, "Pause all", pauseAllPendingIntent)
        }

        return builder.build()
    }

    fun notifyCompleted(
        downloadId: String,
        displayName: String,
        totalBytes: Long,
        finalFileUri: String? = null,
        contentType: String? = null
    ) {
        val openFileIntent = FileIntentHelper.buildOpenIntent(context, finalFileUri, displayName, contentType)
        val openAppIntent = openFileIntent ?: Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val reqBase = downloadId.hashCode()
        val pendingIntent = PendingIntent.getActivity(
            context,
            reqBase,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_COMPLETION)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Download complete")
            .setContentText("$displayName (${FormatUtils.formatBytes(totalBytes)})")
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)

        if (openFileIntent != null) {
            val openPi = PendingIntent.getActivity(
                context,
                reqBase xor 0x11,
                openFileIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(android.R.drawable.ic_menu_view, "Open", openPi)
        }
        val shareIntent = FileIntentHelper.buildShareIntent(context, finalFileUri, displayName, contentType)
        if (shareIntent != null) {
            val sharePi = PendingIntent.getActivity(
                context,
                reqBase xor 0x22,
                shareIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(android.R.drawable.ic_menu_share, "Share", sharePi)
        }

        val notification = builder.build()

        try {
            notificationManager.notify(downloadId.hashCode(), notification)
        } catch (_: SecurityException) {}
    }

    fun notifyFailed(downloadId: String, displayName: String, reason: String) {
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            downloadId.hashCode(),
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val retryIntent = Intent(context, TransferActionReceiver::class.java).apply {
            action = ACTION_RESUME
            putExtra(EXTRA_DOWNLOAD_ID, downloadId)
        }
        val retryPi = PendingIntent.getBroadcast(
            context,
            downloadId.hashCode() xor 0x33,
            retryIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_COMPLETION)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("Transfer Interrupted: $displayName")
            .setContentText(reason)
            .setContentIntent(pendingIntent)
            .addAction(android.R.drawable.ic_popup_sync, "Retry", retryPi)
            .setAutoCancel(true)
            .build()

        try {
            notificationManager.notify(downloadId.hashCode(), notification)
        } catch (_: SecurityException) {}
    }
}
