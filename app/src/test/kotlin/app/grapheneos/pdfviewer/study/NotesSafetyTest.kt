package app.grapheneos.pdfviewer.study

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.lifecycle.SavedStateHandle
import app.grapheneos.pdfviewer.viewModel.PdfViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Saved handwriting must survive whatever the viewer still has on screen. */
class NotesSafetyTest {
    @get:Rule
    val folder = TemporaryFolder()

    /** Settings that are all at their defaults. */
    private object NoPreferences : SharedPreferences by defaults() {
        override fun getString(key: String?, defValue: String?): String? = defValue
        override fun getFloat(key: String?, defValue: Float): Float = defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = defValue
    }

    private class FakeApp(private val dir: File) : Application() {
        override fun getFilesDir(): File = dir
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = NoPreferences
    }

    private val app by lazy { FakeApp(folder.root) }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Before
    fun useTestMainThread() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @OptIn(ExperimentalCoroutinesApi::class)
    @After
    fun releaseMainThread() = Dispatchers.resetMain()

    private val old = InkStroke(points = listOf(1f, 2f, 3f, 4f))
    private val first = InkStroke(color = "red", points = listOf(5.25f, 6f, 7f, 8.5f))
    private val second = InkStroke(color = "blue", points = listOf(9f, 10f))
    private val lecture = DocInfo("lecture", "lecture.pdf", 10)

    private fun json(vararg strokes: InkStroke) = AnnotationStore.json.encodeToString(
        kotlinx.serialization.builtins.ListSerializer(InkStroke.serializer()), strokes.toList()
    )

    private fun savedInk() = AnnotationStore(app).load(lecture.key).ink["1"].orEmpty()

    private fun saveOld() = AnnotationStore(app).save(lecture.key, DocNotes(ink = mapOf("1" to listOf(old))))

    @Test
    fun writingOnAPageDrawnBeforeTheNotesWereReadKeepsTheSavedHandwriting() {
        saveOld()
        val notes = NotesController(app)
        // The lecture took long to identify, so the viewer drew page 1 without its handwriting.
        assertEquals("[]", notes.inkJson(1))
        notes.open(lecture)

        notes.setInkJson(1, json(first))
        assertEquals(listOf(old, first), savedInk())
        // The viewer still does not have the old stroke; the next one must not remove it either.
        notes.setInkJson(1, json(first, second))
        assertEquals(listOf(old, first, second), savedInk())
        // Taking back its own stroke removes that one only.
        notes.setInkJson(1, json(first))
        assertEquals(listOf(old, first), savedInk())
    }

    @Test
    fun whatTheViewerWasGivenCanBeErasedAndBroughtBack() {
        saveOld()
        val notes = NotesController(app)
        notes.open(lecture)
        assertEquals(json(old), notes.inkJson(1))

        notes.setInkJson(1, json(old, first))
        assertEquals(listOf(old, first), savedInk())
        notes.setInkJson(1, json())
        assertEquals(emptyList<InkStroke>(), savedInk())
        notes.setInkJson(1, json(old, first))
        assertEquals(listOf(old, first), savedInk())
    }

    @Test
    fun openingAnotherLectureLetsGoOfTheNotesOfThePreviousOne() {
        saveOld()
        val viewModel = PdfViewModel(app, SavedStateHandle())
        viewModel.notes.open(lecture)

        // Another document was picked; it is not identified yet.
        viewModel.resetDocumentState()

        assertEquals("[]", viewModel.notes.inkJson(1))
        viewModel.notes.setInkJson(1, json(first))
        assertEquals(listOf(old), savedInk())
    }
}

/** A SharedPreferences whose every method fails; the ones in use are overridden. */
private fun defaults(): SharedPreferences = java.lang.reflect.Proxy.newProxyInstance(
    SharedPreferences::class.java.classLoader, arrayOf(SharedPreferences::class.java)
) { _, method, _ -> error("not in this test: ${method.name}") } as SharedPreferences
