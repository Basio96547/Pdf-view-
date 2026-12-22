package app.grapheneos.pdfviewer.study

import java.io.File
import java.io.FileOutputStream

/**
 * Small files that must not be lost. The previous version is kept beside the file, and a file that
 * cannot be read is set aside instead of being treated as empty and written over.
 *
 * Read, change and write inside one `synchronized(SafeFile)` block, so that two screens of the app
 * never save over each other.
 */
object SafeFile {

    private fun backupOf(file: File) = File(file.parentFile, "${file.name}.bak")

    /** The content of [file], or of its previous version; null when there is none that [parse]s. */
    fun <T> read(file: File, parse: (String) -> T): T? = synchronized(this) {
        if (file.exists()) {
            runCatching { return parse(file.readText()) }
            file.renameTo(File(file.parentFile, "${file.name}.corrupt-${System.currentTimeMillis()}"))
        }
        val backup = backupOf(file)
        if (backup.exists()) runCatching { parse(backup.readText()) }.getOrNull() else null
    }

    fun write(file: File, text: String) = synchronized(this) {
        val temp = File(file.parentFile, "${file.name}.tmp")
        FileOutputStream(temp).use { out ->
            out.write(text.toByteArray())
            out.fd.sync()
        }
        if (file.exists()) file.copyTo(backupOf(file), overwrite = true)
        check(temp.renameTo(file)) { "Could not save ${file.name}" }
    }

    /** Removes the file and its previous version, for content the user deleted. */
    fun delete(file: File) = synchronized(this) {
        backupOf(file).delete()
        file.delete()
    }
}
