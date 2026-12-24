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

/** How strongly the fibres of the paper show. [strength] is the number `viewer/js/paper.js` takes. */
enum class PaperTexture(val strength: Float, @StringRes val labelRes: Int) {
    Smooth(0f, R.string.paper_texture_smooth),
    Normal(1f, R.string.paper_texture_normal),
    Strong(1.2f, R.string.paper_texture_strong);

    companion object {
        val DEFAULT = Normal

        fun fromStrength(strength: Float): PaperTexture = entries.firstOrNull { it.strength == strength } ?: DEFAULT
    }
}

/** Small letters (x) of this height, in dp, are easy to read at the usual distance of a phone. */
private const val COMFORTABLE_X_HEIGHT = 6.4f

/**
 * The zoom that brings a page to a comfortable text size, or null when it has that size at [zoom] or
 * has no text. [xHeight] is the height of its small letters in dp at zoom 1, 0 without text.
 */
internal fun comfortableZoom(xHeight: Float, zoom: Float): Float? {
    // A hair below is close enough: the zoom this returned must count as comfortable afterwards.
    if (xHeight <= 0f || xHeight * zoom >= COMFORTABLE_X_HEIGHT * 0.99f) return null
    return COMFORTABLE_X_HEIGHT / xHeight
}

/** Persists the reading settings in app-private storage. */
object ReadingPrefs {
    private const val FILE = "reader_prefs"
    private const val KEY_READING_MODE = "reading_mode"
    private const val KEY_PAPER_TEXTURE = "paper_texture"
    private const val KEY_FOLLOW_LIGHT = "follow_room_light"
    private const val KEY_LIGHT_SHIFT = "room_light_shift"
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

    fun loadPaperTexture(context: Context): PaperTexture {
        val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        return PaperTexture.fromStrength(prefs.getFloat(KEY_PAPER_TEXTURE, PaperTexture.DEFAULT.strength))
    }

    fun savePaperTexture(context: Context, texture: PaperTexture) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit()
            .putFloat(KEY_PAPER_TEXTURE, texture.strength)
            .apply()
    }

    /** Whether the page follows the room's light (see PaperLight.kt). Off until the person asks for it. */
    fun loadFollowLight(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_FOLLOW_LIGHT, false)

    fun saveFollowLight(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_FOLLOW_LIGHT, enabled)
            .apply()
    }

    /** How much darker or lighter than usual the person wants the page to follow it, in [LIGHT_SHIFT_RANGE]. */
    fun loadLightShift(context: Context): Float =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getFloat(KEY_LIGHT_SHIFT, 0f)
            .coerceIn(LIGHT_SHIFT_RANGE)

    fun saveLightShift(context: Context, shift: Float) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .edit()
            .putFloat(KEY_LIGHT_SHIFT, shift)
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
