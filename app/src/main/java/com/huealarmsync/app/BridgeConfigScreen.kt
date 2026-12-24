package com.huealarmsync.app

import android.app.TimePickerDialog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BridgeConfigScreen(
    bridgeIp: String,
    bridgeName: String,
    pinnedCertSha256: String,
    isPaired: Boolean,
    isBusy: Boolean,
    isDiscovering: Boolean,
    localNetworkGranted: Boolean,
    discoveredBridges: List<DiscoveredBridge>,
    feedback: String,
    liveAlarmSyncEnabled: Boolean,
    dailySyncEnabled: Boolean,
    dailySyncHour: Int,
    dailySyncMinute: Int,
    onBridgeIpChange: (String) -> Unit,
    onRequestLocalNetworkPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onDiscoverClick: () -> Unit,
    onSelectDiscoveredBridge: (DiscoveredBridge) -> Unit,
    onPairClick: () -> Unit,
    onReloadBridgeDataClick: () -> Unit,
    onResetPinClick: () -> Unit,
    onLiveAlarmSyncChange: (Boolean) -> Unit,
    onDailySyncChange: (Boolean) -> Unit,
    onDailySyncTimeChange: (Int, Int) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val timeFormatter = remember { DateTimeFormatter.ofPattern("h:mm a") }
    var bridgeMenuExpanded by remember { mutableStateOf(false) }

    // Open combo dropdown automatically only if Discover just returned multiple bridges
    LaunchedEffect(discoveredBridges) {
        if (discoveredBridges.size > 1) {
            bridgeMenuExpanded = true
        }
    }

    val matchedDiscovered = remember(discoveredBridges, bridgeIp) {
        discoveredBridges.firstOrNull { it.ip == bridgeIp.trim() }
    }
    val noBridgeText = stringResource(R.string.no_bridge_hint)
    val bridgeHintText = when {
        matchedDiscovered != null -> "${matchedDiscovered.name} · ${matchedDiscovered.source}"
        isPaired && bridgeName.isNotBlank() -> bridgeName
        isPaired -> "Hue Bridge"
        else -> noBridgeText
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.bridge_config_title),
                        fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("bridge_config_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.navigate_back_cd)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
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
                // Missing Local Network permission banner at TOP (Android 17+)
                if (!localNetworkGranted) {
                    LocalNetworkPermissionBanner(
                        onAllowClick = onRequestLocalNetworkPermission,
                        onOpenSettingsClick = onOpenAppSettings
                    )
                }

                // Connection status summary banner
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = if (isPaired) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = if (isPaired) Icons.Filled.CheckCircle else Icons.Outlined.Router,
                            contentDescription = null,
                            tint = if (isPaired) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isPaired) {
                                    stringResource(R.string.bridge_connected_format, bridgeIp)
                                } else {
                                    "Bridge Not Paired"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isPaired) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                            Text(
                                text = if (isPaired) {
                                    "HTTPS · CLIP v2 with pinned TLS certificate"
                                } else {
                                    "Tap Discover or enter your bridge IP, then press its physical link button before pairing."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Bridge IP Combo & Pairing Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Hue Bridge (HTTPS · CLIP v2)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )

                        ExposedDropdownMenuBox(
                            expanded = bridgeMenuExpanded && discoveredBridges.size > 1,
                            onExpandedChange = {
                                if (discoveredBridges.size > 1) {
                                    bridgeMenuExpanded = !bridgeMenuExpanded
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedTextField(
                                value = bridgeIp,
                                onValueChange = onBridgeIpChange,
                                label = { Text("Bridge IP") },
                                placeholder = { Text(noBridgeText) },
                                supportingText = {
                                    Text(
                                        text = bridgeHintText,
                                        color = if (matchedDiscovered != null || isPaired) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                },
                                singleLine = true,
                                trailingIcon = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(end = 4.dp)
                                    ) {
                                        if (discoveredBridges.size > 1) {
                                            IconButton(
                                                onClick = { bridgeMenuExpanded = !bridgeMenuExpanded },
                                                modifier = Modifier.testTag("bridge_dropdown_toggle")
                                            ) {
                                                ExposedDropdownMenuDefaults.TrailingIcon(
                                                    expanded = bridgeMenuExpanded
                                                )
                                            }
                                        }
                                        TextButton(
                                            enabled = !isDiscovering && !isBusy,
                                            onClick = onDiscoverClick,
                                            modifier = Modifier.testTag("discover_bridge_button")
                                        ) {
                                            if (isDiscovering) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(16.dp),
                                                    strokeWidth = 2.dp
                                                )
                                            } else {
                                                Text(
                                                    text = stringResource(R.string.discover_button),
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .menuAnchor(MenuAnchorType.PrimaryEditable)
                                    .fillMaxWidth()
                                    .testTag("bridge_ip_input")
                            )

                            ExposedDropdownMenu(
                                expanded = bridgeMenuExpanded && discoveredBridges.size > 1,
                                onDismissRequest = { bridgeMenuExpanded = false }
                            ) {
                                discoveredBridges.forEach { bridge ->
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(
                                                    text = bridge.ip,
                                                    fontWeight = if (bridge.ip == bridgeIp.trim()) {
                                                        FontWeight.Bold
                                                    } else {
                                                        FontWeight.Medium
                                                    },
                                                    fontFamily = FontFamily.Monospace
                                                )
                                                Text(
                                                    text = "${bridge.name} · ${bridge.source}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        },
                                        onClick = {
                                            bridgeMenuExpanded = false
                                            onSelectDiscoveredBridge(bridge)
                                        }
                                    )
                                }
                            }
                        }

                        Button(
                            enabled = !isBusy && !isDiscovering && bridgeIp.isNotBlank(),
                            onClick = onPairClick,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pair_with_bridge_button")
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.Link,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(stringResource(R.string.pair_button))
                        }

                        if (isPaired) {
                            OutlinedButton(
                                enabled = !isBusy && !isDiscovering,
                                onClick = onReloadBridgeDataClick,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("reload_bridge_data_button")
                            ) {
                                Text("Reload Automations & Rooms")
                            }
                        }

                        if (feedback.isNotBlank()) {
                            Text(
                                text = feedback,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Pinned TLS Certificate & Reset Pin Card
                if (pinnedCertSha256.isNotBlank()) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Pinned TLS Certificate (SHA-256)",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = pinnedCertSha256,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            TextButton(
                                onClick = onResetPinClick,
                                modifier = Modifier.testTag("reset_pin_button")
                            ) {
                                Text("Re-pair / Reset Pin")
                            }
                        }
                    }
                }

                // Sync Triggers Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.sync_triggers_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )

                        Text(
                            text = "The Hue Bridge runs your automation natively. These triggers update the bridge automation's time whenever your phone alarm changes.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = liveAlarmSyncEnabled,
                                onCheckedChange = onLiveAlarmSyncChange,
                                modifier = Modifier.testTag("live_alarm_sync_checkbox")
                            )
                            Text(
                                text = "Live alarm-change sync (NEXT_ALARM_CLOCK_CHANGED)",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = dailySyncEnabled,
                                    onCheckedChange = onDailySyncChange,
                                    modifier = Modifier.testTag("daily_sync_checkbox")
                                )
                                Text(
                                    text = "Daily scheduled sync",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }

                            OutlinedButton(
                                enabled = dailySyncEnabled,
                                modifier = Modifier.testTag("daily_sync_time_button"),
                                onClick = {
                                    TimePickerDialog(
                                        context,
                                        { _, hour, minute ->
                                            onDailySyncTimeChange(hour, minute)
                                        },
                                        dailySyncHour,
                                        dailySyncMinute,
                                        false
                                    ).show()
                                }
                            ) {
                                Text(LocalTime.of(dailySyncHour, dailySyncMinute).format(timeFormatter))
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@Composable
fun LocalNetworkPermissionBanner(
    onAllowClick: () -> Unit,
    onOpenSettingsClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("local_network_permission_banner"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer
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
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer
                )
                Text(
                    text = stringResource(R.string.local_network_permission_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
            Text(
                text = stringResource(R.string.local_network_permission_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onAllowClick,
                    modifier = Modifier.testTag("allow_local_network_button")
                ) {
                    Text(stringResource(R.string.allow_local_network))
                }
                TextButton(
                    onClick = onOpenSettingsClick,
                    modifier = Modifier.testTag("open_app_settings_button")
                ) {
                    Text(
                        text = stringResource(R.string.open_app_settings),
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }
    }
}
