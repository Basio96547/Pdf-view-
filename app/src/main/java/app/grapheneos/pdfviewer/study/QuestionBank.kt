package app.grapheneos.pdfviewer.study

import android.content.Context
import app.grapheneos.pdfviewer.ai.Mcq
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/** A multiple-choice question kept for practice exams, with the lecture it came from. */
@Serializable
data class BankQuestion(val question: Mcq, val key: String = "", val lecture: String = "")

@Serializable
private data class BankFile(val questions: List<BankQuestion> = emptyList())

/** Every quiz question the assistant has written, without repeats. */
class QuestionBank(context: Context) {
    private val file = File(context.filesDir, "questions.json")
    private val json = Json { ignoreUnknownKeys = true }

    fun all(): List<BankQuestion> =
        SafeFile.read(file) { json.decodeFromString<BankFile>(it).questions } ?: emptyList()

    fun add(questions: List<BankQuestion>): Unit = synchronized(SafeFile) {
        // A repeat asks the same with the same choices: many questions share a wording such as
        // "Which of the following is correct?".
        val merged = (all() + questions).distinctBy { item ->
            (listOf(item.question.question) + item.question.options.sortedBy { it.trim().lowercase() })
                .map { it.trim().lowercase() }
        }
        SafeFile.write(file, json.encodeToString(BankFile(merged)))
    }
}
