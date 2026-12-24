package app.grapheneos.pdfviewer.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.grapheneos.pdfviewer.R
import app.grapheneos.pdfviewer.study.ReminderSettings
import app.grapheneos.pdfviewer.ui.GlassAction
import app.grapheneos.pdfviewer.ui.GlassAlertDialog
import app.grapheneos.pdfviewer.ui.SwitchRow
import app.grapheneos.pdfviewer.ui.glassStyle

/** On/off and time of the daily review reminder. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderDialog(
    initial: ReminderSettings,
    onSave: (ReminderSettings) -> Unit,
    onDismiss: () -> Unit
) {
    var enabled by remember { mutableStateOf(initial.enabled) }
    val time = rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute)
    val style = glassStyle()
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.reminder_settings_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    stringResource(R.string.reminder_settings_message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                SwitchRow(stringResource(R.string.reminder_enabled), hint = null, checked = enabled, onCheckedChange = { enabled = it })
                if (enabled) {
                    TimePicker(
                        state = time,
                        colors = TimePickerDefaults.colors(
                            selectorColor = style.ink,
                            clockDialSelectedContentColor = if (style.dark) Color.Black else Color.White,
                            timeSelectorSelectedContainerColor = style.ink.copy(alpha = 0.16f),
                            timeSelectorSelectedContentColor = style.ink,
                            periodSelectorSelectedContainerColor = style.ink.copy(alpha = 0.16f),
                            periodSelectorSelectedContentColor = style.ink
                        ),
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )
                }
            }
        },
        confirmButton = {
            GlassAction(onClick = { onSave(ReminderSettings(enabled, time.hour, time.minute)) }, prominent = true) {
                Text(stringResource(R.string.action_save_short))
            }
        },
        dismissButton = {
            GlassAction(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}
