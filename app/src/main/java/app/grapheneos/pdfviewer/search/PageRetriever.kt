package app.grapheneos.pdfviewer.search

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
        val scores = score(clean, question)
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

    /** BM25 score of each page for the words of [question]. */
    internal fun score(pages: List<String>, question: String): DoubleArray {
        val terms = TextNormalizer.queryTerms(question).map(::stem).filter { it.length >= 2 }.distinct()
        val docs = pages.map { page -> TextNormalizer.normalize(page).split(' ').filter { it.isNotEmpty() }.map(::stem) }
        val scores = DoubleArray(pages.size)
        if (terms.isEmpty() || docs.isEmpty()) return scores
        val averageLength = docs.sumOf { it.size }.toDouble() / docs.size
        for (term in terms) {
            val counts = docs.map { words -> words.count { it.startsWith(term) } }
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

    /** Drops a common Arabic prefix so "والقلب", "بالقلب" and "القلب" count as one word. */
    internal fun stem(word: String): String {
        for (prefix in PREFIXES) {
            if (word.length - prefix.length >= 3 && word.startsWith(prefix)) return word.substring(prefix.length)
        }
        return word
    }

    private val PREFIXES = listOf("وال", "بال", "فال", "كال", "لل", "ال")

    /** The part of [text] of at most [size] characters with the most question words. */
    internal fun window(text: String, question: String, size: Int): String {
        if (text.length <= size) return text
        val terms = TextNormalizer.queryTerms(question).map(::stem)
        val lower = TextNormalizer.normalize(text)
        // Normalizing can shorten the text a little; positions are close enough to place a window.
        val ratio = text.length.toDouble() / lower.length.coerceAtLeast(1)
        var best = 0
        var bestHits = -1
        val step = (size / 4).coerceAtLeast(50)
        var start = 0
        while (start < lower.length) {
            val piece = lower.substring(start, minOf(lower.length, start + (size / ratio).toInt()))
            val hits = terms.sumOf { term -> piece.windowed(term.length, 1).count { it == term } }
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

    /** Pages the answer cites as [صفحة 4], [ص 4، 7], [p. 4] or [page 4-5], in order, without repeats. */
    fun citedPages(answer: String, pageCount: Int): List<Int> {
        val pages = LinkedHashSet<Int>()
        CITATION.findAll(answer).forEach { match ->
            NUMBER.findAll(match.groupValues[1]).forEach { number ->
                toInt(number.value)?.takeIf { it in 1..pageCount }?.let(pages::add)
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
    private val NUMBER = Regex("[0-9٠-٩۰-۹]+")
}
