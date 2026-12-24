package app.grapheneos.pdfviewer.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiteRtContextTest {
    @Test
    fun `a model with a fixed context is shown with that context`() {
        assertEquals(LiteRtContext(null, 4096), liteRtContext(modelMax = 4096, dynamic = false))
        assertEquals(LiteRtContext(null, 2048), liteRtContext(modelMax = 2048, dynamic = false))
    }

    @Test
    fun `a model with a dynamic context is asked for what is shown`() {
        assertEquals(LiteRtContext(8192, 8192), liteRtContext(modelMax = 32768, dynamic = true))
        assertEquals(LiteRtContext(4096, 4096), liteRtContext(modelMax = 4096, dynamic = true))
    }

    @Test
    fun `a model that does not say keeps its own context`() {
        assertEquals(LiteRtContext(null, 8192), liteRtContext(modelMax = null, dynamic = false))
        assertEquals(LiteRtContext(null, 8192), liteRtContext(modelMax = 0, dynamic = true))
    }

    @Test
    fun `text sent to a small context still leaves room for the answer`() {
        // Arabic takes about a token for every two letters.
        for (tokens in listOf(1280, 2048, 4096)) {
            val letters = AiPrompts.contextChars(tokens)
            assertTrue("$letters letters for $tokens tokens", letters / 2 < tokens * 3 / 4)
            assertTrue("$letters letters for $tokens tokens", letters >= 1000)
        }
    }
}
