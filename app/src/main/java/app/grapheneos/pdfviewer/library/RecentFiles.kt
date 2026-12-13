package app.grapheneos.pdfviewer.library

import android.content.Context
import android.net.Uri
import app.grapheneos.pdfviewer.study.DocInfo
import org.json.JSONArray
import org.json.JSONObject

/** A document as it was last opened in the viewer. */
data class RecentEntry(
    /** The document's [app.grapheneos.pdfviewer.study.DocKey]. */
    val key: String,
    /** The address it was opened from, as a string. */
    val uri: String,
    val name: String,
    val size: Long,
    /** When it was opened, in milliseconds since the epoch. */
    val opened: Long
)

/** A recently opened document the library can open again. */
data class RecentDoc(val key: String, val name: String, val uri: Uri, val opened: Long)

/**
 * Remembers the documents last opened in the viewer, newest first, whether they were opened from
 * the library, a file manager or a share.
 */
object RecentFiles {
    private const val PREFS = "recent_files"
    private const val KEY_LIST = "list"

    /** How many documents are remembered. */
    const val MAX = 12

    fun list(context: Context): List<RecentEntry> =
        prefs(context).getString(KEY_LIST, null)?.let(::parse) ?: emptyList()

    @Synchronized
    fun record(context: Context, info: DocInfo, uri: Uri, now: Long = System.currentTimeMillis()) {
        val entry = RecentEntry(info.key, uri.toString(), info.name, info.size, now)
        save(context, add(list(context), entry))
    }

    @Synchronized
    fun remove(context: Context, key: String) {
        save(context, list(context).filter { it.key != key })
    }

    @Synchronized
    fun clear(context: Context) {
        prefs(context).edit().remove(KEY_LIST).apply()
    }

    /** Puts [entry] first, drops an older entry of the same document and keeps at most [MAX]. */
    internal fun add(list: List<RecentEntry>, entry: RecentEntry): List<RecentEntry> =
        (listOf(entry) + list.filter { it.key != entry.key }).take(MAX)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun save(context: Context, list: List<RecentEntry>) {
        val array = JSONArray()
        for (e in list) {
            array.put(
                JSONObject()
                    .put("key", e.key)
                    .put("uri", e.uri)
                    .put("name", e.name)
                    .put("size", e.size)
                    .put("opened", e.opened)
            )
        }
        prefs(context).edit().putString(KEY_LIST, array.toString()).apply()
    }

    private fun parse(raw: String): List<RecentEntry> = try {
        val array = JSONArray(raw)
        (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val key = o.optString("key")
            val uri = o.optString("uri")
            if (key.isEmpty() || uri.isEmpty()) {
                null
            } else {
                RecentEntry(key, uri, o.optString("name"), o.optLong("size", -1L), o.optLong("opened"))
            }
        }
    } catch (_: Exception) {
        emptyList()
    }
}
