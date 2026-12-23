package com.huealarmsync.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

class MainActivity : ComponentActivity() {

    private var refreshTick by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val darkTheme = isSystemInDarkTheme()
            val colorScheme = when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                    if (darkTheme) dynamicDarkColorScheme(this) else dynamicLightColorScheme(this)
                }
                darkTheme -> darkColorScheme()
                else -> lightColorScheme()
            }
            MaterialTheme(colorScheme = colorScheme) {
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

    var startOffsetText by remember { mutableStateOf(prefs.startOffsetMinutes.toString()) }
    var durationText by remember { mutableStateOf(prefs.durationMinutes.toString()) }
    var activeDays by remember { mutableStateOf(prefs.activeDays) }

    var bridgeIp by remember { mutableStateOf(prefs.bridgeIp) }
    var pinnedCertSha256 by remember { mutableStateOf(prefs.bridgeCertSha256) }
    var isPaired by remember { mutableStateOf(prefs.isPaired) }

    var groups by remember { mutableStateOf<List<HueGroup>>(emptyList()) }
    var selectedGroupId by remember { mutableStateOf(prefs.selectedGroupId) }
    var selectedGroupName by remember { mutableStateOf(prefs.selectedGroupName) }
    var roomMenuExpanded by remember { mutableStateOf(false) }

    var scenes by remember { mutableStateOf<List<HueScene>>(listOf(HueClient.builtInSunriseOption())) }
    var selectedSceneId by remember { mutableStateOf(prefs.selectedSceneId) }
    var selectedSceneName by remember { mutableStateOf(prefs.selectedSceneName) }
    var sceneMenuExpanded by remember { mutableStateOf(false) }

    var showBridgeConfig by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf("") }
    var pairingFeedback by remember { mutableStateOf("") }
    var isBusy by remember { mutableStateOf(false) }

    var nextAlarmMs by remember { mutableStateOf<Long?>(null) }
    var exactAlarmGranted by remember { mutableStateOf(true) }
    var ignoringBatteryOpt by remember { mutableStateOf(true) }
    var lastStatus by remember { mutableStateOf(prefs.lastStatus) }
    var lastSyncTs by remember { mutableLongStateOf(prefs.lastSyncTimestampMs) }

    val dateTimeFormatter = remember { DateTimeFormatter.ofPattern("EEE, MMM d · h:mm a") }
    val zone = remember { ZoneId.systemDefault() }

    val dayLabels = remember {
        listOf(
            DayOfWeek.MONDAY to "Mo",
            DayOfWeek.TUESDAY to "Tu",
            DayOfWeek.WEDNESDAY to "We",
            DayOfWeek.THURSDAY to "Th",
            DayOfWeek.FRIDAY to "Fr",
            DayOfWeek.SATURDAY to "Sa",
            DayOfWeek.SUNDAY to "Su"
        )
    }

    fun refreshSystemState() {
        nextAlarmMs = AlarmScheduler.getNextSystemAlarmTimeMs(context)
        exactAlarmGranted = AlarmScheduler.canScheduleExactAlarms(context)
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        ignoringBatteryOpt = pm.isIgnoringBatteryOptimizations(context.packageName)
        lastStatus = prefs.lastStatus
        lastSyncTs = prefs.lastSyncTimestampMs
    }

    fun applyTimingAndReschedule(source: String) {
        AlarmScheduler.rescheduleAll(context, source = source)
        refreshSystemState()
    }

    fun loadScenes(groupId: String, autoSelectDefault: Boolean) {
        if (!prefs.isPaired) return
        scope.launch {
            isBusy = true
            val result = withContext(Dispatchers.IO) {
                HueClient.fetchScenesForGroup(
                    bridgeIp = prefs.bridgeIp,
                    appKey = prefs.bridgeAppKey,
                    pinnedCertSha256 = prefs.bridgeCertSha256,
                    groupId = groupId
                )
            }
            isBusy = false
            when (result) {
                is HueResult.Success -> {
                    scenes = result.data
                    val stillValid = result.data.firstOrNull { it.id == selectedSceneId }
                    if (autoSelectDefault || stillValid == null) {
                        val bridgeSunrise = result.data.firstOrNull {
                            !it.isBuiltIn && it.name.equals("Sunrise", ignoreCase = true)
                        }
                        val chosen = bridgeSunrise ?: HueClient.builtInSunriseOption()
                        selectedSceneId = chosen.id
                        selectedSceneName = chosen.name
                        prefs.selectedSceneId = chosen.id
                        prefs.selectedSceneName = chosen.name
                        prefs.selectedSceneIsSmart = chosen.isSmartScene
                    }
                    feedback = "Loaded ${result.data.size - 1} CLIP v2 scenes + built-in fade."
                }
                is HueResult.Error -> {
                    scenes = listOf(HueClient.builtInSunriseOption())
                    feedback = result.message
                }
            }
        }
    }

    fun loadRoomsAndScenes() {
        if (!prefs.isPaired) return
        scope.launch {
            isBusy = true
            val result = withContext(Dispatchers.IO) {
                HueClient.fetchGroups(
                    bridgeIp = prefs.bridgeIp,
                    appKey = prefs.bridgeAppKey,
                    pinnedCertSha256 = prefs.bridgeCertSha256
                )
            }
            isBusy = false
            when (result) {
                is HueResult.Success -> {
                    groups = result.data
                    val currentMatch = result.data.firstOrNull { it.id == selectedGroupId }
                    if (currentMatch == null && result.data.isNotEmpty()) {
                        val defaultRoom = result.data.firstOrNull { it.type == "Room" } ?: result.data.first()
                        selectedGroupId = defaultRoom.id
                        selectedGroupName = defaultRoom.name
                        prefs.selectedGroupId = defaultRoom.id
                        prefs.selectedGroupName = defaultRoom.name
                        prefs.selectedGroupedLightId = defaultRoom.groupedLightId ?: ""
                        applyTimingAndReschedule("Room selected")
                    } else if (currentMatch != null) {
                        prefs.selectedGroupedLightId = currentMatch.groupedLightId ?: ""
                    }
                    if (selectedGroupId.isNotBlank()) {
                        loadScenes(selectedGroupId, autoSelectDefault = true)
                    } else {
                        val msg = "Loaded ${result.data.size} rooms/zones from bridge."
                        feedback = msg
                        pairingFeedback = msg
                    }
                }
                is HueResult.Error -> {
                    feedback = result.message
                    pairingFeedback = result.message
                }
            }
            refreshSystemState()
        }
    }

    LaunchedEffect(refreshTick) {
        refreshSystemState()
        if (prefs.isPaired && groups.isEmpty()) {
            loadRoomsAndScenes()
        }
    }

    if (showBridgeConfig) {
        BridgeConfigScreen(
            bridgeIp = bridgeIp,
            pinnedCertSha256 = pinnedCertSha256,
            isPaired = isPaired,
            isBusy = isBusy,
            feedback = pairingFeedback,
            liveAlarmSyncEnabled = liveAlarmSyncEnabled,
            dailySyncEnabled = dailySyncEnabled,
            dailySyncHour = dailySyncHour,
            dailySyncMinute = dailySyncMinute,
            exactAlarmGranted = exactAlarmGranted,
            ignoringBatteryOpt = ignoringBatteryOpt,
            onBridgeIpChange = {
                bridgeIp = it
                prefs.bridgeIp = it
            },
            onPairClick = {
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
                            pairingFeedback = "Paired & certificate pinned! Loading rooms and scenes…"
                            loadRoomsAndScenes()
                        }
                        is HueResult.Error -> {
                            pairingFeedback = result.message
                        }
                    }
                }
            },
            onLoadRoomsClick = { loadRoomsAndScenes() },
            onResetPinClick = {
                prefs.clearPairing()
                isPaired = false
                pinnedCertSha256 = ""
                groups = emptyList()
                selectedGroupId = ""
                selectedGroupName = ""
                scenes = listOf(HueClient.builtInSunriseOption())
                selectedSceneId = HueClient.BUILTIN_SUNRISE_ID
                selectedSceneName = HueClient.BUILTIN_SUNRISE_NAME
                pairingFeedback = "Pin & pairing cleared. Press link button on bridge and tap Pair."
                applyTimingAndReschedule("Reset pin")
            },
            onLiveAlarmSyncChange = { checked ->
                liveAlarmSyncEnabled = checked
                prefs.liveAlarmSyncEnabled = checked
                applyTimingAndReschedule("Trigger settings")
            },
            onDailySyncChange = { checked ->
                dailySyncEnabled = checked
                prefs.dailySyncEnabled = checked
                applyTimingAndReschedule("Trigger settings")
            },
            onDailySyncTimeChange = { hour, minute ->
                dailySyncHour = hour
                dailySyncMinute = minute
                prefs.dailySyncHour = hour
                prefs.dailySyncMinute = minute
                applyTimingAndReschedule("Daily time updated")
            },
            onAllowExactAlarmsClick = { openExactAlarmSettings(context) },
            onDisableBatteryOptClick = { openBatterySettings(context) },
            onBack = { showBridgeConfig = false }
        )
        return
    }

    val missingExactAlarm = !exactAlarmGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val missingBatteryUnrestricted = liveAlarmSyncEnabled && !ignoringBatteryOpt
    val hasMissingPermissions = missingExactAlarm || missingBatteryUnrestricted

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
                    onClick = { showBridgeConfig = true },
                    modifier = Modifier.testTag("bridge_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = stringResource(R.string.bridge_settings_cd),
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            // Missing Permissions Callout (shown at top when required permissions are missing)
            if (hasMissingPermissions) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("missing_permissions_banner"),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    border = BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.35f)
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = stringResource(R.string.permissions_needed_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }

                        if (missingExactAlarm) {
                            Text(
                                text = "Exact alarm permission is disabled. Sunrise timing will not trigger reliably until granted.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            OutlinedButton(
                                onClick = { openExactAlarmSettings(context) },
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                                ),
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.5f)
                                ),
                                modifier = Modifier.testTag("allow_exact_alarms_button")
                            ) {
                                Text("Allow Exact Alarms")
                            }
                        }

                        if (missingBatteryUnrestricted) {
                            Text(
                                text = "Battery optimization is active. Set HueAlarmSync to Unrestricted (and add it to \"Never sleeping apps\" on Samsung phones) so live alarm-change sync stays responsive.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            OutlinedButton(
                                onClick = { openBatterySettings(context) },
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                                ),
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.5f)
                                ),
                                modifier = Modifier.testTag("disable_battery_opt_button")
                            ) {
                                Text("Disable Battery Optimization")
                            }
                        }
                    }
                }
            }

            // 0. Bridge Status Band (before Enable Sunrise Sync)
            if (!isPaired) {
                Surface(
                    onClick = { showBridgeConfig = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pair_with_bridge_banner"),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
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
                    onClick = { showBridgeConfig = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("bridge_connected_banner"),
                    shape = RoundedCornerShape(14.dp),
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

            // 1. Enable Sunrise Sync Toggle
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Enable Sunrise Sync", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (syncEnabled) "Active" else "Paused",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = syncEnabled,
                        onCheckedChange = { enabled ->
                            syncEnabled = enabled
                            prefs.syncEnabled = enabled
                            applyTimingAndReschedule("Toggle")
                        },
                        modifier = Modifier.testTag("enable_sunrise_sync_switch")
                    )
                }
            }

        // 2. Active Days (single horizontal row)
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.active_days_label),
                    style = MaterialTheme.typography.titleMedium
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    dayLabels.forEach { (day, shortLabel) ->
                        val isSelected = day.value in activeDays
                        val shape = RoundedCornerShape(10.dp)
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(shape)
                                .clickable {
                                    val updated = activeDays.toMutableSet()
                                    if (isSelected) updated.remove(day.value) else updated.add(day.value)
                                    activeDays = updated
                                    prefs.activeDays = updated
                                    applyTimingAndReschedule("Active days")
                                },
                            shape = shape,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                }
                            )
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = shortLabel,
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Sequence Timing Card
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Sequence Timing", style = MaterialTheme.typography.titleMedium)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = startOffsetText,
                        onValueChange = { raw ->
                            val filtered = raw.filter { it.isDigit() }
                            startOffsetText = filtered
                            filtered.toIntOrNull()?.let { mins ->
                                prefs.startOffsetMinutes = mins
                                applyTimingAndReschedule("Offset updated")
                            }
                        },
                        label = { Text("Offset (min)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )

                    OutlinedTextField(
                        value = durationText,
                        onValueChange = { raw ->
                            val filtered = raw.filter { it.isDigit() }
                            durationText = filtered
                            filtered.toIntOrNull()?.let { mins ->
                                prefs.durationMinutes = mins
                                applyTimingAndReschedule("Duration updated")
                            }
                        },
                        label = { Text("Duration (min)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }

                val peakDelta = prefs.durationMinutes - prefs.startOffsetMinutes
                val peakSummary = when {
                    peakDelta > 0 -> "reaches full brightness $peakDelta min after alarm rings."
                    peakDelta == 0 -> "reaches full brightness right when the alarm rings."
                    else -> "reaches full brightness ${-peakDelta} min before the alarm rings."
                }
                Text(
                    text = "Starts ${prefs.startOffsetMinutes} min before alarm and $peakSummary",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 4. Room, Scene & Test Sunrise Card (shown when bridge is paired)
        if (isPaired) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.room_and_scene_title),
                            style = MaterialTheme.typography.titleMedium
                        )
                        IconButton(
                            enabled = !isBusy,
                            onClick = { loadRoomsAndScenes() },
                            modifier = Modifier.testTag("refresh_rooms_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = stringResource(R.string.refresh_rooms_cd),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    ExposedDropdownMenuBox(
                        expanded = roomMenuExpanded,
                        onExpandedChange = { roomMenuExpanded = !roomMenuExpanded }
                    ) {
                        OutlinedTextField(
                            value = if (selectedGroupName.isBlank()) "Select a room…" else selectedGroupName,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Bedroom / Group") },
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = roomMenuExpanded)
                            },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = roomMenuExpanded,
                            onDismissRequest = { roomMenuExpanded = false }
                        ) {
                            groups.forEach { group ->
                                DropdownMenuItem(
                                    text = { Text("${group.name} (${group.type})") },
                                    onClick = {
                                        selectedGroupId = group.id
                                        selectedGroupName = group.name
                                        prefs.selectedGroupId = group.id
                                        prefs.selectedGroupName = group.name
                                        prefs.selectedGroupedLightId = group.groupedLightId ?: ""
                                        roomMenuExpanded = false
                                        loadScenes(group.id, autoSelectDefault = true)
                                        applyTimingAndReschedule("Room changed")
                                    }
                                )
                            }
                        }
                    }

                    ExposedDropdownMenuBox(
                        expanded = sceneMenuExpanded,
                        onExpandedChange = { sceneMenuExpanded = !sceneMenuExpanded }
                    ) {
                        OutlinedTextField(
                            value = selectedSceneName,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Sequence / Scene") },
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = sceneMenuExpanded)
                            },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = sceneMenuExpanded,
                            onDismissRequest = { sceneMenuExpanded = false }
                        ) {
                            scenes.forEach { scene ->
                                val suffix = when {
                                    scene.isBuiltIn -> ""
                                    scene.isSmartScene -> " (Smart scene)"
                                    else -> " (Bridge scene)"
                                }
                                DropdownMenuItem(
                                    text = { Text("${scene.name}$suffix") },
                                    onClick = {
                                        selectedSceneId = scene.id
                                        selectedSceneName = scene.name
                                        prefs.selectedSceneId = scene.id
                                        prefs.selectedSceneName = scene.name
                                        prefs.selectedSceneIsSmart = scene.isSmartScene
                                        sceneMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    if (feedback.isNotBlank()) {
                        Text(
                            text = feedback,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Button(
                        enabled = selectedGroupId.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("test_sunrise_button"),
                        onClick = {
                            feedback = "Running 10-second test: $selectedSceneName on $selectedGroupName…"
                            SunriseService.start(
                                context = context,
                                durationMs = AlarmScheduler.TEST_DURATION_MS,
                                markTriggeredToday = false,
                                isTest = true
                            )
                        }
                    ) {
                        Text("Test Sunrise (10s)")
                    }
                }
            }
        }

        // 5. Sync Now Button (below settings, above Tracked Alarm Info)
        Button(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("sync_now_button"),
            onClick = { applyTimingAndReschedule("Manual sync") }
        ) {
            Text("Sync Now")
        }

        // 7. Tracked Alarm Info Box (bottom)
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("Tracked Alarm Info", style = MaterialTheme.typography.titleMedium)

                val alarmTime = nextAlarmMs
                if (alarmTime == null) {
                    Text("Next alarm: None scheduled", style = MaterialTheme.typography.bodyMedium)
                } else {
                    val alarmZoned = Instant.ofEpochMilli(alarmTime).atZone(zone)
                    val alarmText = alarmZoned.format(dateTimeFormatter)
                    val dayName = alarmZoned.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
                    val isActiveDay = alarmZoned.dayOfWeek.value in activeDays
                    val offsetMin = prefs.startOffsetMinutes
                    val triggerMs = alarmTime - offsetMin * 60_000L
                    val triggerText = Instant.ofEpochMilli(triggerMs).atZone(zone).format(dateTimeFormatter)

                    Text("Next alarm: $alarmText", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = if (isActiveDay) {
                            "Day check: Active ($dayName)"
                        } else {
                            "Day check: Skipped ($dayName is unchecked)"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isActiveDay) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.error
                        }
                    )
                    Text(
                        text = when {
                            !isActiveDay -> "Trigger time: Skipped"
                            triggerMs <= System.currentTimeMillis() -> "Trigger time: Immediate (< $offsetMin min away)"
                            else -> "Trigger time: $triggerText (−$offsetMin min)"
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                }

                Text(
                    text = "Sequence: $selectedSceneName (${prefs.durationMinutes} min)",
                    style = MaterialTheme.typography.bodySmall
                )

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

                if (prefs.hasTriggeredToday()) {
                    Text(
                        text = "Already triggered for today's first alarm.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

private fun openExactAlarmSettings(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
            data = Uri.parse("package:${context.packageName}")
        }
        context.startActivity(intent)
    }
}

@SuppressLint("BatteryLife")
private fun openBatterySettings(context: Context) {
    val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
        data = Uri.parse("package:${context.packageName}")
    }
    try {
        context.startActivity(intent)
    } catch (_: Exception) {
        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }
}
