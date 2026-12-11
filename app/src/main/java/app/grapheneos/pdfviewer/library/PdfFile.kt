package app.grapheneos.pdfviewer.library

import android.net.Uri

/** A PDF file found on the device. */
data class PdfFile(
    val id: Long,
    val uri: Uri,
    val name: String,
    /** Human readable parent folder, for example "Download/Lectures". */
    val folder: String,
    val sizeBytes: Long,
    /** Last modification time in seconds since the epoch. */
    val modifiedSeconds: Long
)
