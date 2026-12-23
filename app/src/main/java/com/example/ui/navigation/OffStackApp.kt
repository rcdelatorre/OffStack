package com.example.ui.navigation

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.AppContainer
import com.example.R
import com.example.core.common.TestTags
import com.example.core.domain.model.AppPreferences
import com.example.core.domain.model.NetworkBadgeState
import com.example.ui.audio.AudioScreen
import com.example.ui.audio.AudioViewModel
import com.example.ui.comms.CommsScreen
import com.example.ui.comms.CommsViewModel
import com.example.ui.components.NetworkStatusPill
import com.example.ui.map.MapScreen
import com.example.ui.map.MapViewModel
import com.example.ui.sensors.SensorsScreen
import com.example.ui.sensors.SensorsViewModel
import com.example.ui.settings.SettingsBottomSheet
import com.example.ui.settings.SettingsViewModel
import com.example.ui.theme.OffStackTheme
import com.example.ui.tools.ToolsScreen
import com.example.ui.tools.ToolsViewModel
import kotlinx.coroutines.launch

/**
 * Root Compose shell hosting OffStack's adaptive navigation chrome (`NavigationBar`
 * on compact phones, `NavigationRail` on expanded screens >= 600.dp), edge-to-edge
 * insets, connectivity status badge, screen wake-lock flag, and Settings sheet.
 */
@Composable
fun OffStackApp(
    container: AppContainer,
    sensorsViewModel: SensorsViewModel,
    commsViewModel: CommsViewModel,
    mapViewModel: MapViewModel,
    audioViewModel: AudioViewModel,
    toolsViewModel: ToolsViewModel,
    settingsViewModel: SettingsViewModel,
) {
    val preferences by container.preferences.preferencesFlow.collectAsStateWithLifecycle(
        initialValue = AppPreferences(),
    )
    val networkState by container.networkDiagnosticsSource.observeBadgeState()
        .collectAsStateWithLifecycle(initialValue = NetworkBadgeState.ZERO_NETWORK)

    val sensorsState by sensorsViewModel.uiState.collectAsStateWithLifecycle()
    val commsState by commsViewModel.uiState.collectAsStateWithLifecycle()
    val mapState by mapViewModel.uiState.collectAsStateWithLifecycle()
    val audioState by audioViewModel.uiState.collectAsStateWithLifecycle()
    val toolsState by toolsViewModel.uiState.collectAsStateWithLifecycle()
    val settingsState by settingsViewModel.uiState.collectAsStateWithLifecycle()

    var currentDestination by rememberSaveable { mutableStateOf(OffStackDestination.SENSORS) }
    var isSettingsOpen by rememberSaveable { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val showSnackbar: (String) -> Unit = { message ->
        coroutineScope.launch {
            snackbarHostState.showSnackbar(message)
        }
    }

    // Apply user's Keep Screen Awake preference directly to the hosting window.
    val context = LocalContext.current
    DisposableEffect(preferences.keepScreenAwake) {
        val window = (context as? Activity)?.window
        if (preferences.keepScreenAwake) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Return to the primary Sensors dashboard when pressing Back on secondary tabs.
    BackHandler(enabled = currentDestination != OffStackDestination.SENSORS) {
        currentDestination = OffStackDestination.SENSORS
    }

    OffStackTheme(contrastMode = preferences.themeContrast) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            val useNavRail = maxWidth >= 600.dp

            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                topBar = {
                    OffStackTopBar(
                        networkState = networkState,
                        onOpenSettings = { isSettingsOpen = true },
                    )
                },
                bottomBar = {
                    if (!useNavRail) {
                        OffStackBottomBar(
                            currentDestination = currentDestination,
                            onSelect = { currentDestination = it },
                        )
                    }
                },
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    if (useNavRail) {
                        OffStackNavigationRail(
                            currentDestination = currentDestination,
                            onSelect = { currentDestination = it },
                        )
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        AnimatedContent(
                            targetState = currentDestination,
                            transitionSpec = { fadeIn() togetherWith fadeOut() },
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 720.dp),
                            label = "destination_transition",
                        ) { destination ->
                            when (destination) {
                                OffStackDestination.SENSORS -> SensorsScreen(
                                    uiState = sensorsState,
                                    onToggleTare = sensorsViewModel::toggleTareCalibration,
                                    onSaveSnapshot = sensorsViewModel::saveManualSnapshot,
                                    onSetQnhDialogVisible = sensorsViewModel::setQnhDialogVisible,
                                    onUpdateQnh = sensorsViewModel::updateQnhPressure,
                                    onShowMessage = showSnackbar,
                                    onConsumeFeedback = sensorsViewModel::consumeFeedback,
                                    onToggleTrueNorth = sensorsViewModel::toggleTrueNorth,
                                )

                                OffStackDestination.COMMS -> CommsScreen(
                                    uiState = commsState,
                                    onSelectTab = commsViewModel::selectTab,
                                    onDraftChange = commsViewModel::updateDraft,
                                    onSendMessage = commsViewModel::sendLocalDispatch,
                                    onSendGpsPin = { commsViewModel.sendGpsPin(mapState.currentFix) },
                                    onSendSosAlert = { commsViewModel.sendSosAlert(mapState.currentFix) },
                                    onSetVoicePickerVisible = commsViewModel::setVoicePickerVisible,
                                    onSendVoiceNote = commsViewModel::sendVoiceNote,
                                    onTogglePlayVoice = commsViewModel::togglePlayVoiceNote,
                                    onToggleAutoReconnect = commsViewModel::setAutoReconnectEnabled,
                                    onReconnectLastPeer = commsViewModel::reconnectLastPeer,
                                    onRetryMessage = commsViewModel::retryMessage,
                                    onOpenPinOnMap = { lat, lon, _ ->
                                        mapViewModel.jumpToCoordinate(lat, lon)
                                        currentDestination = OffStackDestination.MAP
                                    },
                                    hasGnssFix = mapState.currentFix != null,
                                    onClearMessages = commsViewModel::clearDispatchLog,
                                    onToggleDiscovery = commsViewModel::togglePeerDiscovery,
                                    onConnectPeer = commsViewModel::connectToPeer,
                                    onDisconnectPeer = commsViewModel::disconnectPeer,
                                    onSetIdentityDialogVisible = commsViewModel::setIdentityDialogVisible,
                                    onSaveIdentity = commsViewModel::saveIdentity,
                                    onScanRf = commsViewModel::refreshPermissionsAndScan,
                                    onShowMessage = showSnackbar,
                                    onConsumeNotice = commsViewModel::consumeNotice,
                                )

                                OffStackDestination.MAP -> MapScreen(
                                    uiState = mapState,
                                    tileProvider = mapViewModel::getTileBitmap,
                                    onPermissionResult = mapViewModel::onLocationPermissionResult,
                                    onCameraTransform = mapViewModel::updateCamera,
                                    onAdjustZoom = mapViewModel::adjustZoom,
                                    onRecenter = mapViewModel::recenterOnGnss,
                                    onOpenMbtilesFile = mapViewModel::openMbtilesArchive,
                                    onCloseMbtiles = mapViewModel::closeActiveMbtiles,
                                    onDeleteMbtilesArchive = mapViewModel::deleteMbtilesArchive,
                                    onSetTargetWaypoint = mapViewModel::setTargetWaypoint,
                                    onSetSetupDialogVisible = mapViewModel::setSetupDialogVisible,
                                    onSetAddWaypointDialogVisible = mapViewModel::setAddWaypointDialogVisible,
                                    onSetCoordEntryDialogVisible = mapViewModel::setCoordEntryDialogVisible,
                                    onSetTripStatsDialogVisible = mapViewModel::setTripStatsDialogVisible,
                                    onSetWaypointsSheetVisible = mapViewModel::setWaypointsSheetVisible,
                                    onSaveWaypoint = mapViewModel::saveWaypoint,
                                    onSaveWaypointWithCategory = mapViewModel::saveWaypoint,
                                    onUpdateWaypoint = mapViewModel::updateWaypoint,
                                    onSaveWaypointAtCoordinate = mapViewModel::saveWaypointAtCoordinate,
                                    onJumpToCoordinate = mapViewModel::jumpToCoordinate,
                                    onDeleteWaypoint = mapViewModel::deleteWaypoint,
                                    onImportGpx = mapViewModel::importGpxContent,
                                    onBuildGpxExport = mapViewModel::buildGpxExport,
                                    onClearRoute = mapViewModel::clearImportedRoute,
                                    onClearTrack = mapViewModel::clearTrackPoints,
                                    onShowMessage = showSnackbar,
                                    onConsumeFeedback = mapViewModel::consumeFeedback,
                                    onToggleTrueNorth = mapViewModel::toggleTrueNorth,
                                    onCycleCoordinateFormat = mapViewModel::cycleCoordinateFormat,
                                )

                                OffStackDestination.AUDIO -> AudioScreen(
                                    uiState = audioState,
                                    onStartMonitoring = audioViewModel::startMonitoringIfPermitted,
                                    onStopMonitoring = audioViewModel::stopMonitoring,
                                    onMicGainChange = audioViewModel::updateMicGain,
                                    onToggleRecord = audioViewModel::toggleRecording,
                                    onTogglePlayClip = audioViewModel::togglePlayClip,
                                    onRenameClip = audioViewModel::renameClip,
                                    onDeleteClip = audioViewModel::deleteClip,
                                    onShowMessage = showSnackbar,
                                    onConsumeFeedback = audioViewModel::consumeFeedback,
                                    onToggleTrigger = audioViewModel::setTriggerEnabled,
                                    onTriggerThresholdChange = audioViewModel::updateTriggerThresholdDbFs,
                                    onTriggerHoldChange = audioViewModel::updateTriggerHoldMillis,
                                    onTogglePeakHold = audioViewModel::setPeakHoldEnabled,
                                    onResetPeakHold = audioViewModel::resetPeakHold,
                                )

                                OffStackDestination.TOOLS -> ToolsScreen(
                                    uiState = toolsState,
                                    onSetAutoSaveLogs = toolsViewModel::setAutoSaveLogs,
                                    onSetKeepScreenAwake = toolsViewModel::setKeepScreenAwake,
                                    onSetMetricUnits = toolsViewModel::setMetricUnits,
                                    onSetUseTrueNorth = toolsViewModel::setUseTrueNorth,
                                    onOpenDialog = toolsViewModel::openDialog,
                                    onCloseDialog = toolsViewModel::closeDialog,
                                    onTransmitMorse = toolsViewModel::transmitMorse,
                                    onStopMorse = toolsViewModel::stopMorseTransmission,
                                    onClearLogs = toolsViewModel::clearSensorLogs,
                                    onDeleteLog = toolsViewModel::deleteSensorLog,
                                    onBuildLogsCsv = toolsViewModel::buildSensorLogsCsv,
                                    onBuildLogsText = toolsViewModel::buildSensorLogsText,
                                    onRefreshNetworkDiag = toolsViewModel::runNetworkCheck,
                                    onShowMessage = showSnackbar,
                                    currentFix = mapState.currentFix,
                                    onStartSosBeacon = toolsViewModel::startSosBeacon,
                                    onAddChecklistItem = toolsViewModel::addChecklistItem,
                                    onToggleChecklistItem = toolsViewModel::toggleChecklistItem,
                                    onDeleteChecklistItem = toolsViewModel::deleteChecklistItem,
                                    onResetChecklistChecks = toolsViewModel::resetChecklistChecks,
                                    onLoadStarterChecklist = toolsViewModel::loadStarterChecklist,
                                    onBuildBackupJson = toolsViewModel::buildBackupJson,
                                    onRestoreBackupJson = toolsViewModel::restoreBackupJson,
                                )
                            }
                        }
                    }
                }
            }

            if (isSettingsOpen) {
                SettingsBottomSheet(
                    uiState = settingsState,
                    onRefreshDiagnostics = settingsViewModel::refreshDiagnostics,
                    onSelectContrast = settingsViewModel::setThemeContrast,
                    onToggleGpsOnly = settingsViewModel::setGpsOnlyMode,
                    onSelectCoordinateFormat = settingsViewModel::setCoordinateFormat,
                    onClearLogs = settingsViewModel::clearLogs,
                    onSetHardwareDialogVisible = settingsViewModel::setHardwareDialogVisible,
                    onDismiss = { isSettingsOpen = false },
                )
            }
        }
    }
}

@Composable
private fun OffStackTopBar(
    networkState: NetworkBadgeState,
    onOpenSettings: () -> Unit,
) {
    val statusLabel = when (networkState) {
        NetworkBadgeState.ZERO_NETWORK -> stringResource(R.string.status_zero_network)
        NetworkBadgeState.LOCAL_LINK -> stringResource(R.string.status_local_link)
        NetworkBadgeState.CONNECTED -> stringResource(R.string.status_online)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column {
            Text(
                text = stringResource(R.string.app_header_title),
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            NetworkStatusPill(
                state = networkState,
                label = statusLabel,
                modifier = Modifier.testTag(TestTags.NETWORK_BADGE),
            )

            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier.testTag(TestTags.SETTINGS_BUTTON),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = stringResource(R.string.cd_settings_button),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun OffStackBottomBar(
    currentDestination: OffStackDestination,
    onSelect: (OffStackDestination) -> Unit,
) {
    NavigationBar(
        modifier = Modifier.clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 2.dp,
    ) {
        OffStackDestination.entries.forEach { destination ->
            val selected = currentDestination == destination
            NavigationBarItem(
                selected = selected,
                onClick = { onSelect(destination) },
                icon = {
                    Icon(
                        imageVector = if (selected) destination.selectedIcon else destination.unselectedIcon,
                        contentDescription = stringResource(destination.labelRes),
                    )
                },
                label = {
                    Text(
                        text = stringResource(destination.labelRes),
                        style = MaterialTheme.typography.labelMedium,
                    )
                },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                    indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                modifier = Modifier.testTag(destination.testTag),
            )
        }
    }
}

@Composable
private fun OffStackNavigationRail(
    currentDestination: OffStackDestination,
    onSelect: (OffStackDestination) -> Unit,
) {
    NavigationRail(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxHeight(),
    ) {
        OffStackDestination.entries.forEach { destination ->
            val selected = currentDestination == destination
            NavigationRailItem(
                selected = selected,
                onClick = { onSelect(destination) },
                icon = {
                    Icon(
                        imageVector = if (selected) destination.selectedIcon else destination.unselectedIcon,
                        contentDescription = stringResource(destination.labelRes),
                    )
                },
                label = {
                    Text(
                        text = stringResource(destination.labelRes),
                        style = MaterialTheme.typography.labelMedium,
                    )
                },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                    indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                modifier = Modifier.testTag(destination.testTag),
            )
        }
    }
}
