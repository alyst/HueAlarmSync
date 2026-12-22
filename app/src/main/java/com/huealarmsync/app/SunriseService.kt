package com.huealarmsync.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class SunriseService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel()
        startForeground(NOTIFICATION_ID, buildNotification("Starting Hue sunrise sequence…"))

        val defaultMs = AlarmScheduler.minutesToMs(Prefs(applicationContext).durationMinutes)
        val durationMs = intent?.getLongExtra(AlarmScheduler.EXTRA_DURATION_MS, defaultMs) ?: defaultMs

        val markTriggered = intent?.getBooleanExtra(
            AlarmScheduler.EXTRA_MARK_TRIGGERED_TODAY,
            false
        ) ?: false

        val isTest = intent?.getBooleanExtra(AlarmScheduler.EXTRA_IS_TEST, false) ?: false

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "HueAlarmSync:FadeLock")
        wakeLock.acquire(30_000L)

        scope.launch {
            try {
                val prefs = Prefs(applicationContext)
                if (!prefs.isPaired || prefs.selectedGroupId.isBlank()) {
                    prefs.lastStatus = "Not paired or no room selected"
                    return@launch
                }

                // Mark before sending so concurrent broadcasts do not double-trigger today.
                if (markTriggered && !isTest) {
                    prefs.markTriggeredToday()
                }

                val result = HueClient.triggerSequence(
                    bridgeIp = prefs.bridgeIp,
                    appKey = prefs.bridgeAppKey,
                    pinnedCertSha256 = prefs.bridgeCertSha256,
                    groupedLightId = prefs.selectedGroupedLightId,
                    sceneId = prefs.selectedSceneId,
                    isSmartScene = prefs.selectedSceneIsSmart,
                    durationMs = durationMs
                )

                when (result) {
                    is HueResult.Success -> {
                        val seconds = durationMs / 1000L
                        val label = prefs.selectedSceneName
                        prefs.lastStatus = if (isTest) {
                            "Test sent: $label (${seconds}s)"
                        } else {
                            "Triggered: $label (${seconds / 60}m ${seconds % 60}s)"
                        }
                    }
                    is HueResult.Error -> {
                        // Roll back the daily flag if the HTTPS request failed so a retry can occur.
                        if (markTriggered && !isTest) {
                            prefs.lastTriggeredDate = ""
                        }
                        prefs.lastStatus = "Trigger failed: ${result.message}"
                    }
                }
            } finally {
                if (wakeLock.isHeld) wakeLock.release()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf(startId)
            }
        }

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Sunrise Trigger",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shown briefly while sending the Hue sunrise command."
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("HueAlarmSync")
            .setContentText(text)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "hue_alarm_channel"
        private const val NOTIFICATION_ID = 42

        fun start(
            context: Context,
            durationMs: Long,
            markTriggeredToday: Boolean,
            isTest: Boolean
        ) {
            val intent = Intent(context, SunriseService::class.java).apply {
                putExtra(AlarmScheduler.EXTRA_DURATION_MS, durationMs)
                putExtra(AlarmScheduler.EXTRA_MARK_TRIGGERED_TODAY, markTriggeredToday)
                putExtra(AlarmScheduler.EXTRA_IS_TEST, isTest)
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
