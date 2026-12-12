package app.grapheneos.pdfviewer.ocr

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Log
import com.googlecode.tesseract.android.TessBaseAPI
import com.googlecode.tesseract.android.TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One recognized line. The box is in fractions (0..1) of the image size. */
data class OcrLine(val text: String, val x: Float, val y: Float, val w: Float, val h: Float)

/**
 * On-device text recognition (Tesseract, Arabic + English) for text inside pictures. Works
 * offline: the language files ship in the app.
 */
object OcrEngine {
    private const val TAG = "OcrEngine"
    private const val LANGUAGES = "ara+eng"
    private val LANGUAGE_FILES = listOf("ara.traineddata", "eng.traineddata")

    /** Bump when the bundled language files change, so they are copied again. */
    private const val DATA_VERSION = 1

    /** Lines Tesseract is less sure about than this (0..100) are dropped. */
    private const val MIN_CONFIDENCE = 35f

    private val mutex = Mutex()

    /** Recognizes the lines of text in a JPEG/PNG image, or returns null when OCR failed. */
    suspend fun recognize(context: Context, image: ByteArray): List<OcrLine>? =
        withContext(Dispatchers.Default) {
            mutex.withLock {
                val dataPath = prepareData(context.applicationContext) ?: return@withLock null
                val bitmap = BitmapFactory.decodeByteArray(image, 0, image.size)
                    ?: return@withLock null
                val api = TessBaseAPI()
                try {
                    if (!api.init(dataPath, LANGUAGES, TessBaseAPI.OEM_LSTM_ONLY)) {
                        Log.w(TAG, "Tesseract init failed")
                        return@withLock null
                    }
                    api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
                    api.setImage(bitmap)
                    // Runs the recognition; the lines are then read with the iterator.
                    api.getUTF8Text()
                    readLines(api, bitmap.width, bitmap.height)
                } catch (e: RuntimeException) {
                    Log.w(TAG, "OCR failed", e)
                    null
                } finally {
                    api.recycle()
                    bitmap.recycle()
                }
            }
        }

    private fun readLines(api: TessBaseAPI, width: Int, height: Int): List<OcrLine> {
        val iterator = api.getResultIterator() ?: return emptyList()
        val lines = mutableListOf<OcrLine>()
        try {
            iterator.begin()
            do {
                val text = iterator.getUTF8Text(RIL_TEXTLINE)
                if (text.isNullOrBlank() || iterator.confidence(RIL_TEXTLINE) < MIN_CONFIDENCE) {
                    continue
                }
                val box = iterator.getBoundingRect(RIL_TEXTLINE)
                normalize(text, box.left, box.top, box.right, box.bottom, width, height)
                    ?.let(lines::add)
            } while (iterator.next(RIL_TEXTLINE))
        } finally {
            iterator.delete()
        }
        return lines
    }

    /** Turns a pixel box into a line with a fraction box, or null if it is unusable. */
    fun normalize(
        text: String,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        width: Int,
        height: Int
    ): OcrLine? {
        val clean = text.trim().replace(Regex("\\s+"), " ")
        if (clean.isEmpty() || width <= 0 || height <= 0) return null
        val l = left.coerceIn(0, width)
        val t = top.coerceIn(0, height)
        val r = right.coerceIn(0, width)
        val b = bottom.coerceIn(0, height)
        if (r <= l || b <= t) return null
        return OcrLine(
            text = clean,
            x = l.toFloat() / width,
            y = t.toFloat() / height,
            w = (r - l).toFloat() / width,
            h = (b - t).toFloat() / height
        )
    }

    /** JSON array the viewer page reads (see applyOcrResult in viewer/js/index.js). */
    fun toJson(lines: List<OcrLine>): String {
        val array = JSONArray()
        for (line in lines) {
            array.put(
                JSONObject()
                    .put("text", line.text)
                    .put("x", line.x.toDouble())
                    .put("y", line.y.toDouble())
                    .put("w", line.w.toDouble())
                    .put("h", line.h.toDouble())
            )
        }
        return array.toString()
    }

    /** Copies the bundled language files to app storage, where Tesseract can read them. */
    private fun prepareData(context: Context): String? {
        val root = File(context.filesDir, "ocr-v$DATA_VERSION")
        val tessdata = File(root, "tessdata")
        return try {
            if (!tessdata.isDirectory && !tessdata.mkdirs()) return null
            for (name in LANGUAGE_FILES) {
                val target = File(tessdata, name)
                if (target.isFile && target.length() > 0) continue
                val part = File(tessdata, "$name.part")
                context.assets.open("tessdata/$name").use { input ->
                    part.outputStream().use { output -> input.copyTo(output) }
                }
                if (!part.renameTo(target)) return null
            }
            root.absolutePath
        } catch (e: java.io.IOException) {
            Log.w(TAG, "Could not prepare OCR data", e)
            null
        }
    }
}
