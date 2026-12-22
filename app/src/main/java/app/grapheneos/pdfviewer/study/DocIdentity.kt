package app.grapheneos.pdfviewer.study

import android.content.Context
import android.net.Uri
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.security.MessageDigest

/**
 * Recognizes a lecture by its content, so that renaming the file does not lose its notes and
 * reading position (which are stored by [DocKey], made of the name and size).
 */
object DocIdentity {
    private const val PREFS = "doc_identity"
    private const val CHUNK = 64 * 1024

    /** A digest of the size, start and end of the file; null when it cannot be read that way. */
    fun fingerprint(context: Context, uri: Uri): String? = try {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
            FileInputStream(descriptor.fileDescriptor).channel.use { channel ->
                val size = channel.size()
                if (size <= 0) return null
                val digest = MessageDigest.getInstance("SHA-256")
                digest.update(size.toString().toByteArray())
                for (start in longArrayOf(0L, maxOf(0L, size - CHUNK))) {
                    val buffer = ByteBuffer.allocate(minOf(CHUNK.toLong(), size - start).toInt())
                    while (buffer.hasRemaining()) {
                        if (channel.read(buffer, start + buffer.position()) < 0) break
                    }
                    digest.update(buffer.array(), 0, buffer.position())
                }
                digest.digest().joinToString("") { "%02x".format(it) }
            }
        }
    } catch (_: Exception) {
        null
    }

    /**
     * Remembers that the document [fingerprint] is now known as [key]. If it was known under
     * another name, its notes and position are copied over (the old ones are left in place).
     */
    fun adopt(context: Context, key: String, fingerprint: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val old = prefs.getString(fingerprint, null)
        if (old != null && old != key) {
            val store = AnnotationStore(context)
            synchronized(SafeFile) {
                val previous = store.load(old)
                if (!previous.isEmpty && store.load(key).isEmpty) store.save(key, previous)
            }
            val progress = ReadingProgress.get(context, old)
            if (progress != null && ReadingProgress.get(context, key) == null) {
                ReadingProgress.restoreAll(context, mapOf(key to progress))
            }
        }
        if (old != key) prefs.edit().putString(fingerprint, key).apply()
    }
}
