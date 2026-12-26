package com.example.ui.audio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.common.TelemetryFormatters
import com.example.core.common.TestTags
import com.example.core.domain.model.AudioRecording

/** Sort orders supported by the Audio screen's Saved Field Clips library. */
enum class AudioClipSortOrder(val label: String) {
    NEWEST("Newest"),
    LONGEST("Longest"),
    LARGEST("Largest"),
    NAME("Name"),
}

/** Aggregate statistics across all saved WAV field clips. */
data class AudioClipSummary(
    val count: Int,
    val totalDurationMillis: Long,
    val totalSizeBytes: Long,
)

/** Computes total count, duration, and disk footprint across [clips]. */
fun computeAudioClipSummary(clips: List<AudioRecording>): AudioClipSummary = AudioClipSummary(
    count = clips.size,
    totalDurationMillis = clips.sumOf { it.durationMillis.coerceAtLeast(0L) },
    totalSizeBytes = clips.sumOf { it.sizeBytes.coerceAtLeast(0L) },
)

/** Pure filter + sort pipeline for saved audio clips. */
fun filterAndSortAudioClips(
    clips: List<AudioRecording>,
    query: String,
    sortOrder: AudioClipSortOrder,
): List<AudioRecording> {
    val needle = query.trim()
    val filtered = if (needle.isEmpty()) {
        clips
    } else {
        clips.filter { it.title.contains(needle, ignoreCase = true) }
    }
    return when (sortOrder) {
        AudioClipSortOrder.NEWEST -> filtered.sortedByDescending { it.createdAtMillis }
        AudioClipSortOrder.LONGEST -> filtered.sortedByDescending { it.durationMillis }
        AudioClipSortOrder.LARGEST -> filtered.sortedByDescending { it.sizeBytes }
        AudioClipSortOrder.NAME -> filtered.sortedBy { it.title.lowercase() }
    }
}

/** Summary header card showing clip count, combined duration, and total storage used. */
@Composable
internal fun AudioClipSummaryHeader(
    summary: AudioClipSummary,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
            .fillMaxWidth()
            .testTag(TestTags.AUDIO_SUMMARY_CARD),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.LibraryMusic,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = pluralStringResource(R.plurals.audio_summary_count, summary.count, summary.count),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "${TelemetryFormatters.formatDuration(summary.totalDurationMillis)} total • ${TelemetryFormatters.formatBytes(summary.totalSizeBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Case-insensitive search bar and sort chip row for Saved Field Clips. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AudioClipSearchAndSort(
    query: String,
    sortOrder: AudioClipSortOrder,
    onQueryChange: (String) -> Unit,
    onSortChange: (AudioClipSortOrder) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            placeholder = { Text(stringResource(R.string.audio_search_hint)) },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.audio_search_clear),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            },
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(TestTags.AUDIO_SEARCH_INPUT),
        )

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            AudioClipSortOrder.entries.forEach { order ->
                FilterChip(
                    selected = sortOrder == order,
                    onClick = { onSortChange(order) },
                    label = {
                        Text(
                            text = order.label,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    },
                    modifier = Modifier.testTag(TestTags.AUDIO_SORT_PREFIX + order.name.lowercase()),
                )
            }
        }
    }
}
