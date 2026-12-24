package app.grapheneos.pdfviewer.ai

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.grapheneos.pdfviewer.R
import app.grapheneos.pdfviewer.ui.GlassMenu

/** The name the user knows a voice by. */
@Composable
fun voiceName(choice: VoiceChoice, installed: InstalledVoice?): String = when (choice) {
    is VoiceChoice.Natural -> stringResource(
        when (choice.speaker) {
            VoiceChoice.Speaker.Woman -> R.string.voice_natural_woman
            VoiceChoice.Speaker.Man -> R.string.voice_natural_man
        }
    )
    VoiceChoice.Installed -> installed?.name.orEmpty()
    is VoiceChoice.Phone -> {
        val context = LocalContext.current
        val engine = remember(choice) { PhoneEngine.label(context, choice.engine) }
        stringResource(R.string.voice_phone, engine)
    }
}

/** Every voice that can read: the natural ones, the installed one, and the phone's (such as Samsung's). */
@Composable
fun VoiceMenu(viewModel: AiViewModel, expanded: Boolean, onDismissRequest: () -> Unit) {
    val context = LocalContext.current
    val installed by viewModel.voice.collectAsStateWithLifecycle()
    val chosen by viewModel.voiceChoice.collectAsStateWithLifecycle()
    GlassMenu(expanded, onDismissRequest) {
        val choices = remember(installed) {
            VoiceChoice.Speaker.entries.map { VoiceChoice.Natural(it) } +
                listOfNotNull(installed?.let { VoiceChoice.Installed }) +
                PhoneEngine.list(context).map { VoiceChoice.Phone(it.packageName) }
        }
        for (choice in choices) {
            DropdownMenuItem(
                text = { Text(voiceName(choice, installed)) },
                onClick = {
                    onDismissRequest()
                    viewModel.chooseVoice(choice)
                },
                trailingIcon = if (choice == chosen) ({ Icon(Icons.Default.Check, contentDescription = null) }) else null,
                modifier = Modifier.semantics { selected = choice == chosen }
            )
        }
    }
}
