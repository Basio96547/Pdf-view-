package app.grapheneos.pdfviewer.search

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchIndexTest {
    @Test
    fun `a refresh forgets only lectures that left the library`() {
        val docs = mapOf(
            "here" to "content://media/external/file/12",
            "deleted" to "content://media/external/file/13",
            "drive" to "content://com.google.android.apps.docs.storage/document/acc%3D1",
            "shared" to "content://org.telegram.messenger.provider/media/lecture.pdf",
            "picked" to "content://com.android.providers.downloads.documents/document/7",
            "unknown" to null
        )
        assertEquals(setOf("deleted"), SearchIndex.gone(docs, libraryKeys = setOf("here")))
    }
}
