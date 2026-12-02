package org.fetchbird.android.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.widget.RemoteViews
import org.fetchbird.android.FetchBirdApp
import org.fetchbird.android.R
import org.fetchbird.android.domain.model.DownloadItem
import org.fetchbird.android.domain.model.DownloadStatus
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.service.TransferActionReceiver
import org.fetchbird.android.ui.MainActivity
import java.util.concurrent.atomic.AtomicLong

class FetchBirdWidgetProvider : AppWidgetProvider() {

    companion object {
        private val lastWidgetPushMs = AtomicLong(0L)

        fun requestUpdate(context: Context, force: Boolean = false) {
            val now = SystemClock.elapsedRealtime()
            val prev = lastWidgetPushMs.get()
            if (!force && now - prev < 1500L) return
            if (!force && !lastWidgetPushMs.compareAndSet(prev, now)) return
            if (force) lastWidgetPushMs.set(now)

            val appCtx = context.applicationContext
            val manager = AppWidgetManager.getInstance(appCtx)
            val ids = manager.getAppWidgetIds(ComponentName(appCtx, FetchBirdWidgetProvider::class.java))
            if (ids.isEmpty()) return

            val items = (appCtx as? FetchBirdApp)?.transferEngine?.downloadsState?.value.orEmpty()
            for (widgetId in ids) {
                manager.updateAppWidget(widgetId, buildRemoteViews(appCtx, items))
            }
        }

        private fun buildRemoteViews(context: Context, items: List<DownloadItem>): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_fetchbird)
            val active = items.filter {
                it.status == DownloadStatus.RUNNING ||
                    it.status == DownloadStatus.PROBING ||
                    it.status == DownloadStatus.VERIFYING ||
                    it.status == DownloadStatus.COMMITTING
            }
            val pausedCount = items.count { it.status == DownloadStatus.PAUSED || it.status == DownloadStatus.QUEUED }

            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openAppPi = PendingIntent.getActivity(
                context,
                401,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openAppPi)

            val addIntent = Intent(context, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_OPEN_ADD, true)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val addPi = PendingIntent.getActivity(
                context,
                402,
                addIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_btn_add, addPi)

            if (active.isNotEmpty()) {
                val primary = active.first()
                val speed = active.sumOf { it.speedBytesPerSec }
                val totalDown = active.sumOf { it.downloadedBytes }
                val totalExp = active.sumOf { it.totalBytes ?: 0L }
                val pct = if (totalExp > 0L) ((totalDown * 100L) / totalExp).toInt().coerceIn(0, 100) else primary.progressPercent

                views.setTextViewText(
                    R.id.widget_title,
                    if (active.size == 1) primary.displayName else "${active.size} active transfers"
                )
                views.setTextViewText(R.id.widget_speed, FormatUtils.formatSpeed(speed))
                views.setTextViewText(
                    R.id.widget_subtitle,
                    if (totalExp > 0L) "${FormatUtils.formatBytes(totalDown)} / ${FormatUtils.formatBytes(totalExp)} · $pct%"
                    else "${FormatUtils.formatBytes(totalDown)} downloaded"
                )
                views.setProgressBar(R.id.widget_progress, 100, pct, totalExp <= 0L)
                views.setTextViewText(R.id.widget_btn_action, "Pause all")

                val pausePi = PendingIntent.getBroadcast(
                    context,
                    403,
                    Intent(context, TransferActionReceiver::class.java).apply {
                        action = TransferActionReceiver.ACTION_PAUSE_ALL
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_btn_action, pausePi)
            } else {
                val completedCount = items.count { it.status == DownloadStatus.COMPLETED }
                views.setTextViewText(R.id.widget_title, "FetchBird")
                views.setTextViewText(R.id.widget_speed, if (pausedCount > 0) "$pausedCount paused" else "Idle")
                views.setTextViewText(
                    R.id.widget_subtitle,
                    if (completedCount > 0) "$completedCount completed · Tap + Add link" else "Ready for fast downloads"
                )
                views.setProgressBar(R.id.widget_progress, 100, 0, false)
                views.setTextViewText(R.id.widget_btn_action, if (pausedCount > 0) "Resume" else "Queue")

                val actionPi = if (pausedCount > 0) {
                    PendingIntent.getBroadcast(
                        context,
                        404,
                        Intent(context, TransferActionReceiver::class.java).apply {
                            action = TransferActionReceiver.ACTION_RESUME_ALL
                        },
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                } else {
                    openAppPi
                }
                views.setOnClickPendingIntent(R.id.widget_btn_action, actionPi)
            }
            return views
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        requestUpdate(context, force = true)
    }
}
