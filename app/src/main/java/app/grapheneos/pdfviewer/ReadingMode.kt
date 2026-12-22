package app.grapheneos.pdfviewer

import android.content.Context
import androidx.annotation.StringRes

/**
 * How PDF pages are tinted. [jsName] is the identifier understood by `viewer/js/paper.js`.
 */
enum class ReadingMode(val jsName: String, @StringRes val labelRes: Int) {
    Paper("paper", R.string.reading_mode_paper),
    Warm("warm", R.string.reading_mode_warm),
    Original("off", R.string.reading_mode_original);

    companion object {
        val DEFAULT = Paper

        fun fromJsName(name: String?): ReadingMode = entries.firstOrNull { it.jsName == name } ?: DEFAULT
    }
}

/** Persists the selected [ReadingMode] in app-private storage. */
object ReadingPrefs {
    private const val FILE = "reader_prefs"
    private const val KEY_READING_MODE = "reading_mode"
    private const val KEY_TRIM_MARGINS = "trim_margins"

    fun load(context: Context): ReadingMode {
        val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        return ReadingMode.fromJsName(prefs.getString(KEY_READING_MODE, null))
    }

    fun save(context: Context, mode: ReadingMode) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_READING_MODE, mode.jsName)
            .apply()
    }

    fun loadTrimMargins(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_TRIM_MARGINS, false)

    fun saveTrimMargins(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_TRIM_MARGINS, enabled)
            .apply()
    }

    fun loadKeepScreenOn(context: Context): Boolean =
        context.getSharedPreferences("reading", Context.MODE_PRIVATE).getBoolean("keep_screen_on", true)

    fun saveKeepScreenOn(context: Context, enabled: Boolean) {
        context.getSharedPreferences("reading", Context.MODE_PRIVATE).edit()
            .putBoolean("keep_screen_on", enabled).apply()
    }
}
