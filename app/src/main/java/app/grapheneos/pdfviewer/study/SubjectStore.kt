package app.grapheneos.pdfviewer.study

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class Lecture(val key: String, val name: String)

/** A course: its lectures and, when known, the exam day (days since 1970). */
@Serializable
data class Subject(val id: String, val name: String, val lectures: List<Lecture> = emptyList(), val examDay: Long = 0L)

@Serializable
private data class SubjectFile(val subjects: List<Subject> = emptyList())

class SubjectStore(context: Context) {
    private val file = File(context.filesDir, "subjects.json")
    private val json = Json { ignoreUnknownKeys = true }

    fun all(): List<Subject> =
        SafeFile.read(file) { json.decodeFromString<SubjectFile>(it).subjects } ?: emptyList()

    /** Adds [subject], or replaces the one with its id. */
    fun put(subject: Subject) = change { list ->
        if (list.any { it.id == subject.id }) list.map { if (it.id == subject.id) subject else it } else list + subject
    }

    fun delete(id: String) = change { list -> list.filterNot { it.id == id } }

    fun merge(subjects: List<Subject>) = change { list ->
        val known = list.map { it.id }.toSet()
        list + subjects.filter { it.id !in known }
    }

    private fun change(action: (List<Subject>) -> List<Subject>): Unit = synchronized(SafeFile) {
        SafeFile.write(file, json.encodeToString(SubjectFile(action(all()))))
    }
}
