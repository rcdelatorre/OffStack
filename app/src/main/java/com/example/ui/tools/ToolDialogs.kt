package com.example.ui.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.common.TestTags
import com.example.core.domain.util.MgrsUtmConverter
import com.example.core.domain.model.ConverterCategory
import com.example.core.domain.util.CoordinateConverter
import com.example.core.domain.util.MorseCodec
import com.example.ui.theme.telemetryColors
import java.util.Locale

/** Interactive Morse Code LED/CW audio transceiver dialog. */
@Composable
fun MorseToolDialog(
    isTorchAvailable: Boolean,
    isTransmitting: Boolean,
    activePulse: Boolean,
    onTransmit: (String, Boolean, Boolean) -> Unit,
    onStop: () -> Unit,
    onDismiss: () -> Unit,
) {
    var message by remember { mutableStateOf("SOS") }
    var useTorch by remember { mutableStateOf(isTorchAvailable) }
    var useTone by remember { mutableStateOf(true) }
    val encoded = remember(message) { MorseCodec.encode(message) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(stringResource(R.string.morse_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = message,
                    onValueChange = { message = it },
                    label = { Text(stringResource(R.string.morse_input_hint)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(TestTags.MORSE_INPUT),
                )

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .background(
                                    color = if (activePulse) {
                                        MaterialTheme.telemetryColors.illuminance
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    },
                                    shape = CircleShape,
                                ),
                        )
                        Text(
                            text = encoded.ifEmpty { "—" },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.telemetryColors.illuminance,
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = useTorch,
                        enabled = isTorchAvailable,
                        onClick = { useTorch = !useTorch },
                        label = { Text(stringResource(R.string.morse_use_torch)) },
                        leadingIcon = {
                            Icon(Icons.Rounded.FlashlightOn, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                    )
                    FilterChip(
                        selected = useTone,
                        onClick = { useTone = !useTone },
                        label = { Text(stringResource(R.string.morse_use_tone)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                    )
                }

                if (!isTorchAvailable) {
                    Text(
                        text = stringResource(R.string.morse_torch_unavailable),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                OutlinedButton(
                    onClick = {
                        message = "SOS"
                        onTransmit("SOS", useTorch, useTone)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag(TestTags.MORSE_SOS_BUTTON),
                    shape = CircleShape,
                ) {
                    Text(stringResource(R.string.morse_action_sos))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (isTransmitting) onStop() else onTransmit(message, useTorch, useTone)
                },
                modifier = Modifier.testTag(TestTags.MORSE_TRANSMIT_BUTTON),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isTransmitting) {
                        MaterialTheme.telemetryColors.thermalAlert
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                    contentColor = if (isTransmitting) {
                        MaterialTheme.telemetryColors.onThermalAlert
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    },
                ),
            ) {
                Icon(
                    imageVector = if (isTransmitting) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    if (isTransmitting) {
                        stringResource(R.string.morse_action_stop)
                    } else {
                        stringResource(R.string.morse_action_transmit)
                    },
                )
            }
        },
    )
}

/** Offline engineering unit and DMS coordinate converter dialog. */
@Composable
fun ConverterToolDialog(onDismiss: () -> Unit) {
    var category by remember { mutableStateOf(ConverterCategory.COORDINATES) }
    var primaryInput by remember { mutableStateOf("14.5176") }
    var secondaryInput by remember { mutableStateOf("121.0509") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(stringResource(R.string.converter_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ConverterCategory.entries.forEach { cat ->
                        val label = when (cat) {
                            ConverterCategory.COORDINATES -> stringResource(R.string.converter_category_coords)
                            ConverterCategory.ELEVATION -> stringResource(R.string.converter_category_elev)
                            ConverterCategory.TEMPERATURE -> stringResource(R.string.converter_category_temp)
                            ConverterCategory.PRESSURE -> stringResource(R.string.converter_category_press)
                        }
                        FilterChip(
                            selected = category == cat,
                            onClick = {
                                category = cat
                                primaryInput = when (cat) {
                                    ConverterCategory.COORDINATES -> "14.5176"
                                    ConverterCategory.ELEVATION -> "100"
                                    ConverterCategory.TEMPERATURE -> "25"
                                    ConverterCategory.PRESSURE -> "1013.25"
                                }
                                secondaryInput = "121.0509"
                            },
                            label = { Text(label, maxLines = 1) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                OutlinedTextField(
                    value = primaryInput,
                    onValueChange = { primaryInput = it },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    label = {
                        Text(
                            when (category) {
                                ConverterCategory.COORDINATES -> stringResource(R.string.converter_label_latitude)
                                ConverterCategory.ELEVATION -> "Meters"
                                ConverterCategory.TEMPERATURE -> "Celsius"
                                ConverterCategory.PRESSURE -> "hPa"
                            },
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (category == ConverterCategory.COORDINATES) {
                    OutlinedTextField(
                        value = secondaryInput,
                        onValueChange = { secondaryInput = it },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        label = { Text(stringResource(R.string.converter_label_longitude)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                val numeric = primaryInput.toDoubleOrNull()
                val numericLon = secondaryInput.toDoubleOrNull()
                val resultText = when (category) {
                    ConverterCategory.COORDINATES -> {
                        if (numeric != null && numericLon != null &&
                            numeric.isFinite() && numericLon.isFinite() &&
                            numeric in -90.0..90.0 && numericLon in -180.0..180.0
                        ) {
                            val dms = "${CoordinateConverter.decimalToDms(numeric, true)}\n${CoordinateConverter.decimalToDms(numericLon, false)}"
                            val utm = MgrsUtmConverter.latLonToUtm(numeric, numericLon)?.format() ?: "Out of UTM bounds"
                            val mgrs = MgrsUtmConverter.latLonToMgrs(numeric, numericLon) ?: "Out of MGRS bounds"
                            "$dms\nUTM: $utm\nMGRS: $mgrs"
                        } else {
                            "Enter valid decimal degrees"
                        }
                    }

                    ConverterCategory.ELEVATION -> {
                        if (numeric != null) {
                            String.format(Locale.US, "%.2f ft", CoordinateConverter.metersToFeet(numeric))
                        } else {
                            "—"
                        }
                    }

                    ConverterCategory.TEMPERATURE -> {
                        if (numeric != null) {
                            String.format(Locale.US, "%.2f °F", CoordinateConverter.celsiusToFahrenheit(numeric))
                        } else {
                            "—"
                        }
                    }

                    ConverterCategory.PRESSURE -> {
                        if (numeric != null) {
                            String.format(Locale.US, "%.3f inHg", CoordinateConverter.hpaToInHg(numeric))
                        } else {
                            "—"
                        }
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = resultText,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.telemetryColors.elevation,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        },
    )
}
