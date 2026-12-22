package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.core.common.TestTags
import com.example.core.domain.model.MapArchiveEntry
import com.example.core.domain.util.TrackStats
import com.example.ui.map.OfflineMapManagerDialog
import com.example.ui.map.TripStatsDialog
import com.example.ui.theme.OffStackTheme
import com.example.ui.tools.BackupRestoreDialog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Robolectric Compose UI tests covering dialogs previously untested in CUJ suites:
 * BackupRestoreDialog, OfflineMapManagerDialog, and TripStatsDialog.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-mdpi")
class DialogUiHardeningTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    // Compose BOM 2026.06.01 + Robolectric 4.16.1 hits AppNotIdleException when
    // OutlinedTextField is hosted inside AlertDialog at taller viewports (e.g. w412dp-h915dp).
    @Config(sdk = [36], qualifiers = "w320dp-h470dp-mdpi")
    fun `BackupRestoreDialog passes passphrase and replaceExisting flag on export and import`() {
        var exportedPassphrase: String? = null
        var importedArgs: Pair<String, Boolean>? = null
        var dismissed = false

        composeRule.setContent {
            OffStackTheme {
                BackupRestoreDialog(
                    onExport = { exportedPassphrase = it },
                    onImport = { pass, replace -> importedArgs = pass to replace },
                    onDismiss = { dismissed = true },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(TestTags.BACKUP_EXPORT_BUTTON).performScrollTo().performClick()
        assertEquals("", exportedPassphrase)

        composeRule.onNodeWithTag(TestTags.BACKUP_REPLACE_SWITCH).performScrollTo().performClick()
        composeRule.onNodeWithTag(TestTags.BACKUP_PASSPHRASE_INPUT).performScrollTo().performTextInput("ridge-key-99")
        composeRule.onNodeWithTag(TestTags.BACKUP_EXPORT_BUTTON).performScrollTo().performClick()
        composeRule.onNodeWithTag(TestTags.BACKUP_IMPORT_BUTTON).performScrollTo().performClick()
        composeRule.onNodeWithTag(TestTags.BACKUP_DONE_BUTTON).performClick()
        composeRule.waitForIdle()

        assertEquals("ridge-key-99", exportedPassphrase)
        assertEquals("ridge-key-99" to true, importedArgs)
        assertTrue(dismissed)
    }

    @Test
    fun `OfflineMapManagerDialog supports selecting, deleting, and switching to vector grid`() {
        val alpha = MapArchiveEntry(
            fileName = "alpha.mbtiles",
            filePath = "/tmp/alpha.mbtiles",
            sizeBytes = 2048L,
        )
        val bravo = MapArchiveEntry(
            fileName = "bravo.mbtiles",
            filePath = "/tmp/bravo.mbtiles",
            sizeBytes = 4096L,
        )

        var selected: File? = null
        var deleted: MapArchiveEntry? = null
        var closedMap = false

        composeRule.setContent {
            OffStackTheme {
                OfflineMapManagerDialog(
                    directoryPath = "/tmp",
                    entries = listOf(alpha, bravo),
                    activeArchivePath = alpha.filePath,
                    activeArchiveName = alpha.fileName,
                    onLoadMbtiles = {},
                    onSelectArchive = { selected = it },
                    onDeleteArchive = { deleted = it },
                    onCloseActiveMap = { closedMap = true },
                    onDismiss = {},
                    onCopyPath = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(TestTags.MAP_ARCHIVE_ITEM_PREFIX + alpha.fileName).assertIsDisplayed()
        composeRule.onNodeWithTag(TestTags.MAP_ARCHIVE_DELETE_PREFIX + bravo.fileName).performClick()
        assertEquals(bravo, deleted)

        composeRule.onNodeWithTag(TestTags.MAP_SWITCH_GRID_BUTTON).performClick()
        assertTrue(closedMap)

        composeRule.onNodeWithTag(TestTags.MAP_ARCHIVE_ITEM_PREFIX + bravo.fileName).performClick()
        assertEquals(File(bravo.filePath), selected)
    }

    @Test
    fun `TripStatsDialog renders stats and triggers clear track`() {
        var cleared = false
        var dismissed = false

        composeRule.setContent {
            OffStackTheme {
                TripStatsDialog(
                    stats = TrackStats(
                        pointCount = 12,
                        totalDistanceMeters = 1_520.0,
                        elapsedMillis = 600_000L,
                        averageSpeedMps = 2.53,
                        elevationGainMeters = 85.0,
                        elevationLossMeters = 30.0,
                        minAltitudeMeters = 100.0,
                        maxAltitudeMeters = 185.0,
                    ),
                    useMetricUnits = true,
                    onClearTrack = { cleared = true },
                    onDismiss = { dismissed = true },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(TestTags.MAP_TRIP_CLEAR_BUTTON).assertIsDisplayed().performClick()
        assertTrue(cleared)
        assertTrue(dismissed)
    }

    @Test
    fun `TripStatsDialog hides clear button when track is empty`() {
        var cleared = false
        var dismissed = false

        composeRule.setContent {
            OffStackTheme {
                TripStatsDialog(
                    stats = TrackStats(),
                    useMetricUnits = false,
                    onClearTrack = { cleared = true },
                    onDismiss = { dismissed = true },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(TestTags.MAP_TRIP_CLEAR_BUTTON).assertDoesNotExist()
        composeRule.onNodeWithTag(TestTags.MAP_TRIP_DONE_BUTTON).performClick()
        assertFalse(cleared)
        assertTrue(dismissed)
    }
}
