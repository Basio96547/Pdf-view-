package app.grapheneos.pdfviewer.study

import android.content.Context
import java.io.File
import java.util.UUID

/** The page pictures behind "hidden part" cards. */
object CardImages {
    fun directory(context: Context): File = File(context.filesDir, "card_images").apply { mkdirs() }

    fun file(context: Context, name: String): File = File(directory(context), File(name).name)

    fun save(context: Context, jpeg: ByteArray): String {
        val name = "${UUID.randomUUID()}.jpg"
        file(context, name).writeBytes(jpeg)
        return name
    }
}
