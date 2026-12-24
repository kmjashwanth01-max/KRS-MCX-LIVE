package com.example.util

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import java.util.Locale

object NotificationHelper {

    private const val CHANNEL_ID = "mcx_price_alerts_channel"
    private const val CHANNEL_NAME = "MCX Bullion Price Alerts"
    private const val CHANNEL_DESC = "Notifications when Gold or Silver hits target trigger prices"

    private const val LEGACY_MARKET_SESSION_CHANNEL_ID = "mcx_market_session_alerts_channel"
    const val MARKET_SESSION_CHANNEL_ID = "mcx_market_session_alerts_v2"
    private const val MARKET_SESSION_CHANNEL_NAME = "Market Open & Close Alerts"
    private const val MARKET_SESSION_CHANNEL_DESC =
        "Automatic daily alerts with sound when MCX Gold & Silver market opens (9:00 AM IST) and closes (12:00 AM IST)"
    const val MARKET_OPEN_NOTIFICATION_ID = 9801
    const val MARKET_CLOSE_NOTIFICATION_ID = 9802
    const val MARKET_TEST_NOTIFICATION_ID = 9803

    fun hasPostNotificationsPermission(context: Context): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
    }

    fun canPostNotifications(context: Context): Boolean {
        if (!hasPostNotificationsPermission(context)) return false
        return try {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        } catch (_: Throwable) {
            true
        }
    }

    fun createNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager =
                context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val defaultSoundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val soundAttrs = AudioAttributes.Builder()
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                .build()

            val priceChannel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = CHANNEL_DESC
                enableVibration(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setSound(defaultSoundUri, soundAttrs)
            }
            notificationManager.createNotificationChannel(priceChannel)

            // Remove legacy v1 channel if present so devices pick up fresh v2 high-importance + sound config
            runCatching {
                notificationManager.deleteNotificationChannel(LEGACY_MARKET_SESSION_CHANNEL_ID)
            }

            val marketSessionChannel = NotificationChannel(
                MARKET_SESSION_CHANNEL_ID,
                MARKET_SESSION_CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = MARKET_SESSION_CHANNEL_DESC
                enableVibration(true)
                vibrationPattern = longArrayOf(0L, 220L, 120L, 260L)
                enableLights(true)
                setShowBadge(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setSound(defaultSoundUri, soundAttrs)
            }
            notificationManager.createNotificationChannel(marketSessionChannel)
        }
    }

    fun sendMarketSessionAlertNotification(
        context: Context,
        isMarketOpen: Boolean,
        goldRate10g: Double = 0.0,
        silverRate1kg: Double = 0.0,
        isTestNotification: Boolean = false
    ): Boolean {
        createNotificationChannel(context)
        if (!hasPostNotificationsPermission(context)) {
            return false
        }

        val notificationId = when {
            isTestNotification -> MARKET_TEST_NOTIFICATION_ID
            isMarketOpen -> MARKET_OPEN_NOTIFICATION_ID
            else -> MARKET_CLOSE_NOTIFICATION_ID
        }
        val titlePrefix = if (isTestNotification) "🔔 Test — " else ""
        val title = if (isMarketOpen) {
            "${titlePrefix}⚠️ Market Open Alert — KRS Gold & Silver"
        } else {
            "${titlePrefix}⚠️ Market Closed Alert — KRS Gold & Silver"
        }

        val ratesNote = buildString {
            if (goldRate10g > 10_000.0 && silverRate1kg > 10_000.0) {
                val label = if (isMarketOpen) "Opening" else "Closing"
                append(
                    " $label: Gold 999 ₹${String.format(Locale.US, "%,.0f", goldRate10g)}/10g • " +
                        "Silver ₹${String.format(Locale.US, "%,.0f", silverRate1kg)}/kg."
                )
            }
        }

        val message = if (isMarketOpen) {
            "⚠️ MCX Gold & Silver market is now OPEN (09:00 AM IST). Live 1-second bullion rates are active.$ratesNote"
        } else {
            "⚠️ MCX Gold & Silver market is now CLOSED (12:00 AM IST). Official closing rates are locked until next session.$ratesNote"
        }

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("extra_market_session_alert", if (isMarketOpen) "OPEN" else "CLOSE")
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val defaultSoundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val builder = NotificationCompat.Builder(context, MARKET_SESSION_CHANNEL_ID)
            .setSmallIcon(com.example.R.drawable.ic_bullion_notification)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSound(defaultSoundUri)
            .setVibrate(longArrayOf(0L, 220L, 120L, 260L))
            .setDefaults(NotificationCompat.DEFAULT_LIGHTS)
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)

        return try {
            val manager = NotificationManagerCompat.from(context)
            manager.notify(notificationId, builder.build())
            true
        } catch (_: SecurityException) {
            false
        } catch (_: Throwable) {
            false
        }
    }

    fun sendPriceAlertNotification(
        context: Context,
        notificationId: Int,
        title: String,
        message: String
    ) {
        createNotificationChannel(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(com.example.R.drawable.ic_bullion_notification)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)

        try {
            val manager = NotificationManagerCompat.from(context)
            manager.notify(notificationId, builder.build())
        } catch (_: SecurityException) {
            // Permission POST_NOTIFICATIONS may not be granted by user yet
        }
    }

    fun sendDailySummaryNotification(
        context: Context,
        recipientEmail: String,
        metricsSummary: String
    ) {
        val notificationId = 9999
        val title = "📊 KRS Bullion Daily Summary Ready"
        val message = "Summary compiled for $recipientEmail. Tap to view metrics & dispatch to Gmail."

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(com.example.R.drawable.ic_bullion_notification)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$message\n\n$metricsSummary"))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)

        try {
            val manager = NotificationManagerCompat.from(context)
            manager.notify(notificationId, builder.build())
        } catch (_: SecurityException) {
            // Permission POST_NOTIFICATIONS may not be granted
        }
    }

    fun sendAppUpdateNotification(
        context: Context,
        versionName: String,
        versionCode: Long,
        releaseNotes: String
    ) {
        val notificationId = 9998
        val title = "KRS Gold & Silver Update Available (v$versionName)"
        val cleanNotes = releaseNotes.trim().ifBlank { "Tap to download and install the latest build." }
        val message = "Build $versionCode is ready. $cleanNotes"

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(com.example.R.drawable.ic_bullion_notification)
            .setContentTitle(title)
            .setContentText("New update v$versionName (Build $versionCode) ready to install.")
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)

        try {
            val manager = NotificationManagerCompat.from(context)
            manager.notify(notificationId, builder.build())
        } catch (_: SecurityException) {
            // Permission POST_NOTIFICATIONS may not be granted
        }
    }

    fun cancelAppUpdateNotification(context: Context) {
        try {
            NotificationManagerCompat.from(context).cancel(9998)
        } catch (_: Throwable) {
            // Ignore on restricted environments
        }
    }
}
