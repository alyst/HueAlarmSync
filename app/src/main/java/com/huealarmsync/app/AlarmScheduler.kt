package com.huealarmsync.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.util.Locale

object AlarmScheduler {

    const val ACTION_DAILY_RECHECK = "com.huealarmsync.app.ACTION_DAILY_RECHECK"
    const val ACTION_TRIGGER_SUNRISE = "com.huealarmsync.app.ACTION_TRIGGER_SUNRISE"

    const val EXTRA_DURATION_MS = "extra_duration_ms"
    const val EXTRA_MARK_TRIGGERED_TODAY = "extra_mark_triggered_today"
    const val EXTRA_IS_TEST = "extra_is_test"

    const val TEST_DURATION_MS = 10_000L // 10 seconds

    private const val REQ_CODE_SUNRISE = 1001
    private const val REQ_CODE_DAILY_RECHECK = 1002

    fun canScheduleExactAlarms(context: Context): Boolean {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            am.canScheduleExactAlarms()
        } else {
            true
        }
    }

    /** Returns the epoch millis of the next system Clock alarm, or null if none is set. */
    fun getNextSystemAlarmTimeMs(context: Context): Long? {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return am.nextAlarmClock?.triggerTime
    }

    fun minutesToMs(minutes: Int): Long {
        return minutes.coerceIn(1, Prefs.MAX_DURATION_MINUTES).toLong() * 60_000L
    }

    /**
     * Re-evaluates the next system alarm, checks active days and trigger rules,
     * and schedules (or cancels) the sunrise trigger and daily re-check alarm.
     */
    fun rescheduleAll(context: Context, source: String = "Auto") {
        val prefs = Prefs(context)
        val nowMs = System.currentTimeMillis()
        prefs.lastSyncTimestampMs = nowMs

        if (!prefs.syncEnabled) {
            cancelSunriseAlarm(context)
            cancelDailyRecheck(context)
            prefs.lastStatus = "$source: Sync disabled"
            return
        }

        if (prefs.dailySyncEnabled) {
            scheduleDailyRecheck(context, prefs.dailySyncHour, prefs.dailySyncMinute)
        } else {
            cancelDailyRecheck(context)
        }

        if (!prefs.isPaired || prefs.selectedGroupId.isBlank()) {
            cancelSunriseAlarm(context)
            prefs.lastStatus = "$source: Finish pairing and room selection"
            return
        }

        val nextAlarmMs = getNextSystemAlarmTimeMs(context)
        if (nextAlarmMs == null) {
            cancelSunriseAlarm(context)
            prefs.lastStatus = "$source: No system alarm set"
            return
        }

        val zone = ZoneId.systemDefault()
        val alarmZoned = Instant.ofEpochMilli(nextAlarmMs).atZone(zone)
        val alarmDate = alarmZoned.toLocalDate()
        val alarmDay = alarmZoned.dayOfWeek
        val today = LocalDate.now(zone)

        if (!prefs.isDayActive(alarmDay)) {
            cancelSunriseAlarm(context)
            val dayName = alarmDay.getDisplayName(TextStyle.FULL, Locale.getDefault())
            prefs.lastStatus = "$source: Skipped ($dayName is unchecked)"
            return
        }

        if (alarmDate == today && prefs.hasTriggeredToday()) {
            cancelSunriseAlarm(context)
            prefs.lastStatus = "$source: Already ran for today's first alarm"
            return
        }

        if (!canScheduleExactAlarms(context)) {
            cancelSunriseAlarm(context)
            prefs.lastStatus = "$source: Exact alarm permission required"
            return
        }

        val offsetMs = prefs.startOffsetMinutes * 60_000L
        val sunriseStartMs = nextAlarmMs - offsetMs

        if (sunriseStartMs <= nowMs) {
            // Guard: alarm is closer than the configured start offset.
            // Start immediately using remaining time + (duration - offset) tail.
            val remainingMs = (nextAlarmMs - nowMs).coerceAtLeast(0L)
            val tailMinutes = (prefs.durationMinutes - prefs.startOffsetMinutes).coerceAtLeast(0)
            val totalDurationMs = (remainingMs + tailMinutes * 60_000L).coerceAtLeast(TEST_DURATION_MS)
            val totalSeconds = totalDurationMs / 1000L

            cancelSunriseAlarm(context)
            prefs.lastStatus = "$source: Alarm <${prefs.startOffsetMinutes}m away — starting ${totalSeconds}s sequence now"
            SunriseService.start(
                context = context,
                durationMs = totalDurationMs,
                markTriggeredToday = true,
                isTest = false
            )
            return
        }

        val durationMs = minutesToMs(prefs.durationMinutes)
        scheduleExactSunrise(context, sunriseStartMs, durationMs)
        prefs.lastStatus = "$source: Scheduled ${prefs.startOffsetMinutes} min before alarm (${prefs.durationMinutes} min duration)"
    }

    private fun scheduleExactSunrise(
        context: Context,
        triggerAtMs: Long,
        durationMs: Long
    ) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_TRIGGER_SUNRISE
            putExtra(EXTRA_DURATION_MS, durationMs)
            putExtra(EXTRA_MARK_TRIGGERED_TODAY, true)
            putExtra(EXTRA_IS_TEST, false)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            REQ_CODE_SUNRISE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
        } catch (_: SecurityException) {
            Prefs(context).lastStatus = "Exact alarm permission denied"
        }
    }

    private fun scheduleDailyRecheck(context: Context, hour: Int, minute: Int) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val zone = ZoneId.systemDefault()
        val now = ZonedDateTime.now(zone)
        var nextSync = now.with(LocalTime.of(hour, minute, 0, 0))
        if (!nextSync.isAfter(now)) {
            nextSync = nextSync.plusDays(1)
        }

        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_DAILY_RECHECK
        }
        val pi = PendingIntent.getBroadcast(
            context,
            REQ_CODE_DAILY_RECHECK,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        if (canScheduleExactAlarms(context)) {
            try {
                am.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    nextSync.toInstant().toEpochMilli(),
                    pi
                )
            } catch (_: SecurityException) {
                am.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    nextSync.toInstant().toEpochMilli(),
                    pi
                )
            }
        } else {
            am.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                nextSync.toInstant().toEpochMilli(),
                pi
            )
        }
    }

    fun cancelSunriseAlarm(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_TRIGGER_SUNRISE
        }
        val pi = PendingIntent.getBroadcast(
            context,
            REQ_CODE_SUNRISE,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            am.cancel(pi)
            pi.cancel()
        }
    }

    private fun cancelDailyRecheck(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_DAILY_RECHECK
        }
        val pi = PendingIntent.getBroadcast(
            context,
            REQ_CODE_DAILY_RECHECK,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            am.cancel(pi)
            pi.cancel()
        }
    }
}
