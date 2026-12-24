package app.grapheneos.pdfviewer.study

import app.grapheneos.pdfviewer.FakeApp
import app.grapheneos.pdfviewer.ai.Mcq
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class QuestionBankTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun question(stem: String, vararg options: String, lecture: String) =
        BankQuestion(Mcq(stem, options.toList()), lecture)

    @Test
    fun questionsThatShareOnlyTheirWordingAreBothKept() {
        val bank = QuestionBank(FakeApp(folder.root))
        val kidney = question("Which of the following is correct?", "Loop", "Thiazide", lecture = "kidney")
        val heart = question("Which of the following is correct?", "Digoxin", "Atenolol", lecture = "heart")
        bank.add(listOf(kidney))
        bank.add(listOf(heart))
        // The same question again, however it was spelled and ordered, is still a repeat.
        bank.add(listOf(question(" which of the following is correct? ", "atenolol ", "digoxin", lecture = "heart")))
        assertEquals(listOf(kidney, heart), bank.all())
    }
}
