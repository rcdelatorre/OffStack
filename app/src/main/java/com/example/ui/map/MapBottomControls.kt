package com.example.ui.map

import android.Manifest
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLocationAlt
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.common.TestTags
import com.example.core.domain.model.GnssStatus
import com.example.ui.components.SquishCard

/** Bottom map action bar for clearing GPX routes, granting GNSS, dropping pins, waypoints, and MBTiles setup. */
@Composable
internal fun MapBottomControls(
    uiState: MapUiState,
    onRequestLocation: (Array<String>) -> Unit,
    onDropWaypoint: () -> Unit,
    onOpenWaypoints: () -> Unit,
    onOpenArchiveManager: () -> Unit,
    onClearRoute: () -> Unit,
    onClearTripOverlay: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (uiState.activeTripOverlayName != null) {
            FilledTonalButton(
                onClick = onClearTripOverlay,
                modifier = Modifier.testTag(TestTags.MAP_CLEAR_TRIP_OVERLAY_BUTTON),
                shape = CircleShape,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ),
            ) {
                Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.map_trip_clear_overlay, uiState.activeTripOverlayName))
            }
        }

        if (uiState.importedRoutePoints.isNotEmpty()) {
            FilledTonalButton(
                onClick = onClearRoute,
                modifier = Modifier.testTag(TestTags.MAP_CLEAR_ROUTE_BUTTON),
                shape = CircleShape,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ),
            ) {
                Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.map_action_clear_route, uiState.importedRoutePoints.size))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (uiState.gnssStatus == GnssStatus.NO_PERMISSION) {
                Button(
                    onClick = {
                        onRequestLocation(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION,
                            ),
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag(TestTags.MAP_GRANT_PERMISSION_BUTTON),
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                ) {
                    Icon(Icons.Rounded.GpsFixed, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.map_action_grant_location))
                }
            } else {
                FilledTonalButton(
                    onClick = onDropWaypoint,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag(TestTags.MAP_DROP_WAYPOINT_BUTTON),
                    shape = CircleShape,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                ) {
                    Icon(Icons.Rounded.AddLocationAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.map_action_drop_waypoint))
                }
            }

            FilledTonalButton(
                onClick = onOpenWaypoints,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag(TestTags.MAP_WAYPOINTS_BUTTON),
                shape = CircleShape,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.95f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
            ) {
                Icon(Icons.Rounded.Bookmarks, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.map_action_waypoints, uiState.waypoints.size))
            }
        }

        SquishCard(
            onClick = onOpenArchiveManager,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.95f),
            shape = CircleShape,
            modifier = Modifier.testTag(TestTags.MAP_SETUP_BANNER),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Storage,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = uiState.activeMbtiles?.let { "Offline Map: ${it.archiveName}" }
                        ?: stringResource(R.string.map_banner_offline_setup),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
        }
    }
}
