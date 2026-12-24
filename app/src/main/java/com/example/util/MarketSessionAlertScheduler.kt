package com.example.util

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.example.widget.WidgetPriceTracker
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

enum class MarketSessionEvent {
    MARKET_OPEN,
    MARKET_CLOSE
}

data class ScheduledMarketAlert(
    val event: MarketSessionEvent,
    val triggerAtMillis: Long,
    val sessionKey: String
)

/**
 * Multi-layer automatic daily scheduler & dispatcher for MCX Gold & Silver
 * Market Open (09:00 AM IST, Mon-Fri) and Market Close (12:00 AM IST midnight, Tue-Sat) alerts.
 *
 * Reliability layers:
 * 1) AlarmManager (setExactAndAllowWhileIdle when permitted, else setAndAllowWhileIdle)
 * 2) Persisted JobScheduler backup jobs targeting each Open/Close boundary
 * 3) Zero-disk-I/O live catch-up check invoked on boot, app launch/resume, repository 1s ticks,
 *    and background Home Widget ticker cycles—strictly deduplicated per IST trading session key.
 */
object MarketSessionAlertScheduler {

    private const val TAG = "MarketSessionAlerts"
    private const val PREFS_NAME = "krs_market_session_alerts_prefs"
    private const val KEY_ALERTS_ENABLED = "daily_market_alerts_enabled"
    private const val KEY_LAST_OPEN_SENT = "last_sent_market_open_key"
    private const val KEY_LAST_CLOSE_SENT = "last_sent_market_close_key"
    private const val KEY_ARMED_OPEN_KEY = "last_armed_market_open_key"
    private const val KEY_ARMED_CLOSE_KEY = "last_armed_market_close_key"

    const val ACTION_MARKET_OPEN_ALERT = "com.example.ACTION_MARKET_OPEN_ALERT"
    const val ACTION_MARKET_CLOSE_ALERT = "com.example.ACTION_MARKET_CLOSE_ALERT"
    const val EXTRA_SESSION_KEY = "extra_market_session_key"

    private const val REQUEST_CODE_OPEN = 9801
    private const val REQUEST_CODE_CLOSE = 9802
    private const val JOB_ID_OPEN = 9811
    private const val JOB_ID_CLOSE = 9812

    private val IST_TZ: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")

    @Volatile
    private var cachedEnabled: Boolean? = null

    @Volatile
    private var cachedLastOpenSent: String? = null

    @Volatile
    private var cachedLastCloseSent: String? = null

    @Volatile
    private var cachedArmedOpen: String? = null

    @Volatile
    private var cachedArmedClose: String? = null

    private fun ensureCacheLoaded(appCtx: Context) {
        if (cachedEnabled != null) return
        synchronized(this) {
            if (cachedEnabled != null) return
            val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            cachedEnabled = prefs.getBoolean(KEY_ALERTS_ENABLED, true)
            cachedLastOpenSent = prefs.getString(KEY_LAST_OPEN_SENT, null).orEmpty()
            cachedLastCloseSent = prefs.getString(KEY_LAST_CLOSE_SENT, null).orEmpty()
            cachedArmedOpen = prefs.getString(KEY_ARMED_OPEN_KEY, null).orEmpty()
            cachedArmedClose = prefs.getString(KEY_ARMED_CLOSE_KEY, null).orEmpty()
        }
    }

    internal fun resetInMemoryCacheForTests() {
        synchronized(this) {
            cachedEnabled = null
            cachedLastOpenSent = null
            cachedLastCloseSent = null
            cachedArmedOpen = null
            cachedArmedClose = null
        }
    }

    fun getIstCalendar(timeMillis: Long = System.currentTimeMillis()): Calendar {
        return Calendar.getInstance(IST_TZ).apply {
            timeInMillis = timeMillis
        }
    }

    fun isDailyMarketAlertsEnabled(context: Context): Boolean {
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val enabled = prefs.getBoolean(KEY_ALERTS_ENABLED, true)
        cachedEnabled = enabled
        return enabled
    }

    fun setDailyMarketAlertsEnabled(context: Context, enabled: Boolean) {
        val appCtx = context.applicationContext
        cachedEnabled = enabled
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ALERTS_ENABLED, enabled)
            .apply()
        if (enabled) {
            scheduleNextAlerts(appCtx)
        } else {
            cancelScheduledAlerts(appCtx)
        }
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val alarmManager = context.applicationContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            ?: return false
        return runCatching { alarmManager.canScheduleExactAlarms() }.getOrDefault(false)
    }

    fun formatSessionKey(event: MarketSessionEvent, calIst: Calendar): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = IST_TZ
        }
        val prefix = if (event == MarketSessionEvent.MARKET_OPEN) "OPEN" else "CLOSE"
        return "${prefix}_${fmt.format(calIst.time)}"
    }

    /**
     * Computes the next MCX Market Open alert strictly after [nowIst].
     * MCX opens Monday–Friday at 09:00:00 AM IST.
     */
    fun computeNextMarketOpen(nowIst: Calendar = getIstCalendar()): ScheduledMarketAlert {
        val candidate = (nowIst.clone() as Calendar).apply {
            timeZone = IST_TZ
            set(Calendar.HOUR_OF_DAY, 9)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (candidate.timeInMillis <= nowIst.timeInMillis) {
            candidate.add(Calendar.DAY_OF_YEAR, 1)
        }
        while (candidate.get(Calendar.DAY_OF_WEEK) !in Calendar.MONDAY..Calendar.FRIDAY) {
            candidate.add(Calendar.DAY_OF_YEAR, 1)
        }
        return ScheduledMarketAlert(
            event = MarketSessionEvent.MARKET_OPEN,
            triggerAtMillis = candidate.timeInMillis,
            sessionKey = formatSessionKey(MarketSessionEvent.MARKET_OPEN, candidate)
        )
    }

    /**
     * Computes the next MCX Market Close alert strictly after [nowIst].
     * Mon–Fri sessions close strictly at 12:00:00 AM IST midnight (Tuesday–Saturday 00:00 AM IST).
     */
    fun computeNextMarketClose(nowIst: Calendar = getIstCalendar()): ScheduledMarketAlert {
        val candidate = (nowIst.clone() as Calendar).apply {
            timeZone = IST_TZ
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (candidate.timeInMillis <= nowIst.timeInMillis) {
            candidate.add(Calendar.DAY_OF_YEAR, 1)
        }
        // Midnight following Mon..Fri is Tue..Sat
        while (candidate.get(Calendar.DAY_OF_WEEK) !in Calendar.TUESDAY..Calendar.SATURDAY) {
            candidate.add(Calendar.DAY_OF_YEAR, 1)
        }
        return ScheduledMarketAlert(
            event = MarketSessionEvent.MARKET_CLOSE,
            triggerAtMillis = candidate.timeInMillis,
            sessionKey = formatSessionKey(MarketSessionEvent.MARKET_CLOSE, candidate)
        )
    }

    fun computeNextAlert(nowIst: Calendar = getIstCalendar()): ScheduledMarketAlert {
        val nextOpen = computeNextMarketOpen(nowIst)
        val nextClose = computeNextMarketClose(nowIst)
        return if (nextOpen.triggerAtMillis <= nextClose.triggerAtMillis) nextOpen else nextClose
    }

    fun formatNextAlertSummary(nowIst: Calendar = getIstCalendar()): String {
        val next = computeNextAlert(nowIst)
        val fmt = SimpleDateFormat("EEE, dd MMM • hh:mm a 'IST'", Locale.ENGLISH).apply {
            timeZone = IST_TZ
        }
        val label = if (next.event == MarketSessionEvent.MARKET_OPEN) "Market Open" else "Market Close"
        return "Next: $label (${fmt.format(Calendar.getInstance(IST_TZ).apply { timeInMillis = next.triggerAtMillis }.time)})"
    }

    fun buildAlertPendingIntent(
        context: Context,
        event: MarketSessionEvent,
        sessionKey: String
    ): PendingIntent {
        val appCtx = context.applicationContext
        val action = if (event == MarketSessionEvent.MARKET_OPEN) {
            ACTION_MARKET_OPEN_ALERT
        } else {
            ACTION_MARKET_CLOSE_ALERT
        }
        val requestCode = if (event == MarketSessionEvent.MARKET_OPEN) {
            REQUEST_CODE_OPEN
        } else {
            REQUEST_CODE_CLOSE
        }
        val intent = Intent(appCtx, MarketSessionAlertReceiver::class.java).apply {
            this.action = action
            putExtra(EXTRA_SESSION_KEY, sessionKey)
        }
        return PendingIntent.getBroadcast(
            appCtx,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /**
     * Arms both upcoming Market Open and Market Close alerts across AlarmManager and JobScheduler.
     */
    fun scheduleNextAlerts(
        context: Context,
        nowIst: Calendar = getIstCalendar()
    ): Pair<ScheduledMarketAlert, ScheduledMarketAlert>? {
        val appCtx = context.applicationContext
        if (!isDailyMarketAlertsEnabled(appCtx)) {
            cancelScheduledAlerts(appCtx)
            return null
        }

        val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return null
        val nextOpen = computeNextMarketOpen(nowIst)
        val nextClose = computeNextMarketClose(nowIst)

        ensureCacheLoaded(appCtx)
        cachedArmedOpen = nextOpen.sessionKey
        cachedArmedClose = nextClose.sessionKey
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ARMED_OPEN_KEY, nextOpen.sessionKey)
            .putString(KEY_ARMED_CLOSE_KEY, nextClose.sessionKey)
            .apply()

        val useExact = canScheduleExactAlarms(appCtx)
        runCatching {
            val openPi = buildAlertPendingIntent(appCtx, MarketSessionEvent.MARKET_OPEN, nextOpen.sessionKey)
            val closePi = buildAlertPendingIntent(appCtx, MarketSessionEvent.MARKET_CLOSE, nextClose.sessionKey)

            if (useExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextOpen.triggerAtMillis, openPi)
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextClose.triggerAtMillis, closePi)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextOpen.triggerAtMillis, openPi)
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextClose.triggerAtMillis, closePi)
            }
        }.onFailure { t ->
            Log.w(TAG, "Unable to schedule AlarmManager daily alerts: ${t.message}")
        }

        scheduleBackupJobs(appCtx, nowIst.timeInMillis, nextOpen, nextClose)

        return nextOpen to nextClose
    }

    private fun scheduleBackupJobs(
        appCtx: Context,
        nowMillis: Long,
        nextOpen: ScheduledMarketAlert,
        nextClose: ScheduledMarketAlert
    ) {
        val jobScheduler = appCtx.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
        val component = ComponentName(appCtx, MarketSessionAlertJobService::class.java)
        runCatching {
            val openDelayMs = (nextOpen.triggerAtMillis - nowMillis).coerceAtLeast(2_000L)
            val openJob = JobInfo.Builder(JOB_ID_OPEN, component)
                .setMinimumLatency(openDelayMs)
                .setOverrideDeadline(openDelayMs + 90_000L)
                .setPersisted(true)
                .build()
            jobScheduler.schedule(openJob)

            val closeDelayMs = (nextClose.triggerAtMillis - nowMillis).coerceAtLeast(2_000L)
            val closeJob = JobInfo.Builder(JOB_ID_CLOSE, component)
                .setMinimumLatency(closeDelayMs)
                .setOverrideDeadline(closeDelayMs + 90_000L)
                .setPersisted(true)
                .build()
            jobScheduler.schedule(closeJob)
        }.onFailure { t ->
            Log.w(TAG, "Unable to schedule backup market session JobScheduler triggers: ${t.message}")
        }
    }

    fun cancelScheduledAlerts(context: Context) {
        val appCtx = context.applicationContext
        val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        runCatching {
            if (alarmManager != null) {
                val openPi = buildAlertPendingIntent(appCtx, MarketSessionEvent.MARKET_OPEN, "")
                val closePi = buildAlertPendingIntent(appCtx, MarketSessionEvent.MARKET_CLOSE, "")
                alarmManager.cancel(openPi)
                alarmManager.cancel(closePi)
                openPi.cancel()
                closePi.cancel()
            }
        }
        val jobScheduler = appCtx.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
        runCatching {
            jobScheduler?.cancel(JOB_ID_OPEN)
            jobScheduler?.cancel(JOB_ID_CLOSE)
        }
    }

    /**
     * Deduplicates per IST session key and dispatches the alert notification.
     * Only records the session key as sent when the OS notification dispatch actually succeeds,
     * so missing notification permissions don't burn today's session key silently.
     */
    @Synchronized
    fun markAndDispatchIfNotSent(
        context: Context,
        event: MarketSessionEvent,
        sessionKey: String,
        goldRate10g: Double = 0.0,
        silverRate1kg: Double = 0.0
    ): Boolean {
        val appCtx = context.applicationContext
        if (!isDailyMarketAlertsEnabled(appCtx)) return false

        val normalizedKey = sessionKey.trim().ifBlank {
            formatSessionKey(event, getIstCalendar())
        }
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val prefKey = if (event == MarketSessionEvent.MARKET_OPEN) KEY_LAST_OPEN_SENT else KEY_LAST_CLOSE_SENT
        if (prefs.getString(prefKey, null) == normalizedKey) {
            if (event == MarketSessionEvent.MARKET_OPEN) cachedLastOpenSent = normalizedKey
            else cachedLastCloseSent = normalizedKey
            return false
        }

        var resolvedGold = goldRate10g
        var resolvedSilver = silverRate1kg
        if (resolvedGold <= 10_000.0 || resolvedSilver <= 10_000.0) {
            runCatching {
                val lastFeed = WidgetPriceTracker.loadLastFeed(appCtx)
                if (resolvedGold <= 10_000.0) resolvedGold = lastFeed.goldBarRate10g
                if (resolvedSilver <= 10_000.0) resolvedSilver = lastFeed.silverBarRate1kg
            }
        }

        val delivered = NotificationHelper.sendMarketSessionAlertNotification(
            context = appCtx,
            isMarketOpen = event == MarketSessionEvent.MARKET_OPEN,
            goldRate10g = resolvedGold,
            silverRate1kg = resolvedSilver
        )
        if (delivered) {
            prefs.edit().putString(prefKey, normalizedKey).apply()
            if (event == MarketSessionEvent.MARKET_OPEN) cachedLastOpenSent = normalizedKey
            else cachedLastCloseSent = normalizedKey
        }
        return delivered
    }

    /**
     * Dispatches an immediate test Market Open or Close notification in Settings without altering
     * today's automatic daily session deduplication state.
     */
    fun sendTestMarketAlert(
        context: Context,
        isMarketOpen: Boolean = true
    ): Boolean {
        val appCtx = context.applicationContext
        val lastFeed = runCatching { WidgetPriceTracker.loadLastFeed(appCtx) }.getOrNull()
        return NotificationHelper.sendMarketSessionAlertNotification(
            context = appCtx,
            isMarketOpen = isMarketOpen,
            goldRate10g = lastFeed?.goldBarRate10g ?: 0.0,
            silverRate1kg = lastFeed?.silverBarRate1kg ?: 0.0,
            isTestNotification = true
        )
    }

    /**
     * Catches up on any missed Market Open (09:00 AM IST) or Market Close (12:00 AM IST) alert
     * if Doze/battery-saver delayed the scheduled alarm/job trigger, strictly deduplicated per IST day.
     * Safe to invoke from the 1-second loop (uses in-memory cache unless inside a due catch-up window).
     */
    fun checkAndDispatchDueSessionAlert(
        context: Context,
        nowIst: Calendar = getIstCalendar(),
        goldRate10g: Double = 0.0,
        silverRate1kg: Double = 0.0
    ): Boolean {
        val appCtx = context.applicationContext
        ensureCacheLoaded(appCtx)
        if (cachedEnabled == false) return false

        val dayOfWeek = nowIst.get(Calendar.DAY_OF_WEEK)
        val minutesOfDay = nowIst.get(Calendar.HOUR_OF_DAY) * 60 + nowIst.get(Calendar.MINUTE)

        // 1. Check due Market Open catch-up: Mon-Fri at/after 09:00 AM IST
        // Dispatches if within 90 mins of 9:00 AM open (09:00..10:30 AM) OR anytime during open session if today's open was armed
        if (dayOfWeek in Calendar.MONDAY..Calendar.FRIDAY && minutesOfDay >= 540) {
            val todayOpenKey = formatSessionKey(MarketSessionEvent.MARKET_OPEN, nowIst)
            val alreadySent = cachedLastOpenSent == todayOpenKey
            val inGraceWindow = minutesOfDay <= 630 || cachedArmedOpen == todayOpenKey
            if (!alreadySent && inGraceWindow) {
                val sent = markAndDispatchIfNotSent(
                    context = appCtx,
                    event = MarketSessionEvent.MARKET_OPEN,
                    sessionKey = todayOpenKey,
                    goldRate10g = goldRate10g,
                    silverRate1kg = silverRate1kg
                )
                if (sent) {
                    scheduleNextAlerts(appCtx, nowIst)
                    return true
                }
            }
        }

        // 2. Check due Market Close catch-up: Tue-Sat at/after 12:00 AM IST midnight (closing previous Mon-Fri session)
        // Dispatches if within 90 mins of midnight close (00:00..01:30 AM) OR before 09:00 AM if today's close was armed
        if (dayOfWeek in Calendar.TUESDAY..Calendar.SATURDAY && minutesOfDay < 540) {
            val todayCloseKey = formatSessionKey(MarketSessionEvent.MARKET_CLOSE, nowIst)
            val alreadySent = cachedLastCloseSent == todayCloseKey
            val inGraceWindow = minutesOfDay <= 90 || cachedArmedClose == todayCloseKey
            if (!alreadySent && inGraceWindow) {
                val sent = markAndDispatchIfNotSent(
                    context = appCtx,
                    event = MarketSessionEvent.MARKET_CLOSE,
                    sessionKey = todayCloseKey,
                    goldRate10g = goldRate10g,
                    silverRate1kg = silverRate1kg
                )
                if (sent) {
                    scheduleNextAlerts(appCtx, nowIst)
                    return true
                }
            }
        }

        return false
    }

    /**
     * Handles real-time scheduled market status transitions while the app or widget loop is running,
     * firing the alert immediately if the background alarm hasn't already fired for this session.
     */
    fun onLiveMarketTransition(
        context: Context,
        previouslyScheduledOpen: Boolean?,
        currentlyScheduledOpen: Boolean,
        nowIst: Calendar = getIstCalendar(),
        goldRate10g: Double = 0.0,
        silverRate1kg: Double = 0.0
    ): Boolean {
        if (previouslyScheduledOpen == null || previouslyScheduledOpen == currentlyScheduledOpen) {
            return false
        }
        val event = if (currentlyScheduledOpen) {
            MarketSessionEvent.MARKET_OPEN
        } else {
            MarketSessionEvent.MARKET_CLOSE
        }
        val sessionKey = formatSessionKey(event, nowIst)
        val dispatched = markAndDispatchIfNotSent(
            context = context,
            event = event,
            sessionKey = sessionKey,
            goldRate10g = goldRate10g,
            silverRate1kg = silverRate1kg
        )
        scheduleNextAlerts(context, nowIst)
        return dispatched
    }
}
