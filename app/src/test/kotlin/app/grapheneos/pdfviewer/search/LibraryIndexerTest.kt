package app.grapheneos.pdfviewer.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryIndexerTest {
    @Test
    fun `every page of a long lecture or book is read`() {
        assertEquals(40, LibraryIndexer.pagesToRead(40))
        assertEquals(1800, LibraryIndexer.pagesToRead(1800))
    }

    @Test
    fun `a lecture that was only partly read is read again when opened`() {
        assertTrue(LibraryIndexer.needsReading(indexedPages = null, documentPages = 30))
        assertTrue(LibraryIndexer.needsReading(indexedPages = 600, documentPages = 900))
        assertFalse(LibraryIndexer.needsReading(indexedPages = 30, documentPages = 30))
    }
}
