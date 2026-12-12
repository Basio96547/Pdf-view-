package app.grapheneos.pdfviewer.study

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.security.MessageDigest
import java.util.Locale

/** A document as the study features know it: notes, progress and search use its [key]. */
data class DocInfo(val key: String, val name: String, val size: Long)

/**
 * Identifies a PDF by its file name and size, so the same lecture keeps its highlights and reading
 * position whether it is opened from the library, a file manager or a share.
 */
object DocKey {
    fun of(name: String, size: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("${name.trim().lowercase(Locale.ROOT)}|$size".toByteArray())
        return digest.take(10).joinToString("") { "%02x".format(it) }
    }

    /** Reads the name and size of [uri]; null when the provider does not say. Quick, local query. */
    fun info(context: Context, uri: Uri): DocInfo? = try {
        context.contentResolver.query(
            uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null
        )?.use { cursor ->
            if (!cursor.moveToFirst()) return null
            val nameColumn = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeColumn = cursor.getColumnIndex(OpenableColumns.SIZE)
            val name = if (nameColumn >= 0) cursor.getString(nameColumn).orEmpty() else ""
            val size = if (sizeColumn >= 0 && !cursor.isNull(sizeColumn)) cursor.getLong(sizeColumn) else -1L
            if (name.isEmpty() && size < 0) null else DocInfo(of(name, size), name, size)
        }
    } catch (_: Exception) {
        null
    }
}
