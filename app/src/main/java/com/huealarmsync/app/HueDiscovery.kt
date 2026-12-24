package com.huealarmsync.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.URL
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

data class DiscoveredBridge(
    val ip: String,
    val name: String,
    val bridgeId: String = "",
    val source: String // "mDNS" or "meethue.com"
)

/**
 * Discovers Philips Hue Bridges (v2 and Bridge Pro / BSB003) using:
 * 1. Local LAN mDNS / DNS-SD (`_hue._tcp.`) via Android `NsdManager`
 * 2. Official Philips Hue discovery endpoint (`https://discovery.meethue.com/`)
 */
object HueDiscovery {

    private const val HUE_MDNS_TYPE = "_hue._tcp."
    private const val MDNS_SCAN_DURATION_MS = 3_500L
    private const val CLOUD_DISCOVERY_URL = "https://discovery.meethue.com/"

    /**
     * Direct, non-terminating executor for `NsdManager.ServiceInfoCallback`.
     * `NsdManager` dispatches on its own background HandlerThread; avoiding a shut-down
     * `ExecutorService` prevents fatal `RejectedExecutionException` when asynchronous
     * `onServiceUpdated` / `onServiceInfoCallbackUnregistered` callbacks arrive after teardown.
     */
    private val safeNsdExecutor = Executor { command ->
        try {
            command.run()
        } catch (_: Throwable) {
        }
    }

    fun hasLocalNetworkPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 37) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_LOCAL_NETWORK
        ) == PackageManager.PERMISSION_GRANTED
    }

    suspend fun discoverBridges(
        context: Context,
        includeMdns: Boolean = hasLocalNetworkPermission(context)
    ): List<DiscoveredBridge> = coroutineScope {
        val mdnsJob = if (includeMdns) {
            async(Dispatchers.IO) { discoverViaMdns(context.applicationContext) }
        } else {
            null
        }
        val cloudJob = async(Dispatchers.IO) { discoverViaCloud() }

        val combined = LinkedHashMap<String, DiscoveredBridge>()
        // Prefer local mDNS entries first (fresher LAN IP + friendly name)
        mdnsJob?.await()?.forEach { bridge ->
            combined[bridge.ip] = bridge
        }
        cloudJob.await().forEach { bridge ->
            val existing = combined[bridge.ip]
            if (existing == null) {
                combined[bridge.ip] = bridge
            } else if (existing.bridgeId.isBlank() && bridge.bridgeId.isNotBlank()) {
                combined[bridge.ip] = existing.copy(bridgeId = bridge.bridgeId)
            }
        }
        combined.values.toList()
    }

    private suspend fun discoverViaMdns(context: Context): List<DiscoveredBridge> =
        withContext(Dispatchers.IO) {
            val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
                ?: return@withContext emptyList()

            val found = ConcurrentHashMap<String, DiscoveredBridge>()
            val isStopped = AtomicBoolean(false)
            val registeredCallbacks = Collections.synchronizedList(mutableListOf<Any>())

            val discoveryListener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(regType: String) = Unit
                override fun onDiscoveryStopped(serviceType: String) = Unit
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
                override fun onServiceLost(serviceInfo: NsdServiceInfo) = Unit

                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    if (isStopped.get()) return
                    try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                            val callback = object : NsdManager.ServiceInfoCallback {
                                override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) = Unit
                                override fun onServiceLost() = Unit
                                override fun onServiceInfoCallbackUnregistered() = Unit

                                override fun onServiceUpdated(info: NsdServiceInfo) {
                                    try {
                                        val ipv4 = info.hostAddresses
                                            ?.filterIsInstance<Inet4Address>()
                                            ?.firstOrNull { !it.isLoopbackAddress }
                                            ?.hostAddress
                                        if (!ipv4.isNullOrBlank()) {
                                            val bridgeId = info.attributes?.get("bridgeid")?.let {
                                                String(it, Charsets.UTF_8)
                                            } ?: ""
                                            val serviceName = info.serviceName?.takeIf { it.isNotBlank() }
                                                ?: "Hue Bridge"
                                            found[ipv4] = DiscoveredBridge(
                                                ip = ipv4,
                                                name = serviceName,
                                                bridgeId = bridgeId,
                                                source = "mDNS"
                                            )
                                        }
                                    } catch (_: Throwable) {
                                    }
                                }
                            }
                            if (!isStopped.get()) {
                                nsdManager.registerServiceInfoCallback(serviceInfo, safeNsdExecutor, callback)
                                registeredCallbacks.add(callback)
                            }
                        } else {
                            @Suppress("DEPRECATION")
                            nsdManager.resolveService(
                                serviceInfo,
                                object : NsdManager.ResolveListener {
                                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = Unit
                                    override fun onServiceResolved(info: NsdServiceInfo) {
                                        try {
                                            @Suppress("DEPRECATION")
                                            val host = info.host
                                            val ipv4 = (host as? Inet4Address)?.hostAddress
                                            if (!ipv4.isNullOrBlank()) {
                                                val bridgeId = info.attributes?.get("bridgeid")?.let {
                                                    String(it, Charsets.UTF_8)
                                                } ?: ""
                                                val serviceName = info.serviceName?.takeIf { it.isNotBlank() }
                                                    ?: "Hue Bridge"
                                                found[ipv4] = DiscoveredBridge(
                                                    ip = ipv4,
                                                    name = serviceName,
                                                    bridgeId = bridgeId,
                                                    source = "mDNS"
                                                )
                                            }
                                        } catch (_: Throwable) {
                                        }
                                    }
                                }
                            )
                        }
                    } catch (_: Throwable) {
                    }
                }
            }

            var discoveryStarted = false
            try {
                nsdManager.discoverServices(HUE_MDNS_TYPE, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
                discoveryStarted = true
                delay(MDNS_SCAN_DURATION_MS)
            } catch (_: Throwable) {
            } finally {
                isStopped.set(true)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val callbacksSnapshot = synchronized(registeredCallbacks) {
                        registeredCallbacks.toList().also { registeredCallbacks.clear() }
                    }
                    callbacksSnapshot.forEach { cb ->
                        try {
                            nsdManager.unregisterServiceInfoCallback(cb as NsdManager.ServiceInfoCallback)
                        } catch (_: Throwable) {
                        }
                    }
                }
                if (discoveryStarted) {
                    try {
                        nsdManager.stopServiceDiscovery(discoveryListener)
                    } catch (_: Throwable) {
                    }
                }
            }

            found.values.toList()
        }

    private fun discoverViaCloud(): List<DiscoveredBridge> {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(CLOUD_DISCOVERY_URL)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5_000
                readTimeout = 5_000
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode !in 200..299) return emptyList()
            val body = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use {
                it.readText()
            }
            val arr = JSONArray(body)
            val results = mutableListOf<DiscoveredBridge>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val ip = obj.optString("internalipaddress", "").trim()
                val id = obj.optString("id", "").trim()
                if (ip.isNotBlank()) {
                    results.add(
                        DiscoveredBridge(
                            ip = ip,
                            name = if (id.isNotBlank()) "Hue Bridge (${id.takeLast(6).uppercase()})" else "Hue Bridge",
                            bridgeId = id,
                            source = "meethue.com"
                        )
                    )
                }
            }
            results
        } catch (_: Throwable) {
            emptyList()
        } finally {
            conn?.disconnect()
        }
    }
}
