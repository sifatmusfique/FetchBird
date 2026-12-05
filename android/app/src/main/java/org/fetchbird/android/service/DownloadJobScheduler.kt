package org.fetchbird.android.service

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import org.fetchbird.android.FetchBirdApp

object DownloadJobScheduler {
    private const val JOB_BASE_ID = 20000

    fun scheduleDownloadJob(
        context: Context,
        downloadId: String,
        requiresUnmeteredNetwork: Boolean = false,
        requiresCharging: Boolean = false,
        minLatencyMs: Long = 0L
    ): Boolean {
        val jobScheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
            ?: return false

        val jobId = JOB_BASE_ID + (downloadId.hashCode() and 0x7FFF)
        val componentName = ComponentName(context, DownloadJobService::class.java)
        val extras = PersistableBundle().apply {
            putString(DownloadJobService.EXTRA_DOWNLOAD_ID, downloadId)
        }

        fun buildJob(useUidt: Boolean): JobInfo {
            val builder = JobInfo.Builder(jobId, componentName)
                .setExtras(extras)
                .setRequiresCharging(requiresCharging)
                .setRequiredNetworkType(
                    if (requiresUnmeteredNetwork) JobInfo.NETWORK_TYPE_UNMETERED
                    else JobInfo.NETWORK_TYPE_ANY
                )
            if (minLatencyMs > 0L) {
                builder.setMinimumLatency(minLatencyMs)
            }
            if (useUidt && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                builder.setUserInitiated(true)
            }
            return builder.build()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val uidtScheduled = runCatching {
                jobScheduler.schedule(buildJob(useUidt = true)) == JobScheduler.RESULT_SUCCESS
            }.getOrDefault(false)
            if (uidtScheduled) return true
        }

        return runCatching {
            jobScheduler.schedule(buildJob(useUidt = false)) == JobScheduler.RESULT_SUCCESS
        }.getOrDefault(false)
    }

    fun cancelDownloadJob(context: Context, downloadId: String) {
        val jobScheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
        val jobId = JOB_BASE_ID + (downloadId.hashCode() and 0x7FFF)
        jobScheduler.cancel(jobId)
    }
}

class DownloadJobService : JobService() {
    companion object {
        const val EXTRA_DOWNLOAD_ID = "extra_download_id"
    }

    override fun onStartJob(params: JobParameters?): Boolean {
        val downloadId = params?.extras?.getString(EXTRA_DOWNLOAD_ID) ?: return false
        val app = applicationContext as? FetchBirdApp ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching {
                val nm = DownloadNotificationManager(applicationContext)
                val notif = nm.buildProgressNotification(null, 1, 0L, 0L, 0L)
                setNotification(
                    params,
                    DownloadNotificationManager.NOTIFICATION_ID_FOREGROUND + 100 + (downloadId.hashCode() and 0xFF),
                    notif,
                    JOB_END_NOTIFICATION_POLICY_DETACH
                )
            }
        }
        app.transferEngine.resumeOrStartFromJob(downloadId) {
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        val downloadId = params?.extras?.getString(EXTRA_DOWNLOAD_ID)
        val app = applicationContext as? FetchBirdApp
        if (downloadId != null && app != null) {
            app.transferEngine.pauseDownload(downloadId)
        }
        return true
    }
}
