package com.huealarmsync.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.outlined.Bed
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Weekend
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private val HueDayOrder = listOf(
    DayOfWeek.MONDAY to "M",
    DayOfWeek.TUESDAY to "T",
    DayOfWeek.WEDNESDAY to "W",
    DayOfWeek.THURSDAY to "T",
    DayOfWeek.FRIDAY to "F",
    DayOfWeek.SATURDAY to "S",
    DayOfWeek.SUNDAY to "S"
)

@Composable
fun AutomationEditorSection(
    draft: WakeUpAutomationDraft,
    isCreatingNew: Boolean,
    hasUnsavedChanges: Boolean,
    isPaired: Boolean,
    isBusy: Boolean,
    isTestingStyle: Boolean,
    groups: List<HueGroup>,
    lights: List<HueLight>,
    nextAlarmMs: Long?,
    onDraftChange: (WakeUpAutomationDraft) -> Unit,
    onTestStyle: () -> Unit,
    onApplyOrCreate: () -> Unit,
    onDiscardChanges: () -> Unit
) {
    var showRenameDialog by remember { mutableStateOf(false) }
    var showOffsetDialog by remember { mutableStateOf(false) }
    var showDurationDialog by remember { mutableStateOf(false) }
    var showLightsDialog by remember { mutableStateOf(false) }
    var showStyleDialog by remember { mutableStateOf(false) }
    var showBrightnessDialog by remember { mutableStateOf(false) }
    var showLightsOffDialog by remember { mutableStateOf(false) }

    val timeFormatter = remember { DateTimeFormatter.ofPattern("HH:mm") }
    val zone = remember { ZoneId.systemDefault() }
    val groupMap = remember(groups) { groups.associateBy { it.id } }
    val lightMap = remember(lights) { lights.associateBy { it.id } }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Controls Group Title ("New Automation" / "Selected Automation") + Automation Name + Edit Pencil
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = stringResource(
                    if (isCreatingNew) R.string.new_automation_title else R.string.selected_automation_title
                ),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = draft.name.ifBlank { DEFAULT_AUTOMATION_NAME },
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                CircularEditButton(
                    contentDescription = stringResource(R.string.rename_automation_cd),
                    testTag = "rename_automation_button",
                    onClick = { showRenameDialog = true }
                )
            }
        }

        // 2. TIMING Section (Start Offset + Fade Duration, no static time wheel)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SectionEyebrow(text = stringResource(R.string.section_timing))

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    SettingListRow(
                        label = stringResource(R.string.start_offset_label),
                        valueText = if (draft.startOffsetMinutes == 0) {
                            "At alarm time"
                        } else {
                            "${draft.startOffsetMinutes} min before alarm"
                        },
                        testTag = "start_offset_row",
                        onClick = { showOffsetDialog = true }
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    SettingListRow(
                        label = stringResource(R.string.fade_duration_label),
                        valueText = "${draft.fadeDurationMinutes} min",
                        testTag = "fade_duration_row",
                        onClick = { showDurationDialog = true }
                    )
                }
            }

            // Explanatory timing caption
            val timingCaption = if (nextAlarmMs != null) {
                val window = AlarmScheduler.computeWindow(
                    alarmTimeMs = nextAlarmMs,
                    startOffsetMinutes = draft.startOffsetMinutes,
                    fadeDurationMinutes = draft.fadeDurationMinutes,
                    zone = zone
                )
                val startStr = window.startTime.format(timeFormatter)
                val endStr = window.targetEndTime.format(timeFormatter)
                "Automation will start at $startStr with a sequence duration of ${draft.fadeDurationMinutes} minutes (reaches ${draft.maxBrightnessPercent}% at $endStr)."
            } else {
                "Automation will start ${draft.startOffsetMinutes} min before your phone alarm with a sequence duration of ${draft.fadeDurationMinutes} minutes."
            }
            Text(
                text = timingCaption,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }

        // 3. Active Days Circles (Monday -> Sunday: M T W T F S S)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.active_days_label),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HueDayOrder.forEach { (dayOfWeek, letter) ->
                        val isSelected = dayOfWeek.value in draft.recurrenceDays
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .height(48.dp)
                                .clip(CircleShape)
                                .clickable {
                                    val updated = draft.recurrenceDays.toMutableSet()
                                    if (isSelected) {
                                        updated.remove(dayOfWeek.value)
                                    } else {
                                        updated.add(dayOfWeek.value)
                                    }
                                    onDraftChange(draft.copy(recurrenceDays = updated))
                                }
                                .testTag("day_circle_${dayOfWeek.name.lowercase()}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                modifier = Modifier.size(38.dp),
                                shape = CircleShape,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHighest
                                }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = letter,
                                        fontSize = 14.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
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
        }

        // 4. Selected Lights Section (Room / Zone / Lights cards + Edit pencil)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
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
                        text = stringResource(R.string.selected_lights_label),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    CircularEditButton(
                        contentDescription = stringResource(R.string.edit_selected_lights_cd),
                        testTag = "edit_selected_lights_button",
                        onClick = { showLightsDialog = true }
                    )
                }

                if (draft.targets.isEmpty()) {
                    Surface(
                        onClick = { showLightsDialog = true },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("empty_lights_placeholder")
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Lightbulb,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = if (isPaired) {
                                    "Tap to select rooms or lights"
                                } else {
                                    "Pair with your Hue Bridge to select lights"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        draft.targets.forEach { target ->
                            val group = groupMap[target.groupId]
                            val title = group?.name ?: if (target.groupRtype == "zone") "Zone" else "Room"
                            val subtitle = when {
                                target.itemIds.isEmpty() -> {
                                    if (target.groupRtype == "zone") "Entire Zone" else "Entire Room"
                                }
                                target.itemIds.size == 1 -> {
                                    lightMap[target.itemIds.first()]?.name ?: "1 light"
                                }
                                else -> "${target.itemIds.size} lights"
                            }
                            SelectedTargetCard(
                                title = title,
                                subtitle = subtitle,
                                icon = iconForRoomName(title),
                                onClick = { showLightsDialog = true }
                            )
                        }
                    }
                }
            }
        }

        // 5. GENERAL Section (Style + Sunrise swatch, Maximum brightness, Turn lights off)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SectionEyebrow(text = stringResource(R.string.section_general))

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Style row with circular gradient swatch + Test button to the right
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 60.dp)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { showStyleDialog = true }
                                .padding(vertical = 6.dp)
                                .testTag("style_row"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(R.string.style_label),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = draft.style.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                StyleSwatchCircle(style = draft.style)
                            }
                        }

                        OutlinedButton(
                            enabled = isPaired && !isBusy && !isTestingStyle && draft.targets.isNotEmpty(),
                            onClick = onTestStyle,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier.testTag("test_style_button")
                        ) {
                            if (isTestingStyle) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.testing_button))
                            } else {
                                Text(stringResource(R.string.test_button))
                            }
                        }
                    }

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )

                    SettingListRow(
                        label = stringResource(R.string.max_brightness_label),
                        valueText = "${draft.maxBrightnessPercent}%",
                        testTag = "max_brightness_row",
                        onClick = { showBrightnessDialog = true }
                    )

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )

                    SettingListRow(
                        label = stringResource(R.string.turn_lights_off_label),
                        valueText = formatTurnOffDuration(draft.turnLightsOffMinutes),
                        testTag = "turn_lights_off_row",
                        onClick = { showLightsOffDialog = true }
                    )
                }
            }
        }

        // 6. Explicit Apply / Create Action Button (no implicit sync until pressed)
        val canSubmit = isPaired &&
            !isBusy &&
            !isTestingStyle &&
            draft.name.isNotBlank() &&
            draft.targets.isNotEmpty() &&
            (isCreatingNew || hasUnsavedChanges)

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (isCreatingNew && draft.targets.isEmpty() && isPaired) {
                Text(
                    text = "Select at least one room or light to create this automation.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Button(
                enabled = canSubmit,
                onClick = onApplyOrCreate,
                shape = RoundedCornerShape(26.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag(if (isCreatingNew) "create_automation_button" else "apply_automation_button")
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                }
                Text(
                    text = stringResource(
                        if (isCreatingNew) R.string.create_button else R.string.apply_button
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (hasUnsavedChanges && !isCreatingNew) {
                TextButton(
                    enabled = !isBusy,
                    onClick = onDiscardChanges,
                    modifier = Modifier.testTag("discard_changes_button")
                ) {
                    Text(stringResource(R.string.discard_changes))
                }
            }
        }
    }

    // --- Picker Dialogs ---

    if (showRenameDialog) {
        RenameAutomationDialog(
            initialName = draft.name,
            onDismiss = { showRenameDialog = false },
            onConfirm = { newName ->
                onDraftChange(draft.copy(name = newName))
                showRenameDialog = false
            }
        )
    }

    if (showOffsetDialog) {
        SteppedMinutesSliderDialog(
            title = stringResource(R.string.start_offset_label),
            subtitle = "Minutes before your phone alarm that the automation starts.",
            initialMinutes = draft.startOffsetMinutes,
            reversedFrom60To0 = true,
            onDismiss = { showOffsetDialog = false },
            onConfirm = { mins ->
                onDraftChange(draft.copy(startOffsetMinutes = mins))
                showOffsetDialog = false
            }
        )
    }

    if (showDurationDialog) {
        SteppedMinutesSliderDialog(
            title = stringResource(R.string.fade_duration_label),
            subtitle = "How long the lights take to reach max brightness.",
            initialMinutes = draft.fadeDurationMinutes,
            reversedFrom60To0 = false,
            onDismiss = { showDurationDialog = false },
            onConfirm = { mins ->
                onDraftChange(draft.copy(fadeDurationMinutes = mins))
                showDurationDialog = false
            }
        )
    }

    if (showLightsDialog) {
        SelectLightsDialog(
            groups = groups,
            lights = lights,
            initialTargets = draft.targets,
            onDismiss = { showLightsDialog = false },
            onConfirm = { selected ->
                onDraftChange(draft.copy(targets = selected))
                showLightsDialog = false
            }
        )
    }

    if (showStyleDialog) {
        StylePickerDialog(
            selectedStyle = draft.style,
            onDismiss = { showStyleDialog = false },
            onSelect = { style ->
                onDraftChange(draft.copy(style = style))
                showStyleDialog = false
            }
        )
    }

    if (showBrightnessDialog) {
        BrightnessPickerDialog(
            initialPercent = draft.maxBrightnessPercent,
            onDismiss = { showBrightnessDialog = false },
            onConfirm = { pct ->
                onDraftChange(draft.copy(maxBrightnessPercent = pct))
                showBrightnessDialog = false
            }
        )
    }

    if (showLightsOffDialog) {
        TurnLightsOffDialog(
            selectedMinutes = draft.turnLightsOffMinutes,
            onDismiss = { showLightsOffDialog = false },
            onSelect = { mins ->
                onDraftChange(draft.copy(turnLightsOffMinutes = mins))
                showLightsOffDialog = false
            }
        )
    }
}

@Composable
private fun SectionEyebrow(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        letterSpacing = 1.2.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
}

@Composable
private fun CircularEditButton(
    contentDescription: String,
    testTag: String,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.testTag(testTag)
    ) {
        Surface(
            modifier = Modifier.size(36.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHighest
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Filled.Edit,
                    contentDescription = contentDescription,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun SettingListRow(
    label: String,
    valueText: String,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = valueText,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SelectedTargetCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.width(152.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(28.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun StyleSwatchCircle(
    style: WakeUpStyle,
    modifier: Modifier = Modifier
) {
    val colors = if (style == WakeUpStyle.SUNRISE) SunriseGradientColors else BasicGradientColors
    Box(
        modifier = modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(brush = Brush.verticalGradient(colors))
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), CircleShape)
    )
}

private fun iconForRoomName(name: String): ImageVector {
    val lower = name.lowercase()
    return when {
        "bed" in lower || "master" in lower || "sleep" in lower -> Icons.Outlined.Bed
        "living" in lower || "lounge" in lower || "sofa" in lower -> Icons.Outlined.Weekend
        "lamp" in lower || "light" in lower -> Icons.Outlined.Lightbulb
        else -> Icons.Outlined.Home
    }
}

fun formatTurnOffDuration(minutes: Int?): String {
    if (minutes == null || minutes <= 0) return "No"
    return when {
        minutes < 60 -> "After $minutes min"
        minutes == 60 -> "After 1 hr"
        minutes % 60 == 0 -> "After ${minutes / 60} hrs"
        else -> "After ${minutes / 60}h ${minutes % 60}m"
    }
}

@Composable
private fun RenameAutomationDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Automation name") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                label = { Text("Name") },
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                enabled = text.isNotBlank(),
                onClick = { onConfirm(text.trim()) }
            ) {
                Text("Done")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun SteppedMinutesSliderDialog(
    title: String,
    subtitle: String,
    initialMinutes: Int,
    reversedFrom60To0: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    // 13 discrete 5-minute steps: 0, 5, 10, ..., 60
    val clampedStep = ((initialMinutes.coerceIn(0, 60) + 2) / 5).coerceIn(0, 12)
    val initialIndex = if (reversedFrom60To0) 12 - clampedStep else clampedStep
    var sliderPos by remember { mutableFloatStateOf(initialIndex.toFloat()) }
    val stepIndex = sliderPos.roundToInt().coerceIn(0, 12)
    val selectedMinutes = if (reversedFrom60To0) (12 - stepIndex) * 5 else stepIndex * 5

    val valueLabel = when {
        reversedFrom60To0 && selectedMinutes == 0 -> "At alarm time (0 min)"
        reversedFrom60To0 -> "$selectedMinutes min before alarm"
        else -> "$selectedMinutes min"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = valueLabel,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Slider(
                    value = sliderPos,
                    onValueChange = { sliderPos = it },
                    valueRange = 0f..12f,
                    steps = 11
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (reversedFrom60To0) "60 min" else "0 min",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = if (reversedFrom60To0) "0 min" else "60 min",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(selectedMinutes) }) {
                Text("Done")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun SelectLightsDialog(
    groups: List<HueGroup>,
    lights: List<HueLight>,
    initialTargets: List<HueAutomationTarget>,
    onDismiss: () -> Unit,
    onConfirm: (List<HueAutomationTarget>) -> Unit
) {
    val lightMap = remember(lights) { lights.associateBy { it.id } }
    // Track per-group selection: null = not selected, emptyList = entire room/zone, non-empty = specific lights
    val selection = remember {
        mutableStateListOf<HueAutomationTarget>().apply { addAll(initialTargets) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Selected lights") },
        text = {
            if (groups.isEmpty()) {
                Text(
                    text = "No rooms or zones loaded from your bridge yet. Check Bridge Configuration and tap Load Rooms.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(groups, key = { it.id }) { group ->
                        val currentTarget = selection.firstOrNull { it.groupId == group.id }
                        val isEntireSelected = currentTarget != null && currentTarget.itemIds.isEmpty()
                        val selectedLightIds = currentTarget?.itemIds?.toSet() ?: emptySet()
                        val groupLights = group.lightIds.mapNotNull { lightMap[it] }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            selection.removeAll { it.groupId == group.id }
                                            if (!isEntireSelected) {
                                                selection.add(
                                                    HueAutomationTarget(
                                                        groupId = group.id,
                                                        groupRtype = group.rtype,
                                                        itemIds = emptyList()
                                                    )
                                                )
                                            }
                                        }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = isEntireSelected,
                                        onCheckedChange = { checked ->
                                            selection.removeAll { it.groupId == group.id }
                                            if (checked) {
                                                selection.add(
                                                    HueAutomationTarget(
                                                        groupId = group.id,
                                                        groupRtype = group.rtype,
                                                        itemIds = emptyList()
                                                    )
                                                )
                                            }
                                        }
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = group.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "Entire ${group.displayType}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                if (groupLights.isNotEmpty()) {
                                    groupLights.forEach { light ->
                                        val isLightChecked = !isEntireSelected && (light.id in selectedLightIds)
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 24.dp)
                                                .clickable {
                                                    val nextIds = selectedLightIds.toMutableSet()
                                                    if (isLightChecked) {
                                                        nextIds.remove(light.id)
                                                    } else {
                                                        nextIds.add(light.id)
                                                    }
                                                    selection.removeAll { it.groupId == group.id }
                                                    if (nextIds.isNotEmpty()) {
                                                        selection.add(
                                                            HueAutomationTarget(
                                                                groupId = group.id,
                                                                groupRtype = group.rtype,
                                                                itemIds = nextIds.toList()
                                                            )
                                                        )
                                                    }
                                                },
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Checkbox(
                                                checked = isLightChecked,
                                                onCheckedChange = { checked ->
                                                    val nextIds = selectedLightIds.toMutableSet()
                                                    if (checked) nextIds.add(light.id) else nextIds.remove(light.id)
                                                    selection.removeAll { it.groupId == group.id }
                                                    if (nextIds.isNotEmpty()) {
                                                        selection.add(
                                                            HueAutomationTarget(
                                                                groupId = group.id,
                                                                groupRtype = group.rtype,
                                                                itemIds = nextIds.toList()
                                                            )
                                                        )
                                                    }
                                                }
                                            )
                                            Text(
                                                text = light.name,
                                                style = MaterialTheme.typography.bodyMedium
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(selection.toList()) }) {
                Text("Done")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun StylePickerDialog(
    selectedStyle: WakeUpStyle,
    onDismiss: () -> Unit,
    onSelect: (WakeUpStyle) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Style") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                WakeUpStyle.entries.forEach { style ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelect(style) }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        RadioButton(
                            selected = style == selectedStyle,
                            onClick = { onSelect(style) }
                        )
                        StyleSwatchCircle(style = style)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = style.label,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (style == WakeUpStyle.SUNRISE) {
                                    "Gradual dawn colors from deep blue & amber to warm daylight"
                                } else {
                                    "Simple brightness ramp to warm white"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun BrightnessPickerDialog(
    initialPercent: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    // 16 discrete 5% steps: 25%, 30%, 35%, ..., 100%
    val initialIndex = (((initialPercent.coerceIn(25, 100) - 25) + 2) / 5).coerceIn(0, 15)
    var sliderPos by remember { mutableFloatStateOf(initialIndex.toFloat()) }
    val stepIndex = sliderPos.roundToInt().coerceIn(0, 15)
    val selectedPercent = 25 + stepIndex * 5

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.max_brightness_label)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "$selectedPercent%",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Slider(
                    value = sliderPos,
                    onValueChange = { sliderPos = it },
                    valueRange = 0f..15f,
                    steps = 14
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "25%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "100%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(selectedPercent) }) {
                Text("Done")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun TurnLightsOffDialog(
    selectedMinutes: Int?,
    onDismiss: () -> Unit,
    onSelect: (Int?) -> Unit
) {
    val options = listOf(
        null to "No",
        15 to "After 15 min",
        30 to "After 30 min",
        60 to "After 1 hour",
        120 to "After 2 hours",
        180 to "After 3 hours"
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Turn lights off") },
        text = {
            Column {
                options.forEach { (mins, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelect(mins) }
                            .padding(vertical = 6.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selectedMinutes == mins,
                            onClick = { onSelect(mins) }
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
