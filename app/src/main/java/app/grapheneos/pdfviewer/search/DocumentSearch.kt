package app.grapheneos.pdfviewer.search

/** Pages of an open document that hold every word of a query (words match their beginning). */
object DocumentSearch {
    fun find(pages: List<String>, query: String): List<PageHit> {
        val terms = TextNormalizer.queryTerms(query)
        if (terms.isEmpty()) return emptyList()
        return pages.mapIndexedNotNull { index, text ->
            val words = SearchIndex.indexBody(text).split(' ')
            if (!terms.all { term -> words.any { it.startsWith(term) } }) return@mapIndexedNotNull null
            val (snippet, ranges) = TextNormalizer.snippet(text, terms)
            PageHit(index + 1, snippet, ranges)
        }
    }
}
