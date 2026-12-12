package app.grapheneos.pdfviewer.study

import android.content.Context
import org.json.JSONObject

/** Where the user stopped in a document. */
data class Progress(val page: Int, val pages: Int, val updated: Long) {
    val fraction: Float get() = if (pages > 0) (page.toFloat() / pages).coerceIn(0f, 1f) else 0f
}

/** Remembers the last page read of every document, by [DocKey]. */
object ReadingProgress {
    private const val PREFS = "reading_progress"

    fun get(context: Context, key: String): Progress? {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key, null) ?: return null
        return parse(raw)
    }

    fun save(context: Context, key: String, page: Int, pages: Int) {
        if (page < 1 || pages < 1) return
        val value = JSONObject()
            .put("page", page)
            .put("pages", pages)
            .put("updated", System.currentTimeMillis())
            .toString()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(key, value).apply()
    }

    fun all(context: Context): Map<String, Progress> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all
            .mapNotNull { (key, value) -> (value as? String)?.let(::parse)?.let { key to it } }
            .toMap()

    fun restoreAll(context: Context, values: Map<String, Progress>) {
        val editor = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        values.forEach { (key, p) ->
            editor.putString(
                key,
                JSONObject().put("page", p.page).put("pages", p.pages).put("updated", p.updated).toString()
            )
        }
        editor.apply()
    }

    private fun parse(raw: String): Progress? = try {
        val o = JSONObject(raw)
        Progress(o.getInt("page"), o.optInt("pages"), o.optLong("updated"))
    } catch (_: Exception) {
        null
    }
}
