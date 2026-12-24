package app.grapheneos.pdfviewer.search

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import app.grapheneos.pdfviewer.study.DocInfo

/** One page that matches a search, with a piece of its text around the match. */
data class PageHit(val page: Int, val snippet: String, val ranges: List<IntRange>)

/** A document that matches a search: its best pages first. */
data class DocHit(
    val key: String,
    val name: String,
    val uri: Uri?,
    val pageCount: Int,
    /** Number of pages that match, which can be more than [pages] holds. */
    val matches: Int,
    val pages: List<PageHit>
)

/**
 * Full text index of the lectures, so a word can be found in every PDF at once. Pages are stored
 * normalized (see [TextNormalizer]) in an FTS4 table; the original text is kept beside them for
 * showing where the word appears.
 */
class SearchIndex private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "search.db", null, VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE docs (key TEXT PRIMARY KEY, name TEXT NOT NULL, size INTEGER NOT NULL, " +
                "uri TEXT, pages INTEGER NOT NULL, indexed INTEGER NOT NULL)"
        )
        // Text is normalized before it is stored, so the plain tokenizer is enough for Arabic.
        db.execSQL("CREATE VIRTUAL TABLE pages USING fts4(key, page, body, raw, notindexed=key, notindexed=page, notindexed=raw)")
    }

    /**
     * Version 2 changed the rules of [TextNormalizer] and the word forms of [indexBody]. The original
     * text is kept beside the normalized one, so the pages are normalized again in place: on phones
     * that cannot read a PDF's text in the background, an emptied index would stay empty until each
     * lecture is opened again.
     *
     * Before version 3 the background reader stopped at 600 pages, so where it works, the documents
     * it cut off are forgotten and read again in full.
     */
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) normalizeAgain(db)
        if (oldVersion < 3 && LibraryIndexer.isSupported) {
            db.execSQL("DELETE FROM pages WHERE key IN (SELECT key FROM docs WHERE pages = 600)")
            db.execSQL("DELETE FROM docs WHERE pages = 600")
        }
    }

    private fun normalizeAgain(db: SQLiteDatabase) {
        val rows = db.rawQuery("SELECT docid FROM pages", null).use { cursor ->
            LongArray(cursor.count) { cursor.moveToNext(); cursor.getLong(0) }
        }
        for (row in rows) {
            val id = arrayOf(row.toString())
            val raw = db.rawQuery("SELECT raw FROM pages WHERE docid = ?", id)
                .use { if (it.moveToFirst()) it.getString(0) else null } ?: continue
            db.update("pages", ContentValues().apply { put("body", indexBody(raw)) }, "docid = ?", id)
        }
    }

    /** Whether [key] is already in the index (with or without text). */
    fun isIndexed(key: String): Boolean =
        readableDatabase.rawQuery("SELECT 1 FROM docs WHERE key = ?", arrayOf(key)).use { it.moveToFirst() }

    /** How many pages of [key] the index holds (with or without text), or null when it has none. */
    fun indexedPages(key: String): Int? =
        readableDatabase.rawQuery("SELECT pages FROM docs WHERE key = ?", arrayOf(key))
            .use { if (it.moveToFirst()) it.getInt(0) else null }

    /** Keys of every indexed document. */
    fun indexedKeys(): Set<String> =
        readableDatabase.rawQuery("SELECT key FROM docs", null).use { cursor ->
            buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }

    /**
     * Stores the text of every page of a document, replacing what was there. [texts] may be empty
     * (a scanned lecture): the document is then remembered so it is not read again.
     */
    fun indexDocument(info: DocInfo, uri: Uri?, texts: List<String>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            // The key is not indexed: this reads the whole table, so only for a document that is there.
            if (isIndexed(info.key)) db.delete("pages", "key = ?", arrayOf(info.key))
            for ((index, text) in texts.withIndex()) {
                val trimmed = text.trim()
                if (trimmed.isEmpty()) continue
                db.insert("pages", null, ContentValues().apply {
                    put("key", info.key)
                    put("page", index + 1)
                    put("body", indexBody(trimmed))
                    put("raw", trimmed)
                })
            }
            db.insertWithOnConflict("docs", null, ContentValues().apply {
                put("key", info.key)
                put("name", info.name)
                put("size", info.size)
                put("uri", uri?.toString())
                put("pages", texts.size)
                put("indexed", System.currentTimeMillis())
            }, SQLiteDatabase.CONFLICT_REPLACE)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Removes documents that were deleted from the library. [library] is every file there now, with
     * its address; an indexed document found among them takes that address, so it is forgotten if
     * the file is deleted later, however it was first opened.
     */
    fun retain(library: Map<String, Uri>) {
        val docs = readableDatabase.rawQuery("SELECT key, uri FROM docs", null).use { cursor ->
            buildMap { while (cursor.moveToNext()) put(cursor.getString(0), cursor.getString(1)) }
        }
        val gone = gone(docs, library.keys)
        val moved = docs.filter { (key, uri) -> library[key]?.let { it.toString() != uri } == true }.keys
        if (gone.isEmpty() && moved.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (key in moved) {
                db.update("docs", ContentValues().apply { put("uri", library[key].toString()) }, "key = ?", arrayOf(key))
            }
            for (key in gone) db.delete("docs", "key = ?", arrayOf(key))
            db.execSQL("DELETE FROM pages WHERE key NOT IN (SELECT key FROM docs)")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Finds pages that contain every word of [query] (words match their beginning, so "cardi"
     * finds "cardiac"). Documents with more matching pages come first.
     */
    fun search(query: String, maxDocs: Int = 30, pagesPerDoc: Int = 3): List<DocHit> {
        val terms = TextNormalizer.queryTerms(query)
        if (terms.isEmpty()) return emptyList()
        val match = terms.joinToString(" ") { "$it*" }
        val byDoc = LinkedHashMap<String, MutableList<Pair<Int, String>>>()
        readableDatabase.rawQuery(
            "SELECT key, page, raw FROM pages WHERE body MATCH ? LIMIT 2000", arrayOf(match)
        ).use { cursor ->
            while (cursor.moveToNext()) {
                byDoc.getOrPut(cursor.getString(0)) { mutableListOf() } += cursor.getInt(1) to cursor.getString(2)
            }
        }
        if (byDoc.isEmpty()) return emptyList()
        val docs = HashMap<String, Triple<String, Uri?, Int>>()
        readableDatabase.rawQuery("SELECT key, name, uri, pages FROM docs", null).use { cursor ->
            while (cursor.moveToNext()) {
                docs[cursor.getString(0)] = Triple(
                    cursor.getString(1), cursor.getString(2)?.let(Uri::parse), cursor.getInt(3)
                )
            }
        }
        return byDoc.entries
            .sortedByDescending { it.value.size }
            .take(maxDocs)
            .mapNotNull { (key, pages) ->
                val doc = docs[key] ?: return@mapNotNull null
                val shown = pages.sortedBy { it.first }.take(pagesPerDoc).map { (page, raw) ->
                    val (snippet, ranges) = TextNormalizer.snippet(raw, terms)
                    PageHit(page, snippet, ranges)
                }
                DocHit(key, doc.first, doc.second, doc.third, pages.size, shown)
            }
    }

    /** The text of every page of a document, or an empty list when it is not indexed. */
    fun pageTexts(key: String): List<String> {
        val count = readableDatabase.rawQuery("SELECT pages FROM docs WHERE key = ?", arrayOf(key))
            .use { if (it.moveToFirst()) it.getInt(0) else 0 }
        val texts = MutableList(count) { "" }
        readableDatabase.rawQuery("SELECT page, raw FROM pages WHERE key = ?", arrayOf(key)).use { cursor ->
            while (cursor.moveToNext()) {
                val index = cursor.getInt(0) - 1
                if (index in texts.indices) texts[index] = cursor.getString(1)
            }
        }
        return if (texts.all { it.isEmpty() }) emptyList() else texts
    }

    /** Pages of one document that contain [query], in page order. */
    fun searchDocument(key: String, query: String): List<PageHit> {
        val terms = TextNormalizer.queryTerms(query)
        if (terms.isEmpty()) return emptyList()
        val match = terms.joinToString(" ") { "$it*" }
        return readableDatabase.rawQuery(
            "SELECT page, raw FROM pages WHERE key = ? AND body MATCH ?", arrayOf(key, match)
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val (snippet, ranges) = TextNormalizer.snippet(cursor.getString(1), terms)
                    add(PageHit(cursor.getInt(0), snippet, ranges))
                }
            }
        }.sortedBy { it.page }
    }

    companion object {
        private const val VERSION = 3

        @Volatile private var instance: SearchIndex? = null

        fun get(context: Context): SearchIndex =
            instance ?: synchronized(this) { instance ?: SearchIndex(context).also { instance = it } }

        /** How the library's own files are addressed (see [app.grapheneos.pdfviewer.library.PdfScanner]). */
        private const val LIBRARY_URI = "content://media/external/file/"

        /**
         * Of the indexed documents ([docs]: key to address), those deleted from the library whose
         * files are now [libraryKeys]. A lecture opened from another app is not in the library and
         * stays: subjects and search still use its text.
         */
        internal fun gone(docs: Map<String, String?>, libraryKeys: Set<String>): Set<String> =
            docs.filter { (key, uri) -> key !in libraryKeys && uri?.startsWith(LIBRARY_URI) == true }.keys

        /**
         * The normalized page text, plus each word again without an Arabic prefix ("والقلب" is also
         * stored as "القلب" and "قلب"), so a search for the bare word finds it.
         */
        internal fun indexBody(text: String): String {
            val normalized = TextNormalizer.normalize(text)
            val extra = StringBuilder()
            for (word in normalized.split(' ')) {
                for (bare in TextNormalizer.withoutPrefixes(word)) extra.append(' ').append(bare)
            }
            return normalized + extra
        }
    }
}
