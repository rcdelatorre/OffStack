package com.example.ui.audio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.common.TestTags
import com.example.ui.components.SquishCard
import com.example.ui.theme.telemetryColors
import java.util.Locale

private val HOLD_PRESETS_MILLIS = listOf(2_000L, 3_000L, 5_000L)

/**
 * Interactive card configuring the dBFS threshold auto-record trigger, quiet-hold
 * auto-stop duration, and a live level bar overlaid with the trigger threshold line.
 */
@Composable
internal fun DbTriggerCard(
    currentRmsDbFs: Float,
    triggerEnabled: Boolean,
    isTriggeredRecording: Boolean,
    thresholdDbFs: Float,
    holdMillis: Long,
    onToggleTrigger: (Boolean) -> Unit,
    onThresholdChange: (Float) -> Unit,
    onHoldChange: (Long) -> Unit,
) {
    val telemetry = MaterialTheme.telemetryColors
    val badgeColor = when {
        isTriggeredRecording -> telemetry.thermalAlert
        triggerEnabled -> telemetry.signalGood
        else -> MaterialTheme.colorScheme.outline
    }
    val badgeLabel = when {
        isTriggeredRecording -> stringResource(R.string.audio_trigger_status_triggered)
        triggerEnabled -> stringResource(R.string.audio_trigger_status_armed)
        else -> stringResource(R.string.audio_trigger_status_off)
    }

    SquishCard(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.audio_trigger_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Surface(
                            color = badgeColor.copy(alpha = 0.2f),
                            shape = CircleShape,
                        ) {
                            Text(
                                text = badgeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.audio_trigger_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = triggerEnabled,
                    onCheckedChange = onToggleTrigger,
                    modifier = Modifier.testTag(TestTags.AUDIO_TRIGGER_SWITCH),
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Live dBFS bar with threshold marker line
            val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
            val fillColor = if (currentRmsDbFs >= thresholdDbFs) telemetry.thermalAlert else telemetry.signalGood
            val markerColor = telemetry.illuminance
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(12.dp),
            ) {
                val minDb = -60f
                val maxDb = 0f
                val levelNorm = ((currentRmsDbFs - minDb) / (maxDb - minDb)).coerceIn(0f, 1f)
                val threshNorm = ((thresholdDbFs - minDb) / (maxDb - minDb)).coerceIn(0f, 1f)
                val corner = CornerRadius(size.height / 2f, size.height / 2f)

                drawRoundRect(
                    color = trackColor,
                    size = size,
                    cornerRadius = corner,
                )
                drawRoundRect(
                    color = fillColor,
                    size = Size(size.width * levelNorm, size.height),
                    cornerRadius = corner,
                )
                val markerX = size.width * threshNorm
                drawLine(
                    color = markerColor,
                    start = Offset(markerX, 0f),
                    end = Offset(markerX, size.height),
                    strokeWidth = 2.5.dp.toPx(),
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.audio_trigger_threshold_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = String.format(Locale.US, "%.0f dBFS", thresholdDbFs),
                    style = MaterialTheme.typography.labelLarge,
                    color = telemetry.illuminance,
                )
            }

            Slider(
                value = thresholdDbFs,
                onValueChange = onThresholdChange,
                valueRange = AudioUiState.MIN_TRIGGER_THRESHOLD_DBFS..AudioUiState.MAX_TRIGGER_THRESHOLD_DBFS,
                colors = SliderDefaults.colors(
                    thumbColor = telemetry.illuminance,
                    activeTrackColor = telemetry.illuminance.copy(alpha = 0.7f),
                    inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(TestTags.AUDIO_TRIGGER_THRESHOLD_SLIDER),
            )

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.audio_trigger_hold_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HOLD_PRESETS_MILLIS.forEach { presetMs ->
                    FilterChip(
                        selected = holdMillis == presetMs,
                        onClick = { onHoldChange(presetMs) },
                        label = { Text("${presetMs / 1000L}s") },
                    )
                }
            }
        }
    }
}

/** Dialog allowing the user to rename a saved WAV clip metadata entry. */
@Composable
internal fun RenameClipDialog(
    initialTitle: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var title by remember(initialTitle) { mutableStateOf(initialTitle) }
    val isValid = title.trim().isNotEmpty()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(stringResource(R.string.audio_rename_dialog_title)) },
        text = {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it.take(80) },
                label = { Text(stringResource(R.string.audio_rename_label)) },
                singleLine = true,
                isError = !isValid,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(TestTags.AUDIO_RENAME_INPUT),
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(title) },
                enabled = isValid,
                modifier = Modifier.testTag(TestTags.AUDIO_RENAME_SAVE_BUTTON),
            ) {
                Text(stringResource(R.string.audio_rename_save))
            }
        },
    )
}
