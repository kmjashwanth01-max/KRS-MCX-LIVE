package com.example

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.util.Log
import com.example.util.AppCrashlyticsManager
import com.example.util.NotificationHelper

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
                }
            }
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })

        installUncaughtExceptionLogger()

        runCatching {
            NotificationHelper.createNotificationChannel(this)
        }.onFailure { t ->
            Log.w("KrsApplication", "Notification channel pre-init skipped: ${t.message}")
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
