package app.grapheneos.pdfviewer.ai

import org.junit.Assert.assertTrue
import org.junit.Test

class DrugExtractionTest {
    @Test
    fun `a page longer than one part is read to its end`() {
        // A dense page, such as a drug table, between two short ones.
        val table = (1..200).joinToString("\n") { "Drugname$it lowers blood pressure and may cause cough." }
        val pages = listOf("Introduction", table, "Warfarin is an anticoagulant.")
        val budget = 3000
        val parts = DrugExtraction.parts(pages, budget)
        assertTrue(parts.map { it.length }.toString(), parts.all { it.length <= budget })
        for (number in 1..200) assertTrue("Drugname$number", parts.any { "Drugname$number " in it })
        assertTrue(parts.any { "Warfarin" in it })
        // Every piece of the long page still says which page it is from.
        for (part in parts.filter { "Drugname" in it }) assertTrue(part.take(40), "[page 2]\n" in part)
    }
}
