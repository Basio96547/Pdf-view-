package app.grapheneos.pdfviewer.library

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat

/** Finds every PDF file on the device through the MediaStore index. */
object PdfScanner {

    private const val STORAGE_ROOT_PREFIX = "/storage/emulated/0/"

    /**
     * Whether the app may list all PDFs. Android 11+ needs the "all files access" special
     * permission, older versions the regular storage permission.
     */
    fun hasStorageAccess(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }

    /** Blocking, call from a background thread. */
    @Suppress("DEPRECATION")
    fun scan(context: Context): List<PdfFile> {
        val collection: Uri = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED,
            MediaStore.Files.FileColumns.DATE_ADDED,
            MediaStore.Files.FileColumns.DATA
        )
        val selection = "${MediaStore.Files.FileColumns.MIME_TYPE} = ? OR " +
            "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?"
        val selectionArgs = arrayOf("application/pdf", "%.pdf")

        val result = LinkedHashMap<String, PdfFile>()
        context.contentResolver.query(
            collection, projection, selection, selectionArgs, null
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
            val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
            val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
            val dateColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
            val addedColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_ADDED)
            val dataColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)

            while (cursor.moveToNext()) {
                val path = cursor.getString(dataColumn).orEmpty()
                val size = cursor.getLong(sizeColumn)
                if (size <= 0L || isHiddenPath(path)) continue

                val id = cursor.getLong(idColumn)
                val name = cursor.getString(nameColumn)?.takeIf { it.isNotBlank() }
                    ?: path.substringAfterLast('/')
                val key = path.ifEmpty { id.toString() }
                result.putIfAbsent(
                    key,
                    PdfFile(
                        id = id,
                        uri = ContentUris.withAppendedId(collection, id),
                        name = name,
                        folder = displayFolder(path),
                        sizeBytes = size,
                        // A file copied or downloaded keeps its old modified date, so the newest of the two
                        // dates says when it really arrived.
                        modifiedSeconds = maxOf(cursor.getLong(dateColumn), cursor.getLong(addedColumn))
                    )
                )
            }
        }
        return result.values.toList()
    }

    /** Skips trash, thumbnails and other dot-folders that users never see in a file manager. */
    internal fun isHiddenPath(path: String): Boolean =
        path.split('/').any { it.startsWith(".") && it.length > 1 }

    internal fun displayFolder(path: String): String {
        val parent = path.substringBeforeLast('/', "")
        return parent.removePrefix(STORAGE_ROOT_PREFIX).removePrefix("/storage/")
    }
}
