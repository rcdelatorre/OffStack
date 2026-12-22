package com.example.ui.comms

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Sos
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.common.TelemetryFormatters
import com.example.core.common.TestTags
import com.example.core.domain.model.AudioRecording
import com.example.core.domain.util.VoiceNoteCodec
import com.example.ui.theme.telemetryColors

/** Modal picker letting operators attach a saved WAV clip as a bounded P2P voice note. */
@Composable
internal fun VoiceNotePickerDialog(
    clips: List<AudioRecording>,
    onSelectClip: (AudioRecording) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        icon = {
            Icon(
                imageVector = Icons.Rounded.GraphicEq,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = { Text(stringResource(R.string.comms_voice_picker_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.comms_voice_picker_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (clips.isEmpty()) {
                    Text(
                        text = stringResource(R.string.comms_voice_picker_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(clips, key = { it.id }) { clip ->
                            val isOversized = clip.sizeBytes > VoiceNoteCodec.MAX_VOICE_BYTES
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = clip.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = if (isOversized) {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            },
                                            maxLines = 1,
                                        )
                                        Text(
                                            text = "${TelemetryFormatters.formatDuration(clip.durationMillis)} • ${TelemetryFormatters.formatBytes(clip.sizeBytes)}" +
                                                if (isOversized) " (>512 KB)" else "",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isOversized) {
                                                MaterialTheme.telemetryColors.thermalAlert
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(4.dp))
                                    IconButton(
                                        onClick = { onSelectClip(clip) },
                                        enabled = !isOversized,
                                        modifier = Modifier.testTag("${TestTags.COMMS_VOICE_PICK_PREFIX}${clip.id}"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.Send,
                                            contentDescription = stringResource(R.string.comms_voice_picker_title),
                                            tint = if (isOversized) {
                                                MaterialTheme.colorScheme.outline
                                            } else {
                                                MaterialTheme.colorScheme.primary
                                            },
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        },
    )
}

/** Confirmation dialog guarding one-tap P2P SOS GPS alert broadcasts. */
@Composable
internal fun CommsSosConfirmDialog(
    hasGnssFix: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val telemetry = MaterialTheme.telemetryColors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Sos,
                contentDescription = null,
                tint = telemetry.thermalAlert,
            )
        },
        title = { Text(stringResource(R.string.comms_sos_confirm_title)) },
        text = {
            Text(
                text = if (hasGnssFix) {
                    stringResource(R.string.comms_sos_confirm_body)
                } else {
                    stringResource(R.string.comms_sos_waiting_fix)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = hasGnssFix,
                colors = ButtonDefaults.buttonColors(
                    containerColor = telemetry.sosStrobeAlert,
                    contentColor = telemetry.sosStrobeOnAlert,
                ),
            ) {
                Text(stringResource(R.string.comms_sos_confirm_send))
            }
        },
    )
}
