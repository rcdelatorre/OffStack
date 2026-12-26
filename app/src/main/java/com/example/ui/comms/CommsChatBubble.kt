package com.example.ui.comms

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.common.TelemetryFormatters
import com.example.core.common.TestTags
import com.example.core.domain.model.DeliveryStatus
import com.example.core.domain.model.DispatchMessage
import com.example.core.domain.util.ChatPinCodec
import com.example.core.domain.util.VoiceNoteCodec
import com.example.ui.theme.telemetryColors

/** Single dispatch bubble supporting text messages, structured GPS pin cards, inline voice notes, and ACK/retry status. */
@Composable
internal fun ChatBubble(
    message: DispatchMessage,
    onRetry: () -> Unit,
    onOpenPinOnMap: (Double, Double, String) -> Unit,
    playingVoicePath: String? = null,
    onTogglePlayVoice: (String) -> Unit = {},
) {
    val geoPin = remember(message.body) { ChatPinCodec.decode(message.body) }
    val voiceRef = remember(message.body) { VoiceNoteCodec.decodeLocalRef(message.body) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (message.isSelf) Alignment.End else Alignment.Start,
    ) {
        Text(
            text = "${message.sender} • ${message.transport}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )

        if (geoPin != null) {
            val telemetry = MaterialTheme.telemetryColors
            val isSos = geoPin.isSos
            val containerColor = when {
                isSos -> telemetry.sosStrobeAlert.copy(alpha = 0.24f)
                message.isSelf -> MaterialTheme.colorScheme.primaryContainer
                else -> MaterialTheme.colorScheme.secondaryContainer
            }
            val border = if (isSos) BorderStroke(1.5.dp, telemetry.thermalAlert) else null
            Surface(
                color = containerColor,
                border = border,
                shape = RoundedCornerShape(20.dp),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (isSos) {
                        Surface(
                            color = telemetry.sosStrobeAlert,
                            shape = CircleShape,
                        ) {
                            Text(
                                text = stringResource(R.string.comms_sos_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = telemetry.sosStrobeOnAlert,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = if (isSos) Icons.Rounded.Warning else Icons.Rounded.LocationOn,
                            contentDescription = null,
                            tint = if (isSos) telemetry.thermalAlert else telemetry.signalGood,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = geoPin.label,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Text(
                        text = TelemetryFormatters.formatCoordPair(geoPin.latitude, geoPin.longitude),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isSos) telemetry.thermalAlert else telemetry.elevation,
                    )
                    geoPin.altitudeMeters?.let { alt ->
                        Text(
                            text = stringResource(R.string.comms_pin_altitude_format, alt.toInt()),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FilledTonalButton(
                        onClick = { onOpenPinOnMap(geoPin.latitude, geoPin.longitude, geoPin.label) },
                        shape = CircleShape,
                        colors = if (isSos) {
                            ButtonDefaults.filledTonalButtonColors(
                                containerColor = telemetry.sosStrobeAlert,
                                contentColor = telemetry.sosStrobeOnAlert,
                            )
                        } else {
                            ButtonDefaults.filledTonalButtonColors()
                        },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag(TestTags.COMMS_VIEW_PIN_BUTTON),
                    ) {
                        Icon(Icons.Rounded.Map, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.comms_action_view_on_map))
                    }
                }
            }
        } else if (voiceRef != null) {
            val isPlaying = playingVoicePath == voiceRef.filePath
            Surface(
                color = if (message.isSelf) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.secondaryContainer
                },
                shape = RoundedCornerShape(20.dp),
            ) {
                Row(
                    modifier = Modifier.padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(
                        onClick = { onTogglePlayVoice(voiceRef.filePath) },
                        modifier = Modifier.testTag("${TestTags.COMMS_VOICE_PLAY_PREFIX}${message.id}"),
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(
                                if (isPlaying) R.string.cd_stop_voice_note else R.string.cd_play_voice_note,
                            ),
                            tint = if (message.isSelf) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            },
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Column {
                        Text(
                            text = voiceRef.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = if (message.isSelf) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            },
                            maxLines = 1,
                        )
                        Text(
                            text = "${stringResource(R.string.comms_voice_label)} • ${TelemetryFormatters.formatDuration(voiceRef.durationMillis)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            Surface(
                color = if (message.isSelf) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                },
                shape = RoundedCornerShape(
                    topStart = 22.dp,
                    topEnd = 22.dp,
                    bottomStart = if (message.isSelf) 22.dp else 6.dp,
                    bottomEnd = if (message.isSelf) 6.dp else 22.dp,
                ),
            ) {
                Text(
                    text = message.body,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (message.isSelf) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        ) {
            Text(
                text = TelemetryFormatters.formatClockTime(message.timestampMillis),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (message.isSelf) {
                when (message.deliveryStatus) {
                    DeliveryStatus.DELIVERED -> {
                        Icon(
                            imageVector = Icons.Rounded.DoneAll,
                            contentDescription = stringResource(R.string.cd_message_delivered),
                            tint = MaterialTheme.telemetryColors.signalGood,
                            modifier = Modifier.size(14.dp),
                        )
                    }

                    DeliveryStatus.SENT -> {
                        Icon(
                            imageVector = Icons.Rounded.Done,
                            contentDescription = stringResource(R.string.cd_message_sent),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                    }

                    DeliveryStatus.FAILED -> {
                        Text(
                            text = stringResource(R.string.comms_action_retry),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.telemetryColors.thermalAlert,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onRetry)
                                .padding(horizontal = 10.dp, vertical = 14.dp)
                                .testTag(TestTags.COMMS_RETRY_BUTTON),
                        )
                    }

                    else -> {
                        IconButton(
                            onClick = onRetry,
                            modifier = Modifier.testTag(TestTags.COMMS_RETRY_BUTTON),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.cd_retry_send_p2p),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
