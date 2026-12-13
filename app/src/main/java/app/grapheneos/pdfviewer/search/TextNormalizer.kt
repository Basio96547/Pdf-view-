package app.grapheneos.pdfviewer.search

import java.text.Normalizer

/**
 * Makes Arabic and English text comparable for search: lower case, no diacritics or tatweel, one
 * form of alef / yaa / taa marbuta, plain letters for shaped forms, punctuation as spaces. Keeps
 * where each character came from, so a match can be shown in the original text.
 */
object TextNormalizer {

    /** Normalized text, and for each of its characters the index in the original. */
    class Mapped(val text: String, val sourceIndex: IntArray)

    fun normalize(text: String): String = map(text).text

    fun map(text: String): Mapped {
        val out = StringBuilder(text.length)
        var index = IntArray(text.length + 1)
        var count = 0
        var lastSpace = true
        fun emit(raw: Char, i: Int) {
            val c = fold(raw) ?: return
            if (c == ' ') {
                if (lastSpace) return
                lastSpace = true
            } else {
                lastSpace = false
            }
            out.append(c)
            if (count == index.size) index = index.copyOf(index.size * 2)
            index[count++] = i
        }
        for ((i, raw) in text.withIndex()) {
            if (isPresentationForm(raw)) {
                // One shaped form can stand for several letters ("ﻻ" is lam alef).
                for (letter in plainLetters(raw)) emit(letter, i)
            } else {
                emit(raw, i)
            }
        }
        if (out.isNotEmpty() && out.last() == ' ') {
            out.setLength(out.length - 1)
            count--
        }
        return Mapped(out.toString(), index.copyOf(count.coerceAtLeast(0)))
    }

    /** Words of a search query, normalized, at least two characters long (or digits). */
    fun queryTerms(query: String): List<String> =
        normalize(query).split(' ').filter { it.length >= 2 || it.firstOrNull()?.isDigit() == true }.distinct()

    /** Arabic shaped forms ("initial", "final", ligatures), as some PDFs name their letters. */
    private fun isPresentationForm(c: Char) = c in '\uFB50'..'\uFDFF' || c in '\uFE70'..'\uFEFE'

    /** The plain letters of a shaped form: "ﻋ" is "ع", "ﻻ" is "لا". */
    private fun plainLetters(c: Char): String {
        val plain = Normalizer.normalize(c.toString(), Normalizer.Form.NFKC).trimStart(' ', 'ـ')
        return plain.ifEmpty { c.toString() }
    }

    /** The character to keep for [c]: folded, a space for separators, null to drop it. */
    private fun fold(c: Char): Char? = when (c) {
        // Arabic diacritics (harakat, shadda, sukun, superscript alef) and tatweel.
        in 'ً'..'ٟ', 'ٰ', 'ـ', in 'ۖ'..'ۭ' -> null
        'أ', 'إ', 'آ', 'ٱ' -> 'ا'
        'ى' -> 'ي'
        'ة' -> 'ه'
        'ؤ' -> 'و'
        'ئ' -> 'ي'
        // Arabic-Indic digits to ASCII.
        in '٠'..'٩' -> '0' + (c - '٠')
        in '۰'..'۹' -> '0' + (c - '۰')
        else -> when {
            c.isLetterOrDigit() -> c.lowercaseChar()
            else -> ' '
        }
    }

    /**
     * A short piece of [text] around the first place where one of [terms] appears, and the ranges
     * of the matches in that piece, for showing search results.
     */
    fun snippet(text: String, terms: List<String>, radius: Int = 70): Pair<String, List<IntRange>> {
        val mapped = map(text)
        var first = -1
        for (term in terms) {
            val at = findWord(mapped.text, term)
            if (at >= 0 && (first < 0 || at < first)) first = at
        }
        if (first < 0) {
            val plain = text.replace(Regex("\\s+"), " ").trim()
            return plain.take(radius * 2) to emptyList()
        }
        val sourceStart = mapped.sourceIndex[first]
        var start = (sourceStart - radius).coerceAtLeast(0)
        var end = (sourceStart + radius * 2).coerceAtMost(text.length)
        // Do not cut words in half.
        while (start > 0 && !text[start - 1].isWhitespace()) start--
        while (end < text.length && !text[end].isWhitespace()) end++
        val prefix = if (start > 0) "… " else ""
        val suffix = if (end < text.length) " …" else ""
        val body = text.substring(start, end).replace('\n', ' ')
        val piece = prefix + body + suffix

        val ranges = mutableListOf<IntRange>()
        val pieceMap = map(body)
        for (term in terms) {
            var from = 0
            while (true) {
                val at = findWord(pieceMap.text, term, from)
                if (at < 0) break
                val s = pieceMap.sourceIndex[at]
                val e = pieceMap.sourceIndex[at + term.length - 1]
                ranges += (s + prefix.length)..(e + prefix.length)
                from = at + term.length
            }
        }
        return piece to ranges.sortedBy { it.first }
    }

    /** Index of a word starting with [term] (prefix match, like the search), or -1. */
    private fun findWord(text: String, term: String, from: Int = 0): Int {
        var at = text.indexOf(term, from)
        while (at >= 0) {
            if (at == 0 || text[at - 1] == ' ' || startsWithArticle(text, at)) return at
            at = text.indexOf(term, at + 1)
        }
        return -1
    }

    /** Lets "التهاب" match inside "والالتهاب" / "بالالتهاب": a short Arabic prefix before the word. */
    private fun startsWithArticle(text: String, at: Int): Boolean {
        var wordStart = at
        while (wordStart > 0 && text[wordStart - 1] != ' ') wordStart--
        val prefix = text.substring(wordStart, at)
        return prefix in ARABIC_PREFIXES
    }

    private val ARABIC_PREFIXES = setOf("ال", "و", "ب", "ل", "ف", "ك", "وال", "بال", "لل", "فال", "كال")
}
