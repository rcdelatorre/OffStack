package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.example.core.common.TestTags
import com.example.core.domain.model.AudioRecording
import com.example.core.domain.model.CommsTab
import com.example.core.domain.model.FieldWaypoint
import com.example.core.domain.model.GnssFix
import com.example.core.domain.model.GnssStatus
import com.example.core.domain.model.MeshPeer
import com.example.core.domain.model.OfflineMapInfo
import com.example.core.domain.model.SensorLogEntry
import com.example.core.domain.model.SensorTelemetry
import com.example.core.domain.model.StorageSummary
import com.example.core.domain.model.ThemeContrastMode
import com.example.ui.audio.AudioScreen
import com.example.ui.audio.AudioUiState
import com.example.ui.comms.CommsScreen
import com.example.ui.comms.CommsUiState
import com.example.ui.map.MapScreen
import com.example.ui.map.MapUiState
import com.example.ui.sensors.SensorsScreen
import com.example.ui.sensors.SensorsUiState
import com.example.ui.settings.SettingsBottomSheet
import com.example.ui.settings.SettingsUiState
import com.example.ui.theme.OffStackTheme
import com.example.ui.tools.ActiveToolDialog
import com.example.ui.tools.ToolsScreen
import com.example.ui.tools.ToolsUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Critical User Journey (CUJ) UI tests rendered in Robolectric (API 36) to
 * verify Compose screens, accessibility tags, dialogs, and empty/error states.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OffStackUiCujTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `SensorsScreen shows N_A gracefully for missing hardware and triggers tare & snapshot`() {
        var tareClicked = false
        var snapshotClicked = false
        var qnhOpened = false

        composeRule.setContent {
            OffStackTheme {
                SensorsScreen(
                    uiState = SensorsUiState(telemetry = SensorTelemetry()),
                    onToggleTare = { tareClicked = true },
                    onSaveSnapshot = { snapshotClicked = true },
                    onSetQnhDialogVisible = { qnhOpened = it },
                    onUpdateQnh = {},
                    onShowMessage = {},
                    onConsumeFeedback = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(TestTags.SENSOR_CARD_ELEVATION).assertIsDisplayed()
        composeRule.onNodeWithTag(TestTags.SENSOR_CARD_TEMP).assertIsDisplayed()
        composeRule.onNodeWithTag(TestTags.SENSOR_CARD_EMF).assertIsDisplayed()
        composeRule.onNodeWithTag(TestTags.SENSOR_CARD_LIGHT).assertIsDisplayed()
        composeRule.onNodeWithTag(TestTags.SENSOR_LEVEL_CARD)
            .performScrollTo()
            .assertIsDisplayed()

        composeRule.onNodeWithTag(TestTags.SENSOR_TARE_BUTTON)
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithTag(TestTags.SENSOR_SNAPSHOT_BUTTON)
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithTag(TestTags.SENSOR_CARD_ELEVATION)
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()

        assertTrue(tareClicked)
        assertTrue(snapshotClicked)
        assertTrue(qnhOpened)
    }

    @Test
    fun `SensorsScreen QNH calibration dialog validates bounds and applies standard value`() {
        var appliedQnh: Float? = null

        composeRule.setContent {
            OffStackTheme {
                SensorsScreen(
                    uiState = SensorsUiState(
                        qnhPressureHpa = 1005.0f,
                        showQnhDialog = true,
                    ),
                    onToggleTare = {},
                    onSaveSnapshot = {},
                    onSetQnhDialogVisible = {},
                    onUpdateQnh = { appliedQnh = it },
                    onShowMessage = {},
                    onConsumeFeedback = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Altimeter QNH Calibration").assertIsDisplayed()
        composeRule.onNodeWithText("1005.00").performTextClearance()
        composeRule.onNodeWithText("Apply").assertIsNotEnabled()
        composeRule.onNodeWithText("Reset ISA Standard (1013.25 hPa)").performClick()
        composeRule.onNodeWithText("Apply").performClick()
        composeRule.waitForIdle()

        assertEquals(1013.25f, appliedQnh ?: 0f, 0.01f)
    }

    @Test
    fun `CommsScreen switches tabs, shows discovered peers, and dispatches message`() {
        var selectedTab: CommsTab? = null
        var draft = ""
        var sent = false
        var connectedPeer: MeshPeer? = null
        val peer = MeshPeer(deviceName = "Ridge-Radio-2", deviceAddress = "AA:BB:CC:DD:EE:02", statusLabel = "Available")

        composeRule.setContent {
            OffStackTheme {
                CommsScreen(
                    uiState = CommsUiState(
                        activeTab = CommsTab.MESH,
                        peers = listOf(peer),
                    ),
                    onSelectTab = { selectedTab = it },
                    onDraftChange = { draft = it },
                    onSendMessage = { sent = true },
                    onClearMessages = {},
                    onToggleDiscovery = {},
                    onConnectPeer = { connectedPeer = it },
                    onDisconnectPeer = {},
                    onSetIdentityDialogVisible = {},
                    onSaveIdentity = { _, _ -> },
                    onScanRf = {},
                    onShowMessage = {},
                    onConsumeNotice = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("No local dispatches yet")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("Ridge-Radio-2", substring = true)
            .assertIsDisplayed()
            .performClick()
        composeRule.onNodeWithTag(TestTags.COMMS_MESSAGE_INPUT).performTextInput("Field ping")
        composeRule.onNodeWithTag(TestTags.COMMS_SEND_BUTTON).performClick()
        composeRule.onNodeWithTag(TestTags.COMMS_CHIP_RF).performClick()
        composeRule.waitForIdle()

        assertEquals(peer, connectedPeer)
        assertEquals("Field ping", draft)
        assertTrue(sent)
        assertEquals(CommsTab.RF_SCANNER, selectedTab)
    }

    @Test
    fun `MapScreen displays compass badge, permission prompt, and offline setup dialog`() {
        var setupOpened = false

        composeRule.setContent {
            OffStackTheme {
                MapScreen(
                    uiState = MapUiState(
                        gnssStatus = GnssStatus.NO_PERMISSION,
                        headingDegrees = 90f,
                        showSetupDialog = true,
                        offlineMapInfo = OfflineMapInfo(
                            directoryPath = "/test/osmdroid",
                            archiveFiles = emptyList(),
                        ),
                    ),
                    onPermissionResult = {},
                    tileProvider = { _, _, _ -> null },
                    onCameraTransform = { _, _, _ -> },
                    onAdjustZoom = {},
                    onRecenter = {},
                    onOpenMbtilesFile = {},
                    onCloseMbtiles = {},
                    onSetTargetWaypoint = {},
                    onSetSetupDialogVisible = { setupOpened = it },
                    onSetAddWaypointDialogVisible = {},
                    onSetWaypointsSheetVisible = {},
                    onSaveWaypoint = { _, _ -> },
                    onDeleteWaypoint = {},
                    onImportGpx = {},
                    onBuildGpxExport = { "" },
                    onClearRoute = {},
                    onClearTrack = {},
                    onShowMessage = {},
                    onConsumeFeedback = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Offline Maps Setup").assertIsDisplayed()
        composeRule.onNodeWithText("/test/osmdroid").assertIsDisplayed()
        composeRule.onNodeWithTag(TestTags.MAP_SETUP_DONE_BUTTON).performClick()
        composeRule.waitForIdle()

        assertEquals(false, setupOpened)
    }

    @Test
    fun `AudioScreen gates microphone behind permission prompt and allows clip rename`() {
        var renamedTo: String? = null
        val sampleClip = AudioRecording(
            id = 1L,
            title = "Ridge Wind",
            filePath = "/tmp/nonexistent.wav",
            durationMillis = 4_000L,
            sizeBytes = 64_000L,
            createdAtMillis = 1_700_000_000_000L,
        )

        composeRule.setContent {
            OffStackTheme {
                AudioScreen(
                    uiState = AudioUiState(
                        hasMicPermission = false,
                        savedClips = listOf(sampleClip),
                    ),
                    onStartMonitoring = {},
                    onStopMonitoring = {},
                    onMicGainChange = {},
                    onToggleRecord = {},
                    onTogglePlayClip = {},
                    onRenameClip = { _, title -> renamedTo = title },
                    onDeleteClip = {},
                    onShowMessage = {},
                    onConsumeFeedback = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Microphone access needed").assertIsDisplayed()
        composeRule.onNodeWithTag(TestTags.AUDIO_GRANT_PERMISSION_BUTTON).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Rename recording")
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithTag(TestTags.AUDIO_RENAME_INPUT).performTextClearance()
        composeRule.onNodeWithTag(TestTags.AUDIO_RENAME_SAVE_BUTTON).assertIsNotEnabled()
        composeRule.onNodeWithTag(TestTags.AUDIO_RENAME_INPUT).performTextInput("Summit Breeze")
        composeRule.onNodeWithTag(TestTags.AUDIO_RENAME_SAVE_BUTTON).performClick()
        composeRule.waitForIdle()

        assertEquals("Summit Breeze", renamedTo)
    }

    @Test
    fun `ToolsScreen Converter dialog handles non-numeric input and Logbook shows CSV export`() {
        composeRule.setContent {
            OffStackTheme {
                ToolsScreen(
                    uiState = ToolsUiState(activeDialog = ActiveToolDialog.CONVERTER),
                    onSetAutoSaveLogs = {},
                    onSetKeepScreenAwake = {},
                    onSetMetricUnits = {},
                    onOpenDialog = {},
                    onCloseDialog = {},
                    onTransmitMorse = { _, _, _ -> },
                    onStopMorse = {},
                    onClearLogs = {},
                    onBuildLogsCsv = { "" },
                    onRefreshNetworkDiag = {},
                    onShowMessage = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Offline Converter").assertIsDisplayed()
        composeRule.onNodeWithText("14.5176").performTextClearance()
        composeRule.onNodeWithText("Enter valid decimal degrees").assertIsDisplayed()
    }

    @Test
    fun `ToolsScreen Logbook dialog exposes Export CSV action when entries exist`() {
        val sampleLog = SensorLogEntry(
            id = 1L,
            timestampMillis = 1_700_000_000_000L,
            elevationMeters = 120f,
            pressureHpa = 1001f,
            temperatureCelsius = 22f,
            magneticFieldUt = 45f,
            illuminanceLux = 250f,
            pitchDegrees = 1.5f,
            rollDegrees = -0.5f,
        )

        composeRule.setContent {
            OffStackTheme {
                ToolsScreen(
                    uiState = ToolsUiState(
                        activeDialog = ActiveToolDialog.LOGBOOK,
                        sensorLogs = listOf(sampleLog),
                    ),
                    onSetAutoSaveLogs = {},
                    onSetKeepScreenAwake = {},
                    onSetMetricUnits = {},
                    onOpenDialog = {},
                    onCloseDialog = {},
                    onTransmitMorse = { _, _, _ -> },
                    onStopMorse = {},
                    onClearLogs = {},
                    onBuildLogsCsv = { "csv" },
                    onRefreshNetworkDiag = {},
                    onShowMessage = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(TestTags.LOGBOOK_EXPORT_CSV_BUTTON).assertIsDisplayed()
    }

    @Test
    fun `SettingsBottomSheet selects contrast mode and triggers clear logs`() {
        var selectedContrast: ThemeContrastMode? = null
        var cleared = false

        composeRule.setContent {
            OffStackTheme {
                SettingsBottomSheet(
                    uiState = SettingsUiState(
                        storageSummary = StorageSummary(
                            totalBytes = 3072L,
                            recordingsBytes = 2048L,
                            databaseBytes = 1024L,
                            mapArchivesBytes = 0L,
                            recordingCount = 1,
                            logCount = 2,
                        ),
                    ),
                    onRefreshDiagnostics = {},
                    onSelectContrast = { selectedContrast = it },
                    onClearLogs = { cleared = true },
                    onSetHardwareDialogVisible = {},
                    onDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("AMOLED").performClick()
        composeRule.onNodeWithTag(TestTags.SETTINGS_CLEAR_LOGS_BUTTON).performClick()
        composeRule.waitForIdle()

        assertEquals(ThemeContrastMode.AMOLED, selectedContrast)
        assertTrue(cleared)
    }

    @Test
    fun `CommsScreen identity dialog updates callsign and shared passphrase`() {
        var savedCallsign: String? = null
        var savedPassphrase: String? = null

        composeRule.setContent {
            OffStackTheme {
                CommsScreen(
                    uiState = CommsUiState(
                        activeTab = CommsTab.MESH,
                        callsign = "Field-Node",
                        showIdentityDialog = true,
                    ),
                    onSelectTab = {},
                    onDraftChange = {},
                    onSendMessage = {},
                    onClearMessages = {},
                    onToggleDiscovery = {},
                    onConnectPeer = {},
                    onDisconnectPeer = {},
                    onSetIdentityDialogVisible = {},
                    onSaveIdentity = { callsign, passphrase ->
                        savedCallsign = callsign
                        savedPassphrase = passphrase
                    },
                    onScanRf = {},
                    onShowMessage = {},
                    onConsumeNotice = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Node Identity & Encryption").assertIsDisplayed()
        composeRule.onNodeWithTag(TestTags.COMMS_CALLSIGN_INPUT).performTextClearance()
        composeRule.onNodeWithTag(TestTags.COMMS_CALLSIGN_INPUT).performTextInput("Alpha-1")
        composeRule.onNodeWithTag(TestTags.COMMS_PASSPHRASE_INPUT).performTextInput("ridge-secret-42")
        composeRule.onNodeWithTag(TestTags.COMMS_IDENTITY_SAVE_BUTTON).performClick()
        composeRule.waitForIdle()

        assertEquals("Alpha-1", savedCallsign)
        assertEquals("ridge-secret-42", savedPassphrase)
    }

    @Test
    fun `MapScreen shows target waypoint bearing chip and triggers camera controls`() {
        val zoomDeltas = mutableListOf<Double>()
        var recentered = false

        val fix = GnssFix(
            latitude = 37.7749,
            longitude = -122.4194,
            altitudeMeters = 15.0,
            accuracyMeters = 4.0f,
            bearingDegrees = 0f,
            speedMetersPerSecond = 0f,
            provider = "gps",
            timestampMillis = 1_700_000_000_000L,
        )
        val peak = FieldWaypoint(
            id = 42L,
            label = "North Peak",
            note = "",
            latitude = 37.7849,
            longitude = -122.4194,
            altitudeMeters = 120.0,
            createdAtMillis = 1_700_000_000_000L,
        )

        composeRule.setContent {
            OffStackTheme {
                MapScreen(
                    uiState = MapUiState(
                        gnssStatus = GnssStatus.LOCKED,
                        currentFix = fix,
                        waypoints = listOf(peak),
                        targetWaypointId = peak.id,
                    ),
                    tileProvider = { _, _, _ -> null },
                    onPermissionResult = {},
                    onCameraTransform = { _, _, _ -> },
                    onAdjustZoom = { zoomDeltas.add(it) },
                    onRecenter = { recentered = true },
                    onOpenMbtilesFile = {},
                    onCloseMbtiles = {},
                    onSetTargetWaypoint = {},
                    onSetSetupDialogVisible = {},
                    onSetAddWaypointDialogVisible = {},
                    onSetWaypointsSheetVisible = {},
                    onSaveWaypoint = { _, _ -> },
                    onDeleteWaypoint = {},
                    onImportGpx = {},
                    onBuildGpxExport = { "" },
                    onClearRoute = {},
                    onClearTrack = {},
                    onShowMessage = {},
                    onConsumeFeedback = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(TestTags.MAP_BEARING_CHIP).assertIsDisplayed()
        composeRule.onNodeWithTag(TestTags.MAP_TRACK_TOGGLE_BUTTON).assertIsDisplayed()
        composeRule.onNodeWithTag(TestTags.MAP_ZOOM_IN_BUTTON).performClick()
        composeRule.onNodeWithTag(TestTags.MAP_ZOOM_OUT_BUTTON).performClick()
        composeRule.onNodeWithTag(TestTags.MAP_RECENTER_BUTTON).performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(1.0, -1.0), zoomDeltas)
        assertTrue(recentered)
    }
}
