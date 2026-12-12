package app.grapheneos.pdfviewer.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiLogicTest {

    @Test
    fun parsesMindMapWrappedInCodeFence() {
        val raw = """
            Here is your map:
            ```json
            {"title":"Heart failure","children":[{"title":"Causes","children":[{"title":"Ischemia"}]},{"title":"Signs"}]}
            ```
        """.trimIndent()
        val root = AiPrompts.parseMindMap(raw)
        assertNotNull(root)
        assertEquals("Heart failure", root!!.title)
        assertEquals(2, root.children.size)
        assertEquals("Ischemia", root.children[0].children[0].title)
    }

    @Test
    fun mindMapRejectsGarbage() {
        assertNull(AiPrompts.parseMindMap("no json here"))
        assertNull(AiPrompts.parseMindMap("{\"title\": \"\"}"))
    }

    @Test
    fun quizDropsInvalidQuestionsAndKeepsCards() {
        val raw = """{"mcq":[
            {"question":"Q1","options":["a","b","c","d"],"answer":2,"explanation":"because"},
            {"question":"Bad","options":["a","b"],"answer":5}
        ],"cards":[{"front":"F","back":"B"},{"front":"","back":"x"}]}"""
        val quiz = AiPrompts.parseQuiz(raw)
        assertNotNull(quiz)
        assertEquals(1, quiz!!.mcq.size)
        assertEquals(2, quiz.mcq[0].answer)
        assertEquals(1, quiz.cards.size)
    }

    @Test
    fun cardsIncludeQuestionsWithAnswers() {
        val quiz = Quiz(
            mcq = listOf(Mcq("Q?", listOf("x", "y"), answer = 1, explanation = "why")),
            cards = listOf(CardDraft("front", "back"))
        )
        val cards = AiPrompts.cardsFor(quiz)
        assertEquals(2, cards.size)
        assertTrue(cards[1].back.startsWith("B) y"))
        assertTrue(cards[1].back.contains("why"))
    }

    @Test
    fun removesThinkingBlock() {
        assertEquals("Answer", AiPrompts.cleanAnswer("<think>reasoning</think>\nAnswer"))
        assertEquals("", AiPrompts.cleanAnswer("<think>still thinking"))
    }

    @Test
    fun detectsArabicAndPicksTranslationTarget() {
        assertTrue(AiPrompts.isArabic("فشل القلب الاحتقاني"))
        assertFalse(AiPrompts.isArabic("Congestive heart failure"))
        assertTrue(AiPrompts.translate("فشل القلب").contains("to English"))
        assertTrue(AiPrompts.translate("Heart failure").contains("to Arabic"))
    }

    @Test
    fun splitsLongTextForSpeech() {
        val sentence = "This is a sentence about the heart. "
        val text = sentence.repeat(100)
        val chunks = TtsController.splitForSpeech(text, 300)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 300 })
        assertEquals(text.trim().replace(Regex("\\s+"), " "), chunks.joinToString(" "))
    }

    @Test
    fun modelNamesAreValidatedAndSanitized() {
        assertTrue(ModelStore.isModelFileName("gemma-3n-E4B.litertlm"))
        assertFalse(ModelStore.isModelFileName("notes.pdf"))
        assertEquals("evil.litertlm", ModelStore.safeFileName("../../evil.litertlm"))
        assertEquals("a_b.litertlm", ModelStore.safeFileName("a:b.litertlm"))
        assertTrue(ModelStore.isModelFileName("Qwen3-4B-Q4_K_M.gguf"))
        assertEquals(ModelKind.Gguf, ModelKind.of("Qwen3-4B-Q4_K_M.gguf"))
        assertEquals(ModelKind.Whisper, ModelKind.of("ggml-small.bin"))
        assertEquals(ModelKind.LiteRt, ModelKind.of("gemma-3n-E4B.litertlm"))
    }

    @Test
    fun newCardGetsFirstIntervalFromRating() {
        val now = 1_000_000_000_000L
        val card = Flashcard("1", "front", "back")
        val good = Fsrs.review(card, Rating.Good, now)
        val easy = Fsrs.review(card, Rating.Easy, now)
        val again = Fsrs.review(card, Rating.Again, now)
        assertEquals(1, good.reps)
        assertEquals(3, (good.due - now) / Fsrs.DAY_MILLIS) // initial stability 3.17 days
        assertTrue(easy.due > good.due)
        assertEquals(now + Fsrs.AGAIN_DELAY_MILLIS, again.due)
        assertEquals(0, again.lapses)
    }

    @Test
    fun intervalsGrowWithSuccessfulReviewsAndShrinkOnLapse() {
        var now = 1_000_000_000_000L
        var card = Fsrs.review(Flashcard("1", "f", "b"), Rating.Good, now)
        var previousInterval = card.due - now
        repeat(3) {
            now = card.due
            card = Fsrs.review(card, Rating.Good, now)
            val interval = card.due - now
            assertTrue("interval should grow", interval > previousInterval)
            previousInterval = interval
        }
        val stabilityBefore = card.stability
        now = card.due
        val lapsed = Fsrs.review(card, Rating.Again, now)
        assertEquals(1, lapsed.lapses)
        assertTrue(lapsed.stability < stabilityBefore)
    }

    @Test
    fun chunkKeepsAllTextAndRespectsSize() {
        val paragraph = "Sentence one. Sentence two. Sentence three."
        val text = (1..40).joinToString("\n\n") { "$it $paragraph" }
        val parts = AiPrompts.chunk(text, 300)
        assertTrue(parts.size > 1)
        assertTrue(parts.all { it.length <= 300 })
        val rejoined = parts.joinToString(" ").replace(Regex("\\s+"), " ")
        assertEquals(text.replace(Regex("\\s+"), " "), rejoined)
    }

    @Test
    fun chunkOfShortTextIsSingle() {
        assertEquals(listOf("short"), AiPrompts.chunk("short", 300))
        assertTrue(AiPrompts.chunk("   ", 300).isEmpty())
    }

    @Test
    fun chunkSplitsTextWithoutSeparators() {
        val parts = AiPrompts.chunk("x".repeat(1000), 400)
        assertEquals(listOf(400, 400, 200), parts.map { it.length })
    }
}
