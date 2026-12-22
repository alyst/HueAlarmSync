package com.huealarmsync.app

import android.content.Context
import java.time.DayOfWeek
import java.time.LocalDate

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

    // Sequence timing (in minutes; CLIP v2 uses milliseconds so no 109-min v1 cap applies)
    var startOffsetMinutes: Int
        get() = sp.getInt(KEY_START_OFFSET_MIN, 15).coerceIn(0, 240)
        set(value) = sp.edit().putInt(KEY_START_OFFSET_MIN, value.coerceIn(0, 240)).apply()

    var durationMinutes: Int
        get() = sp.getInt(KEY_DURATION_MIN, 20).coerceIn(1, MAX_DURATION_MINUTES)
        set(value) = sp.edit().putInt(KEY_DURATION_MIN, value.coerceIn(1, MAX_DURATION_MINUTES)).apply()

    // Active days of week (ISO values: 1 = Monday .. 7 = Sunday). Default: Mon–Fri.
    var activeDays: Set<Int>
        get() {
            val saved = sp.getStringSet(KEY_ACTIVE_DAYS, null) ?: return DEFAULT_WORKDAYS
            return saved.mapNotNull { it.toIntOrNull() }.filter { it in 1..7 }.toSet()
        }
        set(value) {
            val strings = value.filter { it in 1..7 }.map { it.toString() }.toSet()
            sp.edit().putStringSet(KEY_ACTIVE_DAYS, strings).apply()
        }

    // Hue Bridge Pro configuration & TOFU certificate pin
    var bridgeIp: String
        get() = sp.getString(KEY_BRIDGE_IP, "") ?: ""
        set(value) = sp.edit().putString(KEY_BRIDGE_IP, value.trim()).apply()

    var bridgeAppKey: String
        get() = sp.getString(KEY_BRIDGE_APP_KEY, "") ?: ""
        set(value) = sp.edit().putString(KEY_BRIDGE_APP_KEY, value.trim()).apply()

    /** Uppercase colon-separated SHA-256 fingerprint of the bridge's leaf certificate. */
    var bridgeCertSha256: String
        get() = sp.getString(KEY_BRIDGE_CERT_SHA256, "") ?: ""
        set(value) = sp.edit().putString(KEY_BRIDGE_CERT_SHA256, value.trim().uppercase()).apply()

    // Selected Room / Zone UUID and its grouped_light service UUID
    var selectedGroupId: String
        get() = sp.getString(KEY_GROUP_ID, "") ?: ""
        set(value) = sp.edit().putString(KEY_GROUP_ID, value.trim()).apply()

    var selectedGroupName: String
        get() = sp.getString(KEY_GROUP_NAME, "") ?: ""
        set(value) = sp.edit().putString(KEY_GROUP_NAME, value).apply()

    var selectedGroupedLightId: String
        get() = sp.getString(KEY_GROUPED_LIGHT_ID, "") ?: ""
        set(value) = sp.edit().putString(KEY_GROUPED_LIGHT_ID, value.trim()).apply()

    // Selected sequence / scene (defaults to built-in sunrise fade unless "Sunrise" is found)
    var selectedSceneId: String
        get() = sp.getString(KEY_SCENE_ID, HueClient.BUILTIN_SUNRISE_ID) ?: HueClient.BUILTIN_SUNRISE_ID
        set(value) = sp.edit().putString(KEY_SCENE_ID, value).apply()

    var selectedSceneName: String
        get() = sp.getString(KEY_SCENE_NAME, HueClient.BUILTIN_SUNRISE_NAME) ?: HueClient.BUILTIN_SUNRISE_NAME
        set(value) = sp.edit().putString(KEY_SCENE_NAME, value).apply()

    var selectedSceneIsSmart: Boolean
        get() = sp.getBoolean(KEY_SCENE_IS_SMART, false)
        set(value) = sp.edit().putBoolean(KEY_SCENE_IS_SMART, value).apply()

    /**
     * Calendar date (YYYY-MM-DD) when sunrise last ran, used to ensure
     * the routine triggers only for the first alarm of the day.
     */
    var lastTriggeredDate: String
        get() = sp.getString(KEY_LAST_TRIGGERED_DATE, "") ?: ""
        set(value) = sp.edit().putString(KEY_LAST_TRIGGERED_DATE, value).apply()

    var lastStatus: String
        get() = sp.getString(KEY_LAST_STATUS, "Idle") ?: "Idle"
        set(value) = sp.edit().putString(KEY_LAST_STATUS, value).apply()

    var lastSyncTimestampMs: Long
        get() = sp.getLong(KEY_LAST_SYNC_TS, 0L)
        set(value) = sp.edit().putLong(KEY_LAST_SYNC_TS, value).apply()

    val isPaired: Boolean
        get() = bridgeIp.isNotBlank() && bridgeAppKey.isNotBlank() && bridgeCertSha256.isNotBlank()

    fun clearPairing() {
        sp.edit()
            .remove(KEY_BRIDGE_APP_KEY)
            .remove(KEY_BRIDGE_CERT_SHA256)
            .remove(KEY_GROUP_ID)
            .remove(KEY_GROUP_NAME)
            .remove(KEY_GROUPED_LIGHT_ID)
            .putString(KEY_SCENE_ID, HueClient.BUILTIN_SUNRISE_ID)
            .putString(KEY_SCENE_NAME, HueClient.BUILTIN_SUNRISE_NAME)
            .putBoolean(KEY_SCENE_IS_SMART, false)
            .apply()
    }

    fun isDayActive(dayOfWeek: DayOfWeek): Boolean = dayOfWeek.value in activeDays

    fun hasTriggeredToday(): Boolean = lastTriggeredDate == LocalDate.now().toString()

    fun markTriggeredToday() {
        lastTriggeredDate = LocalDate.now().toString()
    }

    companion object {
        /** Sensible UI cap (4 hours) since CLIP v2 durations are in milliseconds. */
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
        private const val KEY_ACTIVE_DAYS = "active_days"
        private const val KEY_BRIDGE_IP = "bridge_ip"
        private const val KEY_BRIDGE_APP_KEY = "bridge_app_key"
        private const val KEY_BRIDGE_CERT_SHA256 = "bridge_cert_sha256"
        private const val KEY_GROUP_ID = "group_id"
        private const val KEY_GROUP_NAME = "group_name"
        private const val KEY_GROUPED_LIGHT_ID = "grouped_light_id"
        private const val KEY_SCENE_ID = "scene_id"
        private const val KEY_SCENE_NAME = "scene_name"
        private const val KEY_SCENE_IS_SMART = "scene_is_smart"
        private const val KEY_LAST_TRIGGERED_DATE = "last_triggered_date"
        private const val KEY_LAST_STATUS = "last_status"
        private const val KEY_LAST_SYNC_TS = "last_sync_timestamp_ms"
    }
}
