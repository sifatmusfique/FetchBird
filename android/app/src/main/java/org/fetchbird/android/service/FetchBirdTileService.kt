package org.fetchbird.android.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import org.fetchbird.android.FetchBirdApp
import org.fetchbird.android.R
import org.fetchbird.android.domain.model.DownloadStatus
import org.fetchbird.android.domain.util.FormatUtils
import org.fetchbird.android.ui.MainActivity

class FetchBirdTileService : TileService() {

    companion object {
        fun requestListeningState(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                runCatching {
                    TileService.requestListeningState(
                        context.applicationContext,
                        ComponentName(context.applicationContext, FetchBirdTileService::class.java)
                    )
                }
            }
        }
    }

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val app = applicationContext as? FetchBirdApp
        if (app == null) {
            openAddDownload()
            return
        }
        val items = app.transferEngine.downloadsState.value
        val hasActive = items.any {
            it.status == DownloadStatus.RUNNING ||
                it.status == DownloadStatus.PROBING ||
                it.status == DownloadStatus.VERIFYING ||
                it.status == DownloadStatus.COMMITTING
        }
        val hasPausedOrQueued = items.any {
            it.status == DownloadStatus.PAUSED ||
                it.status == DownloadStatus.QUEUED ||
                it.status == DownloadStatus.RETRY_WAIT
        }
        when {
            hasActive -> app.transferEngine.pauseAllActive()
            hasPausedOrQueued -> app.transferEngine.resumeAllPaused()
            else -> openAddDownload()
        }
        refreshTile()
    }

    private fun openAddDownload() {
        val intent = Intent(this, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_OPEN_ADD, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = android.app.PendingIntent.getActivity(
                this,
                301,
                intent,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val app = applicationContext as? FetchBirdApp
        val items = app?.transferEngine?.downloadsState?.value.orEmpty()
        val active = items.filter {
            it.status == DownloadStatus.RUNNING ||
                it.status == DownloadStatus.PROBING ||
                it.status == DownloadStatus.VERIFYING ||
                it.status == DownloadStatus.COMMITTING
        }
        val pausedCount = items.count { it.status == DownloadStatus.PAUSED || it.status == DownloadStatus.QUEUED }
        val totalSpeed = active.sumOf { it.speedBytesPerSec }

        tile.icon = Icon.createWithResource(this, R.drawable.ic_tile_fetchbird)
        tile.label = "FetchBird"
        if (active.isNotEmpty()) {
            tile.state = Tile.STATE_ACTIVE
            val speedText = if (totalSpeed > 0L) FormatUtils.formatSpeed(totalSpeed) else "Active"
            val sub = "${active.size} active · $speedText"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = sub
            } else {
                tile.contentDescription = sub
            }
        } else {
            tile.state = Tile.STATE_INACTIVE
            val sub = if (pausedCount > 0) "Resume $pausedCount paused" else "Add download"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = sub
            } else {
                tile.contentDescription = sub
            }
        }
        tile.updateTile()
    }
}
