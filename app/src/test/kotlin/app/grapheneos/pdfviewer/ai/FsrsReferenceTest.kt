package app.grapheneos.pdfviewer.ai

import org.junit.Assert.assertEquals
import org.junit.Test

/** [Fsrs] against the reference implementation of the same version (FSRS-5: py-fsrs 4.1.2). */
class FsrsReferenceTest {
    /** Each line is one card; each review is `minutes since the last:grade:stability:difficulty:interval in days`. */
    @Test
    fun sameNumbersAsTheReference() {
        val cards = javaClass.getResource("/fsrs/py-fsrs-4.1.2.txt")!!.readText().trim().lines()
        assertEquals(40, cards.size)
        for ((n, line) in cards.withIndex()) {
            var card = Flashcard("1", "front", "back")
            var now = 1_000_000_000_000L
            for ((step, review) in line.trim().split(' ').withIndex()) {
                val (minutes, grade, stability, difficulty, days) = review.split(':')
                now += minutes.toLong() * 60_000
                card = Fsrs.review(card, Rating.entries[grade.toInt() - 1], now)
                val place = "card ${n + 1}, review ${step + 1}"
                assertEquals(place, stability.toDouble(), card.stability, stability.toDouble() * 1e-6)
                assertEquals(place, difficulty.toDouble(), card.difficulty, 1e-6)
                // "Again" comes back after a few minutes here, not after days.
                if (grade != "1") assertEquals(place, days.toLong(), (card.due - now) / Fsrs.DAY_MILLIS)
            }
        }
    }
}
