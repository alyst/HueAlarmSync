package com.huealarmsync.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

data class ComputedAutomationWindow(
    val alarmTime: ZonedDateTime,
    val startTime: ZonedDateTime,
    val targetEndTime: ZonedDateTime
)

object AlarmScheduler {

    const val ACTION_DAILY_RECHECK = "com.huealarmsync.app.ACTION_DAILY_RECHECK"
    private const val REQ_CODE_DAILY_RECHECK = 1002

    private val shortTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    /** Returns the epoch millis of the next system Clock alarm, or null if none is set. */
    fun getNextSystemAlarmTimeMs(context: Context): Long? {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return am.nextAlarmClock?.triggerTime
    }

    /**
     * Computes the automation start time and Hue target end time (`when.time_point`)
     * from a phone alarm epoch timestamp, start offset before alarm, and fade duration.
     */
    fun computeWindow(
        alarmTimeMs: Long,
        startOffsetMinutes: Int,
        fadeDurationMinutes: Int,
        zone: ZoneId = ZoneId.systemDefault()
    ): ComputedAutomationWindow {
        val alarmZoned = Instant.ofEpochMilli(alarmTimeMs).atZone(zone)
        val startZoned = alarmZoned.minusMinutes(startOffsetMinutes.coerceAtLeast(0).toLong())
        val targetEndZoned = startZoned.plusMinutes(fadeDurationMinutes.coerceAtLeast(0).toLong())
        return ComputedAutomationWindow(
            alarmTime = alarmZoned,
            startTime = startZoned,
            targetEndTime = targetEndZoned
        )
    }

    /**
     * Updates the daily scheduled sync alarm using standard inexact `setAndAllowWhileIdle`
     * (no SCHEDULE_EXACT_ALARM permission required since the bridge executes the automation itself).
     */
    fun updateDailySchedule(context: Context) {
        val prefs = Prefs(context)
        if (prefs.syncEnabled && prefs.dailySyncEnabled) {
            scheduleDailyRecheck(context, prefs.dailySyncHour, prefs.dailySyncMinute)
        } else {
            cancelDailyRecheck(context)
        }
    }

    /**
     * Reads the phone's next Clock alarm and updates ONLY the selected Hue Bridge automation's
     * target time (`when.time_point`) via CLIP v2 HTTPS. Must be called off the main thread.
     */
    fun syncAlarmTimeToBridge(
        context: Context,
        source: String = "Auto",
        requireSyncEnabled: Boolean = true
    ): HueResult<String> {
        val prefs = Prefs(context)
        prefs.lastSyncTimestampMs = System.currentTimeMillis()
        updateDailySchedule(context)

        if (requireSyncEnabled && !prefs.syncEnabled) {
            val msg = "Sync disabled"
            prefs.lastStatus = msg
            return HueResult.Error(msg)
        }

        if (!prefs.isPaired) {
            val msg = "$source: Hue Bridge is not paired"
            prefs.lastStatus = msg
            return HueResult.Error(msg)
        }

        val automationId = prefs.selectedAutomationId
        if (automationId.isBlank()) {
            val msg = "$source: Select or create a bridge automation first"
            prefs.lastStatus = msg
            return HueResult.Error(msg)
        }

        val nextAlarmMs = getNextSystemAlarmTimeMs(context)
        if (nextAlarmMs == null) {
            val msg = "$source: No system alarm set"
            prefs.lastStatus = msg
            return HueResult.Error(msg)
        }

        // Fetch the live automation from the bridge so we preserve any edits made in the Hue app.
        val automationResult = HueClient.fetchAutomationById(
            bridgeIp = prefs.bridgeIp,
            appKey = prefs.bridgeAppKey,
            pinnedCertSha256 = prefs.bridgeCertSha256,
            automationId = automationId
        )

        val automation = when (automationResult) {
            is HueResult.Success -> automationResult.data
            is HueResult.Error -> {
                val msg = "$source: ${automationResult.message}"
                prefs.lastStatus = msg
                return HueResult.Error(msg)
            }
        }

        prefs.selectedAutomationName = automation.name
        prefs.cachedFadeDurationMinutes = automation.fadeDurationMinutes

        val window = computeWindow(
            alarmTimeMs = nextAlarmMs,
            startOffsetMinutes = prefs.startOffsetMinutes,
            fadeDurationMinutes = automation.fadeDurationMinutes
        )

        if (window.alarmTime.dayOfWeek.value !in automation.recurrenceDays) {
            val dayName = window.alarmTime.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
            val msg = "$source: Skipped ($dayName is not enabled in '${automation.name}')"
            prefs.lastStatus = msg
            return HueResult.Success(msg)
        }

        val targetHour = window.targetEndTime.hour
        val targetMinute = window.targetEndTime.minute

        val putResult = HueClient.updateAutomationTimeOnly(
            bridgeIp = prefs.bridgeIp,
            appKey = prefs.bridgeAppKey,
            pinnedCertSha256 = prefs.bridgeCertSha256,
            existing = automation,
            targetHour = targetHour,
            targetMinute = targetMinute
        )

        return when (putResult) {
            is HueResult.Success -> {
                val endStr = window.targetEndTime.format(shortTimeFormatter)
                val startStr = window.startTime.format(shortTimeFormatter)
                prefs.lastSyncedBridgeTime = endStr
                val msg = "$source: Updated '${automation.name}' to $endStr (starts at $startStr)"
                prefs.lastStatus = msg
                HueResult.Success(msg)
            }
            is HueResult.Error -> {
                val msg = "$source: ${putResult.message}"
                prefs.lastStatus = msg
                HueResult.Error(msg)
            }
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

        am.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            nextSync.toInstant().toEpochMilli(),
            pi
        )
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
