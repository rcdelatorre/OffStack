package com.example.ui.audio

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.R
import com.example.core.common.TelemetryFormatters
import com.example.core.common.TestTags
import com.example.core.domain.model.AudioRecording
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.IconBadge
import com.example.ui.components.SquishCard
import com.example.ui.theme.telemetryColors
import java.io.File
import java.util.Locale

/**
 * Audio diagnostics & uncompressed WAV recorder screen powered by real FFT
 * analysis from [AudioCaptureEngine].
 */
@Composable
fun AudioScreen(
    uiState: AudioUiState,
    onStartMonitoring: () -> Unit,
    onStopMonitoring: () -> Unit,
    onMicGainChange: (Int) -> Unit,
    onToggleRecord: () -> Unit,
    onTogglePlayClip: (AudioRecording) -> Unit,
    onRenameClip: (AudioRecording, String) -> Unit,
    onDeleteClip: (AudioRecording) -> Unit,
    onShowMessage: (String) -> Unit,
    onConsumeFeedback: () -> Unit,
    onToggleTrigger: (Boolean) -> Unit = {},
    onTriggerThresholdChange: (Float) -> Unit = {},
    onTriggerHoldChange: (Long) -> Unit = {},
    onTogglePeakHold: (Boolean) -> Unit = {},
    onResetPeakHold: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val shareChooserTitle = stringResource(R.string.audio_share_chooser_title)
    val missingFileMsg = stringResource(R.string.audio_share_missing_file)
    var clipPendingRename by remember { mutableStateOf<AudioRecording?>(null) }
    var clipQuery by remember { mutableStateOf("") }
    var clipSort by remember { mutableStateOf(AudioClipSortOrder.NEWEST) }
    val clipSummary = remember(uiState.savedClips) { computeAudioClipSummary(uiState.savedClips) }
    val visibleClips = remember(uiState.savedClips, clipQuery, clipSort) {
        filterAndSortAudioClips(uiState.savedClips, clipQuery, clipSort)
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            onStartMonitoring()
        }
    }

    val shareClip: (AudioRecording) -> Unit = { clip ->
        val file = File(clip.filePath)
        if (!file.exists() || !file.isFile) {
            onShowMessage(missingFileMsg)
        } else {
            runCatching {
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file,
                )
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "audio/wav"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_TITLE, clip.title)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(sendIntent, shareChooserTitle))
            }.onFailure { error ->
                val message = if (error is ActivityNotFoundException) {
                    "No app available to share WAV audio"
                } else {
                    "Unable to share clip: ${error.localizedMessage ?: "error"}"
                }
                onShowMessage(message)
            }
        }
    }

    DisposableEffect(Unit) {
        onStartMonitoring()
        onDispose { onStopMonitoring() }
    }

    LaunchedEffect(uiState.feedbackMessage) {
        uiState.feedbackMessage?.let { msg ->
            onShowMessage(msg)
            onConsumeFeedback()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (!uiState.hasMicPermission) {
            EmptyStateCard(
                icon = Icons.Rounded.Mic,
                title = stringResource(R.string.audio_permission_title),
                body = stringResource(R.string.audio_permission_body),
                actionLabel = stringResource(R.string.audio_grant_permission),
                actionTestTag = TestTags.AUDIO_GRANT_PERMISSION_BUTTON,
                onAction = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
            )
        } else {
            // Spectrogram & Acoustic Telemetry Card
            SquishCard(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        IconBadge(
                            icon = Icons.Rounded.GraphicEq,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = stringResource(R.string.audio_title_spectrogram),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        FilterChip(
                            selected = uiState.peakHoldEnabled,
                            onClick = { onTogglePeakHold(!uiState.peakHoldEnabled) },
                            label = {
                                Text(
                                    text = stringResource(R.string.audio_peak_hold_label),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                            modifier = Modifier.testTag(TestTags.AUDIO_PEAK_HOLD_TOGGLE),
                        )
                        if (uiState.peakHoldEnabled) {
                            IconButton(
                                onClick = onResetPeakHold,
                                modifier = Modifier.testTag(TestTags.AUDIO_PEAK_HOLD_RESET),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = stringResource(R.string.cd_reset_peak_hold),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    SpectrogramCanvas(
                        bands = uiState.spectrum.bands,
                        peakHoldBands = uiState.peakHoldBands,
                        showPeakHold = uiState.peakHoldEnabled,
                    )

                    Spacer(modifier = Modifier.height(18.dp))

                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        shape = RoundedCornerShape(22.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.audio_title_analysis),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.telemetryColors.signalGood,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = uiState.spectrum.classification.label,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(18.dp),
                            ) {
                                Text(
                                    text = "${stringResource(R.string.audio_label_rms)}: ${String.format(Locale.US, "%.1f dBFS", uiState.spectrum.rmsDbFs)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "${stringResource(R.string.audio_label_peak_freq)}: ${uiState.spectrum.peakFrequencyHz.toInt()} Hz",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            // Mic Sensitivity Gain Slider
            SquishCard(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.audio_label_mic_gain),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "${uiState.micGainPercent}%",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Slider(
                        value = uiState.micGainPercent.toFloat(),
                        onValueChange = { onMicGainChange(it.toInt()) },
                        valueRange = 10f..100f,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            activeTrackColor = MaterialTheme.colorScheme.primaryContainer,
                            inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(TestTags.AUDIO_GAIN_SLIDER),
                    )
                }
            }

            DbTriggerCard(
                currentRmsDbFs = uiState.spectrum.rmsDbFs,
                triggerEnabled = uiState.triggerEnabled,
                isTriggeredRecording = uiState.isAutoTriggeredRecording,
                thresholdDbFs = uiState.triggerThresholdDbFs,
                holdMillis = uiState.triggerHoldMillis,
                onToggleTrigger = onToggleTrigger,
                onThresholdChange = onTriggerThresholdChange,
                onHoldChange = onTriggerHoldChange,
            )

            // Large Morphing Record FAB Container
            SquishCard(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = MaterialTheme.shapes.extraLarge,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp, horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = TelemetryFormatters.formatDuration(uiState.recordingElapsedMillis),
                        style = MaterialTheme.typography.displayLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )

                    Spacer(modifier = Modifier.height(22.dp))

                    val cornerRadius by animateDpAsState(
                        targetValue = if (uiState.isRecording) 30.dp else 52.dp,
                        animationSpec = spring(),
                        label = "record_morph_radius",
                    )

                    Box(
                        modifier = Modifier
                            .size(104.dp)
                            .clip(RoundedCornerShape(cornerRadius))
                            .background(MaterialTheme.telemetryColors.thermalAlert)
                            .clickable(onClick = onToggleRecord)
                            .testTag(TestTags.AUDIO_RECORD_BUTTON),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (uiState.isRecording) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .background(
                                        color = MaterialTheme.telemetryColors.onThermalAlert,
                                        shape = RoundedCornerShape(8.dp),
                                    ),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Mic,
                                contentDescription = stringResource(R.string.cd_record_toggle),
                                tint = MaterialTheme.telemetryColors.onThermalAlert,
                                modifier = Modifier.size(38.dp),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Text(
                        text = if (uiState.isRecording) {
                            stringResource(R.string.audio_status_recording)
                        } else {
                            stringResource(R.string.audio_status_idle)
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = if (uiState.isRecording) {
                            MaterialTheme.telemetryColors.thermalAlert
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }

        // Saved Clips Section (Always accessible even before mic permission)
        Text(
            text = stringResource(R.string.audio_saved_clips),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(top = 6.dp, start = 4.dp),
        )

        if (uiState.savedClips.isEmpty()) {
            Text(
                text = stringResource(R.string.audio_empty_clips),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, bottom = 12.dp),
            )
        } else {
            AudioClipSummaryHeader(summary = clipSummary)
            AudioClipSearchAndSort(
                query = clipQuery,
                sortOrder = clipSort,
                onQueryChange = { clipQuery = it },
                onSortChange = { clipSort = it },
            )
            if (visibleClips.isEmpty()) {
                Text(
                    text = stringResource(R.string.audio_clips_no_match),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, bottom = 12.dp),
                )
            } else {
                visibleClips.forEach { clip ->
                    SavedClipCard(
                        clip = clip,
                        isPlaying = uiState.playingClipId == clip.id,
                        onTogglePlay = { onTogglePlayClip(clip) },
                        onRename = { clipPendingRename = clip },
                        onShare = { shareClip(clip) },
                        onDelete = { onDeleteClip(clip) },
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }

    clipPendingRename?.let { target ->
        RenameClipDialog(
            initialTitle = target.title,
            onDismiss = { clipPendingRename = null },
            onConfirm = { updatedTitle ->
                onRenameClip(target, updatedTitle)
                clipPendingRename = null
            },
        )
    }
}
