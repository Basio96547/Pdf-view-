package app.grapheneos.pdfviewer.study

import app.grapheneos.pdfviewer.ai.Drug
import app.grapheneos.pdfviewer.ai.DrugExtraction
import app.grapheneos.pdfviewer.search.DocumentSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StudyLogicTest {

    @Test
    fun splitsNumberedQuestionsAndKeepsTheirChoices() {
        val exam = "امتحان الأدوية\n1) Which drug is a beta blocker?\na) Atenolol\nb) Losartan\n" +
            "٢- ما آلية عمل الأسبرين؟\n"
        val questions = StudyLogic.splitQuestions(exam)
        assertEquals(2, questions.size)
        assertEquals("Which drug is a beta blocker?\na) Atenolol\nb) Losartan", questions[0])
        assertEquals("ما آلية عمل الأسبرين؟", questions[1])
    }

    @Test
    fun splitsUnnumberedQuestionsAtEmptyLines() {
        assertEquals(2, StudyLogic.splitQuestions("What is digoxin?\n\nWhat is warfarin?").size)
    }

    @Test
    fun findsTheLectureAndPageThatAnswer() {
        val lectures = listOf(
            LecturePages("a", "Cardio", listOf("introduction", "atenolol is a beta blocker")),
            LecturePages("b", "Renal", listOf("furosemide is a loop diuretic"))
        )
        val best = StudyLogic.bestPages("furosemide diuretic", lectures, 3).first()
        assertEquals("b" to 1, best.key to best.page)
        assertEquals(1, StudyLogic.mostAsked(listOf(best, best, null)).size)
    }

    @Test
    fun planCoversEveryPageOnceAndKeepsDaysForReview() {
        val unread = listOf(Reading("A", "a", 1, 30), Reading("B", "b", 11, 20))
        val plan = StudyLogic.plan(unread, 10)
        assertEquals(10, plan.size)
        assertEquals(2, plan.count { it.isReview })
        assertEquals(40, plan.sumOf { day -> day.readings.sumOf { it.count } })
        assertEquals(1, plan.first().readings.first().from)
        assertTrue(plan.take(8).all { day -> day.readings.sumOf { it.count } == 5 })
        assertTrue(StudyLogic.plan(unread, 0).isEmpty())
    }

    @Test
    fun searchesInsideALecture() {
        val hits = DocumentSearch.find(listOf("The heart", "والقلب عضو"), "قلب")
        assertEquals(listOf(2), hits.map { it.page })
    }

    @Test
    fun drugPageNumbersAreCheckedAgainstTheText() {
        val pages = listOf("nothing here", "Digoxin slows the heart")
        val drugs = DrugExtraction.merge(
            listOf(Drug("Digoxin", group = "Glycoside", page = 9), Drug("digoxin", uses = "Heart failure", page = 1)),
            pages
        )
        assertEquals(1, drugs.size)
        assertEquals(2, drugs[0].page)
        assertEquals("Heart failure", drugs[0].uses)
        assertNull(DrugExtraction.parse("not json"))
    }
}
