package com.huealarmsync.app

import android.annotation.SuppressLint
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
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

data class HuePairingData(
    val appKey: String,
    val certSha256: String
)

data class HueGroup(
    val id: String,
    val name: String,
    val type: String, // "Room" or "Zone"
    val groupedLightId: String?
)

data class HueScene(
    val id: String,
    val name: String,
    val groupId: String?,
    val isSmartScene: Boolean = false,
    val isBuiltIn: Boolean = false
)

sealed class HueResult<out T> {
    data class Success<T>(val data: T) : HueResult<T>()
    data class Error(val message: String) : HueResult<Nothing>()
}

/**
 * Local Philips Hue Bridge Pro (BSB003) CLIP v2 HTTPS client with
 * Trust-On-First-Use (TOFU) SHA-256 leaf certificate pinning.
 */
object HueClient {

    const val BUILTIN_SUNRISE_ID = "__builtin_sunrise__"
    const val BUILTIN_SUNRISE_NAME = "Built-in Sunrise Fade (warm to bright)"

    private const val TIMEOUT_MS = 7000
    private const val DEVICE_TYPE = "hue_alarm_sync#android"
    private const val HEADER_APP_KEY = "hue-application-key"

    fun builtInSunriseOption(): HueScene = HueScene(
        id = BUILTIN_SUNRISE_ID,
        name = BUILTIN_SUNRISE_NAME,
        groupId = null,
        isSmartScene = false,
        isBuiltIn = true
    )

    /**
     * Pairs with the Hue Bridge Pro over HTTPS (port 443) after the user presses the physical link button.
     * Captures the leaf certificate's SHA-256 fingerprint using a one-shot TOFU trust manager
     * that is discarded immediately after this call returns.
     *
     * POST https://<bridgeIp>/api  body: {"devicetype":"hue_alarm_sync#android","generateclientkey":false}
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
            .put("generateclientkey", false)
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
                    HueResult.Error("Press the physical link button on your Hue Bridge Pro, then tap Pair again.")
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
     * Loads rooms and zones via CLIP v2:
     *   GET https://<bridgeIp>/clip/v2/resource/room
     *   GET https://<bridgeIp>/clip/v2/resource/zone
     * Resolves each room/zone's `grouped_light` service `rid`.
     */
    fun fetchGroups(
        bridgeIp: String,
        appKey: String,
        pinnedCertSha256: String
    ): HueResult<List<HueGroup>> {
        val cleanIp = normalizeIp(bridgeIp)
        val sslContext = buildPinnedSslContext(pinnedCertSha256)
            ?: return HueResult.Error("No pinned certificate found. Please re-pair with your bridge.")

        val rooms = fetchClipV2Resources(cleanIp, sslContext, appKey, "/clip/v2/resource/room")
        if (rooms is HueResult.Error) return rooms

        val zones = fetchClipV2Resources(cleanIp, sslContext, appKey, "/clip/v2/resource/zone")
        if (zones is HueResult.Error) return zones

        val result = mutableListOf<HueGroup>()

        fun appendGroups(dataArray: JSONArray, displayType: String) {
            for (i in 0 until dataArray.length()) {
                val obj = dataArray.getJSONObject(i)
                val id = obj.optString("id", "")
                if (id.isBlank()) continue
                val name = obj.optJSONObject("metadata")?.optString("name", "$displayType $id")
                    ?: "$displayType $id"
                val groupedLightId = extractGroupedLightRid(obj.optJSONArray("services"))
                result.add(
                    HueGroup(
                        id = id,
                        name = name,
                        type = displayType,
                        groupedLightId = groupedLightId
                    )
                )
            }
        }

        appendGroups((rooms as HueResult.Success).data, "Room")
        appendGroups((zones as HueResult.Success).data, "Zone")

        val sorted = result.sortedWith(
            compareBy<HueGroup> { if (it.type == "Room") 0 else 1 }
                .thenBy { it.name.lowercase() }
        )
        return HueResult.Success(sorted)
    }

    /**
     * Loads scenes via CLIP v2:
     *   GET https://<bridgeIp>/clip/v2/resource/scene
     *   GET https://<bridgeIp>/clip/v2/resource/smart_scene (optional; ignored if unsupported)
     * Filters by `group.rid == groupId` and appends the built-in fade fallback.
     */
    fun fetchScenesForGroup(
        bridgeIp: String,
        appKey: String,
        pinnedCertSha256: String,
        groupId: String
    ): HueResult<List<HueScene>> {
        val cleanIp = normalizeIp(bridgeIp)
        val sslContext = buildPinnedSslContext(pinnedCertSha256)
            ?: return HueResult.Error("No pinned certificate found. Please re-pair with your bridge.")

        val scenesResp = fetchClipV2Resources(cleanIp, sslContext, appKey, "/clip/v2/resource/scene")
        if (scenesResp is HueResult.Error) return scenesResp

        val collected = mutableListOf<HueScene>()

        fun appendScenes(dataArray: JSONArray, isSmart: Boolean) {
            for (i in 0 until dataArray.length()) {
                val obj = dataArray.getJSONObject(i)
                val id = obj.optString("id", "")
                if (id.isBlank()) continue
                val groupRid = obj.optJSONObject("group")?.optString("rid", "") ?: ""
                if (groupId.isNotBlank() && groupRid != groupId) continue
                val name = obj.optJSONObject("metadata")?.optString("name", "Scene $id")
                    ?: "Scene $id"
                collected.add(
                    HueScene(
                        id = id,
                        name = name,
                        groupId = groupRid.ifBlank { null },
                        isSmartScene = isSmart
                    )
                )
            }
        }

        appendScenes((scenesResp as HueResult.Success).data, isSmart = false)

        // Optionally include smart scenes (e.g., 24h Natural Light) if supported by this bridge.
        val smartResp = fetchClipV2Resources(cleanIp, sslContext, appKey, "/clip/v2/resource/smart_scene")
        if (smartResp is HueResult.Success) {
            appendScenes(smartResp.data, isSmart = true)
        }

        val sorted = collected.sortedWith(
            compareBy<HueScene> {
                if (it.name.equals("Sunrise", ignoreCase = true)) 0 else 1
            }.thenBy { it.name.lowercase() }
        )

        return HueResult.Success(sorted + builtInSunriseOption())
    }

    /**
     * Triggers either a selected CLIP v2 scene/smart_scene or the built-in grouped_light fade.
     */
    fun triggerSequence(
        bridgeIp: String,
        appKey: String,
        pinnedCertSha256: String,
        groupedLightId: String,
        sceneId: String,
        isSmartScene: Boolean,
        durationMs: Long
    ): HueResult<Unit> {
        return if (sceneId.isBlank() || sceneId == BUILTIN_SUNRISE_ID) {
            runBuiltInSunrise(bridgeIp, appKey, pinnedCertSha256, groupedLightId, durationMs)
        } else {
            activateScene(bridgeIp, appKey, pinnedCertSha256, sceneId, isSmartScene, durationMs)
        }
    }

    /**
     * Activates a CLIP v2 scene:
     *   PUT /clip/v2/resource/scene/<scene-uuid>  {"recall":{"action":"active","duration":<ms>}}
     * Or a CLIP v2 smart_scene:
     *   PUT /clip/v2/resource/smart_scene/<uuid>  {"recall":{"action":"activate"}}
     */
    fun activateScene(
        bridgeIp: String,
        appKey: String,
        pinnedCertSha256: String,
        sceneId: String,
        isSmartScene: Boolean,
        durationMs: Long
    ): HueResult<Unit> {
        val cleanIp = normalizeIp(bridgeIp)
        val sslContext = buildPinnedSslContext(pinnedCertSha256)
            ?: return HueResult.Error("No pinned certificate found. Please re-pair with your bridge.")

        val path = if (isSmartScene) {
            "/clip/v2/resource/smart_scene/$sceneId"
        } else {
            "/clip/v2/resource/scene/$sceneId"
        }

        val recallObj = if (isSmartScene) {
            JSONObject().put("action", "activate")
        } else {
            JSONObject()
                .put("action", "active")
                .put("duration", durationMs.coerceAtLeast(0L))
        }

        val payload = JSONObject().put("recall", recallObj).toString()

        val outcome = executeHttps(
            method = "PUT",
            urlString = "https://$cleanIp$path",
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
     * Fallback built-in sunrise fade via CLIP v2 grouped_light:
     * 1) Immediate low warm white (brightness: 1.0, mirek: 500, duration: 0)
     * 2) Pause ~1 second
     * 3) Target bright daylight (brightness: 100.0, mirek: 250, duration: <durationMs>)
     */
    fun runBuiltInSunrise(
        bridgeIp: String,
        appKey: String,
        pinnedCertSha256: String,
        groupedLightId: String,
        durationMs: Long
    ): HueResult<Unit> {
        if (groupedLightId.isBlank()) {
            return HueResult.Error("Selected room has no grouped_light service UUID.")
        }
        val cleanIp = normalizeIp(bridgeIp)
        val sslContext = buildPinnedSslContext(pinnedCertSha256)
            ?: return HueResult.Error("No pinned certificate found. Please re-pair with your bridge.")

        val url = "https://$cleanIp/clip/v2/resource/grouped_light/$groupedLightId"

        val initPayload = JSONObject()
            .put("on", JSONObject().put("on", true))
            .put("dimming", JSONObject().put("brightness", 1.0))
            .put("color_temperature", JSONObject().put("mirek", 500))
            .put("dynamics", JSONObject().put("duration", 0))
            .toString()

        val initOutcome = executeHttps(
            method = "PUT",
            urlString = url,
            hostForVerifier = cleanIp,
            sslContext = sslContext,
            appKey = appKey,
            jsonBody = initPayload
        )
        val initBody = when (initOutcome) {
            is HttpOutcome.Ok -> initOutcome.body
            is HttpOutcome.Fail -> return HueResult.Error(initOutcome.message)
        }
        parseClipV2Errors(initBody)?.let { return HueResult.Error(it) }

        try {
            Thread.sleep(1000L)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return HueResult.Error("Sunrise interrupted before ramp.")
        }

        val rampPayload = JSONObject()
            .put("on", JSONObject().put("on", true))
            .put("dimming", JSONObject().put("brightness", 100.0))
            .put("color_temperature", JSONObject().put("mirek", 250))
            .put("dynamics", JSONObject().put("duration", durationMs.coerceAtLeast(0L)))
            .toString()

        val rampOutcome = executeHttps(
            method = "PUT",
            urlString = url,
            hostForVerifier = cleanIp,
            sslContext = sslContext,
            appKey = appKey,
            jsonBody = rampPayload
        )
        val rampBody = when (rampOutcome) {
            is HttpOutcome.Ok -> rampOutcome.body
            is HttpOutcome.Fail -> return HueResult.Error(rampOutcome.message)
        }
        parseClipV2Errors(rampBody)?.let { return HueResult.Error(it) }

        return HueResult.Success(Unit)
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

    /**
     * CLIP v2 returns an `errors` array even on HTTP 200 / 207 multi-status responses.
     */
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

    /**
     * Builds a strict TLS context that accepts ONLY a server whose leaf certificate
     * matches the exact SHA-256 fingerprint captured during TOFU pairing.
     */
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

    private fun executeHttps(
        method: String,
        urlString: String,
        hostForVerifier: String,
        sslContext: SSLContext,
        appKey: String?,
        jsonBody: String?
    ): HttpOutcome {
        var conn: HttpsURLConnection? = null
        return try {
            val url = URL(urlString)
            conn = (url.openConnection() as HttpsURLConnection).apply {
                sslSocketFactory = sslContext.socketFactory
                // Bridge Pro's self-signed cert uses its bridge ID rather than LAN IP as CN/SAN;
                // authenticity is enforced by exact leaf-certificate SHA-256 pinning above.
                hostnameVerifier = HostnameVerifier { hostname, _ ->
                    hostname.equals(hostForVerifier, ignoreCase = true)
                }
                requestMethod = method
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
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
                // Covers both HTTP 200 OK and 207 Multi-Status; caller checks CLIP v2 `errors` array.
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
