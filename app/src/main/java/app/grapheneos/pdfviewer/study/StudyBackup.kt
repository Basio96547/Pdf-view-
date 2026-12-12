package app.grapheneos.pdfviewer.study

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
    val progress: Map<String, ProgressEntry> = emptyMap()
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

        val store = AnnotationStore(context)
        var documents = 0
        for ((key, incoming) in backup.notes) {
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

    /**
     * The deck as an Anki text import: front, back and tags separated by tabs, line breaks as
     * `<br>`. Anki reads the header lines and sets the columns itself.
     */
    fun ankiText(cards: List<Flashcard>): String = buildString {
        append("#separator:tab\n#html:true\n#tags column:3\n")
        for (card in cards) {
            append(ankiField(card.front)).append('\t')
            append(ankiField(card.back)).append('\t')
            append(if (card.tag.isEmpty()) "pdfviewer" else "pdfviewer ${card.tag}")
            append('\n')
        }
    }

    internal fun ankiField(text: String): String = text.trim()
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\t", " ")
        .replace("\r\n", "\n")
        .replace("\n", "<br>")
}
