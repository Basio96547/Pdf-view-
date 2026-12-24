package app.grapheneos.pdfviewer

import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.io.OutputStream

// Writing into files the user picked. `openTarget` is contentResolver.openOutputStream with a mode.

/*
 * The mode is "wt": on Android 10 and later plain "w" leaves the end of a longer old file in place.
 * Opening empties the file, so what goes into it has to be complete by then.
 */

/** Writes [content] over the picked file; false when it cannot be opened. */
internal fun writeDocument(openTarget: (mode: String) -> OutputStream?, content: () -> ByteArray): Boolean {
    val bytes = content()
    return openTarget("wt")?.use { it.write(bytes) } != null
}

/**
 * Copies the document over the picked file, by way of [temp]: the picked file may be the document
 * itself, which emptying it first would destroy.
 */
internal fun copyDocument(openSource: () -> InputStream?, openTarget: (mode: String) -> OutputStream?, temp: File) {
    try {
        openSource()?.use { input -> temp.outputStream().use { input.copyTo(it) } } ?: throw FileNotFoundException()
        openTarget("wt")?.use { output -> temp.inputStream().use { it.copyTo(output) } } ?: throw FileNotFoundException()
    } finally {
        temp.delete()
    }
}
