package app.grapheneos.pdfviewer.search

import java.util.Collections
import java.util.WeakHashMap

/** Pages of an open document that hold every word of a query (words match their beginning). */
object DocumentSearch {
    /** The pages being searched, normalized: typing the next letter does not read the lecture again. */
    private val bodies: MutableMap<List<String>, List<String>> = Collections.synchronizedMap(WeakHashMap())

    fun find(pages: List<String>, query: String): List<PageHit> {
        val terms = TextNormalizer.queryTerms(query)
        if (terms.isEmpty()) return emptyList()
        val normalized = bodies.getOrPut(pages) { pages.map { " " + SearchIndex.indexBody(it) } }
        return pages.mapIndexedNotNull { index, text ->
            if (!terms.all { " $it" in normalized[index] }) return@mapIndexedNotNull null
            val (snippet, ranges) = TextNormalizer.snippet(text, terms)
            PageHit(index + 1, snippet, ranges)
        }
    }
}
