package app.grapheneos.pdfviewer.ai

import android.app.Application
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.grapheneos.pdfviewer.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VoiceMenuTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun offersTheVoicesAndKeepsTheChosenOne() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = AiViewModel(app)
        composeRule.setContent { VoiceMenu(viewModel, expanded = true, onDismissRequest = {}) }

        composeRule.onNodeWithText(app.getString(R.string.voice_natural_woman)).assertIsSelected()
        for (engine in PhoneEngine.list(app)) {
            composeRule.onNodeWithText(app.getString(R.string.voice_phone, engine.label)).assertExists()
        }
        composeRule.onNodeWithText(app.getString(R.string.voice_natural_man)).performClick()

        composeRule.onNodeWithText(app.getString(R.string.voice_natural_man)).assertIsSelected()
        assertEquals(VoiceChoice.Natural(VoiceChoice.Speaker.Man), VoiceChoice.load(app))
        composeRule.runOnUiThread { viewModel.stopSpeaking() }
    }
}
