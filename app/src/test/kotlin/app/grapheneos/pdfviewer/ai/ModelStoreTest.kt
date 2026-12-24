package app.grapheneos.pdfviewer.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream

class ModelStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun model(magic: String, size: Int = 5000) = magic.toByteArray() + ByteArray(size - magic.length) { it.toByte() }

    private fun copy(name: String, bytes: ByteArray, size: Long = bytes.size.toLong(), open: () -> InputStream? = { ByteArrayInputStream(bytes) }) =
        runBlocking { ModelStore.copyInto(folder.root, name, size, open) { _, _ -> } }

    private fun files() = folder.root.list()!!.sorted()

    @Test
    fun copiesEveryKindOfModel() {
        for ((name, magic) in listOf("a.gguf" to "GGUF", "b.litertlm" to "LITERTLM", "c.bin" to "lmgg")) {
            val bytes = model(magic)
            assertTrue(name, copy(name, bytes) is InstallResult.Success)
            assertArrayEquals(bytes, File(folder.root, name).readBytes())
        }
        assertEquals(listOf("a.gguf", "b.litertlm", "c.bin"), files())
    }

    @Test
    fun aFileCutShortIsNotInstalledAndTheOldModelStays() {
        val old = model("GGUF")
        copy("a.gguf", old)
        assertEquals(InstallResult.Failed, copy("a.gguf", model("GGUF", 900), size = 5000))
        assertArrayEquals(old, File(folder.root, "a.gguf").readBytes())
        assertEquals(listOf("a.gguf"), files())
    }

    @Test
    fun anUnknownSizeIsAccepted() {
        assertTrue(copy("a.gguf", model("GGUF"), size = -1) is InstallResult.Success)
    }

    @Test
    fun aFileThatIsNotAModelDoesNotReplaceTheSpeechModel() {
        val speech = model("lmgg")
        copy("ggml-small.bin", speech)
        assertEquals(InstallResult.NotAModel, copy("firmware.bin", model("junk")))
        assertEquals(InstallResult.NotAModel, copy("ggml-small.bin", model("junk")))
        assertEquals(InstallResult.NotAModel, copy("short.bin", byteArrayOf(1, 2)))
        assertEquals(listOf("ggml-small.bin"), files())
        assertArrayEquals(speech, File(folder.root, "ggml-small.bin").readBytes())
    }

    @Test
    fun aNewSpeechModelReplacesTheOldOne() {
        copy("ggml-small.bin", model("lmgg"))
        copy("a.gguf", model("GGUF"))
        assertTrue(copy("ggml-medium.bin", model("lmgg")) is InstallResult.Success)
        assertEquals(listOf("a.gguf", "ggml-medium.bin"), files())
    }

    @Test
    fun anErrorKeepsTheOldModelAndLeavesNothingBehind() {
        copy("ggml-small.bin", model("lmgg"))
        val broken = object : InputStream() {
            private val good = ByteArrayInputStream(model("lmgg"))
            override fun read() = good.read().also { if (it < 0) throw IOException("gone") }
        }
        assertEquals(InstallResult.Failed, copy("ggml-medium.bin", ByteArray(0), size = 9000) { broken })
        assertEquals(InstallResult.Failed, copy("ggml-medium.bin", ByteArray(0)) { null })
        assertEquals(InstallResult.Failed, copy("ggml-medium.bin", ByteArray(0)) { throw SecurityException() })
        assertEquals(listOf("ggml-small.bin"), files())
    }

    @Test
    fun cancellingLeavesNothingBehind() {
        try {
            runBlocking {
                ModelStore.copyInto(folder.root, "a.gguf", 5000, { ByteArrayInputStream(model("GGUF")) }) { _, _ -> throw CancellationException("stop") }
            }
        } catch (_: CancellationException) {
        }
        assertEquals(emptyList<String>(), files())
    }

    @Test
    fun whatAnInterruptedCopyLeftIsRemoved() {
        folder.newFile("old.gguf.part").writeBytes(ByteArray(100))
        copy("a.gguf", model("GGUF"))
        assertEquals(listOf("a.gguf"), files())
    }

    @Test
    fun aModelThatDoesNotFitIsRefusedBeforeCopying() {
        assertEquals(InstallResult.NoSpace, copy("a.gguf", model("GGUF"), size = Long.MAX_VALUE / 2) { error("must not be opened") })
    }
}
