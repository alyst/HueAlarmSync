package com.huealarmsync.app

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        HueClient.init(appContext)
        val prefs = Prefs(appContext)
        val source = when (intent.action) {
            AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED -> {
                if (!prefs.syncEnabled || !prefs.liveAlarmSyncEnabled) return
                "Alarm change"
            }

            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                if (!prefs.syncEnabled) return
                "Boot"
            }

            AlarmScheduler.ACTION_DAILY_RECHECK -> {
                if (!prefs.syncEnabled || !prefs.dailySyncEnabled) return
                "Daily sync"
            }

            else -> return
        }

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                AlarmScheduler.syncAlarmTimeToBridge(
                    context = appContext,
                    source = source,
                    requireSyncEnabled = true
                )
            } finally {
                pendingResult.finish()
            }
        }
    }
}
