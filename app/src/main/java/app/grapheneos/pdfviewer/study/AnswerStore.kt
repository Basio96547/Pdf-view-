package app.grapheneos.pdfviewer.study

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/** A summary, explanation or other answer of the assistant the user chose to keep. */
@Serializable
data class SavedAnswer(val id: String, val title: String, val text: String, val created: Long)

@Serializable
private data class AnswerFile(val answers: List<SavedAnswer> = emptyList())

class AnswerStore(context: Context) {
    private val file = File(context.filesDir, "answers.json")
    private val json = Json { ignoreUnknownKeys = true }

    fun all(): List<SavedAnswer> =
        SafeFile.read(file) { json.decodeFromString<AnswerFile>(it).answers } ?: emptyList()

    fun add(title: String, text: String) = change {
        listOf(SavedAnswer(UUID.randomUUID().toString(), title, text, System.currentTimeMillis())) + it
    }

    fun delete(id: String) = change { list -> list.filterNot { it.id == id } }

    fun merge(answers: List<SavedAnswer>) = change { list ->
        val known = list.map { it.id }.toSet()
        list + answers.filter { it.id !in known }
    }

    private fun change(action: (List<SavedAnswer>) -> List<SavedAnswer>): Unit = synchronized(SafeFile) {
        SafeFile.write(file, json.encodeToString(AnswerFile(action(all()))))
    }
}
