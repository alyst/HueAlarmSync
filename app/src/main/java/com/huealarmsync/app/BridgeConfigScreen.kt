package com.huealarmsync.app

import android.app.TimePickerDialog
import android.os.Build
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
    pinnedCertSha256: String,
    isPaired: Boolean,
    isBusy: Boolean,
    feedback: String,
    liveAlarmSyncEnabled: Boolean,
    dailySyncEnabled: Boolean,
    dailySyncHour: Int,
    dailySyncMinute: Int,
    exactAlarmGranted: Boolean,
    ignoringBatteryOpt: Boolean,
    onBridgeIpChange: (String) -> Unit,
    onPairClick: () -> Unit,
    onLoadRoomsClick: () -> Unit,
    onResetPinClick: () -> Unit,
    onLiveAlarmSyncChange: (Boolean) -> Unit,
    onDailySyncChange: (Boolean) -> Unit,
    onDailySyncTimeChange: (Int, Int) -> Unit,
    onAllowExactAlarmsClick: () -> Unit,
    onDisableBatteryOptClick: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val timeFormatter = remember { DateTimeFormatter.ofPattern("h:mm a") }
    val isDailyOnly = dailySyncEnabled && !liveAlarmSyncEnabled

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
                                    "Enter your Hue Bridge Pro local IP and press its link button before pairing."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Bridge IP & Pairing Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Hue Bridge Pro (HTTPS · CLIP v2)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )

                        OutlinedTextField(
                            value = bridgeIp,
                            onValueChange = onBridgeIpChange,
                            label = { Text("Bridge IP (e.g. 10.0.0.72)") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("bridge_ip_input")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                enabled = !isBusy && bridgeIp.isNotBlank(),
                                onClick = onPairClick,
                                modifier = Modifier
                                    .weight(1f)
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
                                Text(stringResource(R.string.pair_with_bridge))
                            }

                            if (isPaired) {
                                OutlinedButton(
                                    enabled = !isBusy,
                                    onClick = onLoadRoomsClick,
                                    modifier = Modifier.testTag("load_rooms_button")
                                ) {
                                    Text("Load Rooms")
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
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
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

                // Reliability & Permissions Status Card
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
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.reliability_settings_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )

                        if (!exactAlarmGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            Text(
                                text = "Exact alarm permission is disabled. Sunrise timing will not trigger reliably until granted.",
                                style = MaterialTheme.typography.bodySmall
                            )
                            OutlinedButton(
                                onClick = onAllowExactAlarmsClick,
                                modifier = Modifier.testTag("config_allow_exact_alarms_button")
                            ) {
                                Text("Allow Exact Alarms")
                            }
                        } else {
                            Text(
                                text = "Exact alarms: Allowed",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }

                        if (liveAlarmSyncEnabled) {
                            if (!ignoringBatteryOpt) {
                                Text(
                                    text = "Battery optimization is active. Set HueAlarmSync to Unrestricted (and add it to \"Never sleeping apps\" on Samsung phones) so live alarm-change sync stays responsive.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                OutlinedButton(
                                    onClick = onDisableBatteryOptClick,
                                    modifier = Modifier.testTag("config_disable_battery_opt_button")
                                ) {
                                    Text("Disable Battery Optimization")
                                }
                            } else {
                                Text(
                                    text = "Battery optimization: Unrestricted",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        } else if (isDailyOnly) {
                            Text(
                                text = "Daily-sync-only mode active: Unrestricted battery optimization is not required.",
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
}
