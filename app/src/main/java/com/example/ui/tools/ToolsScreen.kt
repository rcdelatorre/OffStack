package com.example.ui.tools

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Sos
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.common.AppResult
import com.example.core.common.TestTags
import com.example.core.domain.model.ChecklistCategory
import com.example.core.domain.model.ChecklistItem
import com.example.core.domain.model.GnssFix
import com.example.core.domain.util.OffStackBackupCodec
import com.example.ui.components.ExpressiveToggleRow
import com.example.ui.components.IconBadge
import com.example.ui.components.SquishCard
import com.example.ui.theme.telemetryColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Offline Utilities hub combining persisted field switches with interactive
 * hardware/math tools (Morse Transceiver, Converter, Checklist, Logbook,
 * SOS Beacon, Backup & Restore, Network Diagnostics).
 */
@Composable
fun ToolsScreen(
    uiState: ToolsUiState,
    onSetAutoSaveLogs: (Boolean) -> Unit,
    onSetKeepScreenAwake: (Boolean) -> Unit,
    onSetMetricUnits: (Boolean) -> Unit,
    onSetUseTrueNorth: (Boolean) -> Unit = {},
    onOpenDialog: (ActiveToolDialog) -> Unit,
    onCloseDialog: () -> Unit,
    onTransmitMorse: (String, Boolean, Boolean) -> Unit,
    onStopMorse: () -> Unit,
    onClearLogs: () -> Unit,
    onDeleteLog: (Long) -> Unit = {},
    onBuildLogsCsv: () -> String,
    onBuildLogsText: () -> String = { "" },
    onRefreshNetworkDiag: () -> Unit,
    onShowMessage: (String) -> Unit,
    currentFix: GnssFix? = null,
    onStartSosBeacon: (Boolean, Boolean) -> Unit = { _, _ -> },
    onAddChecklistItem: (String, ChecklistCategory) -> Unit = { _, _ -> },
    onToggleChecklistItem: (ChecklistItem) -> Unit = {},
    onDeleteChecklistItem: (Long) -> Unit = {},
    onResetChecklistChecks: () -> Unit = {},
    onLoadStarterChecklist: () -> Unit = {},
    onBuildBackupJson: suspend (String) -> AppResult<String> = { AppResult.Error(BACKUP_UNAVAILABLE) },
    onRestoreBackupJson: suspend (String, String, Boolean) -> AppResult<Int> = { _, _, _ -> AppResult.Error(RESTORE_UNAVAILABLE) },
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.telemetryColors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val csvSavedMsg = stringResource(R.string.logbook_export_saved)
    val csvFailedMsg = stringResource(R.string.logbook_export_failed)
    val txtSavedMsg = stringResource(R.string.logbook_export_txt_saved)
    val txtFailedMsg = stringResource(R.string.logbook_export_txt_failed)
    val backupExportedPlainMsg = stringResource(R.string.tools_backup_exported_plain)
    val backupExportedEncryptedMsg = stringResource(R.string.tools_backup_exported_encrypted)
    val backupWriteFailedMsg = stringResource(R.string.tools_backup_write_failed)
    val backupReadFailedMsg = stringResource(R.string.tools_backup_read_failed)
    val backupTooLargeMsg = stringResource(R.string.tools_backup_too_large)
    val backupRestoredFmt = stringResource(R.string.tools_backup_restored_format)

    var pendingBackupPassphrase by remember { mutableStateOf("") }
    var pendingRestoreReplace by remember { mutableStateOf(false) }

    val exportCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val csvContent = onBuildLogsCsv()
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(csvContent.toByteArray(Charsets.UTF_8))
                        out.flush()
                        true
                    } ?: false
                }.getOrDefault(false)
            }
            onShowMessage(if (ok) csvSavedMsg else csvFailedMsg)
        }
    }

    val exportTxtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val txtContent = onBuildLogsText()
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(txtContent.toByteArray(Charsets.UTF_8))
                        out.flush()
                        true
                    } ?: false
                }.getOrDefault(false)
            }
            onShowMessage(if (ok) txtSavedMsg else txtFailedMsg)
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val pass = pendingBackupPassphrase
        scope.launch {
            when (val built = onBuildBackupJson(pass)) {
                is AppResult.Success -> {
                    val ok = withContext(Dispatchers.IO) {
                        runCatching {
                            context.contentResolver.openOutputStream(uri)?.use { out ->
                                out.write(built.data.toByteArray(Charsets.UTF_8))
                                out.flush()
                                true
                            } ?: false
                        }.getOrDefault(false)
                    }
                    onShowMessage(
                        when {
                            !ok -> backupWriteFailedMsg
                            pass.isBlank() -> backupExportedPlainMsg
                            else -> backupExportedEncryptedMsg
                        },
                    )
                }

                is AppResult.Error -> onShowMessage(built.message)
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val pass = pendingBackupPassphrase
        val replace = pendingRestoreReplace
        scope.launch {
            val rawContent = withContext(Dispatchers.IO) {
                runCatching {
                    val input = context.contentResolver.openInputStream(uri) ?: return@runCatching null
                    input.use { stream ->
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(16_384)
                        var total = 0
                        while (true) {
                            val read = stream.read(buf)
                            if (read == -1) break
                            total += read
                            if (total > OffStackBackupCodec.MAX_BACKUP_BYTES) {
                                return@runCatching TOO_LARGE_SENTINEL
                            }
                            out.write(buf, 0, read)
                        }
                        out.toString(Charsets.UTF_8.name())
                    }
                }.getOrNull()
            }

            when (rawContent) {
                null -> onShowMessage(backupReadFailedMsg)
                TOO_LARGE_SENTINEL -> onShowMessage(backupTooLargeMsg)
                else -> {
                    when (val restored = onRestoreBackupJson(rawContent, pass, replace)) {
                        is AppResult.Success -> onShowMessage(String.format(Locale.US, backupRestoredFmt, restored.data))
                        is AppResult.Error -> onShowMessage(restored.message)
                    }
                }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Grouped Material 3 Toggle Container
        SquishCard(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(modifier = Modifier.padding(6.dp)) {
                ExpressiveToggleRow(
                    label = stringResource(R.string.tools_toggle_autosave),
                    subtitle = stringResource(R.string.tools_toggle_autosave_subtitle),
                    checked = uiState.preferences.autoSaveSensorLogs,
                    onCheckedChange = onSetAutoSaveLogs,
                    modifier = Modifier.testTag(TestTags.TOOLS_TOGGLE_AUTOSAVE),
                )

                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                )

                ExpressiveToggleRow(
                    label = stringResource(R.string.tools_toggle_keep_awake),
                    subtitle = stringResource(R.string.tools_toggle_keep_awake_subtitle),
                    checked = uiState.preferences.keepScreenAwake,
                    onCheckedChange = onSetKeepScreenAwake,
                    modifier = Modifier.testTag(TestTags.TOOLS_TOGGLE_KEEP_AWAKE),
                )

                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                )

                ExpressiveToggleRow(
                    label = stringResource(R.string.tools_toggle_metric),
                    subtitle = stringResource(R.string.tools_toggle_metric_subtitle),
                    checked = uiState.preferences.useMetricUnits,
                    onCheckedChange = onSetMetricUnits,
                    modifier = Modifier.testTag(TestTags.TOOLS_TOGGLE_METRIC),
                )

                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                )

                ExpressiveToggleRow(
                    label = stringResource(R.string.tools_toggle_true_north),
                    subtitle = stringResource(R.string.tools_toggle_true_north_subtitle),
                    checked = uiState.preferences.useTrueNorth,
                    onCheckedChange = onSetUseTrueNorth,
                    modifier = Modifier.testTag(TestTags.TOOLS_TOGGLE_TRUE_NORTH),
                )
            }
        }

        // Utility Launch Cards
        val packedCount = uiState.checklistItems.count { it.isChecked }
        val checklistDesc = if (uiState.checklistItems.isEmpty()) {
            stringResource(R.string.tools_card_checklist_empty)
        } else {
            stringResource(R.string.tools_card_checklist_desc_format, packedCount, uiState.checklistItems.size)
        }

        UtilityToolCard(
            icon = Icons.Rounded.Checklist,
            iconTint = colors.signalGood,
            title = stringResource(R.string.tools_card_checklist_title),
            description = checklistDesc,
            onClick = { onOpenDialog(ActiveToolDialog.CHECKLIST) },
            modifier = Modifier.testTag(TestTags.TOOLS_CARD_CHECKLIST),
        )

        UtilityToolCard(
            icon = Icons.Rounded.FlashlightOn,
            iconTint = colors.illuminance,
            title = stringResource(R.string.tools_card_morse_title),
            description = stringResource(R.string.tools_card_morse_desc),
            onClick = { onOpenDialog(ActiveToolDialog.MORSE) },
            modifier = Modifier.testTag(TestTags.TOOLS_CARD_MORSE),
        )

        UtilityToolCard(
            icon = Icons.Rounded.Calculate,
            iconTint = colors.elevation,
            title = stringResource(R.string.tools_card_converter_title),
            description = stringResource(R.string.tools_card_converter_desc),
            onClick = { onOpenDialog(ActiveToolDialog.CONVERTER) },
            modifier = Modifier.testTag(TestTags.TOOLS_CARD_CONVERTER),
        )

        UtilityToolCard(
            icon = Icons.Rounded.History,
            iconTint = MaterialTheme.colorScheme.primary,
            title = stringResource(R.string.tools_card_logbook_title),
            description = stringResource(
                R.string.tools_card_logbook_desc_format,
                stringResource(R.string.tools_card_logbook_desc),
                uiState.sensorLogs.size,
            ),
            onClick = { onOpenDialog(ActiveToolDialog.LOGBOOK) },
            modifier = Modifier.testTag(TestTags.TOOLS_CARD_LOGBOOK),
        )

        UtilityToolCard(
            icon = Icons.Rounded.Sos,
            iconTint = colors.thermalAlert,
            title = stringResource(R.string.tools_card_sos_title),
            description = stringResource(R.string.tools_card_sos_desc),
            onClick = { onOpenDialog(ActiveToolDialog.SOS_BEACON) },
            modifier = Modifier.testTag(TestTags.TOOLS_CARD_SOS),
        )

        UtilityToolCard(
            icon = Icons.Rounded.Backup,
            iconTint = MaterialTheme.colorScheme.secondary,
            title = stringResource(R.string.tools_card_backup_title),
            description = stringResource(R.string.tools_card_backup_desc),
            onClick = { onOpenDialog(ActiveToolDialog.BACKUP_RESTORE) },
            modifier = Modifier.testTag(TestTags.TOOLS_CARD_BACKUP),
        )

        UtilityToolCard(
            icon = Icons.Rounded.Router,
            iconTint = colors.signalGood,
            title = stringResource(R.string.tools_card_netdiag_title),
            description = stringResource(R.string.tools_card_netdiag_desc),
            onClick = { onOpenDialog(ActiveToolDialog.NETWORK_DIAG) },
            modifier = Modifier.testTag(TestTags.TOOLS_CARD_NETDIAG),
        )

        Spacer(modifier = Modifier.height(8.dp))
    }

    when (uiState.activeDialog) {
        ActiveToolDialog.NONE -> Unit

        ActiveToolDialog.CHECKLIST -> ChecklistDialog(
            items = uiState.checklistItems,
            onAddItem = onAddChecklistItem,
            onToggleItem = onToggleChecklistItem,
            onDeleteItem = onDeleteChecklistItem,
            onResetChecks = onResetChecklistChecks,
            onLoadStarterKit = onLoadStarterChecklist,
            onDismiss = onCloseDialog,
        )

        ActiveToolDialog.MORSE -> MorseToolDialog(
            isTorchAvailable = uiState.isTorchAvailable,
            isTransmitting = uiState.isTransmittingMorse,
            activePulse = uiState.morseActivePulse,
            onTransmit = onTransmitMorse,
            onStop = onStopMorse,
            onDismiss = onCloseDialog,
        )

        ActiveToolDialog.CONVERTER -> ConverterToolDialog(onDismiss = onCloseDialog)

        ActiveToolDialog.LOGBOOK -> LogbookToolDialog(
            logs = uiState.sensorLogs,
            metricUnits = uiState.preferences.useMetricUnits,
            onExportCsv = {
                val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                exportCsvLauncher.launch("offstack_sensor_logs_$stamp.csv")
            },
            onExportText = {
                val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                exportTxtLauncher.launch("offstack_sensor_logs_$stamp.txt")
            },
            onDeleteEntry = onDeleteLog,
            onClearAll = onClearLogs,
            onDismiss = onCloseDialog,
        )

        ActiveToolDialog.NETWORK_DIAG -> NetworkDiagnosticsDialog(
            report = uiState.networkReport,
            isChecking = uiState.isCheckingNetwork,
            onRefresh = onRefreshNetworkDiag,
            onDismiss = onCloseDialog,
        )

        ActiveToolDialog.BACKUP_RESTORE -> BackupRestoreDialog(
            onExport = { passphrase ->
                pendingBackupPassphrase = passphrase
                val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                val ext = if (passphrase.isBlank()) "json" else "offstack.enc"
                exportBackupLauncher.launch("offstack_backup_$stamp.$ext")
            },
            onImport = { passphrase, replaceExisting ->
                pendingBackupPassphrase = passphrase
                pendingRestoreReplace = replaceExisting
                importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
            },
            onDismiss = onCloseDialog,
        )

        ActiveToolDialog.SOS_BEACON -> SosBeaconDialog(
            currentFix = currentFix,
            isTorchAvailable = uiState.isTorchAvailable,
            isActive = uiState.isSosBeaconActive,
            activePulse = uiState.morseActivePulse,
            onStart = onStartSosBeacon,
            onStop = onStopMorse,
            onCopyMessage = onShowMessage,
            onDismiss = onCloseDialog,
        )
    }
}

@Composable
private fun UtilityToolCard(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SquishCard(
        modifier = modifier.fillMaxWidth(),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBadge(
                icon = icon,
                tint = iconTint,
                sizeDp = 56,
                iconSizeDp = 24,
            )

            Spacer(modifier = Modifier.width(16.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private const val TOO_LARGE_SENTINEL = "__TOO_LARGE__"
private const val BACKUP_UNAVAILABLE = "Backup unavailable"
private const val RESTORE_UNAVAILABLE = "Restore unavailable"
