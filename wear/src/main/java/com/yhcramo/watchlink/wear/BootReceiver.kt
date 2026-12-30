package com.yhcramo.watchlink.wear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.CoroutineWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters

/**
 * Passive-monitoring registrations do not survive a reboot, so re-create them here.
 *
 * The registration itself can take Health Services 10+ seconds to acknowledge, which
 * is longer than a broadcast receiver is allowed to run, so the work is handed to
 * WorkManager (this is what the Health Services docs recommend).
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        WearLinkService.start(context)
        WorkManager.getInstance(context)
            .enqueue(OneTimeWorkRequestBuilder<RestorePassiveMonitoringWorker>().build())
    }
}

class RestorePassiveMonitoringWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        HealthSnapshot.attach(applicationContext)
        registerPassiveMonitoring(applicationContext)
        WearLinkService.start(applicationContext)
        return Result.success()
    }
}
