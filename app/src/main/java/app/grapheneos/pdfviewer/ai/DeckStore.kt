package app.grapheneos.pdfviewer.ai

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
private data class DeckFile(val cards: List<Flashcard> = emptyList())

/** Flashcards kept in a small JSON file in app-private storage. */
class DeckStore(context: Context) {
    private val file = File(context.filesDir, "deck.json")
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }
    private val lock = Any()

    fun all(): List<Flashcard> = synchronized(lock) { read() }

    fun dueCards(now: Long): List<Flashcard> =
        all().filter { it.due <= now }.sortedBy { it.due }

    fun add(drafts: List<CardDraft>): Int = synchronized(lock) {
        val existing = read()
        val known = existing.map { it.front.trim().lowercase() }.toSet()
        val fresh = drafts
            .filter { it.front.trim().lowercase() !in known }
            .distinctBy { it.front.trim().lowercase() }
            .map { Flashcard(id = UUID.randomUUID().toString(), front = it.front.trim(), back = it.back.trim()) }
        if (fresh.isNotEmpty()) write(existing + fresh)
        fresh.size
    }

    fun update(card: Flashcard) = synchronized(lock) {
        write(read().map { if (it.id == card.id) card else it })
    }

    fun delete(id: String) = synchronized(lock) {
        write(read().filterNot { it.id == id })
    }

    private fun read(): List<Flashcard> = try {
        if (file.exists()) json.decodeFromString<DeckFile>(file.readText()).cards else emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    private fun write(cards: List<Flashcard>) {
        val temp = File(file.parentFile, "deck.json.tmp")
        temp.writeText(json.encodeToString(DeckFile(cards)))
        if (!temp.renameTo(file)) {
            file.writeText(temp.readText())
            temp.delete()
        }
    }
}
