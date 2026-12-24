package app.grapheneos.pdfviewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.RandomAccessFile

class DocumentFilesTest {
    @get:Rule
    val folder = TemporaryFolder()

    /** Opens [file] as Android 10 and later does: only a mode with "t" empties it first. */
    private fun open(file: File): (String) -> OutputStream = { mode ->
        if ('t' in mode) RandomAccessFile(file, "rw").use { it.setLength(0) }
        val target = RandomAccessFile(file, "rw")
        object : FileOutputStream(target.fd) {
            override fun close() = target.close()
        }
    }

    private fun file(name: String, text: String) = File(folder.root, name).apply { writeText(text) }

    @Test
    fun aCopyOverALongerFileLeavesNothingOfIt() {
        val source = file("lecture.pdf", "new")
        val target = file("old.pdf", "a much longer old document")
        copyDocument({ source.inputStream() }, open(target), File(folder.root, "temp"))
        assertEquals("new", target.readText())
        assertEquals(listOf("lecture.pdf", "old.pdf"), folder.root.list()!!.sorted())
    }

    @Test
    fun aCopyOntoTheDocumentItselfKeepsIt() {
        val source = file("lecture.pdf", "the only copy")
        copyDocument({ source.inputStream() }, open(source), File(folder.root, "temp"))
        assertEquals("the only copy", source.readText())
    }

    @Test
    fun anExportThatFailsKeepsTheFileItWouldHaveReplaced() {
        val backup = file("backup.json", "yesterday's backup")
        assertThrows(IllegalStateException::class.java) {
            writeDocument(open(backup)) { error("out of memory, say") }
        }
        assertEquals("yesterday's backup", backup.readText())
    }
}
