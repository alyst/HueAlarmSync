package com.huealarmsync.app

import java.time.DayOfWeek

const val DEFAULT_AUTOMATION_NAME = "HueAlarmSync"

data class HuePairingData(
    val appKey: String,
    val certSha256: String
)

data class HueLight(
    val id: String,
    val name: String,
    val deviceId: String? = null
)

data class HueGroup(
    val id: String,
    val name: String,
    val rtype: String, // "room" or "zone"
    val groupedLightId: String? = null,
    val lightIds: List<String> = emptyList()
) {
    val displayType: String
        get() = if (rtype == "zone") "Zone" else "Room"
}

/**
 * Represents one entry in a Hue CLIP v2 behavior_instance `configuration.where` array.
 * If `itemIds` is empty, the entire Room/Zone is targeted.
 * If `itemIds` is non-empty, only those specific light `rid`s inside the group are targeted.
 */
data class HueAutomationTarget(
    val groupId: String,
    val groupRtype: String, // "room" or "zone"
    val itemIds: List<String> = emptyList()
)

enum class WakeUpStyle(val apiValue: String, val label: String) {
    SUNRISE("sunrise", "Sunrise"),
    BASIC("basic", "Basic");

    companion object {
        fun fromApiValue(raw: String?): WakeUpStyle {
            return entries.firstOrNull { it.apiValue.equals(raw, ignoreCase = true) } ?: SUNRISE
        }
    }
}

/**
 * Represents an existing Hue Bridge CLIP v2 `behavior_instance` automation.
 */
data class HueAutomation(
    val id: String,
    val scriptId: String,
    val name: String,
    val enabled: Boolean,
    val hour: Int,
    val minute: Int,
    val recurrenceDays: Set<Int>, // ISO DayOfWeek values: 1=Mon .. 7=Sun
    val fadeDurationMinutes: Int,
    val targets: List<HueAutomationTarget>,
    val style: WakeUpStyle,
    val maxBrightnessPercent: Int, // 1..100
    val turnLightsOffMinutes: Int?, // null means "No"
    val rawConfigJson: String // preserved for lossless PUT updates
)

/**
 * Editable UI draft for either an existing bridge automation or a brand-new one.
 * Changes stay local until the user explicitly taps Apply / Create.
 */
data class WakeUpAutomationDraft(
    val name: String = DEFAULT_AUTOMATION_NAME,
    val recurrenceDays: Set<Int> = Prefs.DEFAULT_WORKDAYS,
    val startOffsetMinutes: Int = 15,
    val fadeDurationMinutes: Int = 30,
    val targets: List<HueAutomationTarget> = emptyList(),
    val style: WakeUpStyle = WakeUpStyle.SUNRISE,
    val maxBrightnessPercent: Int = 50,
    val turnLightsOffMinutes: Int? = null
) {
    fun effectiveRecurrenceDays(): Set<Int> = recurrenceDays

    companion object {
        fun fromAutomation(
            automation: HueAutomation,
            startOffsetMinutes: Int
        ): WakeUpAutomationDraft {
            return WakeUpAutomationDraft(
                name = automation.name,
                recurrenceDays = automation.recurrenceDays,
                startOffsetMinutes = startOffsetMinutes,
                fadeDurationMinutes = automation.fadeDurationMinutes.coerceIn(0, Prefs.MAX_DURATION_MINUTES),
                targets = automation.targets,
                style = automation.style,
                maxBrightnessPercent = automation.maxBrightnessPercent.coerceIn(25, 100),
                turnLightsOffMinutes = automation.turnLightsOffMinutes
            )
        }
    }
}

sealed class HueResult<out T> {
    data class Success<T>(val data: T) : HueResult<T>()
    data class Error(val message: String) : HueResult<Nothing>()
}

object HueDayMapper {
    private val isoToApi = mapOf(
        DayOfWeek.MONDAY.value to "monday",
        DayOfWeek.TUESDAY.value to "tuesday",
        DayOfWeek.WEDNESDAY.value to "wednesday",
        DayOfWeek.THURSDAY.value to "thursday",
        DayOfWeek.FRIDAY.value to "friday",
        DayOfWeek.SATURDAY.value to "saturday",
        DayOfWeek.SUNDAY.value to "sunday"
    )

    private val apiToIso = isoToApi.entries.associate { (k, v) -> v to k }

    fun toApiName(isoDay: Int): String? = isoToApi[isoDay]

    fun fromApiName(name: String): Int? = apiToIso[name.trim().lowercase()]
}
