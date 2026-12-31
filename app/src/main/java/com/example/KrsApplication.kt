package com.example

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.util.Log
import com.example.util.AppCrashlyticsManager
import com.example.util.NotificationHelper
import kotlinx.coroutines.launch

class KrsApplication : Application() {

    companion object {
        @Volatile
        var isAppInForeground: Boolean = false
            private set

        @Volatile
        private var startedActivitiesCount: Int = 0
    }

    override fun onCreate() {
        super.onCreate()
        startedActivitiesCount = 0
        isAppInForeground = false

        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {
                startedActivitiesCount++
                isAppInForeground = true
            }
            override fun onActivityResumed(activity: Activity) {
                isAppInForeground = true
            }
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {
                startedActivitiesCount = (startedActivitiesCount - 1).coerceAtLeast(0)
                if (startedActivitiesCount == 0) {
                    isAppInForeground = false
                    val appCtx = applicationContext
                    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                        runCatching {
                            if (com.example.widget.WidgetPriceTracker.hasActiveWidgetsCached(appCtx)) {
                                val feed = com.example.widget.WidgetPriceTracker.loadLastFeed(appCtx)
                                val dirs = com.example.widget.WidgetPriceTracker.getCachedDirections(appCtx)
                                val synced = com.example.widget.WidgetPriceTracker.hasReceivedRealResponse(appCtx)
                                com.example.widget.BullionAppWidgetProvider.updateAllWidgetsWithDirections(appCtx, feed, dirs, synced)
                                com.example.widget.SilverAppWidgetProvider.updateAllWidgetsWithDirections(appCtx, feed, dirs, synced)
                                com.example.widget.GoldGraphAppWidgetProvider.updateAllWidgetsWithDirections(appCtx, feed, dirs, synced)
                                com.example.widget.SilverGraphAppWidgetProvider.updateAllWidgetsWithDirections(appCtx, feed, dirs, synced)
                            }
                        }
                    }
                }
            }
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })

        installUncaughtExceptionLogger()

        kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO
        ).launch {
            runCatching {
                com.example.ui.components.prewarmPromoDiskSnapshot(this@KrsApplication)
            }
            runCatching {
                com.example.data.AiPriceMonitor.ensureAlwaysActive(this@KrsApplication)
            }
            runCatching {
                NotificationHelper.createNotificationChannel(this@KrsApplication)
                com.example.util.MarketSessionAlertScheduler.scheduleNextAlerts(this@KrsApplication)
                com.example.util.MarketSessionAlertScheduler.checkAndDispatchDueSessionAlert(this@KrsApplication)
            }.onFailure { t ->
                Log.w("KrsApplication", "Notification channel/schedule pre-init skipped: ${t.message}")
            }
        }
    }

    private fun installUncaughtExceptionLogger() {
        runCatching {
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                runCatching {
                    Log.e("KrsCrashGuard", "Uncaught exception on ${thread.name}", throwable)
                    AppCrashlyticsManager.recordException(
                        throwable,
                        contextTag = "UncaughtException[${thread.name}]"
                    )
                }
                previous?.uncaughtException(thread, throwable)
            }
        }
    }
}
