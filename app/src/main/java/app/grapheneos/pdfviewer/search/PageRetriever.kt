package app.grapheneos.pdfviewer.search

import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.ln

/** A piece of a lecture given to the model, with the page it came from. */
data class Excerpt(val page: Int, val text: String)

/**
 * Picks the pages of a lecture that best match a question (BM25 over normalized words), so a small
 * on-device model can answer about the whole lecture and say which pages it used.
 */
object PageRetriever {
    private const val K1 = 1.2
    private const val B = 0.75

    /**
     * Pages most related to [question], in page order, cut to fit [budget] characters. A short
     * lecture is given whole. Pages without any of the question's words are used only to fill a
     * lecture that fits anyway.
     */
    fun excerpts(pages: List<String>, question: String, budget: Int, maxPages: Int = 8): List<Excerpt> {
        val clean = pages.map { it.replace(Regex("[ \\t]+"), " ").replace(Regex("\\n{3,}"), "\n\n").trim() }
        val total = clean.sumOf { it.length }
        if (total <= budget) {
            return clean.mapIndexedNotNull { i, text -> if (text.isEmpty()) null else Excerpt(i + 1, text) }
        }
        val scores = score(pages, question)
        val ranked = scores.withIndex().filter { it.value > 0.0 }.sortedByDescending { it.value }.map { it.index }
        // Nothing matches (a question in other words than the lecture): fall back to the start.
        val chosen = ranked.ifEmpty { clean.indices.filter { clean[it].isNotEmpty() } }.take(maxPages)

        val perPage = (budget / chosen.size.coerceAtLeast(1)).coerceAtLeast(400)
        val result = mutableListOf<Excerpt>()
        var used = 0
        for (index in chosen) {
            if (used >= budget) break
            val room = minOf(perPage, budget - used)
            val text = window(clean[index], question, room)
            if (text.isEmpty()) continue
            result += Excerpt(index + 1, text)
            used += text.length
        }
        return result.sortedBy { it.page }
    }

    /**
     * The distinct words of a page, how often each appears, and how many words the page has. Each
     * word is written with its forms without a prefix, a space before each: " والقلب قلب القلب".
     */
    private class PageWords(val words: Array<String>, val counts: IntArray, val size: Int) {
        /** How many words of the page begin with one of the forms of [term]. */
        fun count(term: Term): Int {
            var n = 0
            for (i in words.indices) if (term.forms.any { it in words[i] }) n += counts[i]
            return n
        }
    }

    /**
     * A word of the question: [bare] is without the article ("القلب" is "قلب"). Every form is looked
     * for, because the first letters of "كالسيوم" only look like a prefix.
     */
    private class Term(word: String) {
        val bare = stem(word)
        val forms = (TextNormalizer.withoutPrefixes(word) + word).map { " $it" }
    }

    /** Words of the pages in use: the next question about them (or the next exam question) does not read them again. */
    private val cache: MutableMap<String, PageWords> = Collections.synchronizedMap(WeakHashMap())

    private fun wordsOf(page: String): PageWords = cache.getOrPut(page) {
        val counts = LinkedHashMap<String, Int>()
        var size = 0
        for (word in TextNormalizer.normalize(page).split(' ')) {
            if (word.isEmpty()) continue
            counts.merge(word, 1, Int::plus)
            size++
        }
        val forms = counts.keys.map { word -> TextNormalizer.withoutPrefixes(word).joinToString("", " $word") { " $it" } }
        PageWords(forms.toTypedArray(), counts.values.toIntArray(), size)
    }

    /** The words of [question] that say what it is about: "ما هي أعراض قصور القلب؟" is "اعراض", "قصور", "قلب". */
    private fun terms(question: String): List<Term> =
        TextNormalizer.queryTerms(question).filterNot(::isQuestionWord).map(::Term).filter { it.bare.length >= 2 }.distinctBy { it.bare }

    /** Whether [word] (normalized) only builds the question, also after "and" ("وما"). */
    private fun isQuestionWord(word: String): Boolean =
        word in QUESTION_WORDS || ((word[0] == 'و' || word[0] == 'ف') && word.substring(1) in QUESTION_WORDS)

    /** BM25 score of each page for the words of [question]. */
    internal fun score(pages: List<String>, question: String): DoubleArray {
        val terms = terms(question)
        val scores = DoubleArray(pages.size)
        if (terms.isEmpty() || pages.isEmpty()) return scores
        val docs = pages.map(::wordsOf)
        val averageLength = docs.sumOf { it.size }.toDouble() / docs.size
        for (term in terms) {
            val counts = docs.map { it.count(term) }
            val withTerm = counts.count { it > 0 }
            if (withTerm == 0) continue
            val idf = ln(1 + (docs.size - withTerm + 0.5) / (withTerm + 0.5))
            for (i in docs.indices) {
                val tf = counts[i].toDouble()
                if (tf == 0.0) continue
                val norm = 1 - B + B * docs[i].size / averageLength.coerceAtLeast(1.0)
                scores[i] += idf * tf * (K1 + 1) / (tf + K1 * norm)
            }
        }
        return scores
    }

    /** Drops the Arabic article and what is joined before it, so "والقلب", "بالقلب" and "القلب" count as one word. */
    internal fun stem(word: String): String {
        val prefix = TextNormalizer.ARTICLES.firstOrNull { word.length - it.length >= 2 && word.startsWith(it) } ?: return word
        return word.substring(prefix.length)
    }

    /**
     * Words of a question that are on every page or on none. Without this list "ما هي" also counts
     * the pages with "ماء" and "is" the ones with "ischemia" (words match their beginning), and the
     * first page of a lecture ("what you will learn") wins most questions. As [TextNormalizer] writes them.
     */
    private val QUESTION_WORDS = (
        "ما ماذا لماذا لم كيف متي اين هل من اي ايه كم هو هي هم هذا هذه ذلك تلك التي الذي الذين " +
            "في علي الي عن مع بين عند بعد قبل او ثم ان انه انها كان كانت يكون تكون لا لن قد كل بعض " +
            "غير حيث اذا لكن حول خلال اثناء بسبب اذكر اشرح عدد وضح عرف علل قارن فسر تكلم " +
            "a an the is are was were be been do does did what which who whom whose when where why how " +
            "of in on at to for from by with and or not it its this that these those there their they " +
            "you your we our me my can could should would will may might must have has had if than then " +
            "as about into after before during between explain describe list define"
        ).split(' ').toHashSet()

    /** The part of [text] of at most [size] characters with the most question words. */
    internal fun window(text: String, question: String, size: Int): String {
        if (text.length <= size) return text
        val terms = terms(question)
        val lower = TextNormalizer.normalize(text)
        // Normalizing can shorten the text a little; positions are close enough to place a window.
        val ratio = text.length.toDouble() / lower.length.coerceAtLeast(1)
        var best = 0
        var bestHits = -1
        val step = (size / 4).coerceAtLeast(50)
        var start = 0
        while (start < lower.length) {
            val end = minOf(lower.length, start + (size / ratio).toInt())
            val hits = terms.sumOf { term -> count(lower, term.bare, start, end) }
            if (hits > bestHits) {
                bestHits = hits
                best = start
            }
            if (start + size / ratio >= lower.length) break
            start += step
        }
        var from = (best * ratio).toInt().coerceIn(0, text.length)
        var to = (from + size).coerceAtMost(text.length)
        if (to - from < size) from = (to - size).coerceAtLeast(0)
        while (from > 0 && !text[from - 1].isWhitespace() && from > to - size - 40) from--
        while (to < text.length && !text[to].isWhitespace() && to < from + size + 40) to++
        return text.substring(from, to).trim()
    }

    /** How often [term] appears in [text] between [start] and [end]. */
    private fun count(text: String, term: String, start: Int, end: Int): Int {
        var n = 0
        var at = text.indexOf(term, start)
        while (at >= 0 && at + term.length <= end) {
            n++
            at = text.indexOf(term, at + 1)
        }
        return n
    }

    /** Pages the answer cites as [صفحة 4], [ص 4، 7], [p. 4] or [page 4-7], in order, without repeats. */
    fun citedPages(answer: String, pageCount: Int): List<Int> {
        val pages = LinkedHashSet<Int>()
        CITATION.findAll(answer).forEach { match ->
            CITED.findAll(match.groupValues[1]).forEach { cited ->
                val first = toInt(cited.groupValues[1])
                val last = toInt(cited.groupValues[2])
                val numbers = when {
                    first != null && last != null && last - first in 0..LONGEST_RANGE -> (first..last).toList()
                    else -> listOfNotNull(first, last)
                }
                numbers.filterTo(pages) { it in 1..pageCount }
            }
        }
        return pages.toList()
    }

    private fun toInt(digits: String): Int? = digits.map { c ->
        when (c) {
            in '٠'..'٩' -> '0' + (c - '٠')
            in '۰'..'۹' -> '0' + (c - '۰')
            else -> c
        }
    }.joinToString("").toIntOrNull()

    private val CITATION = Regex("""[\[(（](?:صفحة|صفحات|الصفحة|ص\.?|pages?|pp?\.)\s*([0-9٠-٩۰-۹][0-9٠-٩۰-۹\s,،\-–و]*)[\])）]""", RegexOption.IGNORE_CASE)
    /** A page number, or two around a dash. */
    private val CITED = Regex("""([0-9٠-٩۰-۹]+)(?:\s*[\-–]\s*([0-9٠-٩۰-۹]+))?""")

    /** The widest range opened page by page; a wider one is cited by its ends. */
    private const val LONGEST_RANGE = 20
}
