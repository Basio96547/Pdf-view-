package app.grapheneos.pdfviewer.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageRetrieverTest {
    private fun read(name: String) = javaClass.getResource("/retrieval/$name")!!.readText()

    /** Four short lectures (two Arabic, two English) and 58 questions written for them, each with the page that answers it. */
    @Test
    fun findsThePageThatAnswers() {
        var questions = 0
        var first = 0
        var firstThree = 0
        val missed = mutableListOf<String>()
        for (lecture in listOf("ar1", "en1", "ar2", "en2")) {
            val pages = read("$lecture.txt").split(Regex("(?m)^===\\s*\n"))
            for (line in read("$lecture.q").lines().filter { it.isNotBlank() }) {
                val (page, question) = line.split('|')
                val scores = PageRetriever.score(pages, question)
                val rank = scores.indices.filter { scores[it] > 0 }.sortedByDescending { scores[it] }.indexOf(page.toInt() - 1)
                questions++
                if (rank == 0) first++ else missed += "$lecture: rank ${rank + 1} for $line"
                if (rank in 0..2) firstThree++
            }
        }
        // Before the question words were left out it was 41 first and 57 in the first three.
        assertEquals(58, questions)
        assertTrue("$first of 58 first\n${missed.joinToString("\n")}", first >= 55)
        assertEquals(missed.joinToString("\n"), 58, firstThree)
    }

    @Test
    fun wordsThatOnlyBuildTheQuestionDoNotCount() {
        val pages = listOf("ماء الشرب ومائدة الطعام", "أعراض قصور القلب")
        assertEquals(0.0, PageRetriever.score(pages, "ما هي أعراض قصور القلب؟")[0], 0.0)
        assertEquals(0.0, PageRetriever.score(listOf("ischemia and therapy", "digoxin dose"), "What is the dose?")[0], 0.0)
    }

    @Test
    fun aWordThatOnlyLooksPrefixedIsFoundWithAndWithoutItsArticle() {
        // "كالسيوم" begins like "كالقلب".
        for (question in listOf("الكالسيوم", "كالسيوم", "والكالسيوم", "بالكالسيوم")) {
            for (page in listOf("تركيز كالسيوم في الدم", "تركيز الكالسيوم في الدم")) {
                assertTrue("$question in $page", PageRetriever.score(listOf(page, "نص آخر"), question)[0] > 0)
            }
        }
    }

    @Test
    fun aShortWordKeepsItsMeaningWithoutTheArticle() {
        assertTrue(PageRetriever.score(listOf("نقل دم", "نص آخر"), "الدم")[0] > 0)
        assertTrue(PageRetriever.score(listOf("ارتفاع الدم", "نص آخر"), "لدم")[0] == 0.0)
    }

    @Test
    fun theSameQuestionTwiceGivesTheSameScores() {
        val pages = read("ar1.txt").split(Regex("(?m)^===\\s*\n"))
        val question = "ما هي آلية عمل الديجوكسين؟"
        val once = PageRetriever.score(pages, question)
        assertTrue(once.contentEquals(PageRetriever.score(pages.map { String(it.toCharArray()) }, question)))
        assertTrue(once.contentEquals(PageRetriever.score(pages, question)))
    }

    @Test
    fun aCitedRangeOfPagesOpensEveryPageInIt() {
        assertEquals(listOf(4, 5, 6, 7), PageRetriever.citedPages("The dose is low [p. 4-7].", 20))
        assertEquals(listOf(2, 9, 10, 11), PageRetriever.citedPages("[صفحة ٢، ٩–١١]", 20))
        assertEquals(listOf(3, 5), PageRetriever.citedPages("[pages 3, 5]", 20))
        // Past the end of the document, only what exists.
        assertEquals(listOf(8, 9, 10), PageRetriever.citedPages("[p. 8-12]", 10))
        // A span this wide is not a place to look: its ends are kept.
        assertEquals(listOf(1, 90), PageRetriever.citedPages("[p. 1-90]", 100))
    }

    @Test
    fun theWindowOfALongPageHoldsTheAnswer() {
        val page = "مقدمة عامة عن الأدوية. ".repeat(200) + "جرعة الديجوكسين ربع ميليغرام. " + "خاتمة الدرس. ".repeat(200)
        val window = PageRetriever.window(page, "ما هي جرعة الديجوكسين؟", 900)
        // The words at its ends are completed.
        assertTrue("${window.length}", window.length <= 980)
        assertTrue(window, window.contains("ربع ميليغرام"))
    }
}
