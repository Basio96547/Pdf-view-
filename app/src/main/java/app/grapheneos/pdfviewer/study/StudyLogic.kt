package app.grapheneos.pdfviewer.study

import app.grapheneos.pdfviewer.search.PageRetriever

/** The text of every page of one lecture of a subject. */
data class LecturePages(val key: String, val name: String, val pages: List<String>)

/** A page that answers something: which lecture and which page (from 1). */
data class LecturePage(val key: String, val name: String, val page: Int, val score: Double = 0.0)

/** A stretch of pages of one lecture to read in a day. */
data class Reading(val name: String, val key: String, val from: Int, val to: Int) {
    val count: Int get() = to - from + 1
}

/** One day of the study plan, counted from today (0). Review days have no new pages. */
data class PlanDay(val day: Int, val readings: List<Reading>) {
    val isReview: Boolean get() = readings.isEmpty()
}

/** The calculations behind the study tools of a subject; no Android, no model. */
object StudyLogic {

    /**
     * The pages of all [lectures] that best match [query] (BM25 over all of them together, so
     * lectures compare fairly).
     */
    fun bestPages(query: String, lectures: List<LecturePages>, count: Int): List<LecturePage> {
        val all = lectures.flatMap { lecture ->
            lecture.pages.mapIndexed { index, text -> LecturePage(lecture.key, lecture.name, index + 1) to text }
        }
        if (all.isEmpty()) return emptyList()
        val scores = PageRetriever.score(all.map { it.second }, query)
        return all.indices
            .filter { scores[it] > 0.0 }
            .sortedByDescending { scores[it] }
            .take(count)
            .map { all[it].first.copy(score = scores[it]) }
    }

    /** The start of a new question: "1." "٢)" "3-" "Q4:" or "س5". */
    private val NUMBERED = Regex("""^\s*(?:(?:Q|q|س|السؤال)\s*[0-9٠-٩]+\s*[.):\-ـ]?|[0-9٠-٩]{1,3}\s*[.)\-ـ])\s*""")

    /**
     * Splits a pasted or photographed exam into questions: at question numbers, or at empty lines
     * when nothing is numbered. Choices stay with their question.
     */
    fun splitQuestions(text: String): List<String> {
        val lines = text.lines()
        val blocks = if (lines.any { NUMBERED.containsMatchIn(it) }) {
            val result = mutableListOf<StringBuilder>()
            var started = false
            for (line in lines) {
                if (NUMBERED.containsMatchIn(line)) {
                    result += StringBuilder(line.replaceFirst(NUMBERED, ""))
                    started = true
                } else if (started) {
                    result.last().append('\n').append(line)
                }
            }
            result.map { it.toString() }
        } else {
            text.split(Regex("\\n\\s*\\n"))
        }
        return blocks.map { it.trim() }.filter { it.length >= 8 }
    }

    /** How many questions have each page as their best answer, most asked first. */
    fun mostAsked(best: List<LecturePage?>): List<Pair<LecturePage, Int>> =
        best.filterNotNull()
            .groupBy { it.key to it.page }
            .map { (_, hits) -> hits.first() to hits.size }
            .sortedWith(compareByDescending<Pair<LecturePage, Int>> { it.second }.thenBy { it.first.name }.thenBy { it.first.page })

    /**
     * Spreads the unread pages over the days before the exam, keeping the last days for review.
     * [unread] holds the pages left in each lecture; [daysLeft] counts today and not the exam day.
     */
    fun plan(unread: List<Reading>, daysLeft: Int): List<PlanDay> {
        if (daysLeft <= 0) return emptyList()
        // About a fifth of the time for review, at least a day when there are several.
        val reviewDays = if (daysLeft >= 3) maxOf(1, daysLeft / 5) else 0
        val readingDays = daysLeft - reviewDays
        val total = unread.sumOf { it.count }
        val queue = ArrayDeque(unread.filter { it.count > 0 })
        var left = total
        val days = (0 until readingDays).map { day ->
            // Recomputed each day so the rounding evens out.
            var room = (left + (readingDays - day) - 1) / (readingDays - day)
            val today = mutableListOf<Reading>()
            while (room > 0 && queue.isNotEmpty()) {
                val next = queue.removeFirst()
                val take = minOf(room, next.count)
                today += next.copy(to = next.from + take - 1)
                if (take < next.count) queue.addFirst(next.copy(from = next.from + take))
                room -= take
                left -= take
            }
            PlanDay(day, today)
        }
        return days + (readingDays until daysLeft).map { PlanDay(it, emptyList()) }
    }
}
