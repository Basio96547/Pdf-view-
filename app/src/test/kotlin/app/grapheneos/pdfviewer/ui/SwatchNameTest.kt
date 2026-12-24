package app.grapheneos.pdfviewer.ui

import app.grapheneos.pdfviewer.R
import app.grapheneos.pdfviewer.study.HighlightColor
import app.grapheneos.pdfviewer.study.InkColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A colour swatch is only a circle of colour: TalkBack needs its name, in the app's language. */
class SwatchNameTest {
    @Test
    fun everyColourOfferedHasASpokenNameInBothLanguages() {
        val labels = HighlightColor.entries.map { it.label } + InkColors.map { it.label }
        assertEquals(9, labels.size)
        val names = R.string::class.java.fields.associate { it.getInt(null) to it.name }
        for (values in listOf("values", "values-ar")) {
            val strings = File("src/main/res/$values/strings.xml").readText()
            for (label in labels) {
                assertTrue("$values ${names[label]}", "<string name=\"${names[label]}\">" in strings)
            }
        }
    }
}
