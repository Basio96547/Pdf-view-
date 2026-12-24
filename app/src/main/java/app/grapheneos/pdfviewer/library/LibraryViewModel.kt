package app.grapheneos.pdfviewer.library

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.grapheneos.pdfviewer.search.DocHit
import app.grapheneos.pdfviewer.search.LibraryIndexer
import app.grapheneos.pdfviewer.search.SearchIndex
import app.grapheneos.pdfviewer.study.DocKey
import app.grapheneos.pdfviewer.study.Progress
import app.grapheneos.pdfviewer.study.ReadingProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

enum class LibrarySort { Recent, Name, Size }

@OptIn(FlowPreview::class)
class LibraryViewModel(application: Application) : AndroidViewModel(application) {

    private val allFiles = MutableStateFlow<List<PdfFile>>(emptyList())

    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    /** True once at least one scan has finished, so the empty state is not shown while loading. */
    private val _scanned = MutableStateFlow(false)
    val scanned: StateFlow<Boolean> = _scanned.asStateFlow()

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()
    fun setQuery(value: String) { _query.value = value }

    private val _sort = MutableStateFlow(LibrarySort.Recent)
    val sort: StateFlow<LibrarySort> = _sort.asStateFlow()
    fun setSort(value: LibrarySort) { _sort.value = value }

    val totalCount: StateFlow<Int> = allFiles.map { it.size }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    val files: StateFlow<List<PdfFile>> = combine(allFiles, _query, _sort) { list, query, sort ->
        filterAndSort(list, query, sort)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Reading position of each file, by document key. */
    private val _progress = MutableStateFlow<Map<String, Progress>>(emptyMap())
    val progress: StateFlow<Map<String, Progress>> = _progress.asStateFlow()

    /** Every PDF on the phone, whatever is being searched for. */
    val everyFile: List<PdfFile> get() = allFiles.value

    fun fileForKey(key: String): PdfFile? = allFiles.value.firstOrNull { DocKey.of(it.name, it.sizeBytes) == key }

    fun progressOf(file: PdfFile): Progress? = _progress.value[DocKey.of(file.name, file.sizeBytes)]

    fun reloadProgress() {
        viewModelScope.launch {
            _progress.value = withContext(Dispatchers.IO) { ReadingProgress.all(getApplication()) }
        }
    }

    /** Documents opened lately that can still be read, newest first. */
    private val _recent = MutableStateFlow<List<RecentDoc>>(emptyList())
    val recent: StateFlow<List<RecentDoc>> = _recent.asStateFlow()

    fun reloadRecent() {
        val files = allFiles.value
        viewModelScope.launch {
            _recent.value = withContext(Dispatchers.IO) { resolveRecent(RecentFiles.list(getApplication()), files) }
        }
    }

    fun removeRecent(key: String) {
        _recent.value = _recent.value.filter { it.key != key }
        viewModelScope.launch(Dispatchers.IO) { RecentFiles.remove(getApplication(), key) }
    }

    fun clearRecent() {
        _recent.value = emptyList()
        viewModelScope.launch(Dispatchers.IO) { RecentFiles.clear(getApplication()) }
    }

    /**
     * Opens each document from the library's copy when there is one, which the app can always
     * read. Otherwise from where it was opened, if that still answers: a file shared by another
     * app is usually only readable while it is open, and those are left out.
     */
    private fun resolveRecent(entries: List<RecentEntry>, files: List<PdfFile>): List<RecentDoc> {
        val byKey = files.associateBy { DocKey.of(it.name, it.sizeBytes) }
        return entries.mapNotNull { entry ->
            val file = byKey[entry.key]
            if (file != null) {
                RecentDoc(entry.key, file.name, file.uri, entry.opened)
            } else {
                val uri = Uri.parse(entry.uri)
                val info = DocKey.info(getApplication(), uri) ?: return@mapNotNull null
                RecentDoc(entry.key, info.name.ifEmpty { entry.name }, uri, entry.opened)
            }
        }
    }

    /** Pages inside the PDFs that contain the search words. */
    private val _contentHits = MutableStateFlow<List<DocHit>>(emptyList())
    val contentHits: StateFlow<List<DocHit>> = _contentHits.asStateFlow()

    /** Files read for the search index so far and in total, while indexing runs; null otherwise. */
    private val _indexing = MutableStateFlow<Pair<Int, Int>?>(null)
    val indexing: StateFlow<Pair<Int, Int>?> = _indexing.asStateFlow()

    private var indexJob: Job? = null

    init {
        viewModelScope.launch {
            _query.debounce(250).distinctUntilChanged().collect { runContentSearch(it) }
        }
    }

    private suspend fun runContentSearch(query: String) {
        _contentHits.value = if (query.trim().length < 2) {
            emptyList()
        } else {
            withContext(Dispatchers.IO) {
                try {
                    // A lecture opened from another app stays indexed; it is listed while it can be opened.
                    SearchIndex.get(getApplication()).search(query).filter { hit ->
                        fileForKey(hit.key) != null || hit.uri?.let { DocKey.info(getApplication(), it) } != null
                    }
                } catch (_: Exception) {
                    emptyList()
                }
            }
        }
    }

    private fun indexInBackground(files: List<PdfFile>) {
        indexJob?.cancel()
        indexJob = viewModelScope.launch {
            try {
                val added = LibraryIndexer.indexNew(getApplication(), files) { done, total ->
                    _indexing.value = if (done < total) done to total else null
                }
                if (added > 0) runContentSearch(_query.value)
            } catch (_: Exception) {
            } finally {
                _indexing.value = null
            }
        }
    }

    fun refresh() {
        if (_loading.value) return
        _loading.value = true
        viewModelScope.launch {
            try {
                allFiles.value = withContext(Dispatchers.IO) {
                    PdfScanner.scan(getApplication())
                }
                reloadProgress()
                indexInBackground(allFiles.value)
            } catch (_: SecurityException) {
                allFiles.value = emptyList()
            } finally {
                reloadRecent()
                _scanned.value = true
                _loading.value = false
            }
        }
    }

    companion object {
        /**
         * Every whitespace separated word of [query] must appear in the file name or folder,
         * ignoring case.
         */
        internal fun filterAndSort(
            list: List<PdfFile>,
            query: String,
            sort: LibrarySort
        ): List<PdfFile> {
            val words = query.trim().lowercase(Locale.getDefault())
                .split(Regex("\\s+"))
                .filter { it.isNotEmpty() }
            val filtered = if (words.isEmpty()) {
                list
            } else {
                list.filter { file ->
                    val haystack = (file.name + " " + file.folder).lowercase(Locale.getDefault())
                    words.all { haystack.contains(it) }
                }
            }
            return when (sort) {
                LibrarySort.Recent -> filtered.sortedWith(
                    compareByDescending<PdfFile> { it.modifiedSeconds }.thenByDescending { it.id }
                )
                LibrarySort.Name -> filtered.sortedBy { it.name.lowercase(Locale.getDefault()) }
                LibrarySort.Size -> filtered.sortedByDescending { it.sizeBytes }
            }
        }
    }
}
