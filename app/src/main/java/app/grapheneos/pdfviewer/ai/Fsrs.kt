package app.grapheneos.pdfviewer.ai

import kotlinx.serialization.Serializable
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong

enum class Rating(val grade: Int) { Again(1), Hard(2), Good(3), Easy(4) }

@Serializable
data class Flashcard(
    val id: String,
    val front: String,
    val back: String,
    val stability: Double = 0.0,
    val difficulty: Double = 0.0,
    /** Epoch millis when the card is next due. New cards are due immediately. */
    val due: Long = 0L,
    val reps: Int = 0,
    val lapses: Int = 0,
    val lastReview: Long = 0L,
    /** Where the card came from: empty, or "mistake" for a quiz question answered wrongly. */
    val tag: String = "",
    /** Name of the lecture the card was made from, when known. */
    val source: String = "",
    /** A page picture (see CardImages) with the part [mask] hidden: left, top, width, height in 0..1. */
    val image: String = "",
    val mask: List<Float> = emptyList()
) {
    val isNew: Boolean get() = reps == 0
}

/**
 * Spaced repetition scheduler based on FSRS-5 with its default parameters and 90% target
 * retention. Short "Again" steps are replayed after [AGAIN_DELAY_MILLIS] in the same session.
 */
object Fsrs {
    private val w = doubleArrayOf(
        0.40255, 1.18385, 3.173, 15.69105, 7.1949, 0.5345, 1.4604, 0.0046, 1.54575, 0.1192,
        1.01925, 1.9395, 0.11, 0.29605, 2.2698, 0.2315, 2.9898, 0.51655, 0.6621
    )
    private const val DECAY = -0.5
    private const val FACTOR = 19.0 / 81.0
    private const val RETENTION = 0.9
    const val DAY_MILLIS = 24L * 60 * 60 * 1000
    const val AGAIN_DELAY_MILLIS = 10L * 60 * 1000
    private const val MIN_STABILITY = 0.1

    private fun clampDifficulty(d: Double) = min(max(d, 1.0), 10.0)

    internal fun initialStability(grade: Int) = max(w[grade - 1], MIN_STABILITY)

    internal fun initialDifficulty(grade: Int) =
        clampDifficulty(w[4] - exp(w[5] * (grade - 1)) + 1)

    internal fun retrievability(elapsedDays: Double, stability: Double) =
        (1 + FACTOR * elapsedDays / stability).pow(DECAY)

    /** Days until retrievability drops to the target retention. */
    internal fun intervalDays(stability: Double): Long =
        max(1L, (stability / FACTOR * (RETENTION.pow(1 / DECAY) - 1)).roundToLong())

    private fun nextDifficulty(d: Double, grade: Int): Double {
        val delta = -w[6] * (grade - 3)
        val damped = d + delta * (10 - d) / 9
        return clampDifficulty(w[7] * initialDifficulty(4) + (1 - w[7]) * damped)
    }

    private fun recallStability(d: Double, s: Double, r: Double, grade: Int): Double {
        val hardPenalty = if (grade == 2) w[15] else 1.0
        val easyBonus = if (grade == 4) w[16] else 1.0
        return s * (1 + exp(w[8]) * (11 - d) * s.pow(-w[9]) *
            (exp((1 - r) * w[10]) - 1) * hardPenalty * easyBonus)
    }

    private fun forgetStability(d: Double, s: Double, r: Double): Double =
        max(
            MIN_STABILITY,
            min(s / exp(w[17] * w[18]), w[11] * d.pow(-w[12]) * ((s + 1).pow(w[13]) - 1) * exp((1 - r) * w[14]))
        )

    /** A card seen again on the same day (after an "Again"): memory hardly faded, so FSRS-5 has its own formula. */
    private fun sameDayStability(s: Double, grade: Int): Double =
        max(MIN_STABILITY, s * exp(w[17] * (grade - 3 + w[18])))

    /** Returns [card] updated for a review with [rating] at [now] (epoch millis). */
    fun review(card: Flashcard, rating: Rating, now: Long): Flashcard {
        val grade = rating.grade
        val newStability: Double
        val newDifficulty: Double
        if (card.isNew) {
            newStability = initialStability(grade)
            newDifficulty = initialDifficulty(grade)
        } else {
            val elapsedDays = max(0.0, (now - card.lastReview).toDouble() / DAY_MILLIS)
            val r = retrievability(elapsedDays, card.stability)
            newDifficulty = nextDifficulty(card.difficulty, grade)
            newStability = when {
                elapsedDays < 1 -> sameDayStability(card.stability, grade)
                grade == 1 -> forgetStability(card.difficulty, card.stability, r)
                else -> recallStability(card.difficulty, card.stability, r, grade)
            }
        }
        val due = if (grade == 1) {
            now + AGAIN_DELAY_MILLIS
        } else {
            now + intervalDays(newStability) * DAY_MILLIS
        }
        return card.copy(
            stability = newStability,
            difficulty = newDifficulty,
            due = due,
            reps = card.reps + 1,
            lapses = if (grade == 1 && !card.isNew) card.lapses + 1 else card.lapses,
            lastReview = now
        )
    }
}
