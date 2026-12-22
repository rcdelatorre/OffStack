package com.example.ui.sensors

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.data.preferences.OffStackPreferences
import java.util.Locale

/** Dialog for calibrating the barometric altimeter's QNH sea-level reference pressure. */
@Composable
internal fun QnhCalibrationDialog(
    currentQnhHpa: Float,
    onDismiss: () -> Unit,
    onApply: (Float) -> Unit,
) {
    var input by remember(currentQnhHpa) {
        mutableStateOf(String.format(Locale.US, "%.2f", currentQnhHpa))
    }
    val parsed = input.toFloatOrNull()
    val isValid = parsed != null &&
        parsed in OffStackPreferences.MIN_QNH_HPA..OffStackPreferences.MAX_QNH_HPA

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(stringResource(R.string.sensor_qnh_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.sensor_qnh_dialog_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text(stringResource(R.string.sensor_qnh_input_label)) },
                    isError = input.isNotBlank() && !isValid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedButton(
                    onClick = { input = String.format(Locale.US, "%.2f", OffStackPreferences.STANDARD_QNH_HPA) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = CircleShape,
                ) {
                    Text(stringResource(R.string.sensor_qnh_reset_isa))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
        confirmButton = {
            Button(
                onClick = { parsed?.let(onApply) },
                enabled = isValid,
            ) {
                Text(stringResource(R.string.sensor_qnh_apply))
            }
        },
    )
}
