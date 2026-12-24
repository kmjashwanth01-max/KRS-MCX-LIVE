package com.example.util

import android.app.job.JobParameters
import android.app.job.JobService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Play-policy-compliant OS JobScheduler backup trigger for Market Open (09:00 AM IST)
 * and Market Close (12:00 AM IST) alerts. Runs cleanly when OEM Doze policies delay AlarmManager.
 */
class MarketSessionAlertJobService : JobService() {

    private val jobScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters?): Boolean {
        val appCtx = applicationContext
        jobScope.launch {
            try {
                NotificationHelper.createNotificationChannel(appCtx)
                MarketSessionAlertScheduler.checkAndDispatchDueSessionAlert(appCtx)
                MarketSessionAlertScheduler.scheduleNextAlerts(appCtx)
            } finally {
                runCatching { jobFinished(params, false) }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        return true
    }

    override fun onDestroy() {
        jobScope.cancel()
        super.onDestroy()
    }
}
