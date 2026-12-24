package com.huealarmsync.app

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

class MainActivity : ComponentActivity() {

    private var refreshTick by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        HueClient.init(applicationContext)
        enableEdgeToEdge()
        setContent {
            HueAlarmSyncTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    HueAlarmScreen(refreshTick = refreshTick)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshTick++
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HueAlarmScreen(refreshTick: Int) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val scope = rememberCoroutineScope()

    var syncEnabled by remember { mutableStateOf(prefs.syncEnabled) }
    var liveAlarmSyncEnabled by remember { mutableStateOf(prefs.liveAlarmSyncEnabled) }
    var dailySyncEnabled by remember { mutableStateOf(prefs.dailySyncEnabled) }
    var dailySyncHour by remember { mutableIntStateOf(prefs.dailySyncHour) }
    var dailySyncMinute by remember { mutableIntStateOf(prefs.dailySyncMinute) }

    var bridgeIp by remember { mutableStateOf(prefs.bridgeIp) }
    var bridgeName by remember { mutableStateOf(prefs.bridgeName) }
    var pinnedCertSha256 by remember { mutableStateOf(prefs.bridgeCertSha256) }
    var isPaired by remember { mutableStateOf(prefs.isPaired) }

    var groups by remember { mutableStateOf<List<HueGroup>>(emptyList()) }
    var lights by remember { mutableStateOf<List<HueLight>>(emptyList()) }
    var automations by remember { mutableStateOf<List<HueAutomation>>(emptyList()) }
    var selectedAutomationId by remember { mutableStateOf(prefs.selectedAutomationId) }
    var automationMenuExpanded by remember { mutableStateOf(false) }

    var isCreatingNew by remember { mutableStateOf(false) }
    var savedDraft by remember {
        mutableStateOf(
            WakeUpAutomationDraft(
                startOffsetMinutes = prefs.startOffsetMinutes,
                fadeDurationMinutes = prefs.cachedFadeDurationMinutes
            )
        )
    }
    var editedDraft by remember { mutableStateOf(savedDraft) }

    var showConfigScreen by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf("") }
    var pairingFeedback by remember { mutableStateOf("") }
    var isBusy by remember { mutableStateOf(false) }
    var isTestingStyle by remember { mutableStateOf(false) }
    var isDiscovering by remember { mutableStateOf(false) }
    var discoveredBridges by remember { mutableStateOf<List<DiscoveredBridge>>(emptyList()) }
    var localNetworkGranted by remember { mutableStateOf(HueDiscovery.hasLocalNetworkPermission(context)) }
    var pendingLocalNetworkAction by remember { mutableStateOf<String?>(null) }

    var nextAlarmMs by remember { mutableStateOf<Long?>(null) }
    var lastStatus by remember { mutableStateOf(prefs.lastStatus) }
    var lastSyncTs by remember { mutableLongStateOf(prefs.lastSyncTimestampMs) }
    var lastSyncedBridgeTime by remember { mutableStateOf(prefs.lastSyncedBridgeTime) }

    val dateTimeFormatter = remember { DateTimeFormatter.ofPattern("EEE, MMM d · HH:mm") }
    val shortTimeFormatter = remember { DateTimeFormatter.ofPattern("HH:mm") }
    val zone = remember { ZoneId.systemDefault() }

    val selectedAutomation = remember(automations, selectedAutomationId) {
        automations.firstOrNull { it.id == selectedAutomationId }
    }

    val hasUnsavedChanges = editedDraft != savedDraft

    fun refreshLocalState() {
        localNetworkGranted = HueDiscovery.hasLocalNetworkPermission(context)
        nextAlarmMs = AlarmScheduler.getNextSystemAlarmTimeMs(context)
        lastStatus = prefs.lastStatus
        lastSyncTs = prefs.lastSyncTimestampMs
        lastSyncedBridgeTime = prefs.lastSyncedBridgeTime
    }

    fun selectExistingAutomation(automation: HueAutomation) {
        isCreatingNew = false
        selectedAutomationId = automation.id
        prefs.selectedAutomationId = automation.id
        prefs.selectedAutomationName = automation.name
        prefs.cachedFadeDurationMinutes = automation.fadeDurationMinutes
        val draft = WakeUpAutomationDraft.fromAutomation(
            automation = automation,
            startOffsetMinutes = prefs.startOffsetMinutes
        )
        savedDraft = draft
        editedDraft = draft
        feedback = ""
    }

    fun startNewAutomationDraft() {
        isCreatingNew = true
        val defaultTargets = selectedAutomation?.targets?.takeIf { it.isNotEmpty() }
            ?: groups.firstOrNull()?.let { firstGroup ->
                listOf(HueAutomationTarget(groupId = firstGroup.id, groupRtype = firstGroup.rtype))
            }
            ?: emptyList()
        val blank = WakeUpAutomationDraft(
            name = DEFAULT_AUTOMATION_NAME,
            recurrenceDays = Prefs.DEFAULT_WORKDAYS,
            startOffsetMinutes = prefs.startOffsetMinutes.coerceIn(0, 60),
            fadeDurationMinutes = 30,
            targets = defaultTargets,
            style = WakeUpStyle.SUNRISE,
            maxBrightnessPercent = 50,
            turnLightsOffMinutes = null
        )
        savedDraft = blank
        editedDraft = blank
        feedback = ""
    }

    fun testCurrentStyle() {
        if (!prefs.isPaired || isTestingStyle) return
        val groupMap = groups.associateBy { it.id }
        val targetLightIds = editedDraft.targets.flatMap { target ->
            if (target.itemIds.isNotEmpty()) {
                target.itemIds
            } else {
                groupMap[target.groupId]?.lightIds.orEmpty()
            }
        }.distinct()

        if (targetLightIds.isEmpty()) {
            feedback = "Select at least one room or light to test."
            return
        }

        val testStyle = editedDraft.style
        val testMaxBri = editedDraft.maxBrightnessPercent
        scope.launch {
            isTestingStyle = true
            feedback = "Testing ${testStyle.label} (10s, max $testMaxBri%)…"
            val result = HueClient.testStyleSequence(
                bridgeIp = prefs.bridgeIp,
                appKey = prefs.bridgeAppKey,
                pinnedCertSha256 = prefs.bridgeCertSha256,
                lightIds = targetLightIds,
                style = testStyle,
                maxBrightnessPercent = testMaxBri
            )
            isTestingStyle = false
            feedback = when (result) {
                is HueResult.Success -> "Style test finished — lights restored."
                is HueResult.Error -> result.message
            }
        }
    }

    fun loadBridgeData(preferredAutomationId: String? = null) {
        if (!prefs.isPaired) return
        scope.launch {
            isBusy = true
            val scriptResult = withContext(Dispatchers.IO) {
                HueClient.fetchWakeUpScriptId(
                    bridgeIp = prefs.bridgeIp,
                    appKey = prefs.bridgeAppKey,
                    pinnedCertSha256 = prefs.bridgeCertSha256
                )
            }
            val scriptId = when (scriptResult) {
                is HueResult.Success -> {
                    prefs.wakeUpScriptId = scriptResult.data
                    scriptResult.data
                }
                is HueResult.Error -> prefs.wakeUpScriptId
            }

            val topologyResult = withContext(Dispatchers.IO) {
                HueClient.fetchTopology(
                    bridgeIp = prefs.bridgeIp,
                    appKey = prefs.bridgeAppKey,
                    pinnedCertSha256 = prefs.bridgeCertSha256
                )
            }
            if (topologyResult is HueResult.Success) {
                groups = topologyResult.data.first
                lights = topologyResult.data.second
            }

            val automationsResult = withContext(Dispatchers.IO) {
                HueClient.fetchAutomations(
                    bridgeIp = prefs.bridgeIp,
                    appKey = prefs.bridgeAppKey,
                    pinnedCertSha256 = prefs.bridgeCertSha256,
                    wakeUpScriptId = scriptId
                )
            }
            isBusy = false

            when (automationsResult) {
                is HueResult.Success -> {
                    val list = automationsResult.data
                    automations = list
                    val targetId = preferredAutomationId ?: selectedAutomationId
                    val match = list.firstOrNull { it.id == targetId } ?: list.firstOrNull()
                    if (match != null) {
                        selectExistingAutomation(match)
                        val msg = "Loaded ${list.size} bridge automation(s)."
                        feedback = msg
                        pairingFeedback = msg
                    } else {
                        startNewAutomationDraft()
                        val msg = "No automations found on bridge. Configure and tap Create."
                        feedback = msg
                        pairingFeedback = msg
                    }
                }
                is HueResult.Error -> {
                    feedback = automationsResult.message
                    pairingFeedback = automationsResult.message
                }
            }
            refreshLocalState()
        }
    }

    fun triggerTimeSync(source: String, requireSyncEnabled: Boolean = false) {
        scope.launch {
            isBusy = true
            val result = withContext(Dispatchers.IO) {
                AlarmScheduler.syncAlarmTimeToBridge(
                    context = context,
                    source = source,
                    requireSyncEnabled = requireSyncEnabled
                )
            }
            isBusy = false
            feedback = when (result) {
                is HueResult.Success -> result.data
                is HueResult.Error -> result.message
            }
            refreshLocalState()
        }
    }

    fun applyOrCreateAutomation() {
        if (!prefs.isPaired) return
        scope.launch {
            isBusy = true
            val currentAlarmMs = AlarmScheduler.getNextSystemAlarmTimeMs(context)
            val computedWindow = currentAlarmMs?.let {
                AlarmScheduler.computeWindow(
                    alarmTimeMs = it,
                    startOffsetMinutes = editedDraft.startOffsetMinutes,
                    fadeDurationMinutes = editedDraft.fadeDurationMinutes,
                    zone = zone
                )
            }

            if (isCreatingNew) {
                val targetHour = computedWindow?.targetEndTime?.hour ?: 7
                val targetMinute = computedWindow?.targetEndTime?.minute ?: 0
                val createResult = withContext(Dispatchers.IO) {
                    HueClient.createAutomation(
                        bridgeIp = prefs.bridgeIp,
                        appKey = prefs.bridgeAppKey,
                        pinnedCertSha256 = prefs.bridgeCertSha256,
                        scriptId = prefs.wakeUpScriptId,
                        draft = editedDraft,
                        targetHour = targetHour,
                        targetMinute = targetMinute
                    )
                }
                isBusy = false
                when (createResult) {
                    is HueResult.Success -> {
                        val newId = createResult.data
                        prefs.startOffsetMinutes = editedDraft.startOffsetMinutes
                        prefs.cachedFadeDurationMinutes = editedDraft.fadeDurationMinutes
                        prefs.selectedAutomationId = newId
                        prefs.selectedAutomationName = editedDraft.name
                        if (computedWindow != null) {
                            prefs.lastSyncedBridgeTime = computedWindow.targetEndTime.format(shortTimeFormatter)
                            prefs.lastSyncTimestampMs = System.currentTimeMillis()
                        }
                        prefs.lastStatus = "Created '${editedDraft.name}' on bridge"
                        feedback = "Created '${editedDraft.name}' on Hue Bridge."
                        loadBridgeData(preferredAutomationId = newId)
                    }
                    is HueResult.Error -> {
                        feedback = createResult.message
                    }
                }
            } else {
                val existing = selectedAutomation
                if (existing == null) {
                    isBusy = false
                    feedback = "No automation selected to update."
                    return@launch
                }
                val updateResult = withContext(Dispatchers.IO) {
                    HueClient.updateAutomation(
                        bridgeIp = prefs.bridgeIp,
                        appKey = prefs.bridgeAppKey,
                        pinnedCertSha256 = prefs.bridgeCertSha256,
                        existing = existing,
                        draft = editedDraft,
                        targetHour = computedWindow?.targetEndTime?.hour,
                        targetMinute = computedWindow?.targetEndTime?.minute
                    )
                }
                isBusy = false
                when (updateResult) {
                    is HueResult.Success -> {
                        prefs.startOffsetMinutes = editedDraft.startOffsetMinutes
                        prefs.cachedFadeDurationMinutes = editedDraft.fadeDurationMinutes
                        prefs.selectedAutomationName = editedDraft.name
                        if (computedWindow != null) {
                            prefs.lastSyncedBridgeTime = computedWindow.targetEndTime.format(shortTimeFormatter)
                            prefs.lastSyncTimestampMs = System.currentTimeMillis()
                        }
                        prefs.lastStatus = "Applied settings to '${editedDraft.name}'"
                        feedback = "Saved settings to Hue Bridge."
                        loadBridgeData(preferredAutomationId = existing.id)
                    }
                    is HueResult.Error -> {
                        feedback = updateResult.message
                    }
                }
            }
            refreshLocalState()
        }
    }

    LaunchedEffect(refreshTick) {
        refreshLocalState()
        if (prefs.isPaired && automations.isEmpty() && !isCreatingNew) {
            loadBridgeData()
        }
    }

    fun openAppSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun startPairWithBridge() {
        prefs.bridgeIp = bridgeIp
        scope.launch {
            isBusy = true
            pairingFeedback = "Pairing via HTTPS & pinning bridge certificate…"
            val result = withContext(Dispatchers.IO) {
                HueClient.pair(prefs.bridgeIp)
            }
            isBusy = false
            when (result) {
                is HueResult.Success -> {
                    prefs.bridgeAppKey = result.data.appKey
                    prefs.bridgeCertSha256 = result.data.certSha256
                    pinnedCertSha256 = result.data.certSha256
                    isPaired = true
                    pairingFeedback = "Paired & certificate pinned! Loading automations…"
                    loadBridgeData()
                }
                is HueResult.Error -> {
                    pairingFeedback = result.message
                }
            }
        }
    }

    fun discoverBridges() {
        scope.launch {
            isDiscovering = true
            val canUseMdns = HueDiscovery.hasLocalNetworkPermission(context)
            pairingFeedback = if (canUseMdns) {
                "Searching local network & Hue discovery service…"
            } else {
                "Searching Hue discovery service…"
            }
            val found = HueDiscovery.discoverBridges(context, includeMdns = canUseMdns)
            isDiscovering = false
            discoveredBridges = found
            when {
                found.isEmpty() -> {
                    pairingFeedback = if (!canUseMdns) {
                        "Grant Local Network permission above so HueAlarmSync can scan your Wi-Fi for your Hue Bridge."
                    } else {
                        "No Hue Bridge found automatically. Check your Wi-Fi (disable VPN if active) or enter the Bridge IP from the Hue app (Settings → Hue Bridges → ⓘ)."
                    }
                }
                found.size == 1 -> {
                    val only = found.first()
                    bridgeIp = only.ip
                    prefs.bridgeIp = only.ip
                    val label = "${only.name} · ${only.source}"
                    bridgeName = label
                    prefs.bridgeName = label
                    pairingFeedback = "Found ${only.name} at ${only.ip}. Press the link button on your bridge, then tap Pair."
                }
                else -> {
                    if (bridgeIp.isBlank()) {
                        val first = found.first()
                        bridgeIp = first.ip
                        prefs.bridgeIp = first.ip
                        val label = "${first.name} · ${first.source}"
                        bridgeName = label
                        prefs.bridgeName = label
                    }
                    pairingFeedback = "Found ${found.size} Hue Bridges. Choose yours from Bridge IP, press its link button, then tap Pair."
                }
            }
        }
    }

    val localNetworkPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        localNetworkGranted = granted || HueDiscovery.hasLocalNetworkPermission(context)
        val pending = pendingLocalNetworkAction
        pendingLocalNetworkAction = null
        if (localNetworkGranted) {
            when (pending) {
                "discover" -> discoverBridges()
                "pair" -> startPairWithBridge()
            }
        } else {
            pairingFeedback = "Local Network permission was denied. Enable Nearby devices / Local Network in App Settings to connect to your Hue Bridge."
            if (pending == "discover") {
                discoverBridges()
            }
        }
    }

    fun requestLocalNetworkPermission(thenAction: String? = null) {
        if (Build.VERSION.SDK_INT < 37 || HueDiscovery.hasLocalNetworkPermission(context)) {
            localNetworkGranted = true
            when (thenAction) {
                "discover" -> discoverBridges()
                "pair" -> startPairWithBridge()
            }
            return
        }
        pendingLocalNetworkAction = thenAction
        localNetworkPermissionLauncher.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
    }

    if (showConfigScreen) {
        BridgeConfigScreen(
            bridgeIp = bridgeIp,
            bridgeName = bridgeName,
            pinnedCertSha256 = pinnedCertSha256,
            isPaired = isPaired,
            isBusy = isBusy,
            isDiscovering = isDiscovering,
            localNetworkGranted = localNetworkGranted,
            discoveredBridges = discoveredBridges,
            feedback = pairingFeedback,
            liveAlarmSyncEnabled = liveAlarmSyncEnabled,
            dailySyncEnabled = dailySyncEnabled,
            dailySyncHour = dailySyncHour,
            dailySyncMinute = dailySyncMinute,
            onBridgeIpChange = {
                bridgeIp = it
                prefs.bridgeIp = it
                val matched = discoveredBridges.firstOrNull { b -> b.ip == it.trim() }
                if (matched != null) {
                    val label = "${matched.name} · ${matched.source}"
                    bridgeName = label
                    prefs.bridgeName = label
                } else if (!isPaired) {
                    bridgeName = ""
                    prefs.bridgeName = ""
                }
            },
            onRequestLocalNetworkPermission = { requestLocalNetworkPermission() },
            onOpenAppSettings = { openAppSettings() },
            onDiscoverClick = {
                if (!HueDiscovery.hasLocalNetworkPermission(context)) {
                    requestLocalNetworkPermission(thenAction = "discover")
                } else {
                    discoverBridges()
                }
            },
            onSelectDiscoveredBridge = { selected ->
                bridgeIp = selected.ip
                prefs.bridgeIp = selected.ip
                val label = "${selected.name} · ${selected.source}"
                bridgeName = label
                prefs.bridgeName = label
                pairingFeedback = "Selected ${selected.ip}. Press the physical link button on your bridge, then tap Pair."
            },
            onPairClick = {
                if (!HueDiscovery.hasLocalNetworkPermission(context)) {
                    requestLocalNetworkPermission(thenAction = "pair")
                } else {
                    startPairWithBridge()
                }
            },
            onReloadBridgeDataClick = { loadBridgeData() },
            onResetPinClick = {
                prefs.clearPairing()
                isPaired = false
                bridgeName = ""
                pinnedCertSha256 = ""
                groups = emptyList()
                lights = emptyList()
                automations = emptyList()
                selectedAutomationId = ""
                isCreatingNew = false
                pairingFeedback = "Pin & pairing cleared. Press link button on bridge and tap Pair."
                AlarmScheduler.updateDailySchedule(context)
                refreshLocalState()
            },
            onLiveAlarmSyncChange = { checked ->
                liveAlarmSyncEnabled = checked
                prefs.liveAlarmSyncEnabled = checked
                AlarmScheduler.updateDailySchedule(context)
            },
            onDailySyncChange = { checked ->
                dailySyncEnabled = checked
                prefs.dailySyncEnabled = checked
                AlarmScheduler.updateDailySchedule(context)
            },
            onDailySyncTimeChange = { hour, minute ->
                dailySyncHour = hour
                dailySyncMinute = minute
                prefs.dailySyncHour = hour
                prefs.dailySyncMinute = minute
                AlarmScheduler.updateDailySchedule(context)
            },
            onBack = { showConfigScreen = false }
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header with Logo, Title, and Configuration Cog
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_hue_alarm_logo),
                        contentDescription = "HueAlarmSync logo",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .width(56.dp)
                            .height(38.dp)
                    )
                    Text(
                        text = "HueAlarmSync",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                IconButton(
                    onClick = { showConfigScreen = true },
                    modifier = Modifier.testTag("bridge_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = stringResource(R.string.bridge_settings_cd),
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            // Missing Local Network permission banner at TOP (Android 17+)
            if (!localNetworkGranted) {
                LocalNetworkPermissionBanner(
                    onAllowClick = { requestLocalNetworkPermission() },
                    onOpenSettingsClick = { openAppSettings() }
                )
            }

            // Bridge Status Band (before Enable Alarm Sync)
            if (!isPaired) {
                Surface(
                    onClick = { showConfigScreen = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pair_with_bridge_banner"),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Link,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.pair_with_bridge),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = stringResource(R.string.pair_with_bridge_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            } else {
                Surface(
                    onClick = { showConfigScreen = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("bridge_connected_banner"),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.bridge_connected_format, bridgeIp),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = stringResource(R.string.bridge_connected_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            // 1. Enable Alarm Sync Toggle
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.enable_alarm_sync),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (syncEnabled) {
                                "Syncs phone alarm time to Hue Bridge"
                            } else {
                                "Paused"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = syncEnabled,
                        onCheckedChange = { enabled ->
                            syncEnabled = enabled
                            prefs.syncEnabled = enabled
                            AlarmScheduler.updateDailySchedule(context)
                            if (enabled && isPaired && selectedAutomationId.isNotBlank() && !isCreatingNew) {
                                triggerTimeSync(source = "Enabled", requireSyncEnabled = true)
                            }
                        },
                        modifier = Modifier.testTag("enable_alarm_sync_switch")
                    )
                }
            }

            // 2. Tracked Alarm & Manual Time Sync Card (right after Enable Alarm Sync)
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Tracked Alarm",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    val alarmTime = nextAlarmMs
                    if (alarmTime == null) {
                        Text(
                            text = "Next phone alarm: None scheduled",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        val window = AlarmScheduler.computeWindow(
                            alarmTimeMs = alarmTime,
                            startOffsetMinutes = savedDraft.startOffsetMinutes,
                            fadeDurationMinutes = savedDraft.fadeDurationMinutes,
                            zone = zone
                        )
                        val dayName = window.alarmTime.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
                        val repeatDays = savedDraft.effectiveRecurrenceDays()
                        val isActiveDay = window.alarmTime.dayOfWeek.value in repeatDays

                        Text(
                            text = "Next phone alarm: ${window.alarmTime.format(dateTimeFormatter)}",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = if (isActiveDay) {
                                "Automation target: ${window.targetEndTime.format(shortTimeFormatter)} (starts at ${window.startTime.format(shortTimeFormatter)})"
                            } else {
                                "Day check: Skipped ($dayName is unchecked)"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isActiveDay) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.error
                            }
                        )
                    }

                    if (lastSyncedBridgeTime.isNotBlank()) {
                        Text(
                            text = "Last synced bridge time: $lastSyncedBridgeTime",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    val syncTimeText = if (lastSyncTs > 0L) {
                        Instant.ofEpochMilli(lastSyncTs).atZone(zone).format(dateTimeFormatter)
                    } else {
                        "Never"
                    }
                    Text(
                        text = "Last sync: $syncTimeText",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Status: $lastStatus",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    OutlinedButton(
                        enabled = isPaired && !isBusy && selectedAutomationId.isNotBlank() && !isCreatingNew,
                        onClick = { triggerTimeSync(source = "Manual sync", requireSyncEnabled = false) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sync_now_button")
                    ) {
                        Text(stringResource(R.string.sync_alarm_time_now))
                    }
                }
            }

            // 3. Automation Selector Row: "+" button on the LEFT + Automations Dropdown
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    enabled = isPaired && !isBusy && !isTestingStyle,
                    onClick = { startNewAutomationDraft() },
                    modifier = Modifier.testTag("create_new_automation_icon_button")
                ) {
                    Surface(
                        modifier = Modifier.size(40.dp),
                        shape = CircleShape,
                        color = if (isCreatingNew) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHighest
                        }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = stringResource(R.string.create_new_automation_cd),
                                tint = if (isCreatingNew) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                ExposedDropdownMenuBox(
                    expanded = automationMenuExpanded,
                    onExpandedChange = {
                        if (isPaired && automations.isNotEmpty()) {
                            automationMenuExpanded = !automationMenuExpanded
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    val dropdownValue = when {
                        !isPaired -> "Pair bridge to load automations"
                        isCreatingNew -> "${editedDraft.name.ifBlank { DEFAULT_AUTOMATION_NAME }} (New)"
                        selectedAutomation != null -> selectedAutomation.name
                        automations.isEmpty() -> "No automations found"
                        else -> "Select an automation…"
                    }
                    OutlinedTextField(
                        value = dropdownValue,
                        onValueChange = {},
                        readOnly = true,
                        enabled = isPaired,
                        label = { Text(stringResource(R.string.automation_dropdown_label)) },
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = automationMenuExpanded)
                        },
                        singleLine = true,
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                            .testTag("automation_selector_dropdown")
                    )
                    ExposedDropdownMenu(
                        expanded = automationMenuExpanded,
                        onDismissRequest = { automationMenuExpanded = false }
                    ) {
                        automations.forEach { auto ->
                            val timeLabel = "%02d:%02d".format(auto.hour, auto.minute)
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(
                                            text = auto.name,
                                            fontWeight = if (auto.id == selectedAutomationId && !isCreatingNew) {
                                                FontWeight.Bold
                                            } else {
                                                FontWeight.Normal
                                            }
                                        )
                                        Text(
                                            text = "Bridge time $timeLabel · ${auto.fadeDurationMinutes} min sequence",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                },
                                onClick = {
                                    automationMenuExpanded = false
                                    selectExistingAutomation(auto)
                                }
                            )
                        }
                    }
                }

                if (isPaired) {
                    IconButton(
                        enabled = !isBusy && !isTestingStyle,
                        onClick = { loadBridgeData() },
                        modifier = Modifier.testTag("refresh_automations_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.refresh_automations_cd),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            if (feedback.isNotBlank()) {
                Text(
                    text = feedback,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            // 4. Hue-style Automation Editor (Day of Week, Offset, Duration, Selected Lights, Style + Test, Max Brightness, Lights Off + Apply/Create)
            AutomationEditorSection(
                draft = editedDraft,
                isCreatingNew = isCreatingNew,
                hasUnsavedChanges = hasUnsavedChanges,
                isPaired = isPaired,
                isBusy = isBusy,
                isTestingStyle = isTestingStyle,
                groups = groups,
                lights = lights,
                nextAlarmMs = nextAlarmMs,
                onDraftChange = { editedDraft = it },
                onTestStyle = { testCurrentStyle() },
                onApplyOrCreate = { applyOrCreateAutomation() },
                onDiscardChanges = {
                    editedDraft = savedDraft
                    feedback = "Reverted unsaved changes."
                }
            )

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}
