package com.example.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Receives scheduled Market Open (09:00 AM IST) and Market Close (12:00 AM IST) alarms
 * as well as device reboot, package update, and timezone/clock changes to keep daily alerts
 * automatically armed for all users.
 */
class MarketSessionAlertReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val appCtx = context.applicationContext

        when (action) {
            MarketSessionAlertScheduler.ACTION_MARKET_OPEN_ALERT -> {
                val sessionKey = intent.getStringExtra(MarketSessionAlertScheduler.EXTRA_SESSION_KEY).orEmpty()
                MarketSessionAlertScheduler.markAndDispatchIfNotSent(
                    context = appCtx,
                    event = MarketSessionEvent.MARKET_OPEN,
                    sessionKey = sessionKey
                )
                MarketSessionAlertScheduler.scheduleNextAlerts(appCtx)
            }

            MarketSessionAlertScheduler.ACTION_MARKET_CLOSE_ALERT -> {
                val sessionKey = intent.getStringExtra(MarketSessionAlertScheduler.EXTRA_SESSION_KEY).orEmpty()
                MarketSessionAlertScheduler.markAndDispatchIfNotSent(
                    context = appCtx,
                    event = MarketSessionEvent.MARKET_CLOSE,
                    sessionKey = sessionKey
                )
                MarketSessionAlertScheduler.scheduleNextAlerts(appCtx)
            }

            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_TIME_CHANGED -> {
                NotificationHelper.createNotificationChannel(appCtx)
                MarketSessionAlertScheduler.checkAndDispatchDueSessionAlert(appCtx)
                MarketSessionAlertScheduler.scheduleNextAlerts(appCtx)
            }
        }
    }
}
