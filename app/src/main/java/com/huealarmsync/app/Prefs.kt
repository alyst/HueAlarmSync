package com.huealarmsync.app

import android.content.Context
import java.time.DayOfWeek

class Prefs(context: Context) {

    private val sp = context.getSharedPreferences("hue_alarm_sync_prefs", Context.MODE_PRIVATE)

    var syncEnabled: Boolean
        get() = sp.getBoolean(KEY_SYNC_ENABLED, false)
        set(value) = sp.edit().putBoolean(KEY_SYNC_ENABLED, value).apply()

    // Trigger modes
    var liveAlarmSyncEnabled: Boolean
        get() = sp.getBoolean(KEY_LIVE_ALARM_SYNC, true)
        set(value) = sp.edit().putBoolean(KEY_LIVE_ALARM_SYNC, value).apply()

    var dailySyncEnabled: Boolean
        get() = sp.getBoolean(KEY_DAILY_SYNC, true)
        set(value) = sp.edit().putBoolean(KEY_DAILY_SYNC, value).apply()

    var dailySyncHour: Int
        get() = sp.getInt(KEY_DAILY_SYNC_HOUR, 4).coerceIn(0, 23)
        set(value) = sp.edit().putInt(KEY_DAILY_SYNC_HOUR, value.coerceIn(0, 23)).apply()

    var dailySyncMinute: Int
        get() = sp.getInt(KEY_DAILY_SYNC_MINUTE, 0).coerceIn(0, 59)
        set(value) = sp.edit().putInt(KEY_DAILY_SYNC_MINUTE, value.coerceIn(0, 59)).apply()

    // Offset before alarm when automation starts (minutes).
    // Saved only when user taps Apply/Create on the automation editor.
    var startOffsetMinutes: Int
        get() = sp.getInt(KEY_START_OFFSET_MIN, 15).coerceIn(0, 240)
        set(value) = sp.edit().putInt(KEY_START_OFFSET_MIN, value.coerceIn(0, 240)).apply()

    // Cached fade duration from the selected bridge automation (minutes), used for preview calculations.
    var cachedFadeDurationMinutes: Int
        get() = sp.getInt(KEY_DURATION_MIN, 30).coerceIn(0, MAX_DURATION_MINUTES)
        set(value) = sp.edit().putInt(KEY_DURATION_MIN, value.coerceIn(0, MAX_DURATION_MINUTES)).apply()

    // Hue Bridge configuration & TOFU certificate pin
    var bridgeIp: String
        get() = sp.getString(KEY_BRIDGE_IP, "") ?: ""
        set(value) = sp.edit().putString(KEY_BRIDGE_IP, value.trim()).apply()

    var bridgeName: String
        get() = sp.getString(KEY_BRIDGE_NAME, "") ?: ""
        set(value) = sp.edit().putString(KEY_BRIDGE_NAME, value.trim()).apply()

    var bridgeAppKey: String
        get() = sp.getString(KEY_BRIDGE_APP_KEY, "") ?: ""
        set(value) = sp.edit().putString(KEY_BRIDGE_APP_KEY, value.trim()).apply()

    /** Uppercase colon-separated SHA-256 fingerprint of the bridge's leaf certificate. */
    var bridgeCertSha256: String
        get() = sp.getString(KEY_BRIDGE_CERT_SHA256, "") ?: ""
        set(value) = sp.edit().putString(KEY_BRIDGE_CERT_SHA256, value.trim().uppercase()).apply()

    // Selected Bridge Automation (`behavior_instance` UUID)
    var selectedAutomationId: String
        get() = sp.getString(KEY_AUTOMATION_ID, "") ?: ""
        set(value) = sp.edit().putString(KEY_AUTOMATION_ID, value.trim()).apply()

    var selectedAutomationName: String
        get() = sp.getString(KEY_AUTOMATION_NAME, "") ?: ""
        set(value) = sp.edit().putString(KEY_AUTOMATION_NAME, value).apply()

    // Discovered wake_up behavior_script UUID on this bridge
    var wakeUpScriptId: String
        get() = sp.getString(KEY_WAKE_UP_SCRIPT_ID, HueClient.DEFAULT_WAKE_UP_SCRIPT_ID)
            ?: HueClient.DEFAULT_WAKE_UP_SCRIPT_ID
        set(value) = sp.edit().putString(KEY_WAKE_UP_SCRIPT_ID, value.trim()).apply()

    var lastStatus: String
        get() = sp.getString(KEY_LAST_STATUS, "Idle") ?: "Idle"
        set(value) = sp.edit().putString(KEY_LAST_STATUS, value).apply()

    var lastSyncTimestampMs: Long
        get() = sp.getLong(KEY_LAST_SYNC_TS, 0L)
        set(value) = sp.edit().putLong(KEY_LAST_SYNC_TS, value).apply()

    var lastSyncedBridgeTime: String
        get() = sp.getString(KEY_LAST_SYNCED_TIME, "") ?: ""
        set(value) = sp.edit().putString(KEY_LAST_SYNCED_TIME, value).apply()

    val isPaired: Boolean
        get() = bridgeIp.isNotBlank() && bridgeAppKey.isNotBlank() && bridgeCertSha256.isNotBlank()

    fun clearPairing() {
        sp.edit()
            .remove(KEY_BRIDGE_NAME)
            .remove(KEY_BRIDGE_APP_KEY)
            .remove(KEY_BRIDGE_CERT_SHA256)
            .remove(KEY_AUTOMATION_ID)
            .remove(KEY_AUTOMATION_NAME)
            .remove(KEY_WAKE_UP_SCRIPT_ID)
            .remove(KEY_LAST_SYNCED_TIME)
            .apply()
    }

    companion object {
        const val MAX_DURATION_MINUTES = 240

        val DEFAULT_WORKDAYS: Set<Int> = setOf(
            DayOfWeek.MONDAY.value,
            DayOfWeek.TUESDAY.value,
            DayOfWeek.WEDNESDAY.value,
            DayOfWeek.THURSDAY.value,
            DayOfWeek.FRIDAY.value
        )

        private const val KEY_SYNC_ENABLED = "sync_enabled"
        private const val KEY_LIVE_ALARM_SYNC = "live_alarm_sync_enabled"
        private const val KEY_DAILY_SYNC = "daily_sync_enabled"
        private const val KEY_DAILY_SYNC_HOUR = "daily_sync_hour"
        private const val KEY_DAILY_SYNC_MINUTE = "daily_sync_minute"
        private const val KEY_START_OFFSET_MIN = "start_offset_minutes"
        private const val KEY_DURATION_MIN = "duration_minutes"
        private const val KEY_BRIDGE_IP = "bridge_ip"
        private const val KEY_BRIDGE_NAME = "bridge_name"
        private const val KEY_BRIDGE_APP_KEY = "bridge_app_key"
        private const val KEY_BRIDGE_CERT_SHA256 = "bridge_cert_sha256"
        private const val KEY_AUTOMATION_ID = "selected_automation_id"
        private const val KEY_AUTOMATION_NAME = "selected_automation_name"
        private const val KEY_WAKE_UP_SCRIPT_ID = "wake_up_script_id"
        private const val KEY_LAST_STATUS = "last_status"
        private const val KEY_LAST_SYNC_TS = "last_sync_timestamp_ms"
        private const val KEY_LAST_SYNCED_TIME = "last_synced_bridge_time"
    }
}
