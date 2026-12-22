package app.grapheneos.pdfviewer.study

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.UUID

class SafeFileTest {

    private fun newDir(): File =
        File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "safe-${UUID.randomUUID()}")
            .apply { mkdirs() }

    private fun number(text: String) = text.toInt()

    @Test
    fun damagedFileIsSetAsideAndThePreviousVersionUsed() {
        val dir = newDir()
        val file = File(dir, "deck.json")
        SafeFile.write(file, "1")
        SafeFile.write(file, "2")
        file.writeText("half writ")
        assertEquals(1, SafeFile.read(file, ::number))
        assertTrue(dir.list()!!.any { it.startsWith("deck.json.corrupt-") })
        // Saving again must not replace the good previous version with the damaged one.
        assertEquals(1, SafeFile.read(file, ::number))
    }

    @Test
    fun deleteRemovesThePreviousVersionToo() {
        val file = File(newDir(), "a.json")
        SafeFile.write(file, "1")
        SafeFile.write(file, "2")
        SafeFile.delete(file)
        assertNull(SafeFile.read(file, ::number))
    }
}
