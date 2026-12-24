package app.grapheneos.pdfviewer.test

import android.webkit.WebView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import app.grapheneos.pdfviewer.PdfViewer
import app.grapheneos.pdfviewer.RetryableComposeRule
import app.grapheneos.pdfviewer.testrules.OrientationRules
import app.grapheneos.pdfviewer.testrules.RetryRules
import app.grapheneos.pdfviewer.util.PdfViewerLauncher
import app.grapheneos.pdfviewer.util.PdfViewerTestUtils
import org.json.JSONArray
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

/** Selecting Arabic text with a finger. */
@RunWith(AndroidJUnit4::class)
class PdfViewerArabicSelectionTest {

    private val composeRule = RetryableComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain
        .outerRule(RetryRules())
        .around(OrientationRules())
        .around(composeRule)

    @Before
    fun setup() {
        PdfViewerTestUtils.init(composeRule)
    }

    @Test
    fun longPress_selectsTheArabicWordUnderTheFinger() {
        PdfViewerLauncher.launchWithTestAsset("test-arabic.pdf").use { scenario ->
            PdfViewerTestUtils.waitForDocumentFullyLoaded(scenario)
            PdfViewerTestUtils.waitForCanvasRendered(scenario)
            PdfViewerTestUtils.assertTextLayerContent(scenario, "ولا تفيد في علاج الأمراض")

            val (x, y) = centerOnScreen(scenario, "الجراثيم")
            // A swipe that stays in place is a long press.
            UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).swipe(x, y, x, y, 200)

            PdfViewerTestUtils.pollUntil(
                description = { "The word is selected; selected: ${selectedText(scenario)}" }
            ) { selectedText(scenario) == "\"الجراثيم\"" }
        }
    }

    private fun selectedText(scenario: ActivityScenario<PdfViewer>): String =
        PdfViewerTestUtils.evaluateJs(scenario, "getSelection().toString().trim()")

    /** Where the first [word] of the page is on the screen. */
    private fun centerOnScreen(scenario: ActivityScenario<PdfViewer>, word: String): Pair<Int, Int> {
        val center = JSONArray(
            PdfViewerTestUtils.evaluateJs(
                scenario,
                """
                (function() {
                    const nodes = document.createTreeWalker(document.querySelector('.textLayer'), NodeFilter.SHOW_TEXT);
                    while (nodes.nextNode()) {
                        const at = nodes.currentNode.data.indexOf('$word');
                        if (at < 0) continue;
                        const range = document.createRange();
                        range.setStart(nodes.currentNode, at);
                        range.setEnd(nodes.currentNode, at + ${word.length});
                        const box = range.getBoundingClientRect();
                        return [box.x + box.width / 2, box.y + box.height / 2].map((v) => v * devicePixelRatio);
                    }
                    return [];
                })()
                """.trimIndent()
            )
        )
        val corner = IntArray(2)
        scenario.onActivity { it.webView?.let { view: WebView -> view.getLocationOnScreen(corner) } }
        return corner[0] + center.getDouble(0).toInt() to corner[1] + center.getDouble(1).toInt()
    }
}
