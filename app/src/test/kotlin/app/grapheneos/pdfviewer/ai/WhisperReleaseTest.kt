package app.grapheneos.pdfviewer.ai

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.junit.Assert.assertEquals
import org.junit.Test

class WhisperReleaseTest {
    @Test
    fun releasingDoesNotWaitForTheWorkInProgress() = runBlocking {
        val calls = mutableListOf<String>()
        val busy = Mutex()
        // A model is loading or transcribing: the native unload would sit and wait for it.
        busy.lock()
        val released = releaseBehind(
            CoroutineScope(Dispatchers.Unconfined), busy,
            cancel = { calls += "cancel" }, unload = { calls += "unload" }
        )
        assertEquals(listOf("cancel"), calls)
        busy.unlock()
        released.join()
        assertEquals(listOf("cancel", "unload"), calls)
    }
}
