package com.huealarmsync.app

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.time.LocalDate

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val prefs = Prefs(context)
        when (intent.action) {
            AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED -> {
                if (prefs.syncEnabled && prefs.liveAlarmSyncEnabled) {
                    AlarmScheduler.rescheduleAll(context, source = "Alarm change")
                }
            }

            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                if (prefs.syncEnabled) {
                    AlarmScheduler.rescheduleAll(context, source = "Boot")
                }
            }

            AlarmScheduler.ACTION_DAILY_RECHECK -> {
                if (prefs.syncEnabled && prefs.dailySyncEnabled) {
                    AlarmScheduler.rescheduleAll(context, source = "Daily sync")
                }
            }

            AlarmScheduler.ACTION_TRIGGER_SUNRISE -> {
                if (!prefs.syncEnabled) return

                val isTest = intent.getBooleanExtra(AlarmScheduler.EXTRA_IS_TEST, false)
                val markTriggered = intent.getBooleanExtra(AlarmScheduler.EXTRA_MARK_TRIGGERED_TODAY, true)

                if (!isTest) {
                    if (!prefs.isDayActive(LocalDate.now().dayOfWeek)) {
                        prefs.lastStatus = "Skipped trigger (today is unchecked)"
                        return
                    }
                    if (prefs.hasTriggeredToday()) {
                        return
                    }
                }

                val defaultMs = AlarmScheduler.minutesToMs(prefs.durationMinutes)
                val durationMs = intent.getLongExtra(AlarmScheduler.EXTRA_DURATION_MS, defaultMs)

                SunriseService.start(
                    context = context,
                    durationMs = durationMs,
                    markTriggeredToday = markTriggered,
                    isTest = isTest
                )
            }
        }
    }
}
