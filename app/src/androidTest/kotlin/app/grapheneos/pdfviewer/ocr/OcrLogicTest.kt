package app.grapheneos.pdfviewer.ocr

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrLogicTest {

    @Test
    fun normalizeTurnsPixelsIntoFractions() {
        val line = OcrEngine.normalize("  Heart \n failure ", 100, 50, 300, 70, 1000, 500)
        assertNotNull(line)
        line!!
        assertEquals("Heart failure", line.text)
        assertEquals(0.1f, line.x, 1e-6f)
        assertEquals(0.1f, line.y, 1e-6f)
        assertEquals(0.2f, line.w, 1e-6f)
        assertEquals(0.04f, line.h, 1e-6f)
    }

    @Test
    fun normalizeClampsBoxesToTheImage() {
        val line = OcrEngine.normalize("edge", -20, -5, 1200, 40, 1000, 500)!!
        assertEquals(0f, line.x, 0f)
        assertEquals(0f, line.y, 0f)
        assertEquals(1f, line.w, 1e-6f)
    }

    @Test
    fun normalizeRejectsEmptyOrFlatLines() {
        assertNull(OcrEngine.normalize("   ", 0, 0, 10, 10, 100, 100))
        assertNull(OcrEngine.normalize("flat", 10, 10, 10, 20, 100, 100))
        assertNull(OcrEngine.normalize("text", 0, 0, 10, 10, 0, 100))
    }

    @Test
    fun jsonCarriesArabicTextAndBoxes() {
        val json = OcrEngine.toJson(listOf(OcrLine("قصور القلب \"HF\"", 0.1f, 0.2f, 0.3f, 0.04f)))
        val parsed = JSONArray(json).getJSONObject(0)
        assertEquals("قصور القلب \"HF\"", parsed.getString("text"))
        assertEquals(0.2, parsed.getDouble("y"), 1e-6)
    }

    @Test
    fun blankImageHasNoText() = runBlocking {
        // A plain white picture: the engine must start (language files load) and find nothing.
        val bitmap = android.graphics.Bitmap.createBitmap(400, 200, android.graphics.Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.WHITE)
        val out = java.io.ByteArrayOutputStream()
        bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val lines = OcrEngine.recognize(context, out.toByteArray())
        assertNotNull(lines)
        assertTrue(lines!!.isEmpty())
    }

    @Test
    fun readsPrintedEnglishText() = runBlocking {
        val bitmap = android.graphics.Bitmap.createBitmap(900, 200, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        canvas.drawColor(android.graphics.Color.WHITE)
        val paint = android.graphics.Paint().apply {
            color = android.graphics.Color.BLACK
            textSize = 64f
            isAntiAlias = true
        }
        canvas.drawText("Cardiac output", 40f, 120f, paint)
        val out = java.io.ByteArrayOutputStream()
        bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val lines = OcrEngine.recognize(context, out.toByteArray())
        assertNotNull(lines)
        val text = lines!!.joinToString(" ") { it.text }
        assertTrue("OCR read: '$text'", text.contains("Cardiac", ignoreCase = true))
        // The box must cover where the text was drawn.
        val first = lines.first()
        assertTrue(first.x < 0.1f && first.y > 0.2f && first.y < 0.7f)
    }
}
