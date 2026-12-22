package com.example.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.R
import com.example.core.common.TestTags

/**
 * Type-safe top-level destinations across OffStack's bottom navigation bar
 * and adaptive navigation rail.
 */
enum class OffStackDestination(
    val routeId: String,
    @param:StringRes val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
) {
    SENSORS(
        routeId = "sensors",
        labelRes = R.string.nav_sensors,
        selectedIcon = Icons.Rounded.Speed,
        unselectedIcon = Icons.Outlined.Speed,
        testTag = TestTags.NAV_SENSORS,
    ),
    COMMS(
        routeId = "comms",
        labelRes = R.string.nav_comms,
        selectedIcon = Icons.Rounded.Radio,
        unselectedIcon = Icons.Outlined.Radio,
        testTag = TestTags.NAV_COMMS,
    ),
    MAP(
        routeId = "map",
        labelRes = R.string.nav_map,
        selectedIcon = Icons.Rounded.Map,
        unselectedIcon = Icons.Outlined.Map,
        testTag = TestTags.NAV_MAP,
    ),
    AUDIO(
        routeId = "audio",
        labelRes = R.string.nav_audio,
        selectedIcon = Icons.Rounded.GraphicEq,
        unselectedIcon = Icons.Outlined.GraphicEq,
        testTag = TestTags.NAV_AUDIO,
    ),
    TOOLS(
        routeId = "tools",
        labelRes = R.string.nav_tools,
        selectedIcon = Icons.Rounded.GridView,
        unselectedIcon = Icons.Outlined.GridView,
        testTag = TestTags.NAV_TOOLS,
    ),
}
