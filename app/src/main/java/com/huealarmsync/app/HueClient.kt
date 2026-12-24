package com.huealarmsync.app

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Local Philips Hue Bridge / Bridge Pro CLIP v2 HTTPS client with
 * Trust-On-First-Use (TOFU) SHA-256 leaf certificate pinning and
 * native `behavior_instance` (Wake up automation) management.
 */
object HueClient {

    /** Standard Philips Hue CLIP v2 Wake Up behavior_script UUID. */
    const val DEFAULT_WAKE_UP_SCRIPT_ID = "ff8957e3-2eb9-4699-a0c8-ad2cb3ede704"

    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 10_000
    private const val DEVICE_TYPE = "hue_alarm_sync#android"
    private const val HEADER_APP_KEY = "hue-application-key"

    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /**
     * Pairs with the Hue Bridge over HTTPS (port 443) after the user presses the physical link button.
     * Captures the leaf certificate's SHA-256 fingerprint using a one-shot TOFU trust manager.
     */
    fun pair(bridgeIp: String): HueResult<HuePairingData> {
        val cleanIp = normalizeIp(bridgeIp)
        if (cleanIp.isEmpty()) return HueResult.Error("Enter a valid Bridge IP address.")

        var capturedFingerprint: String? = null

        @SuppressLint("CustomX509TrustManager")
        val tofuCaptureManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                if (chain.isEmpty()) {
                    throw CertificateException("Bridge presented an empty certificate chain.")
                }
                capturedFingerprint = sha256Hex(chain[0].encoded)
            }
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }

        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(tofuCaptureManager), SecureRandom())
        }

        val body = JSONObject()
            .put("devicetype", DEVICE_TYPE)
            .put("generateclientkey", true)
            .toString()

        val httpResult = executeHttps(
            method = "POST",
            urlString = "https://$cleanIp/api",
            hostForVerifier = cleanIp,
            sslContext = sslContext,
            appKey = null,
            jsonBody = body
        )

        val response = when (httpResult) {
            is HttpOutcome.Ok -> httpResult.body
            is HttpOutcome.Fail -> return HueResult.Error(httpResult.message)
        }

        val fingerprint = capturedFingerprint
            ?: return HueResult.Error("Could not capture bridge certificate fingerprint.")

        return try {
            val array = JSONArray(response)
            val first = array.getJSONObject(0)
            if (first.has("success")) {
                val username = first.getJSONObject("success").getString("username")
                HueResult.Success(HuePairingData(appKey = username, certSha256 = fingerprint))
            } else if (first.has("error")) {
                val err = first.getJSONObject("error")
                val code = err.optInt("type", -1)
                val desc = err.optString("description", "Unknown bridge error")
                if (code == 101) {
                    HueResult.Error("Press the physical link button on your Hue Bridge, then tap Pair again.")
                } else {
                    HueResult.Error("Bridge error $code: $desc")
                }
            } else {
                HueResult.Error("Unexpected pairing response from bridge.")
            }
        } catch (e: Exception) {
            HueResult.Error("Failed to parse pairing response: ${e.message}")
        }
    }

    /**
     * Discovers the wake_up behavior_script UUID on this bridge (falls back to the standard Signify UUID).
     */
    fun fetchWakeUpScriptId(
        bridgeIp: String,
        appKey: String,
        pinnedCertSha256: String
    ): HueResult<String> {
        val cleanIp = normalizeIp(bridgeIp)
        val sslContext = buildPinnedSslContext(pinnedCertSha256)
            ?: return HueResult.Error("No pinned certificate found. Please re-pair with your bridge.")

        val scriptsResp = fetchClipV2Resources(cleanIp, sslContext, appKey, "/clip/v2/resource/behavior_script")
        if (scriptsResp is HueResult.Error) return scriptsResp

        val data = (scriptsResp as HueResult.Success).data
        var fallbackCandidate: String? = null
        for (i in 0 until data.length()) {
            val obj = data.getJSONObject(i)
            val id = obj.optString("id", "")
            if (id.equals(DEFAULT_WAKE_UP_SCRIPT_ID, ignoreCase = true)) {
                return HueResult.Success(id)
            }
            val meta = obj.optJSONObject("metadata")
            val name = meta?.optString("name", "") ?: ""
            val desc = obj.optString("description", "")
            if (name.contains("wake", ignoreCase = true) || desc.contains("wake", ignoreCase = true)) {
                fallbackCandidate = id
            }
        }
        return HueResult.Success(fallbackCandidate ?: DEFAULT_WAKE_UP_SCRIPT_ID)
    }

    /**
     * Loads all Rooms, Zones, and individual Lights via CLIP v2 so users can target
     * either an entire room/zone or individual lights within a room/zone.
     */
    fun fetchTopology(
        bridgeIp: String,
        appKey: String,
        pinnedCertSha256: String
    ): HueResult<Pair<List<HueGroup>, List<HueLight>>> {
        val cleanIp = normalizeIp(bridgeIp)
        val sslContext = buildPinnedSslContext(pinnedCertSha256)
            ?: return HueResult.Error("No pinned certificate found. Please re-pair with your bridge.")

        val lightsResp = fetchClipV2Resources(cleanIp, sslContext, appKey, "/clip/v2/resource/light")
        if (lightsResp is HueResult.Error) return lightsResp

        val roomsResp = fetchClipV2Resources(cleanIp, sslContext, appKey, "/clip/v2/resource/room")
        if (roomsResp is HueResult.Error) return roomsResp

        val zonesResp = fetchClipV2Resources(cleanIp, sslContext, appKey, "/clip/v2/resource/zone")
        if (zonesResp is HueResult.Error) return zonesResp

        val lights = mutableListOf<HueLight>()
        val deviceToLightIds = mutableMapOf<String, MutableList<String>>()
        val lightsArr = (lightsResp as HueResult.Success).data
        for (i in 0 until lightsArr.length()) {
            val obj = lightsArr.getJSONObject(i)
            val id = obj.optString("id", "")
            if (id.isBlank()) continue
            val name = obj.optJSONObject("metadata")?.optString("name", "Light $id") ?: "Light $id"
            val ownerObj = obj.optJSONObject("owner")
            val deviceId = if (ownerObj?.optString("rtype") == "device") {
                ownerObj.optString("rid", "").ifBlank { null }
            } else {
                null
            }
            lights.add(HueLight(id = id, name = name, deviceId = deviceId))
            if (deviceId != null) {
                deviceToLightIds.getOrPut(deviceId) { mutableListOf() }.add(id)
            }
        }

        val groups = mutableListOf<HueGroup>()

        fun appendGroups(dataArray: JSONArray, rtype: String) {
            for (i in 0 until dataArray.length()) {
                val obj = dataArray.getJSONObject(i)
                val id = obj.optString("id", "")
                if (id.isBlank()) continue
                val name = obj.optJSONObject("metadata")?.optString("name", "$rtype $id") ?: "$rtype $id"
                val groupedLightId = extractGroupedLightRid(obj.optJSONArray("services"))

                val memberLightIds = mutableListOf<String>()
                val children = obj.optJSONArray("children")
                if (children != null) {
                    for (j in 0 until children.length()) {
                        val child = children.getJSONObject(j)
                        val childRtype = child.optString("rtype", "")
                        val childRid = child.optString("rid", "")
                        if (childRtype == "light" && childRid.isNotBlank()) {
                            memberLightIds.add(childRid)
                        } else if (childRtype == "device" && childRid.isNotBlank()) {
                            deviceToLightIds[childRid]?.let { memberLightIds.addAll(it) }
                        }
                    }
                }

                groups.add(
                    HueGroup(
                        id = id,
                        name = name,
                        rtype = rtype,
                        groupedLightId = groupedLightId,
                        lightIds = memberLightIds.distinct()
                    )
                )
            }
        }

        appendGroups((roomsResp as HueResult.Success).data, "room")
        appendGroups((zonesResp as HueResult.Success).data, "zone")

        val sortedGroups = groups.sortedWith(
            compareBy<HueGroup> { if (it.rtype == "room") 0 else 1 }
                .thenBy { it.name.lowercase() }
        )
        val sortedLights = lights.sortedBy { it.name.lowercase() }

        return HueResult.Success(sortedGroups to sortedLights)
    }

    /**
     * Fetches bridge automations (`behavior_instance`). Prioritizes Wake Up script automations
     * (matching `wakeUpScriptId` or containing wake-up configuration fields such as `fade_in_duration`).
     */
    fun fetchAutomations(
        bridgeIp: String,
        appKey: String,
        pinnedCertSha256: String,
        wakeUpScriptId: String = DEFAULT_WAKE_UP_SCRIPT_ID
    ): HueResult<List<HueAutomation>> {
        val cleanIp = normalizeIp(bridgeIp)
        val sslContext = buildPinnedSslContext(pinnedCertSha256)
            ?: return HueResult.Error("No pinned certificate found. Please re-pair with your bridge.")

        val resp = fetchClipV2Resources(cleanIp, sslContext, appKey, "/clip/v2/resource/behavior_instance")
        if (resp is HueResult.Error) return resp

        val data = (resp as HueResult.Success).data
        val wakeUpList = mutableListOf<HueAutomation>()
        val otherTimedList = mutableListOf<HueAutomation>()

        for (i in 0 until data.length()) {
            val obj = data.getJSONObject(i)
            val parsed = parseAutomation(obj) ?: continue
            val config = obj.optJSONObject("configuration")
            val isWakeUp = parsed.scriptId.equals(wakeUpScriptId, ignoreCase = true) ||
                parsed.scriptId.equals(DEFAULT_WAKE_UP_SCRIPT_ID, ignoreCase = true) ||
                (config != null && config.has("fade_in_duration"))
            if (isWakeUp) {
                wakeUpList.add(parsed)
            } else if (config != null && config.has("when")) {
                otherTimedList.add(parsed)
            }
        }

        val combined = if (wakeUpList.isNotEmpty()) {
            wakeUpList.sortedBy { it.name.lowercase() }
        } else {
            otherTimedList.sortedBy { it.name.lowercase() }
        }
        return HueResult.Success(combined)
    }

    /**
     * Fetches a single `behavior_instance` by UUID directly from the bridge.
     */
    fun fetchAutomationById(
        bridgeIp: String,
        appKey: String,
        pinnedCertSha256: String,
        automationId: String
    ): HueResult<HueAutomation> {
        val cleanIp = normalizeIp(bridgeIp)
        val sslContext = buildPinnedSslContext(pinnedCertSha256)
            ?: return HueResult.Error("No pinned certificate found. Please re-pair with your bridge.")

        val resp = fetchClipV2Resources(
            cleanIp,
            sslContext,
            appKey,
            "/clip/v2/resource/behavior_instance/$automationId"
        )
        if (resp is HueResult.Error) return resp

        val data = (resp as HueResult.Success).data
        if (data.length() == 0) {
            return HueResult.Error("Selected automation was not found on the bridge.")
        }
        val parsed = parseAutomation(data.getJSONObject(0))
            ?: return HueResult.Error("Could not parse automation from bridge.")
        return HueResult.Success(parsed)
    }

    /**
     * Creates a new Wake Up `behavior_instance` on the Hue Bridge via POST.
     * Returns the newly created automation UUID.
     */
    fun createAutomation(
        bridgeIp: String,
        appKey: String,
        pinnedCertSha256: String,
        scriptId: String,
        draft: WakeUpAutomationDraft,
        targetHour: Int,
        targetMinute: Int
    ): HueResult<String> {
        val cleanIp = normalizeIp(bridgeIp)
        val sslContext = buildPinnedSslContext(pinnedCertSha256)
            ?: return HueResult.Error("No pinned certificate found. Please re-pair with your bridge.")

        val config = buildConfigurationJson(
            baseConfig = JSONObject(),
            draft = draft,
            targetHour = targetHour,
            targetMinute = targetMinute
        )

        val payload = JSONObject()
            .put("type", "behavior_instance")
            .put("script_id", scriptId.ifBlank { DEFAULT_WAKE_UP_SCRIPT_ID })
            .put("enabled", true)
            .put("metadata", JSONObject().put("name", draft.name.trim().ifBlank { DEFAULT_AUTOMATION_NAME }))
            .put("configuration", config)
            .toString()

        val outcome = executeHttps(
            method = "POST",
            urlString = "https://$cleanIp/clip/v2/resource/behavior_instance",
            hostForVerifier = cleanIp,
            sslContext = sslContext,
            appKey = appKey,
            jsonBody = payload
        )

        val body = when (outcome) {
            is HttpOutcome.Ok -> outcome.body
            is HttpOutcome.Fail -> return HueResult.Error(outcome.message)
        }

        parseClipV2Errors(body)?.let { return HueResult.Error(it) }

        return try {
            val root = JSONObject(body)
            val data = root.optJSONArray("data")
            val newId = data?.optJSONObject(0)?.optString("rid", "") ?: ""
            if (newId.isBlank()) {
                HueResult.Error("Bridge created automation but did not return an ID.")
            } else {
                HueResult.Success(newId)
            }
        } catch (e: Exception) {
            HueResult.Error("Failed to parse creation response: ${e.message}")
        }
    }

    /**
     * Saves all user-edited settings to an existing `behavior_instance` on the bridge via PUT.
     * Starts from the bridge's original `rawConfigJson` so unknown firmware keys are preserved.
     */
    fun updateAutomation(
        bridgeIp: String,
        appKey: String,
        pinnedCertSha256: String,
        existing: HueAutomation,
        draft: WakeUpAutomationDraft,
        targetHour: Int?,
        targetMinute: Int?
    ): HueResult<Unit> {
        val cleanIp = normalizeIp(bridgeIp)
        val sslContext = buildPinnedSslContext(pinnedCertSha256)
            ?: return HueResult.Error("No pinned certificate found. Please re-pair with your bridge.")

        val baseConfig = try {
            JSONObject(existing.rawConfigJson)
        } catch (_: Exception) {
            JSONObject()
        }

        val config = buildConfigurationJson(
            baseConfig = baseConfig,
            draft = draft,
            targetHour = targetHour ?: existing.hour,
            targetMinute = targetMinute ?: existing.minute
        )

        val payload = JSONObject()
            .put("type", "behavior_instance")
            .put("metadata", JSONObject().put("name", draft.name.trim().ifBlank { existing.name }))
            .put("configuration", config)
            .toString()

        val outcome = executeHttps(
            method = "PUT",
            urlString = "https://$cleanIp/clip/v2/resource/behavior_instance/${existing.id}",
            hostForVerifier = cleanIp,
            sslContext = sslContext,
            appKey = appKey,
            jsonBody = payload
        )

        val body = when (outcome) {
            is HttpOutcome.Ok -> outcome.body
            is HttpOutcome.Fail -> return HueResult.Error(outcome.message)
        }

        parseClipV2Errors(body)?.let { return HueResult.Error(it) }
        return HueResult.Success(Unit)
    }

    /**
     * Updates ONLY the `when.time_point` (hour & minute) of an existing automation on the bridge,
     * preserving all other automation settings exactly as stored on the bridge.
     */
    fun updateAutomationTimeOnly(
        bridgeIp: String,
        appKey: String,
        pinnedCertSha256: String,
        existing: HueAutomation,
        targetHour: Int,
        targetMinute: Int
    ): HueResult<Unit> {
        val cleanIp = normalizeIp(bridgeIp)
        val sslContext = buildPinnedSslContext(pinnedCertSha256)
            ?: return HueResult.Error("No pinned certificate found. Please re-pair with your bridge.")

        val config = try {
            JSONObject(existing.rawConfigJson)
        } catch (_: Exception) {
            JSONObject()
        }

        val whenObj = config.optJSONObject("when") ?: JSONObject()
        val timePointObj = JSONObject()
            .put("type", "time")
            .put(
                "time",
                JSONObject()
                    .put("hour", targetHour.coerceIn(0, 23))
                    .put("minute", targetMinute.coerceIn(0, 59))
            )
        whenObj.put("time_point", timePointObj)
        config.put("when", whenObj)

        val payload = JSONObject()
            .put("type", "behavior_instance")
            .put("configuration", config)
            .toString()

        val outcome = executeHttps(
            method = "PUT",
            urlString = "https://$cleanIp/clip/v2/resource/behavior_instance/${existing.id}",
            hostForVerifier = cleanIp,
            sslContext = sslContext,
            appKey = appKey,
            jsonBody = payload
        )

        val body = when (outcome) {
            is HttpOutcome.Ok -> outcome.body
            is HttpOutcome.Fail -> return HueResult.Error(outcome.message)
        }

        parseClipV2Errors(body)?.let { return HueResult.Error(it) }
        return HueResult.Success(Unit)
    }

    private fun buildConfigurationJson(
        baseConfig: JSONObject,
        draft: WakeUpAutomationDraft,
        targetHour: Int,
        targetMinute: Int
    ): JSONObject {
        val config = JSONObject(baseConfig.toString())

        // 1. `when` block: time_point + recurrence_days
        val whenObj = config.optJSONObject("when") ?: JSONObject()
        whenObj.put(
            "time_point",
            JSONObject()
                .put("type", "time")
                .put(
                    "time",
                    JSONObject()
                        .put("hour", targetHour.coerceIn(0, 23))
                        .put("minute", targetMinute.coerceIn(0, 59))
                )
        )
        val activeDays = draft.effectiveRecurrenceDays()
        if (activeDays.isNotEmpty()) {
            val daysArr = JSONArray()
            activeDays.sorted().forEach { isoDay ->
                HueDayMapper.toApiName(isoDay)?.let { daysArr.put(it) }
            }
            whenObj.put("recurrence_days", daysArr)
        } else {
            whenObj.remove("recurrence_days")
        }
        config.put("when", whenObj)

        // 2. `fade_in_duration`: seconds object
        config.put(
            "fade_in_duration",
            JSONObject().put("seconds", draft.fadeDurationMinutes.coerceIn(0, Prefs.MAX_DURATION_MINUTES) * 60)
        )

        // 3. `where`: selected rooms/zones and optional individual lights
        val whereArr = JSONArray()
        draft.targets.forEach { target ->
            val entry = JSONObject().put(
                "group",
                JSONObject()
                    .put("rid", target.groupId)
                    .put("rtype", target.groupRtype)
            )
            if (target.itemIds.isNotEmpty()) {
                val itemsArr = JSONArray()
                target.itemIds.forEach { lightId ->
                    itemsArr.put(
                        JSONObject()
                            .put("rid", lightId)
                            .put("rtype", "light")
                    )
                }
                entry.put("items", itemsArr)
            }
            whereArr.put(entry)
        }
        config.put("where", whereArr)

        // 4. `style`: "sunrise" or "basic"
        config.put("style", draft.style.apiValue)

        // 5. `end_brightness`: 1.0..100.0
        config.put("end_brightness", draft.maxBrightnessPercent.coerceIn(1, 100).toDouble())

        // 6. `turn_lights_off_after`: omitted when "No", or { "seconds": N }
        val offMinutes = draft.turnLightsOffMinutes
        if (offMinutes != null && offMinutes > 0) {
            config.put("turn_lights_off_after", JSONObject().put("seconds", offMinutes * 60))
        } else {
            config.remove("turn_lights_off_after")
        }

        return config
    }

    private fun parseAutomation(obj: JSONObject): HueAutomation? {
        val id = obj.optString("id", "")
        if (id.isBlank()) return null

        val scriptId = obj.optString("script_id", "")
        val name = obj.optJSONObject("metadata")?.optString("name", DEFAULT_AUTOMATION_NAME)
            ?.ifBlank { DEFAULT_AUTOMATION_NAME }
            ?: DEFAULT_AUTOMATION_NAME
        val enabled = obj.optBoolean("enabled", true)
        val config = obj.optJSONObject("configuration") ?: JSONObject()

        // Parse `when`
        val whenObj = config.optJSONObject("when")
        val timePoint = whenObj?.optJSONObject("time_point")
        val timeObj = timePoint?.optJSONObject("time")
        val hour = (timeObj?.optInt("hour", 7) ?: timePoint?.optInt("hour", 7) ?: 7).coerceIn(0, 23)
        val minute = (timeObj?.optInt("minute", 0) ?: timePoint?.optInt("minute", 0) ?: 0).coerceIn(0, 59)

        val recurrenceDays = mutableSetOf<Int>()
        val recArr = whenObj?.optJSONArray("recurrence_days")
        if (recArr != null) {
            for (i in 0 until recArr.length()) {
                HueDayMapper.fromApiName(recArr.optString(i, ""))?.let { recurrenceDays.add(it) }
            }
        }

        // Parse `fade_in_duration` (seconds object or raw seconds/ms)
        val fadeMinutes = parseDurationMinutes(config.opt("fade_in_duration"), defaultMinutes = 30)

        // Parse `where`
        val targets = mutableListOf<HueAutomationTarget>()
        val whereArr = config.optJSONArray("where")
        if (whereArr != null) {
            for (i in 0 until whereArr.length()) {
                val entry = whereArr.optJSONObject(i) ?: continue
                val groupObj = entry.optJSONObject("group") ?: continue
                val groupId = groupObj.optString("rid", "")
                val groupRtype = groupObj.optString("rtype", "room").ifBlank { "room" }
                if (groupId.isBlank()) continue

                val itemIds = mutableListOf<String>()
                val itemsArr = entry.optJSONArray("items")
                if (itemsArr != null) {
                    for (j in 0 until itemsArr.length()) {
                        val itemRid = itemsArr.optJSONObject(j)?.optString("rid", "") ?: ""
                        if (itemRid.isNotBlank()) itemIds.add(itemRid)
                    }
                }
                targets.add(
                    HueAutomationTarget(
                        groupId = groupId,
                        groupRtype = groupRtype,
                        itemIds = itemIds
                    )
                )
            }
        }

        // Parse `style`
        val style = WakeUpStyle.fromApiValue(config.optString("style", "sunrise"))

        // Parse `end_brightness`
        val rawBrightness = config.optDouble("end_brightness", Double.NaN)
        val maxBrightness = if (rawBrightness.isNaN()) {
            100
        } else {
            rawBrightness.toInt().coerceIn(1, 100)
        }

        // Parse `turn_lights_off_after`
        val offRaw = config.opt("turn_lights_off_after")
        val turnLightsOffMinutes = if (offRaw == null || offRaw == JSONObject.NULL) {
            null
        } else {
            parseDurationMinutes(offRaw, defaultMinutes = 0).takeIf { it > 0 }
        }

        return HueAutomation(
            id = id,
            scriptId = scriptId,
            name = name,
            enabled = enabled,
            hour = hour,
            minute = minute,
            recurrenceDays = recurrenceDays,
            fadeDurationMinutes = fadeMinutes,
            targets = targets,
            style = style,
            maxBrightnessPercent = maxBrightness,
            turnLightsOffMinutes = turnLightsOffMinutes,
            rawConfigJson = config.toString()
        )
    }

    private fun parseDurationMinutes(raw: Any?, defaultMinutes: Int): Int {
        return when (raw) {
            is JSONObject -> {
                when {
                    raw.has("seconds") -> (raw.optInt("seconds", defaultMinutes * 60) / 60).coerceAtLeast(0)
                    raw.has("minutes") -> raw.optInt("minutes", defaultMinutes).coerceAtLeast(0)
                    else -> defaultMinutes
                }
            }
            is Number -> {
                val value = raw.toLong()
                when {
                    value < 0L -> defaultMinutes
                    value == 0L -> 0
                    value > 10_000L -> (value / 60_000L).toInt().coerceAtLeast(0) // ms fallback
                    else -> (value / 60L).toInt().coerceAtLeast(0) // seconds fallback
                }
            }
            else -> defaultMinutes
        }
    }

    private data class LightStateSnapshot(
        val lightId: String,
        val on: Boolean,
        val brightness: Double?,
        val mirek: Int?,
        val xy: Pair<Double, Double>?,
        val supportsDimming: Boolean,
        val supportsColorTemp: Boolean,
        val supportsColor: Boolean
    )

    /**
     * Plays a 10-second live preview of the selected style (`Sunrise` or `Basic`) up to
     * `maxBrightnessPercent` on the targeted Hue lights, then reverts every light to its
     * exact previous state.
     */
    suspend fun testStyleSequence(
        bridgeIp: String,
        appKey: String,
        pinnedCertSha256: String,
        lightIds: List<String>,
        style: WakeUpStyle,
        maxBrightnessPercent: Int
    ): HueResult<Unit> = withContext(Dispatchers.IO) {
        val cleanIp = normalizeIp(bridgeIp)
        val sslContext = buildPinnedSslContext(pinnedCertSha256)
            ?: return@withContext HueResult.Error("No pinned certificate found. Please re-pair with your bridge.")

        val distinctIds = lightIds.distinct().filter { it.isNotBlank() }
        if (distinctIds.isEmpty()) {
            return@withContext HueResult.Error("Select at least one room or light to test.")
        }

        // 1. Snapshot previous state of every targeted light
        val snapshots = mutableListOf<LightStateSnapshot>()
        for (lightId in distinctIds) {
            val resp = fetchClipV2Resources(cleanIp, sslContext, appKey, "/clip/v2/resource/light/$lightId")
            if (resp is HueResult.Error) return@withContext resp
            val arr = (resp as HueResult.Success).data
            if (arr.length() == 0) continue
            val obj = arr.getJSONObject(0)
            val isOn = obj.optJSONObject("on")?.optBoolean("on", false) ?: false
            val dimmingObj = obj.optJSONObject("dimming")
            val brightness = dimmingObj?.optDouble("brightness", Double.NaN)?.takeIf { !it.isNaN() }
            val ctObj = obj.optJSONObject("color_temperature")
            val mirekValid = ctObj?.optBoolean("mirek_valid", false) ?: false
            val mirek = if (mirekValid) {
                ctObj?.optInt("mirek", -1)?.takeIf { it in 153..500 }
            } else {
                null
            }
            val colorObj = obj.optJSONObject("color")
            val xyObj = colorObj?.optJSONObject("xy")
            val xy = if (xyObj != null && xyObj.has("x") && xyObj.has("y")) {
                val x = xyObj.optDouble("x", Double.NaN)
                val y = xyObj.optDouble("y", Double.NaN)
                if (!x.isNaN() && !y.isNaN()) Pair(x, y) else null
            } else {
                null
            }
            snapshots.add(
                LightStateSnapshot(
                    lightId = lightId,
                    on = isOn,
                    brightness = brightness,
                    mirek = mirek,
                    xy = xy,
                    supportsDimming = dimmingObj != null,
                    supportsColorTemp = ctObj != null,
                    supportsColor = colorObj != null
                )
            )
        }

        if (snapshots.isEmpty()) {
            return@withContext HueResult.Error("No reachable lights found for the selected targets.")
        }

        fun sendStep(
            brightness: Double,
            xy: Pair<Double, Double>?,
            mirek: Int?,
            durationMs: Int
        ): HueResult<Unit> {
            for (snap in snapshots) {
                val payload = JSONObject()
                    .put("on", JSONObject().put("on", true))
                    .put("dynamics", JSONObject().put("duration", durationMs.coerceAtLeast(0)))
                if (snap.supportsDimming) {
                    payload.put("dimming", JSONObject().put("brightness", brightness.coerceIn(1.0, 100.0)))
                }
                if (xy != null && snap.supportsColor) {
                    payload.put(
                        "color",
                        JSONObject().put(
                            "xy",
                            JSONObject().put("x", xy.first).put("y", xy.second)
                        )
                    )
                } else if (mirek != null && snap.supportsColorTemp) {
                    payload.put("color_temperature", JSONObject().put("mirek", mirek.coerceIn(153, 500)))
                }
                val outcome = executeHttps(
                    method = "PUT",
                    urlString = "https://$cleanIp/clip/v2/resource/light/${snap.lightId}",
                    hostForVerifier = cleanIp,
                    sslContext = sslContext,
                    appKey = appKey,
                    jsonBody = payload.toString()
                )
                if (outcome is HttpOutcome.Fail) {
                    return HueResult.Error(outcome.message)
                }
            }
            return HueResult.Success(Unit)
        }

        val maxBri = maxBrightnessPercent.coerceIn(1, 100).toDouble()
        var testError: HueResult.Error? = null

        try {
            if (style == WakeUpStyle.BASIC) {
                // 10-second warm-white brightness ramp up to maxBri
                val s0 = sendStep(brightness = 1.0, xy = null, mirek = 370, durationMs = 200)
                if (s0 is HueResult.Error) {
                    testError = s0
                } else {
                    delay(400L)
                    val s1 = sendStep(brightness = maxBri, xy = null, mirek = 370, durationMs = 9_200)
                    if (s1 is HueResult.Error) {
                        testError = s1
                    } else {
                        delay(9_600L)
                    }
                }
            } else {
                // 10-second Sunrise dawn sequence: deep blue -> red-amber -> orange-gold -> warm morning daylight
                val stages = listOf(
                    // (brightness, xy, fallback mirek, transitionMs, waitMs)
                    Triple(1.0, Pair(0.167, 0.080), 500) to (300 to 500L),
                    Triple((maxBri * 0.22).coerceAtLeast(2.0), Pair(0.640, 0.340), 500) to (3_000 to 3_000L),
                    Triple((maxBri * 0.58).coerceAtLeast(5.0), Pair(0.555, 0.405), 450) to (3_300 to 3_300L),
                    Triple(maxBri, null, 330) to (2_800 to 3_200L)
                )
                for ((visual, timing) in stages) {
                    val (bri, xy, mirek) = visual
                    val (durMs, waitMs) = timing
                    val stepRes = sendStep(brightness = bri, xy = xy, mirek = mirek, durationMs = durMs)
                    if (stepRes is HueResult.Error) {
                        testError = stepRes
                        break
                    }
                    delay(waitMs)
                }
            }
        } finally {
            // Always revert every targeted light back to its exact previous state
            withContext(NonCancellable) {
                for (snap in snapshots) {
                    val restorePayload = JSONObject()
                        .put("on", JSONObject().put("on", snap.on))
                        .put("dynamics", JSONObject().put("duration", 600))
                    if (snap.on) {
                        if (snap.supportsDimming && snap.brightness != null) {
                            restorePayload.put(
                                "dimming",
                                JSONObject().put("brightness", snap.brightness.coerceIn(1.0, 100.0))
                            )
                        }
                        if (snap.supportsColorTemp && snap.mirek != null) {
                            restorePayload.put("color_temperature", JSONObject().put("mirek", snap.mirek))
                        } else if (snap.supportsColor && snap.xy != null) {
                            restorePayload.put(
                                "color",
                                JSONObject().put(
                                    "xy",
                                    JSONObject().put("x", snap.xy.first).put("y", snap.xy.second)
                                )
                            )
                        }
                    }
                    executeHttps(
                        method = "PUT",
                        urlString = "https://$cleanIp/clip/v2/resource/light/${snap.lightId}",
                        hostForVerifier = cleanIp,
                        sslContext = sslContext,
                        appKey = appKey,
                        jsonBody = restorePayload.toString()
                    )
                }
            }
        }

        testError ?: HueResult.Success(Unit)
    }

    private fun fetchClipV2Resources(
        cleanIp: String,
        sslContext: SSLContext,
        appKey: String,
        path: String
    ): HueResult<JSONArray> {
        val outcome = executeHttps(
            method = "GET",
            urlString = "https://$cleanIp$path",
            hostForVerifier = cleanIp,
            sslContext = sslContext,
            appKey = appKey,
            jsonBody = null
        )

        val body = when (outcome) {
            is HttpOutcome.Ok -> outcome.body
            is HttpOutcome.Fail -> return HueResult.Error(outcome.message)
        }

        return try {
            parseClipV2Errors(body)?.let { return HueResult.Error(it) }
            val root = JSONObject(body)
            HueResult.Success(root.optJSONArray("data") ?: JSONArray())
        } catch (e: Exception) {
            HueResult.Error("Invalid CLIP v2 JSON from $path: ${e.message}")
        }
    }

    private fun parseClipV2Errors(responseBody: String): String? {
        return try {
            val root = JSONObject(responseBody)
            val errors = root.optJSONArray("errors") ?: return null
            if (errors.length() == 0) return null
            val first = errors.getJSONObject(0)
            val desc = first.optString("description", "Unknown CLIP v2 error")
            "Bridge error: $desc"
        } catch (_: Exception) {
            null
        }
    }

    private fun extractGroupedLightRid(services: JSONArray?): String? {
        if (services == null) return null
        for (i in 0 until services.length()) {
            val svc = services.getJSONObject(i)
            if (svc.optString("rtype") == "grouped_light") {
                val rid = svc.optString("rid", "")
                if (rid.isNotBlank()) return rid
            }
        }
        return null
    }

    private fun buildPinnedSslContext(expectedFingerprintHex: String): SSLContext? {
        val expectedBytes = hexToBytes(expectedFingerprintHex) ?: return null

        val pinningManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
                throw CertificateException("Client certificates are not supported.")
            }

            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                if (chain.isEmpty()) {
                    throw CertificateException("Bridge presented an empty certificate chain.")
                }
                val actualBytes = MessageDigest.getInstance("SHA-256").digest(chain[0].encoded)
                if (!MessageDigest.isEqual(expectedBytes, actualBytes)) {
                    throw CertificateException(
                        "Certificate SHA-256 pin mismatch! Expected $expectedFingerprintHex."
                    )
                }
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }

        return SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(pinningManager), SecureRandom())
        }
    }

    private sealed class HttpOutcome {
        data class Ok(val body: String) : HttpOutcome()
        data class Fail(val message: String) : HttpOutcome()
    }

    private fun findWifiNetwork(): Network? {
        val ctx = appContext ?: return null
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return null
        return try {
            @Suppress("DEPRECATION")
            cm.allNetworks.firstOrNull { net ->
                val caps = cm.getNetworkCapabilities(net)
                caps != null &&
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun executeHttps(
        method: String,
        urlString: String,
        hostForVerifier: String,
        sslContext: SSLContext,
        appKey: String?,
        jsonBody: String?
    ): HttpOutcome {
        val ctx = appContext
        if (ctx != null && !HueDiscovery.hasLocalNetworkPermission(ctx)) {
            return HttpOutcome.Fail(
                "Local Network permission is required on Android 17+ to connect to your Hue Bridge. Tap 'Allow Local Network' and try again."
            )
        }
        var conn: HttpsURLConnection? = null
        return try {
            val url = URL(urlString)
            val wifiNet = findWifiNetwork()
            val rawConn = if (wifiNet != null) {
                try {
                    wifiNet.openConnection(url)
                } catch (_: Exception) {
                    url.openConnection()
                }
            } else {
                url.openConnection()
            }
            conn = (rawConn as HttpsURLConnection).apply {
                sslSocketFactory = sslContext.socketFactory
                hostnameVerifier = HostnameVerifier { hostname, _ ->
                    hostname.equals(hostForVerifier, ignoreCase = true)
                }
                requestMethod = method
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
                if (!appKey.isNullOrBlank()) {
                    setRequestProperty(HEADER_APP_KEY, appKey)
                }
                if (jsonBody != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                }
            }

            if (jsonBody != null) {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(jsonBody)
                    writer.flush()
                }
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            if (stream == null) {
                return HttpOutcome.Fail("HTTP $code with empty response from bridge.")
            }

            val text = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            if (code in 200..299) {
                HttpOutcome.Ok(text)
            } else {
                val clipErr = parseClipV2Errors(text)
                HttpOutcome.Fail(clipErr ?: "HTTP $code from bridge.")
            }
        } catch (e: SSLException) {
            val msg = e.message ?: "TLS verification failed"
            if (msg.contains("pin mismatch", ignoreCase = true)) {
                HttpOutcome.Fail("Bridge certificate changed (SHA-256 mismatch). Tap Reset Pin & Re-pair.")
            } else {
                HttpOutcome.Fail("TLS error: $msg")
            }
        } catch (_: SocketTimeoutException) {
            HttpOutcome.Fail(
                "Could not reach Hue Bridge at $hostForVerifier (timed out). " +
                    "Tap 'Discover' to detect its current IP, and make sure you're on the same Wi-Fi without a VPN blocking LAN access."
            )
        } catch (_: ConnectException) {
            HttpOutcome.Fail(
                "Connection refused by $hostForVerifier:443. " +
                    "Tap 'Discover' to detect your Hue Bridge's current IP."
            )
        } catch (e: Exception) {
            HttpOutcome.Fail("Connection error: ${e.message ?: "Could not reach bridge"}")
        } finally {
            conn?.disconnect()
        }
    }

    private fun normalizeIp(raw: String): String {
        return raw.trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .trimEnd('/')
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString(":") { "%02X".format(it) }
    }

    private fun hexToBytes(hex: String): ByteArray? {
        val cleaned = hex.replace(":", "").replace(" ", "").trim()
        if (cleaned.length != 64 || cleaned.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) {
            return null
        }
        return ByteArray(32) { i ->
            cleaned.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }
}
