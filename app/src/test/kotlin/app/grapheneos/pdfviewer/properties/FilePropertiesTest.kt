package app.grapheneos.pdfviewer.properties

import android.database.Cursor
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Proxy

class FilePropertiesTest {
    /** A provider that lets the document be read but has no row about it. */
    private val noRow = Proxy.newProxyInstance(Cursor::class.java.classLoader, arrayOf(Cursor::class.java)) { _, method, _ ->
        when (method.name) {
            "moveToFirst" -> false
            "getColumnIndex" -> 0
            // What Android's cursors do when they are read without a row.
            else -> throw IndexOutOfBoundsException("Index -1 requested, with a size of 0")
        }
    } as Cursor

    @Test
    fun aProviderWithoutARowGivesNoFileProperties() {
        assertEquals(emptyMap<DocumentProperty, String>(), fileProperties(noRow) { "$it" })
    }
}
