package app.grapheneos.pdfviewer.study

import android.util.Base64
import android.content.Context
import app.grapheneos.pdfviewer.ai.DeckStore
import app.grapheneos.pdfviewer.ai.Flashcard
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class ProgressEntry(val page: Int, val pages: Int, val updated: Long)

/** Everything the user made while studying, in one file they can keep or move to a new phone. */
@Serializable
data class StudyBackupFile(
    val format: String = FORMAT,
    val version: Int = 1,
    val created: Long = 0,
    val cards: List<Flashcard> = emptyList(),
    val notes: Map<String, DocNotes> = emptyMap(),
    val progress: Map<String, ProgressEntry> = emptyMap(),
    val answers: List<SavedAnswer> = emptyList(),
    val subjects: List<Subject> = emptyList(),
    val questions: List<BankQuestion> = emptyList(),
    /** Pictures of picture cards, Base64 by file name. */
    val images: Map<String, String> = emptyMap()
) {
    companion object {
        const val FORMAT = "pdfviewer-study-backup"
    }
}

/** What a restore added. */
data class RestoreSummary(val cards: Int, val documents: Int)

object StudyBackup {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun export(context: Context): String {
        val backup = StudyBackupFile(
            created = System.currentTimeMillis(),
            cards = DeckStore(context).all(),
            answers = AnswerStore(context).all(),
            subjects = SubjectStore(context).all(),
            questions = QuestionBank(context).all(),
            images = DeckStore(context).all().map { it.image }.filter { it.isNotEmpty() }.distinct()
                .filter { CardImages.file(context, it).isFile }
                .associateWith { Base64.encodeToString(CardImages.file(context, it).readBytes(), Base64.NO_WRAP) },
            notes = AnnotationStore(context).all().filterValues { !it.isEmpty },
            progress = ReadingProgress.all(context).mapValues { (_, p) -> ProgressEntry(p.page, p.pages, p.updated) }
        )
        return json.encodeToString(backup)
    }

    /**
     * Restores a backup made by [export], adding to what is on the phone: cards are merged, notes of
     * a document are joined (highlights by id), newer reading positions win.
     */
    fun restore(context: Context, text: String): RestoreSummary {
        val backup = json.decodeFromString<StudyBackupFile>(text)
        require(backup.format == StudyBackupFile.FORMAT) { "Not a study backup" }
        val cards = DeckStore(context).merge(backup.cards)

        AnswerStore(context).merge(backup.answers)
        SubjectStore(context).merge(backup.subjects)
        QuestionBank(context).add(backup.questions)
        for ((name, data) in backup.images) {
            val file = CardImages.file(context, name)
            if (!file.exists()) file.writeBytes(Base64.decode(data, Base64.DEFAULT))
        }

        val store = AnnotationStore(context)
        var documents = 0
        for ((key, incoming) in backup.notes) synchronized(SafeFile) {
            val current = store.load(key)
            val known = current.highlights.map { it.id }.toSet()
            val merged = current.copy(
                name = current.name.ifEmpty { incoming.name },
                highlights = current.highlights + incoming.highlights.filter { it.id !in known },
                ink = incoming.ink + current.ink.filterValues { it.isNotEmpty() },
                updated = maxOf(current.updated, incoming.updated)
            )
            if (merged != current) {
                store.save(key, merged)
                documents++
            }
        }

        val local = ReadingProgress.all(context)
        val newer = backup.progress
            .filter { (key, p) -> (local[key]?.updated ?: 0L) < p.updated }
            .mapValues { (_, p) -> Progress(p.page, p.pages, p.updated) }
        ReadingProgress.restoreAll(context, newer)
        return RestoreSummary(cards, documents)
    }
}
