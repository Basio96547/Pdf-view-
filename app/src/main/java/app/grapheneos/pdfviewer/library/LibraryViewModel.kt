package app.grapheneos.pdfviewer.library

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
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

    fun refresh() {
        if (_loading.value) return
        _loading.value = true
        viewModelScope.launch {
            try {
                allFiles.value = withContext(Dispatchers.IO) {
                    PdfScanner.scan(getApplication())
                }
            } catch (_: SecurityException) {
                allFiles.value = emptyList()
            } finally {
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
                LibrarySort.Recent -> filtered.sortedByDescending { it.modifiedSeconds }
                LibrarySort.Name -> filtered.sortedBy { it.name.lowercase(Locale.getDefault()) }
                LibrarySort.Size -> filtered.sortedByDescending { it.sizeBytes }
            }
        }
    }
}
